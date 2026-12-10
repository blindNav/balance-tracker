# Balance Tracker (Android) — Plan

> **Change 2026-12-08 — manual entry only (v0.2.0).** Play Protect blocks sideloaded apps that
> use a notification listener (enhanced fraud protection), so automatic capture was removed.
> Sections 4 and 5 describe the removed capture design; the code is kept in
> `archive/notification-capture-v0.1.0.tar.gz`. Sections 1, 6 and 9 (except #5) still apply.
> Current phases: see section 8.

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

- Kotlin, Jetpack Compose (Material 3), single Activity
- Room (SQLite) + Kotlin Flow — all calculations as SQL aggregates
- Hilt (DI), DataStore (settings)
- `NotificationListenerService` for capture — the system binds it, no foreground service, no polling
- No `INTERNET` permission → data never leaves the phone
- minSdk 26, targetSdk 35
- Money stored as `Long` (VND has no decimals) — never `Double`

```
app/
 ├─ capture/      NotificationCaptureService, TpBankParser, SourceAppConfig
 ├─ data/         Room entities, DAOs, repositories, seed data
 ├─ domain/       BalanceCalculator, AutoCategorizer, use cases
 ├─ ui/
 │   ├─ inbox/        unmarked transactions
 │   ├─ month/        month header + daily list + category totals
 │   ├─ summary/      year table + spending by category chart
 │   ├─ transactions/ list, search, filter, add/edit
 │   ├─ categories/   CRUD, reorder, archive
 │   └─ settings/     starting balance, bank apps, export/backup
 └─ di/
```

## 3. Data model

```kotlin
enum class TxType { INCOME, EXPENSE }
enum class TxSource { NOTIFICATION, MANUAL }

@Entity
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TxType,
    val color: Int,
    val icon: String,
    val sortOrder: Int,
    val archived: Boolean = false,     // hide without losing history
)

@Entity(
    indices = [Index("timestamp"), Index("categoryId"), Index(value = ["dedupeKey"], unique = true)],
    foreignKeys = [ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.SET_NULL)]
)
data class Transaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Long,                 // always positive
    val type: TxType,                 // from +/- sign in notification
    val timestamp: Long,              // epoch millis
    val categoryId: Long?,            // null = UNMARKED
    val note: String?,                // transfer content / merchant
    val source: TxSource,
    val bankPackage: String?,         // e.g. com.vcb...
    val balanceAfter: Long?,          // "SD" parsed from notification, for reconciliation
    val excluded: Boolean = false,    // internal transfer between own accounts
    val dedupeKey: String?,           // hash(package + text + postTime/60s)
)

@Entity
data class RawNotification(          // keep raw text for re-parsing when a parser is fixed
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val title: String?,
    val text: String,
    val postTime: Long,
    val parsed: Boolean,
)

@Entity
data class CategoryRule(             // auto-categorize: "GRAB" -> Transportation
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val keyword: String,
    val categoryId: Long,
)
```

Settings (DataStore): `currency`, `initialBalance`, `initialBalanceDate`, `sourceAppLabel`
(default `"TPBank Mobile"`), `sourcePackage` (resolved from the label, default `com.tpb.mb.gprsandroid`).
One combined balance — no per-account split.

## 4. Capture service (low background usage)

```kotlin
@AndroidEntryPoint
class NotificationCaptureService : NotificationListenerService() {

    @Inject lateinit var parser: TpBankParser
    @Inject lateinit var repo: TransactionRepository
    @Inject lateinit var sourceConfig: SourceAppConfig   // holds sourcePackage in a @Volatile field
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // 1. Only TPBank Mobile. Every other app's notification returns here:
        //    one string compare, nothing read, nothing stored.
        if (sbn.packageName != sourceConfig.sourcePackage) return

        // 2. Only transaction notices. OTP / promo text from TPBank is dropped in memory, never stored.
        val text = sbn.fullText() ?: return
        if (!parser.canParse(text) || !text.contains("PS:", ignoreCase = true)) return

        scope.launch {
            val rawId = repo.saveRaw(sbn.packageName, text, sbn.postTime)
            parser.parse(text)?.let { repo.insertParsed(it, rawId, fallbackTime = sbn.postTime) }
        }
    }

    // cancel*, snooze*, PendingIntent.send: intentionally NOT used (see 4.2)

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
```

```xml
<service
    android:name=".capture.NotificationCaptureService"
    android:exported="false"
    android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
    <intent-filter>
        <action android:name="android.service.notification.NotificationListenerService" />
    </intent-filter>
    <!-- Ask the system not to deliver ongoing notifications (music, navigation, downloads).
         [Unverified] exact value format: the docs example uses names, the constant text says
         integers. Check on a real device in P1. -->
    <meta-data
        android:name="android.service.notification.disabled_filter_types"
        android:value="ongoing" />
</service>
```

Best practices:
- No wake locks, no foreground service, no WorkManager polling.
- Save raw text first, parse second → a broken parser never loses data.
- `requestRebind()` in Settings if the listener gets disconnected.
- Onboarding: open `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`, plus guide for
  OEM autostart / battery whitelist (Xiaomi, Oppo, Vivo, Samsung).

### 4.0 Source app config ("TPBank Mobile", changeable)

- Settings → "Source app" shows installed launcher apps by **name + icon**; default selection is the
  app named `TPBank Mobile`. The Play Store page for `com.tpb.mb.gprsandroid` has the title
  "TPBank Mobile".
- The name is stored for display; the **package name** is what the listener compares (a name can be
  duplicated or translated, a package cannot).
- The app list uses a `<queries>` launcher intent, not `QUERY_ALL_PACKAGES`:

```xml
<queries>
    <intent>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent>
</queries>
```

```kotlin
data class AppEntry(val label: String, val packageName: String)

fun launcherApps(pm: PackageManager): List<AppEntry> =
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }

fun findByLabel(apps: List<AppEntry>, label: String) =
    apps.firstOrNull { it.label.equals(label, ignoreCase = true) }
```

### 4.1 Check: "only wake when TPBank Mobile sends a notification"

| Question | Answer |
|---|---|
| Can the app tell Android "deliver only TPBank Mobile notifications to me"? | **No public API found for that.** The `NotificationListenerService` docs list type filters (ongoing / conversations / alerting / silent), not a package allowlist chosen by the app. The `NotificationListenerFilter` docs page returned 404, so I cannot fully confirm there is none. |
| What happens with other apps' notifications? | The system calls `onNotificationPosted` for them too. The code returns on the first line after one package-name compare. Nothing is read, logged or stored. |
| Battery impact | [Inference] Very low: no polling, no wake lock, no foreground service, no network; real work only for TPBank transaction notices. Based on how the API works, not measured. Measure in P1 via Settings → Battery → app usage after a few days. |
| Extra reduction | `disabled_filter_types="ongoing"` removes ongoing notifications (music, navigation, downloads) from delivery. |

### 4.2 Check: "the app does not touch the banking app except its notifications"

| Area | What the app does |
|---|---|
| Bank app data / storage / screen | Not accessible. Android app sandbox; the app has **no** Accessibility service, no screen capture, no overlay, no `QUERY_ALL_PACKAGES`, no storage permission. |
| Network | **No `INTERNET` permission** → nothing can leave the phone. |
| SMS | No SMS permission. |
| Notification actions | Never calls `cancelNotification`, `cancelNotifications`, `cancelAllNotifications`, `snoozeNotification`; never sends the notification's `contentIntent` or action `PendingIntent`s. The bank's notification stays as it is. Enforced by a build check (below). |
| Notification content | Only TPBank notices containing `PS:` are stored. OTPs and other TPBank messages are dropped in memory. Android 15 also stops untrusted listeners from reading unredacted content of notifications where an OTP is detected (Android 15 behavior changes page). |
| What the app *can* technically see | Android gives a notification listener access to **all** notifications. That is how the permission works; the app cannot narrow it. The protection is the code: the first line drops everything not from TPBank Mobile. |

Full permission list (manifest):

```xml
<!-- Only for the optional daily "N unmarked" reminder (Android 13+) -->
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<!-- Notification access is granted by the user in system settings, not declared here -->
```

Build check — fail the build if forbidden calls appear (detekt):

```yaml
# config/detekt.yml
style:
  ForbiddenMethodCall:
    active: true
    methods:
      - 'android.service.notification.NotificationListenerService.cancelNotification'
      - 'android.service.notification.NotificationListenerService.cancelNotifications'
      - 'android.service.notification.NotificationListenerService.cancelAllNotifications'
      - 'android.service.notification.NotificationListenerService.snoozeNotification'
      - 'android.app.PendingIntent.send'
```

Plus a test on the merged manifest that fails if any permission other than `POST_NOTIFICATIONS`
appears (catches a library silently adding `INTERNET`).

## 5. Parser (TPBank)

### 5.1 TPBank format (from your screenshots)

```
(TPBank): 08/12/26;08:55          <- bank tag + dd/MM/yy;HH:mm
TK: xxxx0582515                   <- account (masked)
PS:-53.000VND                     <- sign + amount, "." = thousands separator
SD: 6.xxx.016VND                  <- balance after
SD KHA DUNG: 6.xxx.016VND         <- available balance (ignored)
ND: <content>                     <- transfer content / merchant (may have leading spaces)
SO GD: 038V...                    <- bank reference number -> unique dedupe key
```

Design decisions from this format:
- **Filter by app first, then by content.** Package must be TPBank Mobile, text must contain
  `(TPBank)` and `PS:`.
- [Unverified] The push notification text from TPBank Mobile is assumed to match the in-app message
  in the screenshot. The P1 "Raw notifications" debug screen confirms this before the parser is trusted.
- **Time from the message** (`08/12/26;08:55`), not from the notification post time — correct even
  if the notification arrives late. Fallback: `sbn.postTime`.
- **Dedupe key = `TPBank:` + `SO GD`** → the same transaction from SMS + app push is stored once.
- **Account `TK`** is stored → multi-account support later costs nothing.
- **ND** feeds auto-categorize rules (e.g. `GRAB` → Transportation).

### 5.2 Parser code

```kotlin
data class ParsedTx(
    val bank: String,
    val account: String?,
    val amount: Long,
    val type: TxType,
    val timestamp: Long?,
    val note: String?,
    val balanceAfter: Long?,
    val reference: String?,
) {
    val dedupeKey get() = reference?.let { "$bank:$it" }
}

interface BankParser {
    /** Cheap check before running regexes. */
    fun canParse(text: String): Boolean
    fun parse(text: String): ParsedTx?
}

class TpBankParser(private val zone: ZoneId = ZoneId.systemDefault()) : BankParser {

    private val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val header  = Regex("""\(TPBank\):\s*(\d{2}/\d{2}/\d{2});\s*(\d{2}:\d{2})""", opts)
    private val account = Regex("""TK:\s*(\S+)""", opts)
    private val amount  = Regex("""PS:\s*([+-])\s*([\d.,]+)\s*VND""", opts)
    private val balance = Regex("""SD:\s*([\d.,]+)\s*VND""", opts)      // does not match "SD KHA DUNG:"
    private val content = Regex("""ND:\s*(.*?)\s*(?=SO GD:|$)""", opts)
    private val ref     = Regex("""SO GD:\s*(\S+)""", opts)
    private val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yy HH:mm")

    override fun canParse(text: String) = text.contains("(TPBank)", ignoreCase = true)

    override fun parse(text: String): ParsedTx? {
        val ps = amount.find(text) ?: return null          // no PS line -> not a transaction (OTP, promo...)
        val ts = header.find(text)?.let { m ->
            runCatching {
                LocalDateTime.parse("${m.groupValues[1]} ${m.groupValues[2]}", dateFmt)
                    .atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        return ParsedTx(
            bank = "TPBank",
            account = account.find(text)?.groupValues?.get(1),
            amount = ps.groupValues[2].digits() ?: return null,
            type = if (ps.groupValues[1] == "+") TxType.INCOME else TxType.EXPENSE,
            timestamp = ts,
            note = content.find(text)?.groupValues?.get(1)?.trim()?.ifEmpty { null },
            balanceAfter = balance.find(text)?.groupValues?.get(1)?.digits(),
            reference = ref.find(text)?.groupValues?.get(1),
        )
    }

    private fun String.digits() = filter(Char::isDigit).toLongOrNull()
}
```

Reading the text in the listener — messaging apps (SMS, Zalo) often use `MessagingStyle`, where the
full body is in `EXTRA_MESSAGES`, not `EXTRA_TEXT`:

```kotlin
fun StatusBarNotification.fullText(): String? {
    val e = notification.extras
    val messages = e.getParcelableArray(Notification.EXTRA_MESSAGES)
        ?.mapNotNull { (it as? Bundle)?.getCharSequence("text")?.toString() }
        ?.lastOrNull()
    return messages
        ?: e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        ?: e.getCharSequence(Notification.EXTRA_TEXT)?.toString()
}
```

### 5.3 Parser tests (regexes checked against these inputs)

```kotlin
class TpBankParserTest {
    private val p = TpBankParser(ZoneId.of("Asia/Ho_Chi_Minh"))

    @Test fun expense_qr() {
        val t = p.parse("""
            (TPBank): 08/12/26;08:55
            TK: xxxx0582515
            PS:-53.000VND
            SD: 6.460.016VND
            SD KHA DUNG: 6.460.016VND
            ND: Nguyen Van A chuyen tien QR
            SO GD: 038V000000000495
        """.trimIndent())!!
        assertEquals(53_000L, t.amount)
        assertEquals(TxType.EXPENSE, t.type)
        assertEquals(6_460_016L, t.balanceAfter)
        assertEquals("Nguyen Van A chuyen tien QR", t.note)
        assertEquals("TPBank:038V000000000495", t.dedupeKey)
    }

    @Test fun expense_ebanking_leading_spaces_in_nd() {
        val t = p.parse("(TPBank): 07/12/26;14:07\nTK: xxxx0582515\nPS:-147.824VND\n" +
            "SD: 6.513.016VND\nSD KHA DUNG: 6.513.016VND\nND:          TT QUA TPBANK EBANKINGHA NOIVN\nSO GD: 038VST000000FPL")!!
        assertEquals(147_824L, t.amount)
        assertEquals("TT QUA TPBANK EBANKINGHA NOIVN", t.note)
    }

    @Test fun income_single_line() {   // some apps join lines with spaces
        val t = p.parse("(TPBank): 07/12/26;14:07 TK: xxxx0582515 PS:+1.000.000VND SD: 7.513.016VND " +
            "SD KHA DUNG: 7.513.016VND ND: LUONG T12 SO GD: 038VST000000FPL")!!
        assertEquals(TxType.INCOME, t.type)
        assertEquals(1_000_000L, t.amount)
        assertEquals("LUONG T12", t.note)
    }

    @Test fun missing_optional_fields() {
        val t = p.parse("(TPBank): 07/12/26;14:07 TK: xxxx0582515 PS:-20.000VND SD: 1VND")!!
        assertNull(t.note); assertNull(t.reference)
    }

    @Test fun otp_is_ignored() {
        assertNull(p.parse("(TPBank): Ma OTP cua ban la 123456"))
    }
}
```

Note: these regexes were checked with Python against the same strings (same regex syntax as Kotlin
for these patterns). The Kotlin tests have not been run yet.

- Unit-test every parser with real (anonymized) notification strings.
- Add a **debug screen "Raw notifications"** in P1 to see the exact text Android delivers before
  trusting the parser.
- "Re-parse unparsed" button in Settings uses `RawNotification` table.
- Later option: user-defined regex parser in Settings, no app update needed.

## 6. Calculations (same as Excel)

```kotlin
data class MonthSummary(
    val opening: Long, val income: Long, val spending: Long,
) { val net get() = income - spending; val closing get() = opening + net }
```

```kotlin
@Dao
interface StatsDao {
    // income/spending per month. Unmarked (categoryId NULL) IS counted — balance is right
    // before you categorize. Only `excluded` rows (internal transfers) are left out.
    @Query("""
        SELECT strftime('%Y-%m', timestamp/1000, 'unixepoch', 'localtime') AS ym,
               SUM(CASE WHEN type='INCOME'  THEN amount ELSE 0 END) AS income,
               SUM(CASE WHEN type='EXPENSE' THEN amount ELSE 0 END) AS spending
        FROM `Transaction`
        WHERE excluded = 0 AND timestamp BETWEEN :from AND :to
        GROUP BY ym ORDER BY ym
    """)
    fun monthTotals(from: Long, to: Long): Flow<List<MonthTotalRow>>

    // spending by category (Summary A26:B45 / month row 40); unmarked shown as its own "Unmarked" row
    @Query("""
        SELECT c.id AS id, COALESCE(c.name, 'Unmarked') AS name, c.color AS color, SUM(t.amount) AS total
        FROM `Transaction` t LEFT JOIN Category c ON c.id = t.categoryId
        WHERE t.type='EXPENSE' AND t.excluded = 0 AND t.timestamp BETWEEN :from AND :to
        GROUP BY t.categoryId ORDER BY total DESC
    """)
    fun spendingByCategory(from: Long, to: Long): Flow<List<CategoryTotalRow>>

    // daily spending + extra (rows 9..39), running balance computed in Kotlin
    @Query("""
        SELECT strftime('%d', timestamp/1000, 'unixepoch', 'localtime') AS day,
               SUM(CASE WHEN type='INCOME'  THEN amount ELSE 0 END) AS income,
               SUM(CASE WHEN type='EXPENSE' THEN amount ELSE 0 END) AS spending
        FROM `Transaction`
        WHERE excluded = 0 AND timestamp BETWEEN :from AND :to
        GROUP BY day ORDER BY day
    """)
    fun daily(from: Long, to: Long): Flow<List<DailyRow>>
}
```

```kotlin
class BalanceCalculator {
    /** Opening balance chains month to month from the starting balance (Excel D4 -> prev P4). */
    fun chain(startingBalance: Long, months: List<MonthTotalRow>): List<MonthSummary> {
        var opening = startingBalance
        return months.map { m ->
            MonthSummary(opening, m.income, m.spending).also { opening = it.closing }
        }
    }

    /** Excel column V. */
    fun runningBalance(opening: Long, days: List<DailyRow>): List<Pair<DailyRow, Long>> {
        var bal = opening
        return days.map { d -> bal += d.income - d.spending; d to bal }
    }
}
```

Differences from Excel (intentional):
- Starts fresh: first month's opening = **initial balance** you set in Settings (with its date);
  transactions before that date are ignored.
- Unmarked transactions count in income/spending/balance immediately; they appear as "Unmarked"
  in the category breakdown until you assign a category.
- Opening balance chains across years (Excel resets to `Summary!B5` each workbook).
- Reconciliation: if the last TPBank notice's `SD` ≠ app balance, show the difference and offer
  "Add adjustment transaction".
- "Monthly income" is just an income category, not a special cell — same result in `G4`.
- Gas-column double count bug is not copied.

## 7. Screens

| Screen | Content |
|---|---|
| Home | Balance, this month income / spending / net, recent transactions, Add button. Tap a row → edit. |
| Add / Edit | Type (spending / income), amount, category chips, date + time, note, "own transfer (not counted)". Delete with confirm. |
| Month | Header cards = Excel row 4 (Opening, Income, Spending, Net, Remaining). Daily list with running balance. Category breakdown. Month picker. |
| Summary (year) | 12-month table (= Summary A9:F23), annual totals, spending by category. |
| Transactions | All transactions, search by note, filter by category / type / month. |
| Categories | Add / rename / color / reorder / archive. |
| Settings | Initial balance + date, categories, export CSV/XLSX, backup/restore (JSON via SAF). |

## 8. Phases

| # | Scope | Status |
|---|---|---|
| P0 | Project setup, Room, seed categories from Excel, settings | Done |
| M1 | Manual add / edit / delete, home with balance + this month | Done (v0.2.0) |
| M2 | Month + Year (Summary) screens, numbers match Excel (`BalanceCalculator`) | Done (v0.3.0) |
| M2b | Backup / restore JSON via system file picker (Google Drive), auto backup; stable signing key; DB migration 1→2 | Done (v0.3.0) |
| M2c | Day view + month calendar, update check (GitHub Releases), CI + release workflow | Done (v0.4.0) |
| M3 | Categories CRUD + monthly budgets, History tab (search / filter), repeating transactions; DB migration 2→3, backup v2 | Done (v0.5.0) |
| M4 | Optional daily reminder (inexact daily alarm, POST_NOTIFICATIONS + RECEIVE_BOOT_COMPLETED) | Done (v0.5.0) |
| M5 | Export XLSX in the template layout (formulas) + CSV | Done (v0.5.0) |

Test plan: `BalanceCalculator` unit tests with the Excel cases, Room DAO tests (in-memory DB).

## 9. Decisions

| # | Topic | Decision |
|---|---|---|
| 1 | Banks | TPBank only; income uses `PS:+` |
| 2 | Unmarked | Counted in balance before categorizing |
| 3 | Start | Fresh; user sets initial balance (+ date) in Settings / onboarding |
| 4 | Distribution | Direct APK install (no Play Store review) |
| 5 | Source | Manual entry (notification capture removed: blocked by Play Protect for sideloaded apps) |
| 6 | Accounts | One combined balance |
| 7 | Permissions | INTERNET for the update check (GitHub only); POST_NOTIFICATIONS + RECEIVE_BOOT_COMPLETED for the optional daily reminder (v0.5). Build fails if a notification listener, SMS, accessibility, other permission or network use elsewhere is added |
