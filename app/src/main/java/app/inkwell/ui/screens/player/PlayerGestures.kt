package app.inkwell.ui.screens.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.roundToInt

/** Full-surface multi-touch handler: horizontal drag, vertical drag and pinch. */
internal suspend fun PointerInputScope.detectVideoDrags(
    onDragStart: (horizontal: Boolean) -> Unit,
    onDrag: (total: Offset) -> Unit,
    onDragEnd: () -> Unit,
    onPinch: (scale: Float) -> Unit,
    onPinchEnd: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        var total = Offset.Zero
        var mode = 0 // 0 undecided, 1 horizontal, 2 vertical, 3 pinch
        var startDist = 0f
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                val dist = (pressed[0].position - pressed[1].position).getDistance()
                if (mode != 3) {
                    if (mode in 1..2) onDragEnd()
                    mode = 3; startDist = dist
                } else if (startDist > 0f) onPinch(dist / startDist)
                event.changes.forEach { it.consume() }
            } else if (mode == 3) {
                event.changes.forEach { it.consume() }
            } else {
                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                if (c.pressed) {
                    total += c.positionChange()
                    if (mode == 0 && total.getDistance() > slop) {
                        mode = if (abs(total.x) > abs(total.y)) 1 else 2
                        onDragStart(mode == 1)
                    }
                    if (mode in 1..2) { onDrag(total); c.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
        when (mode) { 1, 2 -> onDragEnd(); 3 -> onPinchEnd() }
    }
}

/**
 * Gesture layer over the video: tap toggles controls, double-tap seeks +-10s (accumulating),
 * horizontal drag scrubs, vertical drag changes brightness (left) / volume (right), long-press
 * plays at 2x, pinch toggles fit / zoom. When locked only taps (to reveal the unlock button) work.
 */
@Composable
fun PlayerGestureLayer(player: Player, state: PlayerUiState, activity: Activity?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val sizeRef = rememberUpdatedState(size)
    val st = rememberUpdatedState(state)

    // Restore the window brightness we changed.
    val originalBrightness = remember { activity?.window?.attributes?.screenBrightness }
    DisposableEffect(activity) {
        onDispose {
            val w = activity?.window ?: return@onDispose
            if (originalBrightness != null) w.attributes = w.attributes.also { it.screenBrightness = originalBrightness }
        }
    }

    var lastSeekAt by remember { mutableLongStateOf(0L) }
    var seekAcc by remember { mutableIntStateOf(0) }
    var seekFwd by remember { mutableStateOf(true) }
    var idCounter by remember { mutableLongStateOf(0L) }

    fun doSeek(forward: Boolean) {
        val now = System.currentTimeMillis()
        seekAcc = if (forward == seekFwd && now - lastSeekAt < 900) seekAcc + 10 else 10
        seekFwd = forward; lastSeekAt = now
        val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (player.currentPosition + if (forward) 10_000 else -10_000).coerceIn(0, dur)
        player.seekTo(target)
        state.seekBubble = SeekBubble(forward, seekAcc, ++idCounter)
    }
    fun zone(x: Float): Int { val w = sizeRef.value.width.toFloat().coerceAtLeast(1f); return if (x < w / 3) -1 else if (x > w * 2 / 3) 1 else 0 }

    // Drag bookkeeping
    var horizontal by remember { mutableStateOf(true) }
    var startPos by remember { mutableLongStateOf(0L) }
    var startedLeft by remember { mutableStateOf(true) }
    var startValue by remember { mutableFloatStateOf(0f) }
    var downX by remember { mutableFloatStateOf(0f) }

    fun currentBrightness(): Float {
        val w = activity?.window?.attributes?.screenBrightness ?: -1f
        if (w >= 0f) return w
        return runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }

    Box0(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { o ->
                        downX = o.x
                        val s = st.value
                        val released = tryAwaitRelease()
                        if (s.holding2x) { s.holding2x = false; player.setPlaybackSpeed(s.speed) }
                        released
                    },
                    onTap = { o ->
                        val s = st.value
                        if (s.locked) { s.showUnlock = !s.showUnlock; s.poke(); return@detectTapGestures }
                        val z = zone(o.x)
                        if (z != 0 && System.currentTimeMillis() - lastSeekAt < 900) doSeek(z > 0)
                        else s.toggleControls()
                    },
                    onDoubleTap = { o ->
                        val s = st.value
                        if (s.locked) return@detectTapGestures
                        val z = zone(o.x)
                        if (z == 0) { player.playWhenReady = !player.playWhenReady; s.poke() } else doSeek(z > 0)
                    },
                    onLongPress = {
                        val s = st.value
                        if (!s.locked) { s.holding2x = true; player.setPlaybackSpeed(2f) }
                    },
                )
            }
            .pointerInput(Unit) {
                detectVideoDrags(
                    onDragStart = { h ->
                        horizontal = h
                        startPos = player.currentPosition
                        startedLeft = downX < sizeRef.value.width / 2f
                        startValue = if (startedLeft) currentBrightness() else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
                        }
                    },
                    onDrag = { total ->
                        val s = st.value
                        if (s.locked || s.holding2x) return@detectVideoDrags
                        val sz = sizeRef.value
                        if (horizontal) {
                            val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            val delta = (total.x / sz.width.coerceAtLeast(1) * 120_000f).toLong()
                            val target = (startPos + delta).coerceIn(0, dur)
                            s.scrub = ScrubInfo(target, target - startPos)
                        } else {
                            val f = (startValue - total.y / (sz.height.coerceAtLeast(1) * 0.8f)).coerceIn(0f, 1f)
                            if (startedLeft) {
                                activity?.window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = f.coerceAtLeast(0.01f) } }
                            } else {
                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (f * max).roundToInt(), 0)
                            }
                            s.level = LevelIndicator(startedLeft, f, System.nanoTime())
                        }
                    },
                    onDragEnd = {
                        val s = st.value
                        s.scrub?.let { player.seekTo(it.targetMs) }
                        s.scrub = null
                    },
                    onPinch = { scale ->
                        val s = st.value
                        if (!s.locked) s.resizeMode = if (scale > 1.1f) RESIZE_ZOOM else if (scale < 0.9f) RESIZE_FIT else s.resizeMode
                    },
                    onPinchEnd = {},
                )
            },
    )
}

@Composable
private fun Box0(modifier: Modifier) = androidx.compose.foundation.layout.Box(modifier)
