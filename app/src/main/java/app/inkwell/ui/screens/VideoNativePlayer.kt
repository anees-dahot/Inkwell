package app.inkwell.ui.screens

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBackIos
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.inkwell.data.video.VideoItem
import app.inkwell.data.video.VideoStream
import app.inkwell.data.video.toSaved
import app.inkwell.data.video.VideoStreams
import app.inkwell.ui.components.BarIconButton
import app.inkwell.ui.components.Chip
import app.inkwell.ui.components.FilledPill
import app.inkwell.ui.components.LocalContainer
import app.inkwell.ui.components.TopBarHeight
import app.inkwell.ui.theme.InkType

/**
 * Native 18+ video player: pulls the direct HLS / MP4 streams from the watch page and plays them
 * with Media3 (no site ads, quality picker, fullscreen). Falls back to the site's own player
 * when no stream can be found or none of them play.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(sourceId: String, pageUrl: String, embedUrl: String?, title: String, thumb: String?, videoId: String, onBack: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    val secureSetting = c.settings.secureScreen.collectAsState().value

    var useSitePlayer by rememberSaveable { mutableStateOf(false) }
    var streams by remember { mutableStateOf<List<VideoStream>?>(null) }
    var resolveError by remember { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(emptySet<Int>()) }
    var playError by remember { mutableStateOf<String?>(null) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    val lib = c.videoLibrary
    val vid = videoId.ifBlank { pageUrl }
    val favs by lib.favourites.collectAsState()
    val isFav = favs.any { it.sourceId == sourceId && it.id == vid }
    val item = remember(vid) { VideoItem(vid, title, thumb, embedUrl, pageUrl, "", 0L, "", emptyList()) }
    val resumeMs = remember(vid) { lib.positionFor(sourceId, vid)?.takeIf { it.resumable }?.positionMs ?: 0L }
    var showResume by remember { mutableStateOf(resumeMs > 0) }

    if (useSitePlayer) {
        EmbedPlayerScreen(embedUrl ?: pageUrl, title, onBack)
        return
    }

    LaunchedEffect(pageUrl, attempt) {
        resolveError = null; streams = null
        runCatching { VideoStreams.resolve(c.httpClient, sourceId, pageUrl, fresh = attempt > 0) }
            .onSuccess { streams = it; if (it.isEmpty()) resolveError = "No playable stream found on this page." }
            .onFailure { resolveError = it.message ?: "Couldn't load the video." }
    }

    val player = remember {
        ExoPlayer.Builder(ctx).build().apply { playWhenReady = true }
    }

    // Load (or switch to) the chosen stream, keeping the playback position.
    LaunchedEffect(streams, selected) {
        val list = streams ?: return@LaunchedEffect
        val s = list.getOrNull(selected) ?: return@LaunchedEffect
        val pos = if (player.mediaItemCount > 0) player.currentPosition else resumeMs
        val factory = OkHttpDataSource.Factory(c.httpClient).setDefaultRequestProperties(s.headers)
        val item = MediaItem.Builder().setUri(s.url).apply { if (s.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        player.setMediaSource(DefaultMediaSourceFactory(factory).createMediaSource(item))
        player.prepare()
        if (pos > 0) player.seekTo(pos)
        playError = null
    }

    // A stream that won't play: try the next one, then give up and offer the site player.
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val list = streams.orEmpty()
                failed = failed + selected
                val next = list.indices.firstOrNull { it !in failed }
                if (next != null) selected = next else playError = "This video won't play here (${error.errorCodeName})."
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    // Record watch progress: every ~5s, when pausing, and on exit.
    val saveProgress = {
        if (player.mediaItemCount > 0) {
            val dur = player.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
            val known = lib.positionFor(sourceId, vid)?.video
            lib.recordProgress((known ?: item.toSaved(sourceId)), player.currentPosition.coerceAtLeast(0), dur)
        }
    }
    val saveRef = rememberUpdatedState(saveProgress)
    LaunchedEffect(player) {
        while (true) { kotlinx.coroutines.delay(5000); if (player.isPlaying) saveRef.value() }
    }
    LaunchedEffect(showResume) { if (showResume) { kotlinx.coroutines.delay(8000); showResume = false } }

    // Pause in the background, release on exit.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) { saveRef.value(); player.pause() } }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); saveRef.value(); player.release() }
    }

    // Always hidden from screenshots / recents while open.
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!secureSetting) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // Fullscreen: landscape, no system bars.
    LaunchedEffect(fullscreen) {
        val w = activity?.window ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(w, w.decorView)
        if (fullscreen) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    BackHandler { if (fullscreen) fullscreen = false else onBack() }

    val videoView: @Composable (Modifier) -> Unit = { m ->
        AndroidView(
            modifier = m,
            factory = { vc ->
                PlayerView(vc).apply {
                    this.player = player
                    keepScreenOn = true
                    setShowNextButton(false); setShowPreviousButton(false)
                    setFullscreenButtonClickListener { fullscreen = it }
                }
            },
            update = { it.setFullscreenButtonState(fullscreen) },
        )
    }

    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) { videoView(Modifier.fillMaxSize()) }
        return
    }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIconButton(Icons.AutoMirrored.Outlined.ArrowBackIos, "Close", tint = Color.White, onClick = onBack)
            Text(title, style = InkType.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
            BarIconButton(
                if (isFav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                if (isFav) "Remove from favourites" else "Add to favourites", tint = Color.White,
            ) { lib.toggleFavourite(sourceId, item) }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
            val list = streams
            val err = resolveError ?: playError
            when {
                err != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(err, color = Color.White, style = InkType.body, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledPill("Retry", filled = false) { failed = emptySet(); selected = 0; playError = null; attempt++ }
                        FilledPill("Use site player") { useSitePlayer = true }
                    }
                }
                list == null -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                else -> videoView(Modifier.fillMaxSize())
            }
        }
        if (showResume) Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Resumed at ${fmtTime(resumeMs)}", style = InkType.caption, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.weight(1f))
            FilledPill("Start over", filled = false) { player.seekTo(0); showResume = false }
        }
        val list = streams.orEmpty()
        if (list.size > 1) {
            Text("Quality", style = InkType.caption, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 16.dp, top = 14.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                list.forEachIndexed { i, s -> Chip(s.label + if (i in failed) " ✕" else "", selected = i == selected) { failed = failed - i; selected = i } }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.padding(horizontal = 16.dp)) {
            FilledPill("Use site player", filled = false) { useSitePlayer = true }
        }
    }
}

internal fun fmtTime(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
