package com.recthor.torchplayer.core.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.recthor.torchplayer.MainActivity
import com.recthor.torchplayer.R
import com.recthor.torchplayer.core.settings.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Reminders that fired (or were tapped) while the app is running; the UI offers to tune in. */
object ReminderBus {
    private val mutableDue = MutableStateFlow<ProgramReminder?>(null)
    val due: StateFlow<ProgramReminder?> = mutableDue.asStateFlow()
    fun post(reminder: ProgramReminder) { mutableDue.value = reminder }
    fun consume() { mutableDue.value = null }
}

/** Sets one alarm per reminder, [leadMinutes] before the program starts. */
class ReminderScheduler(private val context: Context, private val store: ReminderStore) {
    private val alarms get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun schedule(reminder: ProgramReminder, leadMinutes: Int, nowMs: Long = System.currentTimeMillis()) {
        val trigger = (reminder.startMs - leadMinutes * 60_000L).coerceAtLeast(nowMs + 1_000L)
        // A one minute window needs no exact-alarm permission and is precise enough for TV.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, trigger, WINDOW_MS, pendingIntent(reminder))
    }

    fun cancel(reminder: ProgramReminder) = alarms.cancel(pendingIntent(reminder))

    /** Alarms do not survive a reboot or an app update: put them back on start. */
    fun rescheduleAll(leadMinutes: Int, nowMs: Long = System.currentTimeMillis()) {
        store.prune(nowMs)
        store.reminders.value.filter { it.startMs > nowMs }.forEach { schedule(it, leadMinutes, nowMs) }
    }

    private fun pendingIntent(reminder: ProgramReminder): PendingIntent = PendingIntent.getBroadcast(
        context,
        reminder.requestCode,
        Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_KEY, reminder.key),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val EXTRA_KEY = "reminder_key"
        const val CHANNEL_ID = "program_reminders"
        private const val WINDOW_MS = 60_000L

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, AppLanguage.wrap(context).getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(ReminderScheduler.EXTRA_KEY) ?: return
        val container = (context.applicationContext as? com.recthor.torchplayer.TorchPlayerApplication)?.appContainer ?: return
        val reminder = container.reminderStore.find(key) ?: return
        ReminderBus.post(reminder)
        ReminderScheduler.ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            reminder.requestCode,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(ReminderScheduler.EXTRA_KEY, key),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(reminder.title)
            .setContentText(AppLanguage.wrap(context).getString(R.string.reminder_starting, reminder.channelName))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(reminder.requestCode, notification) }
    }
}
