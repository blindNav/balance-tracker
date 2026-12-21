package app.balancetracker.data.export

import android.content.Context
import app.balancetracker.R
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** [ExportLabels] from the string resources of [ctx] (a context in the app language). */
fun exportLabels(ctx: Context): ExportLabels {
    val locale = ctx.resources.configuration.locales[0]
    val monthFmt = DateTimeFormatter.ofPattern(ctx.getString(R.string.export_month_sheet), locale)
    return ExportLabels(
        monthNames = Month.entries.map { m -> monthFmt.format(YearMonth.of(2000, m)).replaceFirstChar { it.titlecase(locale) } },
        summarySheet = ctx.getString(R.string.export_summary_sheet),
        transactionsSheet = ctx.getString(R.string.export_transactions_sheet),
        monthTitle = ctx.getString(R.string.export_month_title),
        monthlyIncome = ctx.getString(R.string.export_monthly_income),
        openingBalance = ctx.getString(R.string.export_opening_balance),
        totalIncome = ctx.getString(R.string.export_total_income),
        totalSpending = ctx.getString(R.string.export_total_spending),
        incomeLessSpending = ctx.getString(R.string.export_income_less_spending),
        remainingBalance = ctx.getString(R.string.export_remaining_balance),
        lentDebtNet = ctx.getString(R.string.export_lent_debt_net),
        day = ctx.getString(R.string.export_day),
        extraMoney = ctx.getString(R.string.export_extra_money),
        noCategory = ctx.getString(R.string.export_no_category),
        dailySpending = ctx.getString(R.string.export_daily_spending),
        runningBalance = ctx.getString(R.string.export_running_balance),
        lentDebt = ctx.getString(R.string.export_lent_debt),
        monthTotal = ctx.getString(R.string.export_month_total),
        summaryTitle = ctx.getString(R.string.export_summary_title),
        currency = ctx.getString(R.string.export_currency),
        startingBalance = ctx.getString(R.string.export_starting_balance),
        month = ctx.getString(R.string.export_month),
        income = ctx.getString(R.string.export_income),
        spending = ctx.getString(R.string.export_spending),
        closingBalance = ctx.getString(R.string.export_closing_balance),
        annualTotal = ctx.getString(R.string.export_annual_total),
        spendingByCategory = ctx.getString(R.string.export_spending_by_category),
        date = ctx.getString(R.string.export_date),
        time = ctx.getString(R.string.export_time),
        type = ctx.getString(R.string.export_type),
        categoryOrPerson = ctx.getString(R.string.export_category_or_person),
        amount = ctx.getString(R.string.export_amount),
        note = ctx.getString(R.string.export_note),
        counted = ctx.getString(R.string.export_counted),
        person = ctx.getString(R.string.export_person),
        category = ctx.getString(R.string.export_category),
        unknownPerson = ctx.getString(R.string.export_unknown_person),
        lent = ctx.getString(R.string.export_lent),
        lentRepaid = ctx.getString(R.string.export_lent_repaid),
        borrowed = ctx.getString(R.string.export_borrowed),
        debtRepaid = ctx.getString(R.string.export_debt_repaid),
        yes = ctx.getString(R.string.export_yes),
        no = ctx.getString(R.string.export_no),
        balanceOnly = ctx.getString(R.string.export_balance_only),
        noOwnTransfer = ctx.getString(R.string.export_no_own_transfer),
        noBeforeStart = ctx.getString(R.string.export_no_before_start),
        account = ctx.getString(R.string.export_account),
        toAccount = ctx.getString(R.string.export_to_account),
        transfer = ctx.getString(R.string.export_transfer),
        noTransfer = ctx.getString(R.string.export_no_transfer),
        mainAccount = ctx.getString(R.string.accounts_main_default),
        unknownAccount = ctx.getString(R.string.accounts_unknown),
    )
}
