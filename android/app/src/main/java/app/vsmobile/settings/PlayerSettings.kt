package app.vsmobile.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class PlayerPrefs(
    val libraryRoots: List<String>,
    val skipSeconds: Int = 15,
    val defaultSpeed: Float = 1.0f,
    val autoPauseOnTap: Boolean = true,
    /** Play on when the word lookup that paused the book is closed or its card added. */
    val resumeAfterLookup: Boolean = true,
    /** On closing a lookup opened while the book played, go back to the start of the tapped word's line. */
    val rewindAfterLookup: Boolean = true,
    /** Seconds after a manual scroll of the transcript before it follows playback again; 0 waits for a tap on "Follow". */
    val followAfterSeconds: Int = 5,
    /** The player shows the transcript; off, it shows the book's cover instead. */
    val showTranscript: Boolean = true,
    /** Name of the [app.vsmobile.ui.player.TimeShown] to the right of the progress bar. */
    val timeShown: String = "CHAPTER_LENGTH",
    /** Look up a cover online (folder name only is sent) when a book has no folder image or embedded picture. */
    val downloadCovers: Boolean = true,
    /** Name of the [app.vsmobile.ui.theme.ReaderFont] the transcript is drawn in. */
    val readerFont: String = "DEFAULT",
    /** Go back a few seconds when playback resumes after a pause, more the longer the pause. */
    val rewindOnResume: Boolean = true,
    /** Shorten long silences in the narration while playing (cards still use the full audio). */
    val skipSilence: Boolean = false,
    /** Minutes to listen each day, shown against "Listened today"; 0 is no goal. Per profile. */
    val dailyGoalMinutes: Int = 0,
    /** Hour (0–23) of the evening notification when the daily goal isn't reached yet; -1 is off. */
    val goalReminderHour: Int = -1,
    /** The active profile's address that gets a POST once a day when the goal is reached (an n8n Webhook node, say); blank is off. */
    val goalWebhookUrl: String = "",
)

class PlayerSettings(private val dataStore: DataStore<Preferences>) {
    /** Per profile ([id] is the active profile of the snapshot; null in legacy mode): newline-separated tree URIs. */
    private fun rootsKey(id: String?) = stringPreferencesKey(profileKey(id, "library_roots"))
    private val skipKey = intPreferencesKey("skip_seconds")
    private val speedKey = floatPreferencesKey("default_speed")
    private val autoPauseKey = booleanPreferencesKey("auto_pause_on_tap")
    private val resumeAfterLookupKey = booleanPreferencesKey("resume_after_lookup")
    private val rewindAfterLookupKey = booleanPreferencesKey("rewind_after_lookup")
    private val followAfterKey = intPreferencesKey("follow_after_seconds")
    private val showTranscriptKey = booleanPreferencesKey("show_transcript")
    private val timeShownKey = stringPreferencesKey("time_shown")
    private val rewindOnResumeKey = booleanPreferencesKey("rewind_on_resume")
    private val skipSilenceKey = booleanPreferencesKey("skip_silence")
    /** The shared goal of versions before goals were per profile: a profile that never set its own still uses it. */
    private val legacyDailyGoalKey = intPreferencesKey("daily_goal_minutes")
    private fun dailyGoalKey(id: String?) = intPreferencesKey(profileKey(id, "daily_goal_minutes"))
    private val goalReminderKey = intPreferencesKey("goal_reminder_hour")
    /** Per profile, like the library folders: each profile can notify its own workflow. */
    private fun goalWebhookKey(id: String?) = stringPreferencesKey(profileKey(id, "goal_webhook_url"))
    private val downloadCoversKey = booleanPreferencesKey("download_covers")
    private val readerFontKey = stringPreferencesKey("reader_font")

    val prefs: Flow<PlayerPrefs> = dataStore.data.map { p ->
        PlayerPrefs(
            libraryRoots = p[rootsKey(activeId(p))].toRoots(),
            skipSeconds = p[skipKey] ?: 15,
            defaultSpeed = p[speedKey] ?: 1.0f,
            autoPauseOnTap = p[autoPauseKey] ?: true,
            resumeAfterLookup = p[resumeAfterLookupKey] ?: true,
            rewindAfterLookup = p[rewindAfterLookupKey] ?: true,
            followAfterSeconds = p[followAfterKey] ?: 5,
            showTranscript = p[showTranscriptKey] ?: true,
            timeShown = p[timeShownKey] ?: "CHAPTER_LENGTH",
            rewindOnResume = p[rewindOnResumeKey] ?: true,
            skipSilence = p[skipSilenceKey] ?: false,
            dailyGoalMinutes = p[dailyGoalKey(activeId(p))] ?: p[legacyDailyGoalKey] ?: 0,
            goalReminderHour = p[goalReminderKey] ?: -1,
            goalWebhookUrl = p[goalWebhookKey(activeId(p))] ?: "",
            downloadCovers = p[downloadCoversKey] ?: true,
            readerFont = p[readerFontKey] ?: "DEFAULT",
        )
    }

    suspend fun addRoot(uri: String) {
        dataStore.edit { p ->
            val key = rootsKey(activeId(p))
            val roots = p[key].toRoots()
            if (uri !in roots) p[key] = (roots + uri).joinToString("\n")
        }
    }

    suspend fun removeRoot(uri: String) {
        dataStore.edit { p ->
            val key = rootsKey(activeId(p))
            p[key] = p[key].toRoots().filter { it != uri }.joinToString("\n")
        }
    }

    /** Swap [old] for [new] in place (new is dropped if already present). */
    suspend fun replaceRoot(old: String, new: String) {
        dataStore.edit { p ->
            val key = rootsKey(activeId(p))
            val roots = p[key].toRoots()
            val swapped = if (old in roots) roots.map { if (it == old) new else it } else roots + new
            p[key] = swapped.distinct().joinToString("\n")
        }
    }

    suspend fun setSkipSeconds(s: Int) { dataStore.edit { it[skipKey] = s.coerceIn(5, 60) } }
    suspend fun setDefaultSpeed(x: Float) { dataStore.edit { it[speedKey] = x.coerceIn(0.5f, 3.0f) } }
    suspend fun setAutoPause(b: Boolean) { dataStore.edit { it[autoPauseKey] = b } }
    suspend fun setResumeAfterLookup(b: Boolean) { dataStore.edit { it[resumeAfterLookupKey] = b } }
    suspend fun setRewindAfterLookup(b: Boolean) { dataStore.edit { it[rewindAfterLookupKey] = b } }
    suspend fun setFollowAfterSeconds(s: Int) { dataStore.edit { it[followAfterKey] = s.coerceIn(0, 60) } }
    suspend fun setShowTranscript(b: Boolean) { dataStore.edit { it[showTranscriptKey] = b } }
    suspend fun setTimeShown(name: String) { dataStore.edit { it[timeShownKey] = name } }

    /** How far [bookId]'s transcript is moved against the audio, in ms (see [app.vsmobile.transcript.shiftCues]). */
    fun cueOffsetMs(bookId: String): Flow<Long> = dataStore.data.map { it[cueOffsetKey(bookId)] ?: 0L }
    suspend fun setCueOffsetMs(bookId: String, ms: Long) {
        val v = ms.coerceIn(-app.vsmobile.transcript.MAX_CUE_SHIFT_MS, app.vsmobile.transcript.MAX_CUE_SHIFT_MS)
        dataStore.edit { if (v == 0L) it.remove(cueOffsetKey(bookId)) else it[cueOffsetKey(bookId)] = v }
    }
    private fun cueOffsetKey(bookId: String) = longPreferencesKey("cue_offset_$bookId")
    suspend fun setRewindOnResume(b: Boolean) { dataStore.edit { it[rewindOnResumeKey] = b } }
    suspend fun setSkipSilence(b: Boolean) { dataStore.edit { it[skipSilenceKey] = b } }
    suspend fun setDailyGoalMinutes(m: Int) { dataStore.edit { p -> p[dailyGoalKey(activeId(p))] = m.coerceIn(0, 600) } }
    suspend fun setGoalReminderHour(h: Int) { dataStore.edit { it[goalReminderKey] = if (h in 0..23) h else -1 } }
    suspend fun setGoalWebhookUrl(url: String) { dataStore.edit { p -> p[goalWebhookKey(activeId(p))] = url.trim() } }
    suspend fun setDownloadCovers(b: Boolean) { dataStore.edit { it[downloadCoversKey] = b } }
    suspend fun setReaderFont(name: String) { dataStore.edit { it[readerFontKey] = name } }

    private fun String?.toRoots(): List<String> = this?.split("\n")?.filter { it.isNotEmpty() } ?: emptyList()
}
