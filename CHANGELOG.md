# Changelog

The release workflow uses the section that matches the tag (`## 0.4.0 …` for tag `v0.4.0`)
as the GitHub release notes.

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
