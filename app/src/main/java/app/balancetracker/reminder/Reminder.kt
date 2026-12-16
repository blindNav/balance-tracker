package app.balancetracker.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.balancetracker.R
import app.balancetracker.appContainer
import app.balancetracker.data.AppSettings
import app.balancetracker.ui.Languages
import app.balancetracker.ui.MainActivity
import app.balancetracker.ui.formatVnd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Optional daily reminder. One inexact alarm per day (no exact-alarm permission, battery friendly),
 * allowed to fire in Doze, re-armed after it fires, after reboot, app update, time or time zone
 * change, and when the app comes to the foreground in another time zone.
 * The only place that uses PendingIntent (enforced by SourceGuardTest).
 */
object Reminder {
    private const val CHANNEL = "daily_reminder"
    private const val NOTIFICATION_ID = 1
    private const val TAG = "Reminder"

    /** goAsync() work must finish well inside the system's ~10 s broadcast limit. */
    private const val ASYNC_TIMEOUT_MS = 8_000L

    /** Next time to fire: today at [minutes] if still ahead, else tomorrow. */
    fun nextTrigger(now: ZonedDateTime, minutes: Int): ZonedDateTime {
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(now.zone)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /** Zone the armed alarm was computed in (this process); null = not armed by this process yet. */
    @Volatile private var armedZone: ZoneId? = null

    /** Arms or cancels the alarm to match [s]. */
    fun schedule(context: Context, s: AppSettings) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(context)
        am.cancel(pi)
        val zone = ZoneId.systemDefault()
        armedZone = zone
        if (!s.reminderEnabled) return
        val at = nextTrigger(ZonedDateTime.now(zone), s.reminderMinutes).toInstant().toEpochMilli()
        // Inexact like setWindow, but not held back until the phone leaves Doze (idle in the evening).
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /**
     * App back in the foreground: re-arm only if the time zone changed since the alarm was armed.
     * Re-arming every time could drop today's reminder when Doze delayed it past its hour.
     */
    fun rescheduleIfZoneChanged(context: Context, s: AppSettings) {
        if (armedZone != ZoneId.systemDefault()) schedule(context, s)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    internal suspend fun fire(context: Context) {
        val c = context.appContainer
        val s = c.settingsStore.settings.first()
        schedule(context, s) // tomorrow's alarm first, whatever happens below
        if (!s.reminderEnabled || !canNotify(context)) return
        val zone = ZoneId.systemDefault()
        val d = LocalDate.now()
        val totals = c.db.txnDao().observeTotals(
            d.atStartOfDay(zone).toInstant().toEpochMilli(),
            d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        ).first()
        val any = totals.expense > 0 || totals.income > 0
        if (s.reminderOnlyIfEmpty && any) return

        val text = Languages.localized(context, s.language) // the app language, not only the phone's
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL, text.getString(R.string.reminder_channel_name), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = text.getString(R.string.reminder_channel_description)
            },
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = if (any) text.getString(R.string.reminder_text_some, formatVnd(totals.expense)) else text.getString(R.string.reminder_text_none)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(text.getString(R.string.app_name))
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
            // permission revoked between the check and here
        }
    }

    /** Runs [block] off the main thread; a failure is logged, never a crash from a background broadcast. */
    internal fun async(receiver: BroadcastReceiver, block: suspend () -> Unit) {
        val pending = receiver.goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(ASYNC_TIMEOUT_MS) { block() }
            } catch (e: Exception) {
                Log.w(TAG, "Reminder work failed", e)
            } finally {
                pending.finish()
            }
        }
    }

}

/** The daily alarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminder.async(this) { Reminder.fire(context) }
    }
}

/**
 * Alarms are cleared on reboot and app update: arm again. After a time or time zone change the
 * armed alarm points at the old hour: arm again for the new local time.
 */
class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        Reminder.async(this) { Reminder.schedule(context, context.appContainer.settingsStore.settings.first()) }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
