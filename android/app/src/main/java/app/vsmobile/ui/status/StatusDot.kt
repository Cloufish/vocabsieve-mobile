package app.vsmobile.ui.status

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.vsmobile.status.Conn

val StatusGreen = Color(0xFF2E7D32)
val StatusRed = Color(0xFFC62828)
val StatusGrey = Color(0xFF9E9E9E)
val StatusAmber = Color(0xFFF9A825)

fun connColor(conn: Conn, hasConfigIssues: Boolean = false): Color = when (conn) {
    Conn.CONNECTED -> if (hasConfigIssues) StatusAmber else StatusGreen
    Conn.UNREACHABLE, Conn.ERROR -> StatusRed
    Conn.UNKNOWN, Conn.DISABLED -> StatusGrey
}

fun connWord(conn: Conn): String = when (conn) {
    Conn.CONNECTED -> "Connected"
    Conn.UNREACHABLE -> "Unreachable"
    Conn.ERROR -> "Error"
    Conn.UNKNOWN -> "Checking"
    Conn.DISABLED -> "Disabled"
}

@Composable
fun StatusDot(conn: Conn, hasConfigIssues: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // 48 dp touch target around the 12 dp dot.
    Box(
        modifier
            .size(48.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Anki status: ${connWord(conn)}" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(connColor(conn, hasConfigIssues)))
    }
}
