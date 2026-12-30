package app.balancetracker.data.backup

import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.DayCount
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.transferTxn
import app.balancetracker.data.recurring.RECURRING_START_MONTHS
import app.balancetracker.data.recurring.monthIndex
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.time.YearMonth

class BackupCodecTest {

    private val data = BackupData(
        exportedAt = 1_765_000_000_000,
        appVersion = "0.3.0",
        currency = "VND",
        initialBalance = 1_000_000,
        initialBalanceEpochDay = 20_000,
        categories = listOf(
            Category(1, "Monthly income", TxType.INCOME, 0xFF2E7D32, 0),
            Category(3, "Food", TxType.EXPENSE, 0xFFE53935, 0, archived = true, monthlyBudget = 3_000_000),
        ),
        transactions = listOf(
            Txn(5, 50_000, TxType.EXPENSE, 1_765_000_000_123, categoryId = 3, note = "Phở \"bò\"\nline 2"),
            Txn(9, 10_000_000, TxType.INCOME, 1_765_000_000_456, categoryId = 1, excluded = true),
            Txn(12, 1, TxType.EXPENSE, 1_765_000_000_789, categoryId = null),
        ),
        recurring = listOf(
            Recurring(2, 10_000_000, TxType.INCOME, categoryId = 1, note = "Salary", dayOfMonth = 5, startMonth = 24311, lastAddedMonth = 24312),
            Recurring(4, 99_000, TxType.EXPENSE, categoryId = 3, dayOfMonth = 31, startMonth = 24312, active = false),
        ),
    )

    @Test
    fun round_trip_keeps_everything() {
        assertEquals(data, BackupCodec.decode(BackupCodec.encode(data)))
    }

    /**
     * A table added to the database must also go into the backup file and be watched by auto backup,
     * or be named as derived data.
     * Unit tests run with the module directory (app/) as working directory.
     */
    @Test
    fun tables_are_the_ones_in_the_newest_database_schema() {
        val newest = File("schemas/app.balancetracker.data.db.AppDatabase").listFiles { f -> f.extension == "json" }!!
            .maxBy { it.nameWithoutExtension.toInt() }
        val entities = JSONObject(newest.readText()).getJSONObject("database").getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }
        assertEquals("schema ${newest.name}", tables.toSet(), (BackupCodec.TABLES + BackupCodec.DERIVED_TABLES).toSet())
    }

    @Test
    fun running_balance_is_optional_in_existing_backup_format() {
        val row = data.transactions.first().copy(balanceAfter = -450_000)
        val backup = data.copy(transactions = listOf(row))
        val json = JSONObject(BackupCodec.encode(backup))
        assertEquals(backup, BackupCodec.decode(json.toString()))
        json.getJSONArray("transactions").getJSONObject(0).remove("balanceAfter")
        assertNull(BackupCodec.decode(json.toString()).transactions.single().balanceAfter)
    }

    @Test
    fun null_initial_balance_round_trips() {
        val d = data.copy(initialBalance = null)
        assertNull(BackupCodec.decode(BackupCodec.encode(d)).initialBalance)
    }

    @Test
    fun trailing_bytes_after_the_json_are_ignored() {
        // a provider that cannot truncate may leave old bytes at the end of the file
        val text = BackupCodec.encode(data) + "\n}}} old junk"
        assertEquals(data, BackupCodec.decode(text))
    }

    @Test
    fun missing_category_becomes_no_category() {
        val d = data.copy(categories = data.categories.filter { it.id != 3L })
        val decoded = BackupCodec.decode(BackupCodec.encode(d))
        assertNull(decoded.transactions.first { it.id == 5L }.categoryId)
    }

    @Test
    fun reads_version_1_files_from_app_0_3_and_0_4() {
        // what 0.3 / 0.4 wrote: no budgets, no repeating transactions
        val o = org.json.JSONObject(BackupCodec.encode(data))
        o.put("version", 1)
        o.remove("recurring")
        val cats = o.getJSONArray("categories")
        for (i in 0 until cats.length()) cats.getJSONObject(i).remove("monthlyBudget")
        val v1 = o.toString()
        val d = BackupCodec.decode(v1)
        assertEquals(data.transactions, d.transactions)
        assertEquals(emptyList<Recurring>(), d.recurring)
        assertNull(d.categories.first { it.id == 3L }.monthlyBudget)
    }

    @Test
    fun rejects_other_files() {
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("""{"hello":1}""") }
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("not json") }
        val newer = BackupCodec.encode(data).replace("\"version\": ${BackupCodec.VERSION}", "\"version\": 99")
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(newer) }
    }

    /** A damaged repeating entry must not reach the planner, which would add a row for every month since its start. */
    /** Every first month the date picker offers can be restored, also of a paused entry (it used to be 2000 on). */
    @Test
    fun repeating_entries_round_trip_at_both_ends_of_the_date_range() {
        val rule = data.recurring.first()
        val rules = listOf(YearMonth.of(1900, 1), YearMonth.of(1999, 12), YearMonth.of(2100, 12)).flatMapIndexed { i, month ->
            listOf(true, false).mapIndexed { j, active ->
                rule.copy(id = 10L + i * 2 + j, startMonth = month.monthIndex(), lastAddedMonth = null, active = active)
            }
        }
        assertEquals(rules, BackupCodec.decode(BackupCodec.encode(data.copy(recurring = rules))).recurring)
        for (bad in listOf(RECURRING_START_MONTHS.first - 1, RECURRING_START_MONTHS.last + 1)) {
            assertThrows(BackupFormatException::class.java) {
                BackupCodec.decode(BackupCodec.encode(data.copy(recurring = listOf(rule.copy(startMonth = bad)))))
            }
        }
    }

    @Test
    fun rejects_bad_repeating_entries() {
        fun withRecurring(r: Recurring) = BackupCodec.encode(data.copy(recurring = listOf(r)))
        val ok = data.recurring.first()
        assertEquals(listOf(ok), BackupCodec.decode(withRecurring(ok)).recurring)
        for (bad in listOf(ok.copy(amount = 0), ok.copy(amount = -5), ok.copy(startMonth = 0), ok.copy(startMonth = 99_999))) {
            assertThrows(BackupFormatException::class.java) { BackupCodec.decode(withRecurring(bad)) }
        }
    }

    private val withLoans = data.copy(
        people = listOf(Person(7, "Chi", initialLent = 100_000), Person(8, "Bình", initialDebt = 5_000, archived = true)),
        transactions = data.transactions + listOf(
            Txn(20, 500_000, TxType.EXPENSE, 1_765_000_001_000, null, loan = LoanKind.LEND, personId = 7),
            Txn(21, 900_000, TxType.INCOME, 1_765_000_002_000, null, note = "short", loan = LoanKind.BORROW, personId = 8),
        ),
    )

    @Test
    fun people_and_lent_debt_entries_round_trip() {
        assertEquals(withLoans, BackupCodec.decode(BackupCodec.encode(withLoans)))
    }

    @Test
    fun reads_version_2_files_without_people() {
        // what 0.5 wrote: no people, no loan fields
        val o = JSONObject(BackupCodec.encode(data))
        o.put("version", 2)
        o.remove("people")
        val txns = o.getJSONArray("transactions")
        for (i in 0 until txns.length()) txns.getJSONObject(i).apply { remove("loan"); remove("personId") }
        val d = BackupCodec.decode(o.toString())
        assertEquals(data.transactions, d.transactions)
        assertEquals(emptyList<Person>(), d.people)
    }

    @Test
    fun missing_person_becomes_unknown_and_a_wrong_type_is_rejected() {
        val noPerson = BackupCodec.decode(BackupCodec.encode(withLoans.copy(people = withLoans.people.filter { it.id != 7L })))
        assertNull(noPerson.transactions.first { it.id == 20L }.personId)
        assertEquals(LoanKind.LEND, noPerson.transactions.first { it.id == 20L }.loan)

        // "I lent" must lower the balance: stored as income it would raise it
        val bad = withLoans.copy(transactions = withLoans.transactions.map { if (it.id == 20L) it.copy(type = TxType.INCOME) else it })
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(BackupCodec.encode(bad)) }
    }

    private val withAccounts = withLoans.copy(
        accounts = listOf(
            Account(MAIN_ACCOUNT_ID, ""),
            Account(2, "Vietcombank", initialBalance = 3_000_000, sortOrder = 1),
            Account(3, "Cash", initialBalance = 0, sortOrder = 2, archived = true),
        ),
        transactions = withLoans.transactions.map { if (it.id == 5L) it.copy(accountId = 2) else it } + listOf(
            transferTxn(30, 700_000, 1_765_000_003_000, fromAccountId = 2, toAccountId = 3, note = "ATM"),
        ),
        recurring = data.recurring.map { if (it.id == 2L) it.copy(accountId = 2) else it },
    )

    @Test
    fun accounts_and_transfers_round_trip() {
        assertEquals(withAccounts, BackupCodec.decode(BackupCodec.encode(withAccounts)))
    }

    @Test
    fun reads_version_3_files_without_accounts_into_the_main_account() {
        // what 0.6 / 0.7 wrote: no accounts, no account fields
        val o = JSONObject(BackupCodec.encode(withLoans))
        o.put("version", 3)
        o.remove("accounts")
        val txns = o.getJSONArray("transactions")
        for (i in 0 until txns.length()) txns.getJSONObject(i).apply { remove("accountId"); remove("toAccountId") }
        val rec = o.getJSONArray("recurring")
        for (i in 0 until rec.length()) rec.getJSONObject(i).remove("accountId")
        val d = BackupCodec.decode(o.toString())
        assertEquals(withLoans.transactions, d.transactions)
        assertEquals(withLoans.recurring, d.recurring)
        assertEquals(emptyList<Account>(), d.accounts)
        assertEquals(setOf(MAIN_ACCOUNT_ID), d.transactions.map { it.accountId }.toSet())
    }

    @Test
    fun entries_of_a_missing_account_go_to_the_main_account_and_transfers_stay_uncounted() {
        val d = BackupCodec.decode(BackupCodec.encode(withAccounts.copy(accounts = withAccounts.accounts.filter { it.id != 2L })))
        assertEquals(MAIN_ACCOUNT_ID, d.transactions.first { it.id == 5L }.accountId)
        assertEquals(MAIN_ACCOUNT_ID, d.recurring.first { it.id == 2L }.accountId)
        val transfer = d.transactions.first { it.id == 30L }
        assertEquals(MAIN_ACCOUNT_ID to 3L, transfer.accountId to transfer.toAccountId)

        // a transfer is never counted, even if the file says so
        val counted = withAccounts.copy(transactions = withAccounts.transactions.map { if (it.id == 30L) it.copy(excluded = false, categoryId = 1) else it })
        val t = BackupCodec.decode(BackupCodec.encode(counted)).transactions.first { it.id == 30L }
        assertEquals(true to null, t.excluded to t.categoryId)
    }

    @Test
    fun rejects_a_transfer_that_is_a_lent_debt_entry_and_a_nameless_account() {
        val loanTransfer = withAccounts.copy(
            transactions = withAccounts.transactions.map { if (it.id == 20L) it.copy(accountId = 2, toAccountId = 3) else it },
        )
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(BackupCodec.encode(loanTransfer)) }
        val nameless = withAccounts.copy(accounts = withAccounts.accounts.map { if (it.id == 2L) it.copy(name = " ") else it })
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(BackupCodec.encode(nameless)) }
    }

    private val withBankLoans = withAccounts.copy(
        bankLoans = listOf(
            BankLoan(
                id = 4, name = "Car", lender = "VPBank", principal = 300_000_000, startEpochDay = 20_400, termMonths = 60,
                method = RepaymentMethod.ANNUITY, dayCount = DayCount.MONTHLY, firstDueEpochDay = 20_431, accountId = 2, categoryId = 3,
                note = "contract 12",
            ),
            BankLoan(
                id = 6, name = "Old", principal = 50_000_000, startEpochDay = 19_000, termMonths = 24, method = RepaymentMethod.FLAT,
                firstDueEpochDay = 19_030, openingPrincipal = 10_000_000, openingEpochDay = 20_400, closed = true,
            ),
        ),
        bankLoanRates = listOf(
            BankLoanRate(1, loanId = 4, fromEpochDay = 20_400, annualRateBp = 790),
            BankLoanRate(2, loanId = 4, fromEpochDay = 20_765, annualRateBp = 1150),
            BankLoanRate(3, loanId = 6, fromEpochDay = 19_000, annualRateBp = 1800),
        ),
        transactions = withAccounts.transactions + listOf(
            Txn(40, 300_000_000, TxType.INCOME, 1_765_000_100_000, categoryId = null, loan = LoanKind.BORROW, accountId = 2, bankLoanId = 4, loanPart = BankLoanPart.DISBURSEMENT),
            Txn(41, 4_000_000, TxType.EXPENSE, 1_765_000_200_000, categoryId = null, loan = LoanKind.DEBT_REPAID, bankLoanId = 4, loanPart = BankLoanPart.PRINCIPAL, installmentNo = 1),
            Txn(42, 1_975_000, TxType.EXPENSE, 1_765_000_200_000, categoryId = 3, bankLoanId = 4, loanPart = BankLoanPart.INTEREST, installmentNo = 1),
        ),
    )

    @Test
    fun bank_loans_rates_and_their_rows_round_trip() {
        assertEquals(withBankLoans, BackupCodec.decode(BackupCodec.encode(withBankLoans)))
    }

    @Test
    fun reads_version_4_files_without_bank_loans() {
        val o = JSONObject(BackupCodec.encode(withAccounts))
        o.put("version", 4)
        o.remove("bankLoans")
        o.remove("bankLoanRates")
        val txns = o.getJSONArray("transactions")
        for (i in 0 until txns.length()) txns.getJSONObject(i).apply { remove("bankLoanId"); remove("loanPart"); remove("installmentNo") }
        assertEquals(withAccounts, BackupCodec.decode(o.toString()))
    }

    @Test
    fun rows_of_a_missing_bank_loan_stay_without_it() {
        val d = BackupCodec.decode(BackupCodec.encode(withBankLoans.copy(bankLoans = withBankLoans.bankLoans.filter { it.id != 4L }, bankLoanRates = emptyList())))
        val interest = d.transactions.first { it.id == 42L }
        assertEquals(Triple(null, null, null), Triple(interest.bankLoanId, interest.loanPart, interest.installmentNo))
        assertEquals(withBankLoans.transactions.size, d.transactions.size)
    }

    @Test
    fun rejects_damaged_bank_loans() {
        fun bad(d: BackupData) = assertThrows(BackupFormatException::class.java) { BackupCodec.decode(BackupCodec.encode(d)) }
        bad(withBankLoans.copy(bankLoans = withBankLoans.bankLoans.map { it.copy(termMonths = 0) }))
        bad(withBankLoans.copy(bankLoans = withBankLoans.bankLoans.map { it.copy(principal = 0) }))
        bad(withBankLoans.copy(bankLoans = withBankLoans.bankLoans.map { it.copy(name = " ") }))
        bad(withBankLoans.copy(bankLoanRates = withBankLoans.bankLoanRates.map { it.copy(annualRateBp = 20_000) }))
        // interest that would move the balance like a debt: damaged
        bad(withBankLoans.copy(transactions = withBankLoans.transactions.map { if (it.id == 42L) it.copy(loan = LoanKind.DEBT_REPAID) else it }))
        // principal that is not "I paid back"
        bad(withBankLoans.copy(transactions = withBankLoans.transactions.map { if (it.id == 41L) it.copy(loan = null) else it }))
    }
}
