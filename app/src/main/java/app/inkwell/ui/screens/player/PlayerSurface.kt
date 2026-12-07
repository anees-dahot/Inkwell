package app.inkwell.ui.screens.player

import android.app.Activity
import android.graphics.Bitmap
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import app.inkwell.data.video.SeekPreview
import app.inkwell.data.video.VideoStream
import app.inkwell.ui.theme.LocalInk
import kotlinx.coroutines.delay

/**
 * Custom YouTube / MX style player: a controller-less PlayerView with gestures, controls overlay,
 * seek thumbnails, settings sheet, sleep timer and loop / speed handling on top.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NativePlayerSurface(
    player: Player, streams: List<VideoStream>, selected: Int, failed: Set<Int>, onSelectStream: (Int) -> Unit,
    title: String, fullscreen: Boolean, onFullscreen: (Boolean) -> Unit, onBack: () -> Unit,
    isFav: Boolean, onToggleFav: () -> Unit, activity: Activity?, modifier: Modifier = Modifier,
) {
    val state = remember { PlayerUiState() }
    val snap by rememberPlayerSnapshot(player)
    val accent = LocalInk.current.accent

    // Seek thumbnails.
    val preview = remember(streams) { SeekPreview(streams) }
    DisposableEffect(preview) { onDispose { preview.close() } }
    var frame by remember { mutableStateOf<Bitmap?>(null) }
    val previewMs: Long? = state.scrub?.targetMs ?: state.barDrag?.let { (it * snap.durationMs).toLong() }
    LaunchedEffect(previewMs == null, previewMs?.div(10_000)) {
        val ms = previewMs
        if (ms == null || !preview.available) { frame = null; return@LaunchedEffect }
        preview.cachedAt(ms)?.let { frame = it; return@LaunchedEffect }
        delay(150)
        preview.frameAt(ms)?.let { frame = it }
    }

    // Player settings.
    LaunchedEffect(state.loop) { player.repeatMode = if (state.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    LaunchedEffect(state.sleepMinutes) {
        if (state.sleepMinutes > 0) { delay(state.sleepMinutes * 60_000L); player.pause(); state.sleepMinutes = 0 }
    }

    // Auto-hide controls after 3s of playing without interaction.
    LaunchedEffect(state.controlsVisible, state.interaction, snap.playWhenReady, state.barDrag != null, state.showSettings) {
        if (state.controlsVisible && snap.playWhenReady && state.barDrag == null && !state.showSettings) { delay(3000); state.controlsVisible = false }
    }
    LaunchedEffect(state.showUnlock, state.interaction) {
        if (state.locked && state.showUnlock) { delay(3000); state.showUnlock = false }
    }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    this.player = player
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                }
            },
            update = { it.resizeMode = state.resizeMode },
        )
        PlayerGestureLayer(player, state, activity, Modifier.fillMaxSize())
        PlayerIndicators(state, frame)
        PlayerControlsOverlay(
            state, snap, accent, fullscreen, title, frame, isFav, onToggleFav,
            onBack = { if (fullscreen) onFullscreen(false) else onBack() },
            onTogglePlay = { player.playWhenReady = !player.playWhenReady },
            onReplay = { player.seekTo(0); player.playWhenReady = true },
            onSeekBy = { d -> player.seekTo((player.currentPosition + d).coerceIn(0, snap.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)) },
            onSeekTo = { player.seekTo(it) },
            onFullscreen = { onFullscreen(!fullscreen) },
        )
    }

    PlayerSettingsSheet(
        state, accent, streams, selected, failed, onSelectStream,
        onSpeed = { state.speed = it; player.setPlaybackSpeed(it) },
    )
}
