package app.vsmobile.status

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/** Intents that help the user repair the Anki connection. */
class FixIt(private val context: Context) {
    fun isInstalled(pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun openAnkiConnect(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(ANKICONNECT_PACKAGE) ?: return false
        return launch(intent)
    }

    fun batteryOptimisationForSelf() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        if (!launch(direct)) launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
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
        const val ANKIDROID_PACKAGE = "com.ichi2.anki"
    }
}
