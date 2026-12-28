package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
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
            "With your Hardcover token, the library shows each book's rating on Hardcover, books you start go on your " +
                "Currently Reading shelf with how far you are, and you can rate a book when you finish it.",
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
        Text(
            "To find each book, its title, author and ISBN are sent to Hardcover. Leave the token empty to turn this off. " +
                "When Hardcover refuses the token, get a new one there.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
