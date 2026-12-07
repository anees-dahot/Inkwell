package app.inkwell.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBackIos
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.inkwell.data.video.HistoryEntry
import app.inkwell.data.video.VideoSources
import app.inkwell.data.video.VideoItem
import app.inkwell.data.video.VideoSort
import app.inkwell.ui.components.*
import app.inkwell.ui.motion.pressable
import app.inkwell.ui.theme.InkType
import app.inkwell.ui.theme.LocalInk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 18+ video browser (live-action, via Eporner's public API). Only reachable when 18+ is on. */
@Composable
fun VideosScreen(onBack: () -> Unit, onPlay: (sourceId: String, video: VideoItem) -> Unit) {
    val ink = LocalInk.current
    val c = LocalContainer.current
    val allSources = remember { VideoSources.all(c.httpClient) }
    val off by c.settings.videoSourcesOff.collectAsState()
    val listMode by c.settings.videoList.collectAsState()
    val sources = allSources.filter { it.id !in off }.ifEmpty { allSources.take(1) }
    var sourceId by rememberSaveable { mutableStateOf(allSources.first().id) }
    val api = sources.firstOrNull { it.id == sourceId } ?: sources.first()
    LaunchedEffect(api.id) { if (sourceId != api.id) sourceId = api.id }
    var manage by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val lib = c.videoLibrary
    val favs by lib.favourites.collectAsState()
    val history by lib.history.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(VideoSort.LATEST) }
    val items = remember { mutableStateListOf<VideoItem>() }
    var page by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()

    fun loadMore() {
        if (loading || !hasMore) return
        val gen = generation
        loading = true
        scope.launch {
            runCatching { api.search(query, sort, page + 1) }
                .onSuccess { r ->
                    if (gen != generation) return@onSuccess
                    val seen = items.mapTo(HashSet()) { it.id }
                    items += r.items.filter { it.id !in seen }
                    page = r.page
                    hasMore = r.hasMore && r.items.isNotEmpty()
                    error = null
                }
                .onFailure { if (gen == generation) error = "${api.name}: ${it.message ?: "couldn't load videos"}" }
            if (gen == generation) loading = false
        }
    }

    // Bring up the built-in VPN first when the user asked for it (18+ sites are often blocked).
    val vpn = c.vpn
    val vpnState by vpn.state.collectAsState()
    var vpnReady by remember { mutableStateOf(false) }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r -> scope.launch { if (r.resultCode == android.app.Activity.RESULT_OK) vpn.connect(); vpnReady = true } }
    LaunchedEffect(Unit) {
        if (vpn.autoFor18.value && vpn.hasConfig.value && !vpn.isOn) {
            val intent = vpn.permissionIntent()
            if (intent != null) { permission.launch(intent); return@LaunchedEffect }
            vpn.connect()
        }
        vpnReady = true
    }

    // Reset and reload when the search or sort changes (search is debounced).
    LaunchedEffect(query, sort, sourceId, vpnReady) {
        if (!vpnReady) return@LaunchedEffect
        if (query.isNotEmpty()) delay(500)
        generation++
        items.clear(); page = 0; hasMore = true; loading = false; error = null
        grid.scrollToItem(0)
        loadMore()
    }

    // Load the next page as the end of the grid comes into view.
    val nearEnd by remember {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= grid.layoutInfo.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, items.size, tab) { if (tab == 0 && nearEnd && items.isNotEmpty() && error == null) loadMore() }

    Column(Modifier.fillMaxSize().background(ink.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIconButton(Icons.AutoMirrored.Outlined.ArrowBackIos, "Back", onClick = onBack)
            Text("18+ Videos", style = InkType.headline, color = ink.label, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
            if (vpnState == app.inkwell.data.vpn.InkVpn.State.On) Text("VPN", style = InkType.caption, color = ink.accent, modifier = Modifier.padding(end = 8.dp))
            else if (vpnState == app.inkwell.data.vpn.InkVpn.State.Connecting) Text("VPN…", style = InkType.caption, color = ink.secondary, modifier = Modifier.padding(end = 8.dp))
            BarIconButton(if (listMode) Icons.Outlined.GridView else Icons.Outlined.ViewAgenda, if (listMode) "Grid view" else "List view") { c.settings.setVideoList(!listMode) }
            BarIconButton(Icons.Outlined.Tune, "Choose sources") { manage = true }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Browse", "Continue", "Favourites", "History").forEachIndexed { i, t -> Chip(t, selected = tab == i) { tab = i } }
        }
        if (tab == 0) Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            SearchField(query, { query = it }, "Search videos")
        }
        if (tab == 0) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sources.forEach { src ->
                Chip(src.name, selected = src.id == sourceId) {
                    sourceId = src.id
                    if (sort !in src.sorts) sort = src.sorts.first()
                }
            }
        }
        if (tab == 0) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            api.sorts.forEach { s -> Chip(s.label, selected = s == sort) { sort = s } }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                tab != 0 -> {
                    val shown: List<HistoryEntry> = when (tab) {
                        1 -> history.filter { it.resumable }
                        3 -> history
                        else -> favs.map { HistoryEntry(it, it.addedAt, 0, 0) }
                    }
                    if (shown.isEmpty()) EmptyState(
                        when (tab) { 1 -> Icons.Outlined.PlayCircle; 2 -> Icons.Outlined.FavoriteBorder; else -> Icons.Outlined.History },
                        when (tab) { 1 -> "Nothing to continue"; 2 -> "No favourites yet. Long-press a video to add one."; else -> "No watch history" },
                        Modifier.align(Alignment.Center),
                    ) else LazyVerticalGrid(
                        columns = if (listMode) GridCells.Fixed(1) else GridCells.Adaptive(170.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (tab == 3) item(span = { GridItemSpan(maxLineSpan) }) {
                            Row { FilledPill("Clear history", filled = false) { lib.clearHistory() } }
                        }
                        items(shown, key = { "${it.video.sourceId}/${it.video.id}" }) { h ->
                            val v = h.video.toItem()
                            VideoCard(
                                v, big = listMode, progress = if (tab == 1 || tab == 3) h.fraction.takeIf { h.positionMs > 0 } else null,
                                onTag = { query = it; tab = 0 },
                                onLongClick = {
                                    if (tab == 2) lib.toggleFavourite(h.video.sourceId, v) else lib.removeFromHistory(h.video.sourceId, h.video.id)
                                },
                            ) { onPlay(h.video.sourceId, v) }
                        }
                    }
                }
                items.isEmpty() && error != null -> ErrorState(
                    "$error\n\nIf adult sites are blocked on your network, turn on Inkwell VPN in More → VPN.",
                    onRetry = { error = null; loadMore() },
                    modifier = Modifier.align(Alignment.Center),
                    webViewUrl = null,
                )
                items.isEmpty() && !loading && !hasMore -> EmptyState(
                    Icons.Outlined.VideoLibrary, "No videos found", Modifier.align(Alignment.Center),
                )
                items.isEmpty() && loading -> LazyVerticalGrid(
                    columns = if (listMode) GridCells.Fixed(1) else GridCells.Adaptive(170.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    userScrollEnabled = false,
                ) { items(8) { VideoSkeleton() } }
                else -> LazyVerticalGrid(
                    columns = if (listMode) GridCells.Fixed(1) else GridCells.Adaptive(170.dp),
                    state = grid,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(items, key = { it.id }) { v -> VideoCard(v, big = listMode, onTag = { query = it; tab = 0 }, onLongClick = { lib.toggleFavourite(api.id, v) }) { onPlay(api.id, v) } }
                    if (loading || (error != null && items.isNotEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            if (loading) CircularProgressIndicator(color = ink.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                            else FilledPill("Retry", filled = false) { error = null; loadMore() }
                        }
                    }
                }
            }
        }
    }

    if (manage) VideoSourcesSheet(allSources, off, onToggle = { id, on -> c.settings.setVideoSourceOn(id, on) }, onDismiss = { manage = false })
}

@Composable
private fun VideoCard(
    v: VideoItem, big: Boolean = false, progress: Float? = null,
    onTag: (String) -> Unit = {}, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val ink = LocalInk.current
    Column(Modifier.pressable(onLongClick = onLongClick, onClick = onClick)) {
        Box {
            Cover(v.thumb, Modifier.fillMaxWidth(), ratio = 16f / 9f)
            if (v.length.isNotBlank()) Text(
                v.length, color = Color.White, style = InkType.caption.copy(fontSize = 11.sp, letterSpacing = 0.sp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
            if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.5f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(ink.accent))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            v.title, style = if (big) InkType.body else InkType.caption.copy(fontSize = 13.sp, letterSpacing = 0.sp), color = ink.label,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(formatViews(v.views), v.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }).joinToString(" · "),
            style = InkType.caption.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = ink.secondary, maxLines = 1,
        )
        if (big && v.tags.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            v.tags.take(6).forEach { t ->
                Text(
                    t, style = InkType.caption.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = ink.label, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(ink.card).pressable { onTag(t) }.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
    }
}

private fun formatViews(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM views".format(n / 1_000_000.0)
    n >= 1_000 -> "%.0fK views".format(n / 1_000.0)
    else -> "$n views"
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun VideoSourcesSheet(all: List<app.inkwell.data.video.VideoSource>, off: Set<String>, onToggle: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    val ink = LocalInk.current
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ink.bg) {
        Text("Video sources", style = InkType.headline, color = ink.label, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Text("Turn off sources you don't use. At least one stays on.", style = InkType.caption, color = ink.secondary, modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(8.dp))
        GroupedCard(Modifier.padding(horizontal = 16.dp)) {
            all.forEachIndexed { i, src ->
                if (i > 0) Hairline()
                val on = src.id !in off
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(src.name, style = InkType.body, color = ink.label, modifier = Modifier.weight(1f))
                    InkSwitch(on) { want -> if (want || all.count { it.id !in off } > 1) onToggle(src.id, want) }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun VideoSkeleton() {
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).shimmer())
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(0.9f).height(12.dp).clip(RoundedCornerShape(4.dp)).shimmer())
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.5f).height(10.dp).clip(RoundedCornerShape(4.dp)).shimmer())
    }
}
