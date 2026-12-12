package app.vsmobile.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/** Human-readable label for a tree URI. */
fun rootLabel(root: String): String = Uri.decode(root).substringAfterLast(':')

/**
 * Returns a launcher that picks a library folder (read-only) and persists the permission.
 * [onPicked] gets the new URI; [onError] gets a message if the grant could not be persisted.
 */
@Composable
fun rememberRootPicker(onPicked: (String) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val pick = rememberUpdatedState(onPicked)
    val fail = rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                pick.value(uri.toString())
            } catch (e: SecurityException) {
                fail.value("Couldn't keep access to that folder. Try another location.")
            }
        }
    }
    return { launcher.launch(null) }
}
