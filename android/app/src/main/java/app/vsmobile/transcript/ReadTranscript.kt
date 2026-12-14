package app.vsmobile.transcript

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The cues of the .srt at [uri]; null when it can't be opened or isn't a transcript (logged). */
suspend fun readTranscript(resolver: ContentResolver, uri: String): List<Cue>? = withContext(Dispatchers.IO) {
    try {
        val bytes = resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
        if (bytes == null) {
            Log.w("ReadTranscript", "Could not open transcript $uri")
            return@withContext null
        }
        when (val r = parseSrt(bytes)) {
            is SrtResult.Parsed -> r.cues
            SrtResult.Unreadable -> {
                Log.w("ReadTranscript", "Transcript $uri has no readable cues")
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("ReadTranscript", "Could not read transcript $uri", e)
        null
    }
}
