package app.vsmobile.stats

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
import app.vsmobile.MainActivity
import app.vsmobile.R
import app.vsmobile.VsApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/** Hours offered for the evening reminder. */
val REMINDER_HOURS = listOf(18, 19, 20, 21, 22)

/** The next time [hour]:00 comes round after [now]: today if still ahead, else tomorrow. */
fun nextReminderAt(now: ZonedDateTime, hour: Int): ZonedDateTime {
    val today = now.toLocalDate().atTime(hour, 0).atZone(now.zone)
    return if (today.isAfter(now)) today else today.plusDays(1)
}

/** "12 of 30 min listened today — 18 min to go"; null when there is no goal or it is reached. */
fun reminderText(listenedMs: Long, goalMinutes: Int): String? {
    if (goalMinutes <= 0) return null
    val listened = (listenedMs / 60_000).toInt()
    if (listened >= goalMinutes) return null
    return "$listened of $goalMinutes min listened today \u2014 ${goalMinutes - listened} min to go"
}

/** Sets or clears the daily alarm; inexact, so it needs no exact-alarm permission. */
object GoalReminderScheduler {
    fun schedule(context: Context, hour: Int) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, GoalReminderReceiver::class.java).setAction(ACTION_REMIND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.cancel(pending)
        if (hour !in 0..23) return
        val at = nextReminderAt(ZonedDateTime.now(), hour).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    const val ACTION_REMIND = "app.vsmobile.GOAL_REMINDER"
}

/** Fires at the reminder hour (and after a reboot, to set the alarm again). */
class GoalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as VsApp).container
        val done = goAsync()
        container.appScope.launch {
            try {
                val prefs = container.playerSettings.prefs.first()
                if (intent.action == GoalReminderScheduler.ACTION_REMIND) {
                    reminderText(container.listeningStats.todayMs.first(), prefs.dailyGoalMinutes)?.let { postGoalReminder(context, it) }
                }
                GoalReminderScheduler.schedule(context, prefs.goalReminderHour)
            } finally {
                done.finish()
            }
        }
    }

    internal companion object {
        const val CHANNEL = "goal_reminder"
        const val NOTIFICATION_ID = 4201
    }
}

/** Posts the reminder, unless notifications aren't allowed. */
internal fun postGoalReminder(context: Context, text: String, title: String = "Daily listening goal") {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(NotificationChannel(GoalReminderReceiver.CHANNEL, "Listening goal", NotificationManager.IMPORTANCE_DEFAULT))
    val open = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(context, GoalReminderReceiver.CHANNEL)
        .setSmallIcon(R.drawable.ic_launcher_monochrome)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    NotificationManagerCompat.from(context).notify(GoalReminderReceiver.NOTIFICATION_ID, n)
}
