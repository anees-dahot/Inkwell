package app.inkwell.ui

import androidx.compose.animation.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import app.inkwell.data.model.ContentType
import app.inkwell.ui.components.LocalAnimScope
import app.inkwell.ui.components.LocalContainer
import app.inkwell.ui.components.LocalSharedScope
import app.inkwell.ui.motion.LocalReducedMotion
import app.inkwell.ui.motion.Motion
import app.inkwell.ui.screens.DetailsScreen
import app.inkwell.ui.screens.ListingScreen
import app.inkwell.ui.screens.DownloadsScreen
import app.inkwell.ui.screens.NovelReaderScreen
import app.inkwell.ui.screens.ReaderScreen
import app.inkwell.ui.screens.WebViewScreen
import app.inkwell.ui.screens.UpcomingScreen
import app.inkwell.ui.screens.StatsScreen
import app.inkwell.ui.screens.VideoPlayerScreen
import app.inkwell.ui.screens.VideosScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.inkwell.AppLaunch
import app.inkwell.ui.components.LocalOpenWebView
import kotlinx.serialization.Serializable

@Serializable object MainRoute
@Serializable object UpcomingRoute
@Serializable object DownloadsRoute
@Serializable object StatsRoute
@Serializable object VideosRoute
@Serializable data class VideoPlayerRoute(val sourceId: String, val pageUrl: String, val embedUrl: String?, val title: String, val thumb: String? = null, val videoId: String = "")
@Serializable data class DetailsRoute(val sourceId: String, val entryId: String, val title: String, val coverUrl: String? = null)
@Serializable data class ReaderRoute(val sourceId: String, val entryId: String, val episodeId: String)
@Serializable data class NovelRoute(val sourceId: String, val entryId: String, val episodeId: String)
@Serializable data class WebViewRoute(val url: String)
@Serializable data class ListingRoute(val type: String, val sourceId: String? = null, val tag: String? = null)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNav() {
    val nav = rememberNavController()
    val container = LocalContainer.current
    val reduced = LocalReducedMotion.current
    val fade = Motion.Default.specFor<Float>(reduced)
    val slideSpec = Motion.Sheet.specFor<IntOffset>(reduced)

    fun typeOf(sourceId: String) = container.registry.find(sourceId)?.type ?: ContentType.MANGA
    fun openEpisode(sourceId: String, entryId: String, episodeId: String) {
        when (typeOf(sourceId)) {
            ContentType.NOVEL -> nav.navigate(NovelRoute(sourceId, entryId, episodeId))
            else -> nav.navigate(ReaderRoute(sourceId, entryId, episodeId))
        }
    }

    val launchEpisode by AppLaunch.openEpisode.collectAsState()
    LaunchedEffect(launchEpisode) {
        launchEpisode?.let { openEpisode(it.sourceId, it.entryId, it.episodeId); AppLaunch.openEpisode.value = null }
    }
    val launchEntry by AppLaunch.openEntry.collectAsState()
    LaunchedEffect(launchEntry) {
        launchEntry?.let {
            nav.navigate(DetailsRoute(it.sourceId, it.entryId, it.title, it.coverUrl))
            AppLaunch.openEntry.value = null
        }
    }

    val launchNovel by AppLaunch.openNovel.collectAsState()
    LaunchedEffect(launchNovel) {
        launchNovel?.let { t ->
            val cur = nav.currentBackStackEntry
            val same = cur?.destination?.hasRoute<NovelRoute>() == true && cur.toRoute<NovelRoute>().let { it.sourceId == t.sourceId && it.entryId == t.entryId }
            if (!same) nav.navigate(NovelRoute(t.sourceId, t.entryId, t.episodeId))
            AppLaunch.openNovel.value = null
        }
    }

    CompositionLocalProvider(LocalOpenWebView provides { u: String -> nav.navigate(WebViewRoute(u)) }) {
    SharedTransitionLayout {
        NavHost(
            nav, startDestination = MainRoute,
            enterTransition = { fadeIn(fade) },
            exitTransition = { fadeOut(fade) },
            popEnterTransition = { fadeIn(fade) },
            popExitTransition = { fadeOut(fade) },
        ) {
            composable<MainRoute> {
                CompositionLocalProvider(LocalSharedScope provides this@SharedTransitionLayout, LocalAnimScope provides this) {
                    MainShell(
                        onOpenEntry = { nav.navigate(DetailsRoute(it.sourceId, it.id, it.title, it.coverUrl)) },
                        onOpenUpdate = { openEpisode(it.sourceId, it.entryId, it.episodeId) },
                        onOpenHistory = { openEpisode(it.sourceId, it.entryId, it.episodeId) },
                        onOpenUpcoming = { nav.navigate(UpcomingRoute) },
                        onOpenDownloads = { nav.navigate(DownloadsRoute) },
                        onOpenStats = { nav.navigate(StatsRoute) },
                        onOpenVideos = { nav.navigate(VideosRoute) },
                    )
                }
            }
            composable<DetailsRoute> { e ->
                val r = e.toRoute<DetailsRoute>()
                CompositionLocalProvider(LocalSharedScope provides this@SharedTransitionLayout, LocalAnimScope provides this) {
                    DetailsScreen(
                        r.sourceId, r.entryId, r.title, r.coverUrl,
                        onBack = { nav.popBackStack() },
                        onOpenEpisode = { entry, ep -> openEpisode(entry.sourceId, entry.id, ep.id) },
                        onOpenEntry = { nav.navigate(DetailsRoute(it.sourceId, it.id, it.title, it.coverUrl)) },
                        onOpenTag = { tag ->
                            val type = container.registry.find(r.sourceId)?.type ?: ContentType.MANGA
                            nav.navigate(ListingRoute(type.name, r.sourceId, tag))
                        },
                        onOpenSource = { id ->
                            val type = container.registry.find(id)?.type ?: ContentType.MANGA
                            nav.navigate(ListingRoute(type.name, id, null))
                        },
                    )
                }
            }
            composable<ListingRoute> { e ->
                val r = e.toRoute<ListingRoute>()
                CompositionLocalProvider(LocalSharedScope provides this@SharedTransitionLayout, LocalAnimScope provides this) {
                    ListingScreen(
                        runCatching { ContentType.valueOf(r.type) }.getOrDefault(ContentType.MANGA), r.sourceId, r.tag,
                        onBack = { nav.popBackStack() },
                        onOpen = { nav.navigate(DetailsRoute(it.sourceId, it.id, it.title, it.coverUrl)) },
                    )
                }
            }
            composable<ReaderRoute>(
                enterTransition = { if (reduced) fadeIn(fade) else slideInVertically(slideSpec) { it } + fadeIn(fade) },
                popExitTransition = { if (reduced) fadeOut(fade) else slideOutVertically(slideSpec) { it } + fadeOut(fade) },
            ) { e ->
                val r = e.toRoute<ReaderRoute>()
                ReaderScreen(r.sourceId, r.entryId, r.episodeId, onBack = { nav.popBackStack() })
            }
            composable<NovelRoute>(
                enterTransition = { if (reduced) fadeIn(fade) else slideInVertically(slideSpec) { it } + fadeIn(fade) },
                popExitTransition = { if (reduced) fadeOut(fade) else slideOutVertically(slideSpec) { it } + fadeOut(fade) },
            ) { e ->
                val r = e.toRoute<NovelRoute>()
                NovelReaderScreen(r.sourceId, r.entryId, r.episodeId, onBack = { nav.popBackStack() })
            }
            composable<UpcomingRoute> {
                UpcomingScreen(
                    onBack = { nav.popBackStack() },
                    onOpenEntry = { nav.navigate(DetailsRoute(it.sourceId, it.id, it.title, it.coverUrl)) },
                )
            }
            composable<StatsRoute> {
                StatsScreen(onBack = { nav.popBackStack() }, onOpenEntry = { nav.navigate(DetailsRoute(it.sourceId, it.id, it.title, it.coverUrl)) })
            }
            composable<DownloadsRoute> {
                DownloadsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenEntry = { nav.navigate(DetailsRoute(it.sourceId, it.id, it.title, it.coverUrl)) },
                )
            }
            composable<VideosRoute> {
                VideosScreen(onBack = { nav.popBackStack() }, onPlay = { src, v -> nav.navigate(VideoPlayerRoute(src, v.pageUrl, v.embedUrl, v.title, v.thumb, v.id)) })
            }
            composable<VideoPlayerRoute> { e ->
                val r = e.toRoute<VideoPlayerRoute>()
                VideoPlayerScreen(r.sourceId, r.pageUrl, r.embedUrl, r.title, r.thumb, r.videoId, onBack = { nav.popBackStack() })
            }
            composable<WebViewRoute> { e ->
                WebViewScreen(e.toRoute<WebViewRoute>().url, onBack = { nav.popBackStack() })
            }
        }
    }
    }
}
