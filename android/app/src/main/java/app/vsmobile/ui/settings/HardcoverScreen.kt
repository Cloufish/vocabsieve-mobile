package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.toggleable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.vsmobile.hardcover.HARDCOVER_SCOPES
import app.vsmobile.hardcover.HARDCOVER_TOKEN_PAGE
import app.vsmobile.hardcover.HardcoverException
import app.vsmobile.settings.HardcoverSettings
import app.vsmobile.ui.hardcover.openUrl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Settings → Hardcover: the user's API token, and a check that it works. */
@Composable
fun HardcoverScreen(
    settings: HardcoverSettings,
    /** Whose token the saved one is; throws [HardcoverException] when it doesn't work. */
    check: suspend () -> String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf<String?>(null) }
    var show by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(settings) { if (token == null) token = settings.token.first() }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "With your Hardcover token, the library shows each book's rating and your reading goal, and what Hardcover knows " +
                "about a book (series, length, genres). Books you start go on Currently Reading with how far you are, finished " +
                "ones are marked Read, and you can rate and review them. Discover lists popular books in your language.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = token.orEmpty(),
            onValueChange = { token = it; result = null; scope.launch { settings.setToken(it) } },
            label = { Text("Hardcover API token") },
            supportingText = { Text("Get a token opens Hardcover's form with the needed permissions ticked: create the token, then paste it here") },
            singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") } },
            modifier = Modifier.fillMaxWidth().testTag("hardcover-token"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { openUrl(context, HARDCOVER_TOKEN_PAGE) }) { Text("Get a token") }
            OutlinedButton(
                enabled = !checking,
                onClick = {
                    checking = true
                    result = "Checking\u2026"
                    scope.launch {
                        result = try {
                            "Works: signed in as ${check()}"
                        } catch (e: HardcoverException) {
                            e.message
                        }
                        checking = false
                    }
                },
            ) { Text("Check") }
        }
        result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text("Permissions the token needs", style = MaterialTheme.typography.titleSmall)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HARDCOVER_SCOPES.forEach { (scope, use) ->
                Column {
                    Text(scope, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                    Text(use, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(
            "Without one of them, only what it is for stops working, and the app says which permission is missing.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val wantToRead by settings.wantToRead.collectAsStateWithLifecycle(false)
        val pause by settings.pause.collectAsStateWithLifecycle(true)
        ShelfSwitch(
            "Put books I haven't started on Want to Read",
            "Every book in the library you haven't started goes on your Want to Read shelf on Hardcover.",
            wantToRead, "hardcover-want-to-read",
        ) { scope.launch { settings.setWantToRead(it) } }
        ShelfSwitch(
            "Pause books left alone for 30 days",
            "A started book you haven't opened for 30 days moves to Paused on Hardcover, and back to Currently Reading when you go on.",
            pause, "hardcover-pause",
        ) { scope.launch { settings.setPause(it) } }
        Text(
            "Books you finish are marked Read on Hardcover on the day you finished them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "To find each book, its title, author and ISBN are sent to Hardcover. Leave the token empty to turn this off. " +
                "When Hardcover refuses the token, get a new one there.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ShelfSwitch(title: String, detail: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = null)
    }
}
