# Changelog

The release workflow uses the section that matches the tag (`## 0.4.0 …` for tag `v0.4.0`)
as the GitHub release notes.

## 0.10.1 — 2026-12-30

- **Restore keeps your backup file**: after a restore, auto backup no longer overwrites the file you
  had. It stays paused, also after a restart, until you tap "Back up now" or choose another file.
- "Undo" for a transaction deleted before a restore no longer puts it into the restored data.
- Repeating transactions that became due since the backup are added right after a restore.
- Backups with a repeating transaction that starts before 2000 can be restored, including existing files.
- An account that a bank loan uses can't be deleted. If that already happened, recording a payment
  asks for another account.
- Home, budgets and the History totals count from your starting date, as Month does; the CSV export
  marks earlier entries as not counted. Lists still show them, with a note.
- Editing a loan payment keeps its place among entries with the same time.
- History: transfers no longer appear under Spending. Filters on a deleted account or category are
  cleared, and "Reset filters" clears all of them.
- Large histories open faster: balances are recalculated at start only when needed. Database version 8.

## 0.10.0 — 2026-12-30

- **Balance after** shows the total across all accounts after each transaction in Home, History,
  Day and a person's entries. Transfers and excluded entries show the unchanged total.
- The app fills in older transactions automatically on upgrade and restore. Editing, backdating,
  deleting or undoing a transaction updates the balances that follow it. Changes to starting
  balances or the tracking date also update the history. Entries before tracking began stay blank.
- CSV and Excel transaction lists include a running balance column. Database version 7 adds
  `balanceAfter`. Backup version 5 remains compatible with older files.

## 0.9.0 — 2026-12-21

- **Bank loans**: Settings → Bank loans (and a Home card once you have one). Add a loan from a bank
  or finance company with its amount, date, number of months, first payment date and yearly rate,
  plus later rate changes (a fixed or promotional rate, then a floating one). Four ways of paying
  back: decreasing balance (dư nợ giảm dần), equal payments (trả góp đều), flat rate (lãi phẳng)
  and interest only; interest by actual days ÷ 365 (as Vietnamese banks count) or rate ÷ 12.
  The form shows the first and last payment and the total interest before you save.
- The loan's screen shows what is still owed, principal / interest / fees paid, interest still to
  come, the rates, and every payment (paid, overdue, upcoming). **Record payment** is filled in from
  the schedule; enter the bank's real amounts and the later payments follow what you still owe.
- How it counts: money paid into an account raises the balance like "I borrowed" (not income);
  principal lowers the balance and the debt (not spending); **interest and fees are spending** in
  the loan's category ("Loan interest", added if missing), so they show in Month / Year, budgets
  and exports. A loan paid straight to the seller, or one you had before using the app (tracked
  from what you still owe), does not change the balance when added.
- A loan's rows show the loan's name and which payment they belong to in Home, Day and History;
  History search finds them by the loan's name. Tapping one opens the payment. The Lent & debt
  totals stay people only. Exports name the loan in the person column.
- Database version 6 (bank loans), backup file version 5. Older backup files still restore; app
  versions before 0.9.0 cannot read a backup made by this one.

## 0.8.0 — 2026-12-21

- **Accounts**: Settings → Accounts and transfers. Add bank accounts, e-wallets, cash…, each with
  its own starting balance. Everything entered before belongs to the **main account**, whose
  starting balance is the initial balance from Settings; the total balance is the sum of all
  accounts. With two or more accounts, the entry form asks which account the money comes from or
  goes to (lent / debt and repeating entries too), Home lists each account's balance, rows name
  their account and History can filter by account. Accounts can be renamed, archived, and deleted
  while nothing uses them; the main account stays.
- **Transfer between accounts** (Home, the Accounts screen, or "Transfer" in the entry form): moves
  money from one account to another without changing the total balance, income, spending or
  budgets. Exports list transfers with both accounts; the CSV has "account" and "to account"
  columns, the year export's Transactions sheet an "Account" column.
- **Keyboard no longer covers the note** (or any field) while typing in the entry form, the
  initial balance in Settings, or the History search results.
- Tapping the Today, Lent & debt and balance cards on Home shows a press effect that keeps to the
  card's rounded corners.
- Database version 5 (accounts), backup file version 4. Older backup files still restore (into the
  main account); app versions before 0.8.0 cannot read a backup made by this one.

## 0.7.0 — 2026-12-16

- **Tiếng Việt**: Settings → Language offers the phone's language (default), English or Tiếng Việt.
  Every screen, the daily reminder and the exports (Excel sheet names and headers, CSV) follow it.
  Months and weekdays are written in the chosen language. On Android 13 and newer the language can
  also be changed in the phone's Settings → Apps → Balance Tracker → Language.

## 0.6.0 — 2026-12-16

- **Lent & debt**: keep track of money lent to and borrowed from people. Each person can have an
  amount owed from before you started tracking (it does not change the balance). New entries —
  "I lent", "They paid me back", "I borrowed", "I paid back" — change the balance but are not
  counted as income or spending (nor in budgets and category totals). Home shows total lent and
  total debt; the Lent & debt screen lists each person, and a person's screen shows how their
  amount adds up and every entry. History can filter lent / debt entries and finds them by name.
- Day, Month and Year show a "Lent / debt" line when it changed the balance. The year export has a
  "Lent / debt" column (and S4) that the balance formulas include; the CSV has a person column.
- Database version 4 (people), backup file version 3. Older backup files still restore; app
  versions before 0.6.0 cannot read a backup made by this one.
- Also includes every change listed under 0.5.2 below (0.5.2 was not released on its own).

## 0.5.2 — 2026-12-14

- **Month, Year and Day views are faster with a long history**: each reads only the rows of the
  period shown plus one database sum for its opening balance, instead of every transaction since
  the start date. They no longer reload after a backup. The numbers are unchanged (checked against
  the old calculation on random data in several time zones). The year export uses the same reads.
- **Daily reminder** is not held back by battery saving (Doze) in the evening, and moves with the
  clock after a time or time zone change.
- **Auto backup**: changing the backup file while a backup was being written no longer shows
  "Auto backup failed"; turning auto backup off clears an old error.
- **Restore** rejects a backup whose repeating transaction has a bad amount or start month (it
  would have added a transaction for every month since then).
- A quick double tap on **Save** or **Delete**, or on a row or button, no longer saves twice or
  opens / closes a screen twice.
- Repeating transactions due today are added at **midnight** while the app stays open.
- After a failed **update check** (offline), it retries at most once an hour.
- **Dark theme**: income and spending amounts use lighter green / red that are easy to read.
- **Rotating the phone** keeps an open category or repeating-transaction dialog and what was typed
  in it. Switching tabs keeps each tab's scroll position.
- Accessibility: settings switches and the "own transfer" checkbox toggle from their whole row;
  color choices are 48 dp and announced; move buttons name their category.
- Release workflow: tests and lint run before the signing key is restored; only tags on `main` are
  released; the R8 mapping file is attached to each release.
- Code: ViewModels split by feature, shared UI components, one shared category list.
  Tests for auto backup, the update check over HTTP, settings storage and the stats equivalence.

## 0.5.1 — 2026-12-10

- **Day and month change while the app stays open**: Home "Today", "This month" and the budgets,
  the History periods and the highlighted day in the calendar move on at midnight and when the app
  is opened again. Before, they kept the day the app was started on.
- **Repeating transactions** are added each time the app comes to the foreground, not only when
  it starts.
- A transaction whose **category was archived** later can be edited and saved without picking
  another category (the picker shows it as "… (archived)").
- **Auto backup** also runs after a change to a repeating transaction or to the initial balance.
- **History**: the count and the totals cover every match, not only the 500 listed;
  `%` and `_` in the search text are plain characters.
- **Undo** after deleting a transaction.
- Tests: a fake clock for the day change, the backup's table list against the database schema,
  and device tests for the above.

## 0.5.0 — 2026-12-10

- **Categories**: add, rename, recolor, reorder, archive; delete if never used.
- **Monthly budgets** per spending category: Home card and Month breakdown show progress,
  red when over.
- **Repeating transactions** (salary, rent, subscriptions): added automatically on their day
  each month when the app opens; pause, edit or delete (already added entries stay).
- **History tab**: search every transaction by note, category or amount; filter by period,
  type and category, with totals.
- **Export** (Settings): a year as Excel in the layout of Personal_Balance_Tracker.xlsx
  (Summary + month sheets with formulas + Transactions), or all transactions as CSV.
- **Daily reminder** (Settings, off by default): one notification at a chosen time, optionally
  only on days with nothing entered. Adds POST_NOTIFICATIONS and RECEIVE_BOOT_COMPLETED.
- Backup file format v2 also stores budgets and repeating transactions; v1 files still restore.
- Database v3 (migration from v2 keeps data). Gradle 9.9.3.
- Fixes: History amount search matched every transaction; "Save" wrapped onto two lines on 360 dp
  wide phones during setup; the Add buttons had no label for screen readers.
- Device tests (migration, database queries, reminder, a full onboarding → budget → search flow) and
  `scripts/device-test.sh` to run them on a light test emulator.

## 0.4.0 — 2026-12-10

- **Day view**: what was spent and received on any day, the balance before and after,
  spending by category, and every transaction (own transfers shown but not counted).
  Open it from the Home "Today" card, the Month calendar, a Month daily row, or pick any date.
- **Month calendar** with each day's spending.
- **Add from a day**: the Add button on the Day screen fills in that date.
- **Update check**: Settings → App updates checks GitHub Releases (also once a day on open,
  can be turned off). "Download APK" opens the file in the browser; installing over the app keeps data.
  The app now has the INTERNET permission for this one request only.
- Cloud backup rules for Android 12+ keep the data out of Google cloud backup.
- CI on every push and GitHub Releases with a signed APK for tags.

## 0.3.0 — 2026-12-08

- Month and Year screens calculated like the Excel file.
- Backup / restore to a file (Google Drive) with optional auto backup.
- Fixed signing key and database migration so updates keep data.

## 0.2.0 — 2026-12-08

- Manual entry only (notification capture removed: Play Protect blocks it for sideloaded apps).

## 0.1.0 — 2026-12-08

- First build: TPBank Mobile notification capture.
