package app.vsmobile.status

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class FixItTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    /** Google Play bans asking for the exemption directly; the settings list needs no permission. */
    @Test fun batteryButtonOpensTheSettingsListInsteadOfAskingForTheExemption() {
        FixIt(app).batteryOptimisationForSelf()
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, shadowOf(app).nextStartedActivity.action)
    }

    @Test fun batteryButtonOpensTheAppsOwnPageWhenThereIsNoSuchList() {
        shadowOf(app).checkActivities(true) // now only declared activities start
        val details = android.content.ComponentName("settings", "Details")
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(details)
            addIntentFilterForActivity(details, android.content.IntentFilter(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { addDataScheme("package"); addCategory(android.content.Intent.CATEGORY_DEFAULT) })
        }
        FixIt(app).batteryOptimisationForSelf()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, started.action)
        assertEquals("package:${app.packageName}", started.dataString)
    }

    @Test fun theAppDoesNotRequestTheExemptionPermission() {
        val requested = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS in requested)
    }
}
