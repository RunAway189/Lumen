package dev.odinportal.lumen.home.media

import androidx.compose.ui.graphics.ImageBitmap
import dev.odinportal.lumen.core.session.PlaySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A screenshot or a screen recording in Android's media store. */
data class CaptureFile(val uri: String, val takenAt: Long, val isVideo: Boolean, val durationMillis: Long = 0L)

/** A capture and the game it shows: the one Lumen had running when it was taken. */
data class Capture(val file: CaptureFile, val gameId: String?, val game: String) {
    val uri: String get() = file.uri
    val takenAt: Long get() = file.takenAt
    val isVideo: Boolean get() = file.isVideo
}

/** The device's screenshots and screen recordings (Android's photos and videos permission). */
interface CaptureStore {
    fun hasAccess(): Boolean

    /** Asks Android for the photos and videos; [onResult] says whether they were allowed. False when it couldn't ask. */
    fun requestAccess(onResult: (Boolean) -> Unit): Boolean

    /** Lumen's app info, where a refused permission can still be allowed. */
    fun openAppSettings(): Boolean

    /** Every screenshot and recording, newest first. */
    suspend fun files(): List<CaptureFile>

    /** A small still of a capture (a clip's first frames), or null when Android can't make one. */
    suspend fun still(uri: String, widthPx: Int, heightPx: Int): ImageBitmap?

    /** A clip's frame near [atMillis] (the nearest key frame: quick), for the scrub preview; null when Android can't make one. */
    suspend fun frameAt(uri: String, atMillis: Long, widthPx: Int, heightPx: Int): ImageBitmap? = null
}

object NoCaptures : CaptureStore {
    override fun hasAccess(): Boolean = false
    override fun requestAccess(onResult: (Boolean) -> Unit): Boolean = false
    override fun openAppSettings(): Boolean = false
    override suspend fun files(): List<CaptureFile> = emptyList()
    override suspend fun still(uri: String, widthPx: Int, heightPx: Int): ImageBitmap? = null
}

/** What Lumen knows of the captures: still looking, not allowed to look, or the list. */
sealed interface CaptureState {
    data object Loading : CaptureState
    data class NoAccess(val refused: Boolean) : CaptureState
    data class Loaded(val captures: List<Capture>) : CaptureState
}

/** A screenshot taken a little after the game closed (the session ends when Lumen comes back) still counts as its. */
private const val AFTER_SESSION_MILLIS = 30_000L

/** Names each capture after the game whose play session it fell in, the latest one when sessions overlap. */
fun nameCaptures(files: List<CaptureFile>, sessions: List<PlaySession>, titles: Map<String, String>): List<Capture> {
    val byStart = sessions.sortedByDescending { it.startedAt }
    return files.map { file ->
        val session = byStart.firstOrNull { file.takenAt >= it.startedAt && file.takenAt <= it.endedAt + AFTER_SESSION_MILLIS }
        val title = session?.let { titles[it.gameId] }
        Capture(file, session?.gameId.takeIf { title != null }, title ?: if (file.isVideo) "Screen recording" else "Screenshot")
    }
}

/** Selene's counts line: "12 screenshots · 3 clips". */
fun captureCounts(captures: List<Capture>): String {
    val clips = captures.count { it.isVideo }
    val shots = captures.size - clips
    return when {
        captures.isEmpty() -> "None found yet"
        clips == 0 -> plural(shots, "screenshot")
        shots == 0 -> plural(clips, "clip")
        else -> plural(shots, "screenshot") + " · " + plural(clips, "clip")
    }
}

fun plural(n: Int, what: String): String = "$n $what" + if (n == 1) "" else "s"

/** Selene's GameFacts.Ago: "Today", "Yesterday", "3 days ago", then the date. */
fun captureAgo(millis: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(day, today)
    return when {
        days <= 0 -> "Today"
        days == 1L -> "Yesterday"
        days < 7 -> "$days days ago"
        else -> day.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
    }
}

/** The viewer's date line: "December 4, 2026  ·  01:07". */
fun captureDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone).format(DateTimeFormatter.ofPattern("MMMM d, yyyy  ·  HH:mm", Locale.US))

/** A clip's time: "0:42", "12:05", "1:02:09". */
fun clipClock(millis: Long): String {
    val total = (millis.coerceAtLeast(0) / 1000)
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val seconds = total % 60
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds) else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

/** The captures the Captures card and screen share, read again whenever Lumen comes back to the front. */
class CaptureLibrary(
    private val scope: CoroutineScope,
    val store: CaptureStore,
    private val sessions: suspend (Long) -> List<PlaySession>,
    private val titles: () -> Map<String, String>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow<CaptureState>(CaptureState.Loading)
    val state: StateFlow<CaptureState> = mutableState
    private var refused = false
    private var job: Job? = null

    fun refresh() {
        if (!store.hasAccess()) {
            mutableState.value = CaptureState.NoAccess(refused)
            return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            val files = store.files()
            mutableState.value = CaptureState.Loaded(nameCaptures(files, sessions(now()), titles()))
        }
    }

    /** Asks for the permission; once allowed, the captures load. Returns false when nothing could be asked or opened. */
    fun requestAccess(): Boolean {
        if (refused) return store.openAppSettings()
        return store.requestAccess { allowed ->
            if (!allowed) refused = true
            refresh()
        }
    }
}
