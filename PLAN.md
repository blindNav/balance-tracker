# Balance Tracker (Android) — Plan

> **Change 2026-12-08 — manual entry only (v0.2.0).** Play Protect blocks sideloaded apps that
> use a notification listener (enhanced fraud protection), so automatic capture was removed. Its
> design (notification service, TPBank parser) and code are kept in
> `archive/notification-capture-v0.1.0.tar.gz` and in git history before v0.2.0.
> This file describes the app as it is now; current phases: see section 7.

## 1. What the Excel file does (verified by reading the formulas)

| Level | Excel | Formula |
|---|---|---|
| Settings | `Summary!B4/B5` | Currency = VND, Starting balance |
| Month header (row 4) | Opening balance `D4` | Jan = `Summary!B5`; other months = previous month `P4` |
| | Total income `G4` | `Monthly income (A4) + SUM(Extra money B9:B39)` |
| | Total spending `J4` | `SUM(Daily spending U9:U39)` |
| | Income less spending `M4` | `G4 - J4` |
| | Remaining balance `P4` | `D4 + M4` |
| Daily row | Daily spending `U` | `SUM(C:T)` (18 expense categories) |
| | Running balance `V` | `Opening + Monthly income + cumulative Extra − cumulative Daily spending` |
| Month total (row 40) | per column | `SUM` per category |
| Summary | per month | Opening / Income / Spending / Net / Closing from each month's row 4 |
| | Annual total | Income = Σ months, Spending = Σ months, Closing = December closing |
| | Spending by category | Σ of each category's row-40 value over 12 months |

Expense categories (18): Food, Transportation, Utility, Junk food, Debt pay, Gundam, CD, Goods,
Manga / LN / Artbook, Rent / housing, Healthcare, Subscriptions, Entertainment, Clothing, Gifts,
Other, Gas, hang out.
Income categories (2): Monthly income, Extra money.

**Bug found in the Excel file:** every month has `S10 = IF(A10="","",SUM(C10:R10))` in the **Gas**
column (day 2). Then `U10 = SUM(C10:T10)` includes S10, so day-2 spending is counted twice.
The app will not copy this bug.

## 2. Architecture

- Kotlin, Jetpack Compose (Material 3), single Activity, Navigation Compose
- Room (SQLite) + Kotlin Flow; DataStore for settings
- Text in string resources: `res/values` (English), `res/values-vi` (Vietnamese), one
  `strings_<area>.xml` per screen area. Per-app language through AppCompat
  (`AppCompatDelegate.setApplicationLocales`, `ui/Language.kt`); ViewModels hand screens `UiText`
  (resource id + arguments), never finished sentences.
- Manual dependency container (`AppContainer` in `BalanceApp.kt`), no DI framework
- Money stored as `Long` (VND has no decimals) — never `Double`
- minSdk 26, targetSdk 36, compileSdk 37.2
- Permissions: `INTERNET` (update check, GitHub only), `POST_NOTIFICATIONS` +
  `RECEIVE_BOOT_COMPLETED` (optional daily reminder). The build fails on any other permission.

```
app/src/main/java/app/balancetracker/
 ├─ BalanceApp.kt        AppContainer: database, settings, repositories, shared category flow,
 │                       repeating transactions (start / new day / foreground), auto backup, update check
 ├─ data/
 │   ├─ db/              Room entities, DAOs, migrations
 │   ├─ stats/           BalanceCalculator (pure), StatsRepository (one period per query)
 │   ├─ backup/          JSON codec, backup / restore via the system file picker, AutoBackup
 │   ├─ export/          .xlsx in the Excel layout (with formulas), .csv
 │   ├─ recurring/       RecurringPlanner (what is due)
 │   └─ SettingsStore, BalanceStart, Today, SeedCategories
 ├─ reminder/            daily reminder alarm + receivers (the only PendingIntent code)
 ├─ update/              GitHub Releases check (the only network code)
 └─ ui/
     ├─ components/      shared composables (rows, pickers, dialogs, switch rows, breakdown)
     ├─ home/ day/ stats/ history/ txn/ categories/ recurring/ settings/ onboarding/
     │                   each screen next to its ViewModel
     └─ theme/
```

## 3. Data model

Room database `balance.db`, schema version 6 (`app/schemas/`). Every schema change gets a
`Migration`; no destructive fallback.

| Table | Columns | Notes |
|---|---|---|
| `categories` | id, name, type, color, sortOrder, archived, monthlyBudget | unique (name, type); archived = hidden from pickers, history kept |
| `transactions` | id, amount, type, timestamp, categoryId, note, excluded, loan, personId, accountId, toAccountId, bankLoanId, loanPart, installmentNo | indexes on timestamp, categoryId, personId, accountId, toAccountId, bankLoanId; category / person delete sets NULL; `excluded` = left out of all totals; `loan` set = lent / debt entry (see below); `toAccountId` set = transfer (see below) |
| `recurring` | id, amount, type, categoryId, note, dayOfMonth, startMonth, lastAddedMonth, active, accountId | months as `year * 12 + (month − 1)` |
| `people` | id, name, initialLent, initialDebt, archived | unique name (case ignored in the app); initial amounts = owed before tracking, not in the balance |
| `accounts` | id, name, initialBalance, sortOrder, archived | unique name (case ignored in the app); id 1 = main account (blank name = "Main account" in the app language, never archived or deleted); delete only when unused |
| `bank_loans` | id, name, lender, principal, startEpochDay, termMonths, method, dayCount, firstDueEpochDay, openingPrincipal, openingEpochDay, accountId, categoryId, closed, note | unique name; category delete sets NULL; `openingPrincipal` set = loan older than the app (tracked from what was still owed on `openingEpochDay`) |
| `bank_loan_rates` | id, loanId, fromEpochDay, annualRateBp | yearly rate in basis points from a date on; deleted with the loan (cascade) |

Accounts: every transaction and repeating entry has an `accountId` (default 1, the main account:
all rows from before 0.8.0). The main account's starting balance is the settings' initial balance
(its row keeps 0); other accounts have their own `initialBalance`. The balance maths starts from
the sum of all starting balances (`AppContainer.balanceStart`). An account's balance = starting
balance + its counted rows − transfers out + transfers in, from the start date
(`TxnDao.observeAccountNets`); all accounts add up to the total balance.
A transfer is one row: `accountId` = from, `toAccountId` = to, `excluded` = 1, no category, loan or
person. Being excluded keeps it out of the total balance, income, spending, budgets and stats.

Lent / debt entries (`loan`): `LEND` (balance −, lent +), `LENT_REPAID` (balance +, lent −),
`BORROW` (balance +, debt +), `DEBT_REPAID` (balance −, debt −). `type` is always the balance
direction, so balance sums need no change; they have no category and are left out of income,
spending, budgets and category breakdowns. Per person: owes you = initialLent + lent − repaid;
you owe = initialDebt + borrowed − repaid (entries of any date, also before the start date).

Bank loans: the schedule is never stored. `LoanSchedule.of` works it out from the terms, the rates
and the loan's rows (`bankLoanId`): money received (`DISBURSEMENT`, a `BORROW` row: balance +),
principal (`PRINCIPAL`, a `DEBT_REPAID` row: balance −, not spending), interest and fees
(`INTEREST` / `FEE`: spending in the loan's category). Recorded installments keep their amounts;
later ones start from the principal really still owed. Bank-loan rows are left out of the
per-person lent / debt totals.

Settings (DataStore): currency, initial balance + its date, onboarding done, backup file URI,
last backup, auto backup, auto update check, last update check, reminder on / time / only-if-empty.
The initial balance is the main account's; other accounts keep theirs in the `accounts` table.

## 4. Calculations (same as Excel)

`BalanceCalculator` (pure, JVM-tested) computes one period at a time:

- `StatsRepository` reads, in one database transaction, the **opening sum** — income − spending of
  counted rows from the start date up to the period (SQL `SUM`) — and the **period's own rows**
  (`timestamp` in the period, using the index).
- The calculator makes one pass over those rows: per-day totals, running balance (Excel column V),
  per-category totals in the order rows first use them, and for a year the 12 months chained
  opening → closing.
- Screens follow `BalanceStart` (initial balance + date) only, so other settings writes (backup
  time, update check) never reload them; a write to `transactions` re-reads the period shown.

Cost per change: one SQL sum + the rows of the shown day / month / year, not all history.
`BalanceCalculatorEquivalenceTest` checks the results against the earlier whole-history
calculator on random data in several time zones (DST, a skipped day, month boundaries).

Differences from Excel (intentional):
- Starts fresh: first month's opening = **initial balance** set in onboarding / Settings (with its
  date); transactions before that date are ignored.
- Transactions without a category count in income / spending / balance; they show as
  "No category" in breakdowns.
- Lent / debt entries count in the balance only (`loanNet` of a day / month / year); the export
  puts them in their own column after the running balance, and `S4` adds them to `P4`.
- Opening balance chains across years (Excel resets to `Summary!B5` each workbook).
- "Monthly income" is just an income category, not a special cell — same result in `G4`.
- Gas-column double count bug is not copied.

## 5. Screens

| Screen | Content |
|---|---|
| Home | Balance (and each account's, with Transfer, when there are 2+), today, this month, lent & debt totals, budget warnings, recent transactions, Add button. Tap a row → edit; tap Today → day view; tap Lent & debt → people. |
| Month | Header = Excel row 4 (Opening, Income, Spending, Net, Remaining), calendar with each day's spending, daily list with running balance, category breakdown with budgets. |
| Year | 12-month table (= Summary A9:F23), annual totals, spending by category. Tap a month → Month. |
| History | Search note / category / person / amount; filter by period, type (or lent / debt), category; count and totals of all matches. |
| Day | Balance before / after, totals, by category, every transaction (own transfers too). |
| Add / Edit | Spending / Income / Lent & debt / Transfer (with 2+ accounts), amount ("000" button), category (or kind + person, "New person"; or from / to account), account (with 2+ accounts), date + time, note, "own transfer — not counted" (one account only, or to undo an old one). Delete with undo. |
| Accounts | Total, each account's starting balance and balance now; add, rename, archive, delete if unused; Transfer. |
| Bank loans | Total still owed; each loan with progress and its next payment (overdue in red); Add loan. |
| Loan form | Name, lender, amount, start date, first payment, months, method (with explanation), rates (+ later changes), interest by actual days, how the money arrived, account, interest category, note; estimate of first / last payment and total interest. Close / reopen, delete with its rows. |
| Loan | Still owed, borrowed / principal / interest / fees paid, interest to come, rates, next payment with "Record payment", every installment (paid / overdue / upcoming / before the app). |
| Payment | Principal, interest, fee (filled in from the schedule), date, account, note; delete. |
| Lent & debt | Total lent / total debt, every person with what they owe / you owe; add person (name, owed before tracking). |
| Person | Owes you / you owe with the breakdown, their entries, Add entry; edit, archive, delete if unused. |
| Categories | Add / rename / color / budget / reorder / archive; delete if unused. |
| Repeating | Monthly entries added on their day; pause / resume, edit, delete. |
| Settings | Language, initial balance, data links, export (.xlsx / .csv), backup / restore / auto backup, reminder, app updates, privacy. |

## 6. Background work

- **Repeating transactions:** added when the app starts, at each new day (also at midnight with the
  app open) and when it returns to the foreground; one mutex + one database transaction.
- **Auto backup:** while on, rewrites the backup file 3 s after the last change to anything it
  stores. A cancelled write (file or switch changed) is not reported as a failure.
- **Reminder:** one inexact alarm a day, allowed while idle (Doze); re-armed after it fires, on
  boot, app update, time / time zone change, and when the app comes to the foreground in another
  time zone.
- **Update check:** at most once a day after a successful check; after a failure at most once an hour.

## 7. Phases

| # | Scope | Status |
|---|---|---|
| P0 | Project setup, Room, seed categories from Excel, settings | Done |
| M1 | Manual add / edit / delete, home with balance + this month | Done (v0.2.0) |
| M2 | Month + Year (Summary) screens, numbers match Excel (`BalanceCalculator`) | Done (v0.3.0) |
| M2b | Backup / restore JSON via system file picker (Google Drive), auto backup; stable signing key; DB migration 1→2 | Done (v0.3.0) |
| M2c | Day view + month calendar, update check (GitHub Releases), CI + release workflow | Done (v0.4.0) |
| M3 | Categories CRUD + monthly budgets, History tab (search / filter), repeating transactions; DB migration 2→3, backup v2 | Done (v0.5.0) |
| M4 | Lent & debt per person (initial amounts, lend / borrow / repay entries); DB migration 3→4, backup v3 | Done (v0.6.0) |
| M4 | Optional daily reminder (inexact daily alarm, POST_NOTIFICATIONS + RECEIVE_BOOT_COMPLETED) | Done (v0.5.0) |
| M5 | Export XLSX in the template layout (formulas) + CSV | Done (v0.5.0) |
| M6 | Accounts (main account = old data + initial balance), account per entry / repeating entry, transfers between accounts, History account filter; keyboard no longer covers form fields; DB migration 4→5, backup v4 | Done (v0.8.0) |
| L1 | Bank loans: terms, 4 repayment methods, rate periods, schedule, record payment (principal + interest + fee), Home card, loan screens; DB migration 5→6, backup v5 (see LOANS_PLAN.md) | Done (v0.9.0) |
| R1 | Review pass: stats read one period at a time, reliability fixes (auto backup, reminder, restore validation, double tap), shared UI components, saveable dialogs, tests for auto backup / update check / settings | Done (v0.5.2) |

Tests: JVM unit tests (`./gradlew testDebugUnitTest`, run by CI) and device tests
(`scripts/device-test.sh`, run before each release). See README → Guards.

## 8. Decisions

| # | Topic | Decision |
|---|---|---|
| 1 | Source | Manual entry (notification capture removed: blocked by Play Protect for sideloaded apps) |
| 2 | Without a category | Counted in balance and totals; shown as "No category" |
| 3 | Start | Fresh; user sets initial balance (+ date) in Settings / onboarding |
| 4 | Distribution | Direct APK install (no Play Store review); GitHub Releases, fixed signing key |
| 5 | Accounts | Optional (v0.8): one main account by default (UI unchanged); with more, each entry names its account and the balance is their sum. A transfer is one excluded row with from / to account, so no total, income or spending changes |
| 5b | Bank loans | Separate from people's lent / debt (v0.9). Principal moves the balance like a debt entry; interest and fees are spending. The schedule is an estimate worked out each time; recorded payments use the bank's real amounts |
| 6 | Permissions | INTERNET for the update check (GitHub only); POST_NOTIFICATIONS + RECEIVE_BOOT_COMPLETED for the optional daily reminder (v0.5). Build fails if a notification listener, SMS, accessibility, other permission or network use elsewhere is added |
| 7 | Dependency injection | Manual `AppContainer`; the app is small enough that a framework would add more than it saves |
