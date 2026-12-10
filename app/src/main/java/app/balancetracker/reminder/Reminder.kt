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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.balancetracker.R
import app.balancetracker.appContainer
import app.balancetracker.data.AppSettings
import app.balancetracker.ui.MainActivity
import app.balancetracker.ui.formatVnd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Optional daily reminder. One inexact alarm per day (no exact-alarm permission, battery friendly),
 * re-armed after it fires, after reboot and after an app update.
 * The only place that uses PendingIntent (enforced by SourceGuardTest).
 */
object Reminder {
    private const val CHANNEL = "daily_reminder"
    private const val NOTIFICATION_ID = 1
    private const val WINDOW_MS = 15 * 60 * 1000L

    /** Next time to fire: today at [minutes] if still ahead, else tomorrow. */
    fun nextTrigger(now: ZonedDateTime, minutes: Int): ZonedDateTime {
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(now.zone)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /** Arms or cancels the alarm to match [s]. */
    fun schedule(context: Context, s: AppSettings) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(context)
        am.cancel(pi)
        if (!s.reminderEnabled) return
        val at = nextTrigger(ZonedDateTime.now(ZoneId.systemDefault()), s.reminderMinutes).toInstant().toEpochMilli()
        am.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, pi)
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

        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Reminds you to enter today's spending"
            },
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (any) "Today so far: spent ${formatVnd(totals.expense)}. Anything else?" else "Nothing entered today yet. Tap to add your spending."
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Balance Tracker")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
            // permission revoked between the check and here
        }
    }

    internal fun async(receiver: BroadcastReceiver, block: suspend () -> Unit) {
        val pending = receiver.goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { block() } finally { pending.finish() }
        }
    }

}

/** The daily alarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminder.async(this) { Reminder.fire(context) }
    }
}

/** Alarms are cleared on reboot and app update: arm again. */
class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Reminder.async(this) { Reminder.schedule(context, context.appContainer.settingsStore.settings.first()) }
    }
}
