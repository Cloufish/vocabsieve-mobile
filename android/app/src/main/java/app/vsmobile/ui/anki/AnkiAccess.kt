package app.vsmobile.ui.anki

import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import app.vsmobile.anki.ANKIDROID_PERMISSION
import app.vsmobile.status.FixIt

private const val NO_DIALOG_MS = 500L

/**
 * Returns a function that asks Android for access to AnkiDroid. After a second refusal Android answers at once and
 * shows nothing; the app's page in the system settings, the only place left to allow it, opens then.
 */
@Composable
fun rememberAnkiDroidAccess(onResult: (granted: Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val latest by rememberUpdatedState(onResult)
    var askedAt by remember { mutableLongStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val noDialog = SystemClock.elapsedRealtime() - askedAt < NO_DIALOG_MS
        val refusedForGood = activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, ANKIDROID_PERMISSION)
        if (!granted && noDialog && refusedForGood) FixIt(context).appDetails(context.packageName)
        latest(granted)
    }
    return remember(launcher) {
        {
            askedAt = SystemClock.elapsedRealtime()
            launcher.launch(ANKIDROID_PERMISSION)
        }
    }
}

/** Shown once, before Android's own question, so that question doesn't come out of nowhere. */
@Composable
fun AnkiAccessDialog(onAllow: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Connect to AnkiDroid") },
        text = {
            Text(
                "VocabSieve now adds your notes to AnkiDroid directly. AnkiConnect Android is no longer needed.\n\n" +
                    "Android will ask whether VocabSieve may access AnkiDroid. Until you allow it, new notes wait in VocabSieve.",
            )
        },
        confirmButton = { TextButton(onClick = onAllow) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Not now") } },
    )
}
