package app.vsmobile.status

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import app.vsmobile.anki.ANKIDROID_PACKAGE

/** Intents that help the user repair the Anki connection. */
class FixIt(private val context: Context) {
    fun isInstalled(pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun openAnkiConnect(): Boolean = open(ANKICONNECT_PACKAGE)

    fun openAnkiDroid(): Boolean = open(ANKIDROID_PACKAGE)

    /** Opens AnkiDroid's page in the app store, or on the web when there is no store. */
    fun getAnkiDroid(): Boolean =
        launch(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$ANKIDROID_PACKAGE"))) ||
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$ANKIDROID_PACKAGE")))

    private fun open(pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return launch(intent)
    }

    /**
     * Opens Android's list of battery-optimised apps, where the user picks this one; without such a list, the app's own
     * page. Google Play doesn't allow asking for the exemption directly.
     */
    fun batteryOptimisationForSelf() {
        if (!launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) appDetails(context.packageName)
    }

    fun appDetails(pkg: String): Boolean {
        if (!isInstalled(pkg)) return false
        return launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
    }

    private fun launch(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    companion object {
        const val ANKICONNECT_PACKAGE = "com.kamwithk.ankiconnectandroid"
    }
}
