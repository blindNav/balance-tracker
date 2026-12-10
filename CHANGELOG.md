# Changelog

The release workflow uses the section that matches the tag (`## 0.4.0 …` for tag `v0.4.0`)
as the GitHub release notes.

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
