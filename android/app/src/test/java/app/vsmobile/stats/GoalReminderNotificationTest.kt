package app.vsmobile.stats

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoalReminderNotificationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Test fun postsWhenAllowed() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        postGoalReminder(app, "12 of 30 min listened today \u2014 18 min to go")
        val n = shadowOf(notifications).getNotification(GoalReminderReceiver.NOTIFICATION_ID)
        assertNotNull(n)
        assertEquals("12 of 30 min listened today \u2014 18 min to go", shadowOf(n).contentText)
    }

    @Test fun silentWithoutPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        postGoalReminder(app, "x")
        assertNull(shadowOf(notifications).getNotification(GoalReminderReceiver.NOTIFICATION_ID))
    }

    @Test fun schedulesAndClearsTheAlarm() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        GoalReminderScheduler.schedule(app, 20)
        assertNotNull(alarms.nextScheduledAlarm)
        GoalReminderScheduler.schedule(app, -1)
        assertNull(alarms.nextScheduledAlarm)
    }
}
