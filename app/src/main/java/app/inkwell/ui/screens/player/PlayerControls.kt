package app.inkwell.ui.screens.player

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.inkwell.ui.screens.fmtTime
import app.inkwell.ui.theme.InkType
import kotlin.math.abs
import kotlin.math.roundToInt

private val Scrim = Color.Black.copy(alpha = 0.45f)

@Composable
private fun CtlButton(icon: ImageVector, desc: String, size: Int = 44, iconSize: Int = 26, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Color.White, modifier = Modifier.size(iconSize.dp)) }
}

/** Time bubble with an optional thumbnail, shown above the seek position / over the video. */
@Composable
fun ScrubBubble(frame: Bitmap?, text: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (frame != null) {
            Image(
                frame.asImageBitmap(), null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 160.dp, height = 90.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text, color = Color.White, style = InkType.callout, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Draggable seek bar: track, buffered range, played range, thumb. */
@Composable
fun PlayerSeekBar(
    positionMs: Long, durationMs: Long, bufferedMs: Long, accent: Color,
    onDrag: (fraction: Float) -> Unit, onDragEnd: (fraction: Float) -> Unit, modifier: Modifier = Modifier,
) {
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableIntStateOf(1) }
    val dur = durationMs.coerceAtLeast(1)
    val frac = dragFrac ?: (positionMs.toFloat() / dur).coerceIn(0f, 1f)
    val buf = (bufferedMs.toFloat() / dur).coerceIn(0f, 1f)
    val onDragS = rememberUpdatedState(onDrag)
    val onEndS = rememberUpdatedState(onDragEnd)
    Canvas(
        modifier.fillMaxWidth().height(32.dp).onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(durationMs) {
                detectTapGestures { o ->
                    val f = (o.x / widthPx).coerceIn(0f, 1f)
                    onDragS.value(f); onEndS.value(f)
                }
            }
            .pointerInput(durationMs) {
                detectDragGestures(
                    onDragStart = { o -> val f = (o.x / widthPx).coerceIn(0f, 1f); dragFrac = f; onDragS.value(f) },
                    onDragEnd = { dragFrac?.let { onEndS.value(it) }; dragFrac = null },
                    onDragCancel = { dragFrac = null },
                ) { change, _ ->
                    change.consume()
                    val f = (change.position.x / widthPx).coerceIn(0f, 1f); dragFrac = f; onDragS.value(f)
                }
            },
    ) {
        val h = 4.dp.toPx(); val y = (size.height - h) / 2
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, y), Size(size.width, h), r)
        drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(0f, y), Size(size.width * buf, h), r)
        drawRoundRect(accent, Offset(0f, y), Size(size.width * frac, h), r)
        val thumb = if (dragFrac != null) 9.dp.toPx() else 6.dp.toPx()
        drawCircle(accent, thumb, Offset(size.width * frac, size.height / 2))
    }
}

/**
 * The controls overlay: scrim, top bar, center transport, bottom seek bar. [frame] is the
 * thumbnail for the current seek-bar drag (if any).
 */
@Composable
fun PlayerControlsOverlay(
    state: PlayerUiState, snap: PlayerSnapshot, accent: Color, fullscreen: Boolean, title: String, frame: Bitmap?,
    isFav: Boolean, onToggleFav: () -> Unit,
    onBack: () -> Unit, onTogglePlay: () -> Unit, onReplay: () -> Unit, onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit, onFullscreen: () -> Unit, modifier: Modifier = Modifier,
) {
    val visible = state.controlsVisible && !state.locked
    val density = LocalDensity.current
    Box(modifier.fillMaxSize()) {
        // Spinner (always, even with hidden controls).
        if (snap.buffering && !snap.ended) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.align(Alignment.Center).size(40.dp))
        }
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Scrim).then(if (fullscreen) Modifier.displayCutoutPadding() else Modifier)) {
                // Top bar
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (fullscreen) {
                        CtlButton(Icons.AutoMirrored.Outlined.ArrowBackIos, "Back", onClick = onBack)
                        Text(title, style = InkType.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                        CtlButton(if (isFav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, "Favourite", onClick = onToggleFav)
                    } else Spacer(Modifier.weight(1f))
                    CtlButton(Icons.Filled.Lock, "Lock controls") { state.locked = true; state.showUnlock = true; state.controlsVisible = false; state.poke() }
                    CtlButton(Icons.Filled.Settings, "Settings") { state.showSettings = true }
                }
                // Center transport
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    CtlButton(Icons.Filled.Replay10, "Back 10 seconds", 52, 34) { onSeekBy(-10_000); state.poke() }
                    if (!snap.buffering || snap.ended) {
                        val icon = when { snap.ended -> Icons.Filled.Replay; snap.playWhenReady -> Icons.Filled.Pause; else -> Icons.Filled.PlayArrow }
                        CtlButton(icon, "Play / pause", 64, 44) { if (snap.ended) onReplay() else onTogglePlay(); state.poke() }
                    } else Spacer(Modifier.size(64.dp))
                    CtlButton(Icons.Filled.Forward10, "Forward 10 seconds", 52, 34) { onSeekBy(10_000); state.poke() }
                }
                // Bottom: time + seek bar + fullscreen
                BoxWithConstraints(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 12.dp)) {
                    val drag = state.barDrag
                    Column {
                        // Preview bubble above the seek position
                        Box(Modifier.fillMaxWidth().height(if (drag != null) 128.dp else 0.dp)) {
                            if (drag != null) {
                                val bubbleW = 160.dp
                                val full = this@BoxWithConstraints.maxWidth
                                val x = with(density) { (drag * full.toPx() - bubbleW.toPx() / 2).coerceIn(0f, (full - bubbleW).toPx().coerceAtLeast(0f)) }
                                val ms = (drag * snap.durationMs).toLong()
                                ScrubBubble(frame, fmtTime(ms), Modifier.width(bubbleW).offset { IntOffset(x.roundToInt(), 0) }.align(Alignment.BottomStart))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtTime(snap.positionMs), color = Color.White, style = InkType.caption)
                            Text(" / ${fmtTime(snap.durationMs)}", color = Color.White.copy(alpha = 0.7f), style = InkType.caption, modifier = Modifier.weight(1f))
                            CtlButton(if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Fullscreen", 40, 24, onFullscreen)
                        }
                        PlayerSeekBar(
                            snap.positionMs, snap.durationMs, snap.bufferedMs, accent,
                            onDrag = { f -> state.barDrag = f; state.poke() },
                            onDragEnd = { f -> state.barDrag = null; onSeekTo((f * snap.durationMs).toLong()); state.poke() },
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
        // Unlock button while locked
        AnimatedVisibility(state.locked && state.showUnlock, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { state.locked = false; state.showUnlock = false; state.controlsVisible = true; state.poke() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.LockOpen, "Unlock", tint = Color.White)
            }
        }
    }
}

/** Gesture feedback: double-tap bubble, 2x pill, scrub time, brightness / volume level. */
@Composable
fun PlayerIndicators(state: PlayerUiState, frame: Bitmap?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        // Double-tap seek bubble
        val b = state.seekBubble
        LaunchedEffect(b?.id) { if (b != null) { kotlinx.coroutines.delay(750); if (state.seekBubble?.id == b.id) state.seekBubble = null } }
        AnimatedVisibility(b != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(if (b?.forward != false) Alignment.CenterEnd else Alignment.CenterStart)) {
            val bb = state.seekBubble ?: b
            Box(Modifier.fillMaxHeight().fillMaxWidth(0.4f), contentAlignment = Alignment.Center) {
                Box(Modifier.size(150.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (bb?.forward != false) Icons.Filled.FastForward else Icons.Filled.FastRewind, null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Text("${if (bb?.forward != false) "+" else "-"}${bb?.totalSec ?: 0}s", color = Color.White, style = InkType.headline)
                }
            }
        }
        // 2x pill
        AnimatedVisibility(state.holding2x, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.FastForward, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("2x", color = Color.White, style = InkType.callout)
            }
        }
        // Horizontal scrub
        state.scrub?.let { s ->
            val sign = if (s.deltaMs < 0) "-" else "+"
            ScrubBubble(frame, "${fmtTime(s.targetMs)} ($sign${fmtTime(abs(s.deltaMs))})", Modifier.align(Alignment.Center))
        }
        // Brightness / volume
        val lv = state.level
        LaunchedEffect(lv?.id) { if (lv != null) { kotlinx.coroutines.delay(900); if (state.level?.id == lv.id) state.level = null } }
        AnimatedVisibility(lv != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) {
            val l = state.level ?: lv
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val f = l?.fraction ?: 0f
                Icon(if (l?.brightness == true) Icons.Filled.Brightness6 else if (f <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                LinearProgressIndicator(progress = { f }, color = Color.White, trackColor = Color.White.copy(alpha = 0.3f), modifier = Modifier.width(100.dp).height(4.dp))
                Spacer(Modifier.width(8.dp))
                Text("${(f * 100).roundToInt()}%", color = Color.White, style = InkType.caption)
            }
        }
    }
}
