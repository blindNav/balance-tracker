package app.balancetracker.data.export

import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.signedAmount
import app.balancetracker.data.export.XlsxWriter.Formula
import app.balancetracker.data.export.XlsxWriter.Num
import app.balancetracker.data.export.XlsxWriter.Style
import app.balancetracker.data.export.XlsxWriter.Text
import app.balancetracker.data.export.XlsxWriter.Companion.colName
import app.balancetracker.data.stats.MonthSummary
import app.balancetracker.data.stats.YearSummary
import java.time.Instant
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One year as a workbook in the same layout as Personal_Balance_Tracker.xlsx:
 * "Summary" (rows 9–23 months + annual total, rows 26+ spending by category), one sheet per month
 * (row 4 header, rows 9–39 days, row 40 month total) with live formulas, plus a "Transactions" list.
 * Unlike the original file, day-2 spending is not counted twice. Lent / debt entries are not income
 * or spending: they have their own column after the running balance (and S4), which the balance
 * formulas add.
 */
object ExcelExport {

    private const val FIRST_DAY_ROW = 9
    private const val LAST_DAY_ROW = 39
    private const val TOTAL_ROW = 40

    fun build(
        year: Int,
        summary: YearSummary,
        categories: List<Category>,
        /** Every transaction of the year (own transfers too), for the Transactions sheet. */
        yearTransactions: List<Txn>,
        currency: String,
        zone: ZoneId,
        people: List<Person> = emptyList(),
        labels: ExportLabels = ExportLabels(),
        /** For the Transactions sheet's account column; empty = no such column. */
        accounts: List<Account> = emptyList(),
        /** Names of bank loans: a loan's principal rows show it where a lent / debt entry shows the person. */
        bankLoans: List<BankLoan> = emptyList(),
    ): XlsxWriter {
        val tracked = summary.months.filterNotNull()
        val countedRows = tracked.flatMap { m -> m.days.flatMap { it.transactions } }
        // income / spending only; lent / debt entries go to their own column
        val counted = countedRows.filter { it.loan == null }

        val incomeCats = categories.filter { it.type == TxType.INCOME }.sortedBy { it.sortOrder }
        val monthlyIncomeId = (incomeCats.firstOrNull { it.name.equals("Monthly income", ignoreCase = true) } ?: incomeCats.firstOrNull())?.id
        val usedExpense = counted.filter { it.type == TxType.EXPENSE }.map { it.categoryId }.toSet()
        val expenseCats = categories
            .filter { it.type == TxType.EXPENSE && (!it.archived || it.id in usedExpense) }
            .sortedWith(compareBy({ it.sortOrder }, { it.name }))
        // spending without a category gets its own column, so totals still add up
        val expenseColumns: List<Pair<Long?, String>> =
            expenseCats.map { it.id to it.name } + (if (null in usedExpense) listOf(null to labels.noCategory) else emptyList())

        val firstCat = 2 // C
        val dailyCol = firstCat + expenseColumns.size
        val runningCol = dailyCol + 1
        val loanCol = runningCol + 1
        val opening = summary.opening ?: 0L

        val wb = XlsxWriter()
        val sum = wb.sheet(labels.summarySheet)
        val monthNames = labels.monthNames
        val monthSheets = Month.entries.map { wb.sheet(monthNames[it.ordinal]) }
        val txSheet = wb.sheet(labels.transactionsSheet)

        // ---- month sheets
        var prevClosing = opening
        Month.entries.forEach { m ->
            val sh = monthSheets[m.ordinal]
            val ms: MonthSummary? = summary.months[m.ordinal]
            val name = monthNames[m.ordinal]
            sh.set(0, 1, Text(labels.monthTitle.format(name, year), Style.TITLE))
            listOf(
                0 to labels.monthlyIncome, 3 to labels.openingBalance, 6 to labels.totalIncome, 9 to labels.totalSpending,
                12 to labels.incomeLessSpending, 15 to labels.remainingBalance, 18 to labels.lentDebtNet,
            ).forEach { (c, t) -> sh.set(c, 3, Text(t, Style.BOLD)) }

            val dayRows = ms?.days?.associate { it.date.dayOfMonth to it.transactions } ?: emptyMap()
            val dayTx = dayRows.mapValues { (_, txs) -> txs.filter { it.loan == null } }
            val dayLoan = dayRows.mapValues { (_, txs) -> txs.filter { it.loan != null }.sumOf { it.signedAmount } }
            val all = dayTx.values.flatten()
            val monthlyIncome = all.filter { it.type == TxType.INCOME && it.categoryId == monthlyIncomeId && monthlyIncomeId != null }.sumOf { it.amount }
            val monthOpening = ms?.opening ?: prevClosing
            val totalExtra = all.filter { it.type == TxType.INCOME }.sumOf { it.amount } - monthlyIncome
            val totalSpending = all.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
            val totalLoan = dayLoan.values.sum()
            val closing = monthOpening + monthlyIncome + totalExtra - totalSpending + totalLoan
            val d = colName(dailyCol)
            val l = colName(loanCol)

            sh.set(0, 4, Num(monthlyIncome))
            sh.set(3, 4, Formula(if (m == Month.JANUARY) "'${labels.summarySheet}'!B5" else "'${monthNames[m.ordinal - 1]}'!P4", monthOpening))
            sh.set(6, 4, Formula("A4+SUM(B$FIRST_DAY_ROW:B$LAST_DAY_ROW)", monthlyIncome + totalExtra))
            sh.set(9, 4, Formula("SUM($d$FIRST_DAY_ROW:$d$LAST_DAY_ROW)", totalSpending))
            sh.set(12, 4, Formula("G4-J4", monthlyIncome + totalExtra - totalSpending))
            sh.set(15, 4, Formula("D4+M4+S4", closing))
            sh.set(18, 4, Formula("SUM($l$FIRST_DAY_ROW:$l$LAST_DAY_ROW)", totalLoan))

            sh.set(0, 8, Text(labels.day, Style.BOLD))
            sh.set(1, 8, Text(labels.extraMoney, Style.BOLD))
            expenseColumns.forEachIndexed { i, (_, label) -> sh.set(firstCat + i, 8, Text(label, Style.BOLD)) }
            sh.set(dailyCol, 8, Text(labels.dailySpending, Style.BOLD))
            sh.set(runningCol, 8, Text(labels.runningBalance, Style.BOLD))
            sh.set(loanCol, 8, Text(labels.lentDebt, Style.BOLD))

            var cumExtra = 0L
            var cumSpend = 0L
            var cumLoan = 0L
            val days = YearMonth.of(year, m).lengthOfMonth()
            for (day in 1..days) {
                val row = FIRST_DAY_ROW + day - 1
                val txs = dayTx[day].orEmpty()
                sh.set(0, row, Num(day.toLong(), Style.NORMAL))
                val extra = txs.filter { it.type == TxType.INCOME && !(monthlyIncomeId != null && it.categoryId == monthlyIncomeId) }.sumOf { it.amount }
                if (extra > 0) sh.set(1, row, Num(extra))
                var daily = 0L
                expenseColumns.forEachIndexed { i, (catId, _) ->
                    val v = txs.filter { it.type == TxType.EXPENSE && it.categoryId == catId }.sumOf { it.amount }
                    if (v > 0) sh.set(firstCat + i, row, Num(v))
                    daily += v
                }
                val loan = dayLoan[day] ?: 0L
                if (loan != 0L) sh.set(loanCol, row, Num(loan))
                cumExtra += extra
                cumSpend += daily
                cumLoan += loan
                if (expenseColumns.isEmpty()) {
                    sh.set(dailyCol, row, Num(0))
                } else {
                    sh.set(dailyCol, row, Formula("SUM(C$row:${colName(dailyCol - 1)}$row)", daily))
                }
                // same rule as the original column V: monthly income counts from day 1; + lent / debt
                sh.set(
                    runningCol, row,
                    Formula(
                        "\$D\$4+\$A\$4+SUM(\$B\$$FIRST_DAY_ROW:B$row)-SUM(\$$d\$$FIRST_DAY_ROW:$d$row)+SUM(\$$l\$$FIRST_DAY_ROW:$l$row)",
                        monthOpening + monthlyIncome + cumExtra - cumSpend + cumLoan,
                    ),
                )
            }

            sh.set(0, TOTAL_ROW, Text(labels.monthTotal, Style.BOLD))
            for (c in 1..dailyCol) {
                val col = colName(c)
                val cached = when {
                    c == 1 -> totalExtra
                    c == dailyCol -> totalSpending
                    else -> all.filter { it.type == TxType.EXPENSE && it.categoryId == expenseColumns[c - firstCat].first }.sumOf { it.amount }
                }
                sh.set(c, TOTAL_ROW, Formula("SUM($col$FIRST_DAY_ROW:$col$LAST_DAY_ROW)", cached, Style.MONEY_BOLD))
            }
            sh.set(runningCol, TOTAL_ROW, Formula("P4", closing, Style.MONEY_BOLD))
            sh.set(loanCol, TOTAL_ROW, Formula("SUM($l$FIRST_DAY_ROW:$l$LAST_DAY_ROW)", totalLoan, Style.MONEY_BOLD))

            sh.width(0, 16.0)
            for (c in 1..loanCol) sh.width(c, 14.0)
            prevClosing = closing
        }

        // ---- Summary
        sum.set(0, 1, Text(labels.summaryTitle.format(year), Style.TITLE))
        sum.set(0, 4, Text(labels.currency, Style.BOLD)); sum.set(1, 4, Text(currency))
        sum.set(0, 5, Text(labels.startingBalance, Style.BOLD)); sum.set(1, 5, Num(opening))
        listOf(
            labels.month, labels.openingBalance, labels.income, labels.spending,
            labels.incomeLessSpending, labels.closingBalance, labels.lentDebtNet,
        )
            .forEachIndexed { c, t -> sum.set(c, 9, Text(t, Style.BOLD)) }
        var o = opening
        var totalIn = 0L
        var totalOut = 0L
        var totalLoan = 0L
        Month.entries.forEach { m ->
            val row = 10 + m.ordinal
            val ms = summary.months[m.ordinal]
            val inc = ms?.income ?: 0
            val out = ms?.spending ?: 0
            val loan = ms?.loanNet ?: 0
            val open = ms?.opening ?: o
            val ref = "'${monthNames[m.ordinal]}'!"
            sum.set(0, row, Text(monthNames[m.ordinal]))
            sum.set(1, row, Formula("${ref}D4", open))
            sum.set(2, row, Formula("${ref}G4", inc))
            sum.set(3, row, Formula("${ref}J4", out))
            sum.set(4, row, Formula("${ref}M4", inc - out))
            sum.set(5, row, Formula("${ref}P4", open + inc - out + loan))
            sum.set(6, row, Formula("${ref}S4", loan))
            o = open + inc - out + loan
            totalIn += inc
            totalOut += out
            totalLoan += loan
        }
        sum.set(0, 23, Text(labels.annualTotal, Style.BOLD))
        sum.set(1, 23, Formula("B5", opening, Style.MONEY_BOLD))
        sum.set(2, 23, Formula("SUM(C10:C21)", totalIn, Style.MONEY_BOLD))
        sum.set(3, 23, Formula("SUM(D10:D21)", totalOut, Style.MONEY_BOLD))
        sum.set(4, 23, Formula("C23-D23", totalIn - totalOut, Style.MONEY_BOLD))
        sum.set(5, 23, Formula("F21", o, Style.MONEY_BOLD))
        sum.set(6, 23, Formula("SUM(G10:G21)", totalLoan, Style.MONEY_BOLD))

        sum.set(0, 26, Text(labels.spendingByCategory, Style.BOLD))
        sum.set(1, 26, Text(labels.annualTotal, Style.BOLD))
        expenseColumns.forEachIndexed { i, (catId, label) ->
            val row = 27 + i
            val col = colName(firstCat + i)
            sum.set(0, row, Text(label))
            sum.set(
                1, row,
                Formula(
                    monthNames.joinToString("+") { "'$it'!$col$TOTAL_ROW" },
                    counted.filter { it.type == TxType.EXPENSE && it.categoryId == catId }.sumOf { it.amount },
                ),
            )
        }
        val lastCatRow = 27 + expenseColumns.size - 1
        if (expenseColumns.isNotEmpty()) {
            sum.set(1, lastCatRow + 1, Formula("SUM(B27:B$lastCatRow)", totalOut, Style.MONEY_BOLD))
        }
        sum.width(0, 24.0)
        for (c in 1..6) sum.width(c, 18.0)

        // ---- Transactions
        val catNames = categories.associate { it.id to it.name }
        val personNames = people.associate { it.id to it.name }
        val loanNames = bankLoans.associate { it.id to it.name }
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
        val accountNames = accounts.associate { it.id to labels.accountName(it) }
        val txHeader = listOf(labels.date, labels.time, labels.type, labels.categoryOrPerson, labels.amount, labels.note, labels.counted) +
            listOfNotNull(labels.account.takeIf { accounts.isNotEmpty() }, labels.runningBalance)
        txHeader.forEachIndexed { c, t -> txSheet.set(c, 1, Text(t, Style.BOLD)) }
        val countedIds = countedRows.map { it.id }.toSet()
        yearTransactions.sortedWith(compareBy({ it.timestamp }, { it.id })).forEachIndexed { i, t ->
            val row = 2 + i
            val at = Instant.ofEpochMilli(t.timestamp).atZone(zone)
            txSheet.set(0, row, Text(dateFmt.format(at)))
            txSheet.set(1, row, Text(timeFmt.format(at)))
            val loan = t.loan
            val to = t.toAccountId
            when {
                to != null -> {
                    txSheet.set(2, row, Text(labels.transfer))
                    txSheet.set(3, row, Text(labels.accountOrUnknown(accountNames, t.accountId) + " → " + labels.accountOrUnknown(accountNames, to)))
                }
                loan == null -> {
                    txSheet.set(2, row, Text(if (t.type == TxType.INCOME) labels.income else labels.spending))
                    txSheet.set(3, row, Text(t.categoryId?.let(catNames::get) ?: labels.noCategory))
                }
                else -> {
                    txSheet.set(2, row, Text(labels.loan(loan)))
                    txSheet.set(3, row, Text(t.bankLoanId?.let(loanNames::get) ?: t.personId?.let(personNames::get) ?: labels.unknownPerson))
                }
            }
            // a transfer does not change the total: its amount is shown without a sign
            txSheet.set(4, row, Num(if (to != null) t.amount else t.signedAmount))
            t.note?.let { txSheet.set(5, row, Text(it)) }
            txSheet.set(
                6, row,
                Text(
                    when {
                        t.id in countedIds && loan != null -> labels.balanceOnly
                        t.id in countedIds -> labels.yes
                        to != null -> labels.noTransfer
                        t.excluded -> labels.noOwnTransfer
                        else -> labels.noBeforeStart
                    },
                ),
            )
            if (accounts.isNotEmpty()) txSheet.set(7, row, Text(labels.accountOrUnknown(accountNames, t.accountId)))
            t.balanceAfter?.let { txSheet.set(txHeader.lastIndex, row, Num(it)) }
        }
        listOf(12.0, 8.0, 10.0, 22.0, 14.0, 40.0, 20.0, 18.0, 18.0).forEachIndexed { c, w -> txSheet.width(c, w) }
        return wb
    }
}

/**
 * All transactions as CSV (UTF-8 with BOM so Excel shows Vietnamese correctly). Lent / debt entries
 * have their kind as type, no category and the person (or bank loan) in the person column. Every row names its
 * account; a transfer also the account it goes to. The last column holds the running balance. Column names and the
 * type / counted values are [labels] in lower case. Rows before [countedFromMillis] (the start date) are
 * not counted, as in the Excel export.
 */
object CsvExport {
    fun build(
        transactions: List<Txn>,
        categories: List<Category>,
        zone: ZoneId,
        people: List<Person> = emptyList(),
        labels: ExportLabels = ExportLabels(),
        accounts: List<Account> = emptyList(),
        bankLoans: List<BankLoan> = emptyList(),
        countedFromMillis: Long = Long.MIN_VALUE,
    ): String {
        val names = categories.associate { it.id to it.name }
        val loanNames = bankLoans.associate { it.id to it.name }
        val accountNames = accounts.associate { it.id to labels.accountName(it) }
        val personNames = people.associate { it.id to it.name }
        val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val tm = DateTimeFormatter.ofPattern("HH:mm")
        return buildString {
            append('\uFEFF')
            append(
                listOf(labels.date, labels.time, labels.type, labels.category, labels.amount, labels.note, labels.counted, labels.person, labels.account, labels.toAccount, labels.runningBalance)
                    .joinToString(",") { quote(it.lowercase()) } + "\r\n",
            )
            transactions.sortedWith(compareBy({ it.timestamp }, { it.id })).forEach { t ->
                val at = Instant.ofEpochMilli(t.timestamp).atZone(zone)
                append(
                    listOf(
                        dt.format(at),
                        tm.format(at),
                        when {
                            t.isTransfer -> labels.transfer
                            t.loan != null -> labels.loan(t.loan)
                            t.type == TxType.INCOME -> labels.income
                            else -> labels.spending
                        }.lowercase(),
                        t.categoryId?.let(names::get) ?: "",
                        // a transfer moves money between accounts: no sign
                        (if (t.isTransfer) t.amount else t.signedAmount).toString(),
                        t.note ?: "",
                        if (t.excluded || t.timestamp < countedFromMillis) labels.no else labels.yes,
                        t.bankLoanId?.let(loanNames::get) ?: t.personId?.let(personNames::get) ?: "",
                        labels.accountOrUnknown(accountNames, t.accountId),
                        t.toAccountId?.let { labels.accountOrUnknown(accountNames, it) } ?: "",
                        t.balanceAfter?.toString() ?: "",
                    ).joinToString(",") { quote(it) },
                )
                append("\r\n")
            }
        }
    }

    private fun quote(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
}
