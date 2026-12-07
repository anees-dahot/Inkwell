package app.inkwell.ui.screens.player

import androidx.compose.runtime.*
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.delay

/** Polled view of the player for the overlay. */
data class PlayerSnapshot(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val playWhenReady: Boolean = true,
    val buffering: Boolean = false,
    val ended: Boolean = false,
)

@Composable
fun rememberPlayerSnapshot(player: Player): State<PlayerSnapshot> {
    val s = remember { mutableStateOf(PlayerSnapshot()) }
    LaunchedEffect(player) {
        while (true) {
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            val state = player.playbackState
            s.value = PlayerSnapshot(
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = dur,
                bufferedMs = player.bufferedPosition.coerceAtLeast(0),
                playWhenReady = player.playWhenReady,
                buffering = state == Player.STATE_BUFFERING,
                ended = state == Player.STATE_ENDED,
            )
            delay(200)
        }
    }
    return s
}

class SeekBubble(val forward: Boolean, val totalSec: Int, val id: Long)
class LevelIndicator(val brightness: Boolean, val fraction: Float, val id: Long)
class ScrubInfo(val targetMs: Long, val deltaMs: Long)

const val RESIZE_FIT = 0
const val RESIZE_FILL = 3
const val RESIZE_ZOOM = 4

/** All UI state of the custom player overlay. */
@Stable
class PlayerUiState {
    var controlsVisible by mutableStateOf(true)
    var locked by mutableStateOf(false)
    var showUnlock by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
    var resizeMode by mutableIntStateOf(RESIZE_FIT)
    var loop by mutableStateOf(false)
    var sleepMinutes by mutableIntStateOf(0)
    var showSettings by mutableStateOf(false)
    /** Bumped on every interaction so the auto-hide timer restarts. */
    var interaction by mutableIntStateOf(0)
    var holding2x by mutableStateOf(false)
    /** Surface scrub (horizontal drag). */
    var scrub by mutableStateOf<ScrubInfo?>(null)
    /** Seek bar drag fraction (0..1) while the thumb is held. */
    var barDrag by mutableStateOf<Float?>(null)
    var seekBubble by mutableStateOf<SeekBubble?>(null)
    var level by mutableStateOf<LevelIndicator?>(null)

    fun poke() { interaction++ }
    fun toggleControls() { controlsVisible = !controlsVisible; poke() }
}
