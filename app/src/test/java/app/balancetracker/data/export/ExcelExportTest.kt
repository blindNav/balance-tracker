package app.balancetracker.data.export

import app.balancetracker.data.SeedCategories
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.transferTxn
import app.balancetracker.data.stats.BalanceCalculator
import app.balancetracker.data.stats.year
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExcelExportTest {
    private val zone = ZoneOffset.UTC
    private val categories = SeedCategories.all.mapIndexed { i, c -> c.copy(id = i + 1L) } // 1 = Monthly income, 2 = Extra money, 3 = Food…
    private var nextId = 1L

    private fun tx(date: String, amount: Long, type: TxType = TxType.EXPENSE, cat: Long? = 3, excluded: Boolean = false) =
        Txn(nextId++, amount, type, LocalDateTime.parse("${date}T10:00").toInstant(zone).toEpochMilli(), cat, note = "n,\"q\"", excluded = excluded)

    private val txns = listOf(
        tx("2026-02-01", 10_000_000, TxType.INCOME, cat = 1),
        tx("2026-02-02", 50_000, cat = 3).copy(balanceAfter = 10_950_000),
        tx("2026-02-02", 30_000, cat = 4),
        tx("2026-02-14", 500_000, TxType.INCOME, cat = 2),
        tx("2026-02-20", 70_000, cat = null),
        tx("2026-02-21", 9_999, excluded = true),
        tx("2026-03-05", 2_000_000, cat = 12), // Rent / housing
        tx("2026-01-10", 123, cat = 3), // before start date
    )

    private fun export(
        rows: List<Txn> = txns,
        people: List<Person> = emptyList(),
        labels: ExportLabels = ExportLabels(),
        accounts: List<Account> = emptyList(),
    ): Map<String, String> {
        val calc = BalanceCalculator(1_000_000, LocalDate.parse("2026-02-01"), zone)
        val y = calc.year(2026, rows)
        val out = ByteArrayOutputStream()
        ExcelExport.build(2026, y, categories, rows, "VND", zone, people, labels, accounts).write(out)
        val files = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            generateSequence { z.nextEntry }.forEach { e -> files[e.name] = z.readBytes().toString(Charsets.UTF_8) }
        }
        return files
    }

    /** sheet name → cell ref → (formula or null, cached/plain value) */
    private fun cells(files: Map<String, String>): Map<String, Map<String, Pair<String?, String>>> {
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val wb = dbf.newDocumentBuilder().parse(files.getValue("xl/workbook.xml").byteInputStream())
        val sheets = wb.getElementsByTagNameNS("*", "sheet")
        return (0 until sheets.length).associate { i ->
            val name = sheets.item(i).attributes.getNamedItem("name").nodeValue
            val doc = dbf.newDocumentBuilder().parse(files.getValue("xl/worksheets/sheet${i + 1}.xml").byteInputStream())
            val cs = doc.getElementsByTagNameNS("*", "c")
            name to (0 until cs.length).associate { j ->
                val c = cs.item(j) as org.w3c.dom.Element
                val f = c.getElementsByTagNameNS("*", "f").item(0)?.textContent
                val v = c.getElementsByTagNameNS("*", "v").item(0)?.textContent ?: c.getElementsByTagNameNS("*", "t").item(0)?.textContent ?: ""
                c.getAttribute("r") to (f to v)
            }
        }
    }

    @Test
    fun all_parts_are_well_formed_xml_with_expected_sheets() {
        val files = export()
        assertTrue(files.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/styles.xml")))
        val c = cells(files)
        assertEquals(listOf("Summary", "January", "February", "March", "April", "May", "June", "July", "August",
            "September", "October", "November", "December", "Transactions"), c.keys.toList())
    }

    @Test
    fun cached_values_match_the_excel_rules() {
        val c = cells(export())
        val feb = c.getValue("February")
        assertEquals("1000000", c.getValue("Summary").getValue("B5").second) // starting balance
        assertEquals("'January'!P4" to "1000000", feb.getValue("D4"))
        assertEquals("10000000", feb.getValue("A4").second) // monthly income
        assertEquals("10500000", feb.getValue("G4").second)
        assertEquals("150000", feb.getValue("J4").second)
        assertEquals("11350000", feb.getValue("P4").second)
        // 18 seeded spending categories in C..T, "No category" in U, daily spending V, running balance W
        assertEquals("No category", feb.getValue("U8").second)
        assertEquals("Daily spending", feb.getValue("V8").second)
        // day 2: Food 50k + Transportation 30k, counted once (no Gas-column bug)
        assertEquals("SUM(C10:U10)" to "80000", feb.getValue("V10"))
        assertEquals("SUM(V9:V39)", feb.getValue("J4").first)
        assertEquals("10500000", c.getValue("Summary").getValue("C23").second)
    }

    @Test
    fun every_formula_recomputes_to_its_cached_value() {
        val c = cells(export())
        val eval = Evaluator(c)
        var checked = 0
        c.forEach { (sheet, m) ->
            m.forEach { (ref, fv) ->
                val f = fv.first ?: return@forEach
                assertEquals("$sheet!$ref = $f", fv.second.toLong(), eval.formula(sheet, f))
                checked++
            }
        }
        assertTrue("checked $checked formulas", checked > 400)
        // annual numbers
        val sum = c.getValue("Summary")
        assertEquals(10_500_000L, sum.getValue("C23").second.toLong())
        assertEquals(2_150_000L, sum.getValue("D23").second.toLong())
        assertEquals(9_350_000L, sum.getValue("F23").second.toLong())
    }

    @Test
    fun transactions_sheet_and_csv() {
        val c = cells(export())
        val tx = c.getValue("Transactions")
        assertEquals("2026-01-10", tx.getValue("A2").second)
        assertEquals("no (before start date)", tx.getValue("G2").second)
        assertEquals("Running balance", tx.getValue("H1").second)
        assertTrue("H2" !in tx)
        assertEquals("10950000", tx.getValue("H4").second)
        assertEquals("10950000", cells(export(accounts = accounts)).getValue("Transactions").getValue("I4").second)
        assertTrue(tx.values.any { it.second == "no (own transfer)" })

        val csv = CsvExport.build(txns, categories, zone, accounts = accounts)
        assertTrue(csv.startsWith("\uFEFFdate,time,type,category,amount,note,counted,person,account,to account,running balance\r\n"))
        // every row names its account (entries from before accounts: the main one)
        assertTrue(csv.contains("2026-02-02,10:00,spending,Food,-50000,\"n,\"\"q\"\"\",yes,,Main account,,10950000\r\n"))
        // days before the start date are listed but not counted, as in the Excel export
        assertTrue(csv.contains("\r\n2026-01-10,") && Regex("2026-01-10,.*,yes,").containsMatchIn(csv))
        val fromStart = CsvExport.build(txns, categories, zone, accounts = accounts, countedFromMillis = LocalDateTime.parse("2026-02-01T00:00").toInstant(zone).toEpochMilli())
        assertTrue(Regex("2026-01-10,.*,no,").containsMatchIn(fromStart))
        assertTrue(fromStart.contains("2026-02-02,10:00,spending,Food,-50000,\"n,\"\"q\"\"\",yes,"))
        assertTrue(csv.contains("2026-02-21,10:00,spending,Food,-9999,\"n,\"\"q\"\"\",no,,Main account,,\r\n"))
    }

    private val people = listOf(Person(1, "Chi"))

    private val accounts = listOf(Account(MAIN_ACCOUNT_ID, ""), Account(2, "Cash", initialBalance = 200_000))

    /** A transfer moves money between accounts only: every formula and total is unchanged, the lists name both accounts. */
    @Test
    fun transfers_change_no_total_and_name_both_accounts() {
        val transfer = transferTxn(
            nextId++, 700_000, LocalDateTime.parse("2026-02-03T10:00").toInstant(zone).toEpochMilli(),
            fromAccountId = MAIN_ACCOUNT_ID, toAccountId = 2, note = "ATM",
        )
        val rows = txns + transfer
        val c = cells(export(rows, accounts = accounts))
        val eval = Evaluator(c)
        c.forEach { (sheet, m) ->
            m.forEach { (ref, fv) ->
                val f = fv.first ?: return@forEach
                assertEquals("$sheet!$ref = $f", fv.second.toLong(), eval.formula(sheet, f))
            }
        }
        val sum = c.getValue("Summary")
        assertEquals(10_500_000L, sum.getValue("C23").second.toLong())
        assertEquals(2_150_000L, sum.getValue("D23").second.toLong())
        assertEquals(9_350_000L, sum.getValue("F23").second.toLong())
        val tx = c.getValue("Transactions").values.map { it.second }
        assertTrue(tx.contains("Transfer") && tx.contains("Main account → Cash") && tx.contains("no (transfer)") && tx.contains("Account"))

        val csv = CsvExport.build(rows, categories, zone, accounts = accounts)
        assertTrue(csv.contains("2026-02-03,10:00,transfer,,700000,ATM,no,,Main account,Cash,\r\n"))
    }

    private fun loan(date: String, amount: Long, kind: LoanKind) =
        tx(date, amount, kind.type, cat = null).copy(loan = kind, personId = 1)

    /** Lent / debt: own column X after the running balance (W), S4 per month, G on the Summary. */
    @Test
    fun lent_and_debt_have_their_own_column_and_formulas_still_add_up() {
        val rows = txns + listOf(
            loan("2026-02-02", 500_000, LoanKind.LEND),
            loan("2026-02-10", 2_000_000, LoanKind.BORROW),
            loan("2026-03-01", 300_000, LoanKind.LENT_REPAID),
        )
        val c = cells(export(rows, people))
        val eval = Evaluator(c)
        c.forEach { (sheet, m) ->
            m.forEach { (ref, fv) ->
                val f = fv.first ?: return@forEach
                assertEquals("$sheet!$ref = $f", fv.second.toLong(), eval.formula(sheet, f))
            }
        }
        val feb = c.getValue("February")
        assertEquals("Lent / debt", feb.getValue("X8").second)
        assertEquals("-500000", feb.getValue("X10").second)
        assertEquals("1500000", feb.getValue("S4").second)
        // income / spending unchanged by the lent / debt entries
        assertEquals("10500000", feb.getValue("G4").second)
        assertEquals("150000", feb.getValue("J4").second)
        assertEquals("80000", feb.getValue("V10").second) // day 2: no lent amount in daily spending
        assertEquals((11_350_000L + 1_500_000).toString(), feb.getValue("P4").second)
        val sum = c.getValue("Summary")
        assertEquals(2_150_000L, sum.getValue("D23").second.toLong())
        assertEquals(1_800_000L, sum.getValue("G23").second.toLong())
        assertEquals(9_350_000L + 1_800_000, sum.getValue("F23").second.toLong())

        val tx = c.getValue("Transactions").values.map { it.second }
        assertTrue(tx.contains("Lent") && tx.contains("Borrowed") && tx.contains("Chi") && tx.contains("balance only"))
        val csv = CsvExport.build(rows, categories, zone, people, accounts = accounts)
        assertTrue(csv.contains("2026-02-02,10:00,lent,,-500000,\"n,\"\"q\"\"\",yes,Chi,Main account,,\r\n"))
    }

    /** Sheet names are part of the formulas ('Tháng 1'!P4): other names must still add up. */
    @Test
    fun vietnamese_sheet_names_and_words_keep_the_formulas() {
        val vi = ExportLabels(
            monthNames = (1..12).map { "Tháng $it" },
            summarySheet = "Tổng hợp",
            transactionsSheet = "Giao dịch",
            openingBalance = "Số dư đầu kỳ",
            lent = "Cho vay",
            yes = "có",
            no = "không",
            type = "Loại",
        )
        val rows = txns + loan("2026-02-02", 500_000, LoanKind.LEND)
        val c = cells(export(rows, people, vi))
        assertEquals(listOf("Tổng hợp") + (1..12).map { "Tháng $it" } + "Giao dịch", c.keys.toList())
        val eval = Evaluator(c)
        c.forEach { (sheet, m) ->
            m.forEach { (ref, fv) ->
                val f = fv.first ?: return@forEach
                assertEquals("$sheet!$ref = $f", fv.second.toLong(), eval.formula(sheet, f))
            }
        }
        assertEquals("'Tổng hợp'!B5", c.getValue("Tháng 1").getValue("D4").first)
        assertEquals("Số dư đầu kỳ", c.getValue("Tháng 2").getValue("D3").second)
        assertTrue(c.getValue("Giao dịch").values.any { it.second == "Cho vay" })

        val csv = CsvExport.build(rows, categories, zone, people, vi)
        assertTrue(csv.startsWith("\uFEFFdate,time,loại,category,amount,note,counted,person,account,to account,running balance\r\n"))
        assertTrue(csv.contains(",cho vay,,-500000,"))
        assertTrue(csv.contains(",có,Chi,"))
    }

    @Test
    fun column_names() {
        assertEquals("A", XlsxWriter.colName(0))
        assertEquals("Z", XlsxWriter.colName(25))
        assertEquals("AA", XlsxWriter.colName(26))
        assertEquals("AZ", XlsxWriter.colName(51))
    }

    /** Evaluates the formula subset the export writes: + / -, SUM(range), cell refs, 'Sheet'!refs. */
    private class Evaluator(val cells: Map<String, Map<String, Pair<String?, String>>>) {
        fun formula(sheet: String, f: String): Long {
            var total = 0L
            var sign = 1
            var i = 0
            while (i < f.length) {
                when (f[i]) {
                    '+' -> { sign = 1; i++ }
                    '-' -> { sign = -1; i++ }
                    else -> {
                        val end = termEnd(f, i)
                        total += sign * term(sheet, f.substring(i, end))
                        i = end
                    }
                }
            }
            return total
        }

        private fun termEnd(f: String, start: Int): Int {
            var depth = 0
            var quoted = false
            var i = start
            while (i < f.length) {
                val ch = f[i]
                if (ch == '\'') quoted = !quoted
                if (!quoted) {
                    if (ch == '(') depth++
                    if (ch == ')') depth--
                    if (depth == 0 && (ch == '+' || ch == '-') && i > start) return i
                }
                i++
            }
            return i
        }

        private fun term(sheet: String, t: String): Long = when {
            t.startsWith("SUM(") -> {
                val (a, b) = t.removePrefix("SUM(").removeSuffix(")").split(":")
                val (c1, r1) = parse(a); val (c2, r2) = parse(b)
                var s = 0L
                for (r in r1..r2) for (c in c1..c2) s += value(sheet, XlsxWriter.colName(c) + r)
                s
            }
            t.startsWith("'") -> {
                val other = t.substring(1, t.indexOf("'!", 1))
                value(other, t.substringAfter("'!").replace("$", ""))
            }
            else -> value(sheet, t.replace("$", ""))
        }

        private fun parse(ref: String): Pair<Int, Int> {
            val r = ref.replace("$", "")
            val letters = r.takeWhile { it.isLetter() }
            val col = letters.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
            return col to r.drop(letters.length).toInt()
        }

        fun value(sheet: String, ref: String): Long {
            val (f, v) = cells.getValue(sheet)[ref] ?: return 0
            return if (f != null) formula(sheet, f) else v.toLongOrNull() ?: 0
        }
    }
}
