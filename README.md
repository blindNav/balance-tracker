# Balance Tracker

[![CI](https://github.com/blindNav/balance-tracker/actions/workflows/ci.yml/badge.svg)](https://github.com/blindNav/balance-tracker/actions/workflows/ci.yml)

Android app to enter spending and income by hand and track the balance like
`Personal_Balance_Tracker.xlsx`. Data stays on the phone. Permissions: internet (only to check
GitHub for a newer version) and notifications (only for the optional daily reminder).

**Download:** latest APK on the [Releases page](https://github.com/blindNav/balance-tracker/releases).
Full design: [PLAN.md](PLAN.md).

## Features (v0.10.1)

- Manual add / edit / delete of transactions (spending / income, category, date + time, note,
  "own transfer — not counted"); "000" button for amounts; "Undo" after a delete.
- **Balance after** shows the total across all accounts immediately after each transaction.
  The app fills in older entries automatically on upgrade and restore. It recalculates later
  balances when entries change, using the transaction time and then the entry ID. Entries
  before the tracking start date have no recorded balance.
- Tabs: **Home** (balance, today, this month, recent), **Month** (= Excel month sheet + a calendar
  with each day's spending), **Year** (= Excel Summary).
- **Day view**: balance before / after, spending by category and every transaction of any day.
- **History** tab: search all transactions (note, category, amount), filter by period / type / category.
- **Accounts** (Settings → Accounts and transfers): bank accounts, e-wallets, cash, each with a starting
  balance; the balance is their sum. Old entries belong to the main account (starting balance = the
  initial balance). With two or more: the entry form picks the account, Home shows each account's
  balance, History filters by account, and **Transfer** moves money between accounts without counting
  it as income or spending.
- **Lent & debt** (Home card, Settings): people you lend to / borrow from, each with what they
  owed before tracking (not in the balance). Entries "I lent", "They paid me back", "I borrowed",
  "I paid back" change the balance but not income / spending; Home shows total lent and total debt.
- **Bank loans** (Settings, and a Home card): loans from a bank or finance company with their rates
  (fixed, then floating), four repayment methods (decreasing balance, equal payments, flat rate,
  interest only) and interest by actual days or rate ÷ 12. Shows what is still owed, interest paid
  and still to come, and every payment (paid / overdue / upcoming); "Record payment" is filled in
  from the schedule. Principal is not spending; interest and fees are, in the loan's category.
- **Language** (Settings): phone language (default), English or Tiếng Việt. Screens, the reminder
  and the exports follow it. On Android 13+ also in the phone's Settings → Apps → Balance Tracker → Language.
- **Categories and budgets** (Settings): add, rename, color, reorder, archive; monthly budget per
  spending category with a warning on Home when over.
- **Repeating transactions** (Settings): salary, rent, subscriptions added on their day each month.
- **Export** (Settings): one year as `.xlsx` in the Excel file's layout (with formulas), or all as `.csv`.
  Both transaction lists include the running balance.
- **Daily reminder** (Settings, off by default).
- **Backup to Google Drive** (Settings): one JSON file via the system file picker; "Back up now",
  optional auto backup, "Restore from file" (also in onboarding).
  After a restore, auto backup leaves the existing file alone until you back up to it or pick another one.
- **Update check** (Settings → App updates, and once a day on open): asks GitHub Releases for a
  newer version and opens the APK download in the browser.
- Updates keep data: fixed signing key + Room migrations. See [CHANGELOG.md](CHANGELOG.md).

## Where the data is

| What | Location on the phone |
|---|---|
| Transactions, categories, budgets, repeating transactions, people (lent / debt), accounts | `/data/data/app.balancetracker/databases/balance.db` (SQLite, Room) |
| Settings (initial balance, backup file, language copy) | `/data/data/app.balancetracker/files/datastore/settings.preferences_pb` |

App-private storage: other apps can't read it, Google cloud backup is off (`allowBackup=false` +
`data_extraction_rules.xml`),
and uninstalling deletes it. The backup file (JSON) is the copy that survives.

## Updating the app without losing data

Android installs a new APK as an update (data kept) only when **package name, signing key** are the
same and **versionCode** is higher. This project:

- signs release builds with `signing/release.keystore` (git-ignored). It is a copy of the key that
  signed v0.1.0 / v0.2.0, so those installs update in place. **Back up the `signing/` folder** —
  without it a new APK can't update the installed app.
- bumps `versionCode` in `app/build.gradle.kts` for every release.
- never uses destructive Room migrations; every schema change gets a `Migration`
  (`data/db/AppDatabase.kt`).

## CI and releases

- **CI** (`.github/workflows/ci.yml`): on every push / PR runs unit tests, lint and a release build.
- **Release** (`.github/workflows/release.yml`): pushing a tag `vX.Y.Z` builds the APK signed with
  the real key, checks the tag equals `versionName` and the certificate equals
  `.github/signing-cert-sha256.txt`, then creates a GitHub release with
  `balance-tracker-vX.Y.Z.apk`, `SHA256SUMS.txt` and the CHANGELOG section as notes.

One-time setup — add these **repository secrets** (GitHub → Settings → Secrets and variables →
Actions → New repository secret):

| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | output of `base64 -w0 signing/release.keystore` |
| `SIGNING_STORE_PASSWORD` | `storePassword` from `signing/keystore.properties` |
| `SIGNING_KEY_ALIAS` | `keyAlias` from `signing/keystore.properties` |
| `SIGNING_KEY_PASSWORD` | `keyPassword` from `signing/keystore.properties` |

To publish a version:

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. Add a `## X.Y.Z — date` section to `CHANGELOG.md`.
3. Commit, then `git tag vX.Y.Z && git push origin main vX.Y.Z`.

The app's update check finds the new release within a day (or at once with "Check for updates").

## Build

Needs JDK 17+ with `javac` and the Android SDK at `~/Android/Sdk` (`local.properties`).

```bash
JAVA_HOME=$HOME/.jdks/ms-21.0.12.1 ./gradlew testDebugUnitTest assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk` (signed with `signing/release.keystore`).

## Device tests

```bash
scripts/device-test.sh                 # all device tests (about 35 s)
scripts/device-test.sh AppFlowTest     # one class
scripts/device-test.sh --run           # install the debug app on the test emulator and open it
```

The script uses its own emulator, `balance_test` (720×1280, 2 cores, 2 GB, no window, audio, camera or
extra sensors, animations off). The first run cold-boots it once and saves a `clean` snapshot. Every
run after that starts from the snapshot (about 5 s), or resets a running one to it (about 2 s), and sets
the clock to now, so no run sees what an earlier run left behind. It shuts the emulator down at the
end (`--keep` leaves it running).

- **Never a phone:** the tests wipe the app's data. Debug builds install as `app.balancetracker.debug`,
  next to the real app; `ANDROID_SERIAL` is accepted only if it is `balance_test`.
- **Memory:** the emulator takes about 3.6 GB and Gradle 1–2.5 GB. The script refuses to start if that
  would not leave 2 GB free, and stops the run if free memory falls below 768 MB, before the kernel
  starts killing programs. Idle Gradle daemons stop after 15 minutes, and Kotlin compiles inside the
  Gradle daemon (no separate Kotlin daemon).

Tests: `MigrationTest` (every shipped database version updates without losing data), `DaoTest` (search,
search totals, budgets, category use, period sums, lent / debt totals, account balances and transfers, bank-loan rows), `StatsRepositoryTest` (one period's opening sum and
rows, kept up to date), `ReminderDeviceTest`, `HomeViewModelTest` (Home follows the date),
`AppFlowTest` (setup → add → budget warning → History search; edit in an archived category → delete → undo;
repeating transaction added on return to the app; second account → transfer → spending from it;
bank loan → first payment from the schedule → balance, spending and Home card).

## Install on the phone

Copy the APK to the phone and open it (allow "Install unknown apps" for your file manager).
Play Protect may still say the developer is unknown: tap **More details → Install anyway**.
Installing a newer APK over the old one keeps your data (do not uninstall first).

## Guards (run on every build / test)

| Guard | Where |
|---|---|
| Merged manifest has only INTERNET, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED and no notification-listener / accessibility service | `verify<Variant>Permissions` task in `app/build.gradle.kts` (runs with `assemble*` and `check`) |
| No notification-listener, SMS, accessibility or screen-capture code; network code only in `update/UpdateChecker.kt` and only to GitHub; PendingIntent only in `reminder/Reminder.kt` | `app/src/test/.../SourceGuardTest.kt` |
| Month / year numbers follow the Excel rules; lent / debt only in the balance | `BalanceCalculatorTest` |
| Lent / debt per person and totals (initial amounts, deleted people) | `LoanSummaryTest` |
| Reading one period (SQL opening sum + its rows) gives exactly the old whole-history results, in several time zones | `BalanceCalculatorEquivalenceTest` |
| Stats screens reload only when the initial balance or its date change | `BalanceStartTest` |
| Backup file round-trips (v5), still reads v1–v4 (into the main account, without bank loans), rejects other files, damaged repeating entries, lent / debt entries with the wrong direction, transfers that are lent / debt entries and damaged bank loans | `BackupCodecTest` |
| Bank-loan schedule: decreasing balance / equal payments / flat / interest only against worked examples, actual days with a rate change, recorded payments, loans older than the app, overdue | `LoanScheduleTest` |
| Account balances: the main account starts from the initial balance, others from their own | `AccountBalancesTest` |
| Auto backup: waits for the last change, reports failures, a cancelled write is not a failure | `AutoBackupTest` |
| Settings defaults, storing, restore | `SettingsStoreTest` |
| Excel export: every formula recomputes to its cached value (with lent / debt, transfers, Vietnamese sheet names); CSV quoting and account columns | `ExcelExportTest` |
| English and Vietnamese have the same strings and placeholders; date patterns are valid | `StringResourcesTest` |
| Repeating transactions: month-end clamp, catch-up, no duplicates | `RecurringPlannerTest` |
| Reminder time (today / tomorrow) | `ReminderTest` |
| "Today" moves on at midnight and when the app is opened again (fake clock) | `TodayTest` |
| The backup file and auto backup cover every table of the database schema | `BackupCodecTest` |
| Category picker keeps an entry's archived category; `%` / `_` in a search are plain text | `DbHelpersTest` |
| Version compare, GitHub release parsing, the HTTP check (local server), automatic check schedule | `UpdateCheckerTest` |

## Build notes

- AGP 9.5.3 · Gradle 9.9.3 · Kotlin 2.5.0 · Compose BOM 2026.12.00 · Room 2.8.5
- `compileSdk` 37.2 (required by Compose 1.13 / Navigation 2.10), `targetSdk` 36, `minSdk` 26
- Manual dependency container (`AppContainer`) instead of Hilt.
