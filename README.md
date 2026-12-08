# Balance Tracker

Android app to enter spending and income by hand and track the balance like
`Personal_Balance_Tracker.xlsx`. No permissions at all; data stays on the phone.
Full design: [PLAN.md](PLAN.md).

## Status (v0.3.0)

- Manual add / edit / delete of transactions (spending / income, category, date + time, note,
  "own transfer — not counted").
- Tabs: **Home** (balance, this month, recent), **Month** (= Excel month sheet: opening, income,
  spending, net, remaining; spending/income by category; daily rows with running balance),
  **Year** (= Excel Summary: 12 months, annual totals, spending by category).
- **Backup to Google Drive** (Settings): pick a file once with the system picker (choose Drive),
  then "Back up now" rewrites it; optional auto backup; "Restore from file" (also in onboarding).
- Updates keep data: fixed signing key + Room migration from v0.1.0 / v0.2.0 databases.
- Removed in v0.2.0: automatic capture of TPBank Mobile notifications (Play Protect blocks sideloaded
  apps with a notification listener). Old code: `archive/notification-capture-v0.1.0.tar.gz`.

## Where the data is

| What | Location on the phone |
|---|---|
| Transactions, categories | `/data/data/app.balancetracker/databases/balance.db` (SQLite, Room) |
| Settings (initial balance, backup file) | `/data/data/app.balancetracker/files/datastore/settings.preferences_pb` |

App-private storage: other apps can't read it, Android cloud backup is off (`allowBackup=false`),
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

## Build

Needs JDK 17+ with `javac` and the Android SDK at `~/Android/Sdk` (`local.properties`).

```bash
JAVA_HOME=$HOME/.jdks/ms-21.0.12.1 ./gradlew testDebugUnitTest assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk` (signed with `signing/release.keystore`).

## Install on the phone

Copy the APK to the phone and open it (allow "Install unknown apps" for your file manager).
Play Protect may still say the developer is unknown: tap **More details → Install anyway**.
Installing a newer APK over the old one keeps your data (do not uninstall first).

## Guards (run on every build / test)

| Guard | Where |
|---|---|
| Merged manifest has no permissions and no notification-listener / accessibility service | `verify<Variant>Permissions` task in `app/build.gradle.kts` (runs with `assemble*` and `check`) |
| No notification-listener, SMS, accessibility, screen-capture or network code | `app/src/test/.../SourceGuardTest.kt` |
| Month / year numbers follow the Excel rules | `BalanceCalculatorTest` |
| Backup file round-trips, rejects other files | `BackupCodecTest` |

## Build notes

- AGP 9.5.3 · Gradle 9.7.1 · Kotlin 2.5.0 · Compose BOM 2026.12.00 · Room 2.8.5
- `compileSdk` 37.2 (required by Compose 1.13 / Navigation 2.10), `targetSdk` 36, `minSdk` 26
- Manual dependency container (`AppContainer`) instead of Hilt.
