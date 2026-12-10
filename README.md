# Balance Tracker

[![CI](https://github.com/blindNav/balance-tracker/actions/workflows/ci.yml/badge.svg)](https://github.com/blindNav/balance-tracker/actions/workflows/ci.yml)

Android app to enter spending and income by hand and track the balance like
`Personal_Balance_Tracker.xlsx`. Data stays on the phone; the only permission is internet,
used only to check GitHub for a newer version.

**Download:** latest APK on the [Releases page](https://github.com/blindNav/balance-tracker/releases).
Full design: [PLAN.md](PLAN.md).

## Features (v0.4.0)

- Manual add / edit / delete of transactions (spending / income, category, date + time, note,
  "own transfer — not counted"); "000" button for amounts.
- Tabs: **Home** (balance, today, this month, recent), **Month** (= Excel month sheet + a calendar
  with each day's spending), **Year** (= Excel Summary).
- **Day view**: balance before / after, spending by category and every transaction of any day.
- **Backup to Google Drive** (Settings): one JSON file via the system file picker; "Back up now",
  optional auto backup, "Restore from file" (also in onboarding).
- **Update check** (Settings → App updates, and once a day on open): asks GitHub Releases for a
  newer version and opens the APK download in the browser.
- Updates keep data: fixed signing key + Room migrations. See [CHANGELOG.md](CHANGELOG.md).

## Where the data is

| What | Location on the phone |
|---|---|
| Transactions, categories | `/data/data/app.balancetracker/databases/balance.db` (SQLite, Room) |
| Settings (initial balance, backup file) | `/data/data/app.balancetracker/files/datastore/settings.preferences_pb` |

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

## Install on the phone

Copy the APK to the phone and open it (allow "Install unknown apps" for your file manager).
Play Protect may still say the developer is unknown: tap **More details → Install anyway**.
Installing a newer APK over the old one keeps your data (do not uninstall first).

## Guards (run on every build / test)

| Guard | Where |
|---|---|
| Merged manifest has only INTERNET and no notification-listener / accessibility service | `verify<Variant>Permissions` task in `app/build.gradle.kts` (runs with `assemble*` and `check`) |
| No notification-listener, SMS, accessibility or screen-capture code; network code only in `update/UpdateChecker.kt` and only to GitHub | `app/src/test/.../SourceGuardTest.kt` |
| Month / year numbers follow the Excel rules | `BalanceCalculatorTest` |
| Backup file round-trips, rejects other files | `BackupCodecTest` |
| Version compare, GitHub release parsing | `UpdateCheckerTest` |

## Build notes

- AGP 9.5.3 · Gradle 9.7.1 · Kotlin 2.5.0 · Compose BOM 2026.12.00 · Room 2.8.5
- `compileSdk` 37.2 (required by Compose 1.13 / Navigation 2.10), `targetSdk` 36, `minSdk` 26
- Manual dependency container (`AppContainer`) instead of Hilt.
