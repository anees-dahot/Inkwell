package app.inkwell.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBackIos
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.inkwell.ui.components.BarIconButton
import app.inkwell.ui.components.LocalContainer
import app.inkwell.ui.components.TopBarHeight
import app.inkwell.ui.theme.InkType

/**
 * Plays a video through the host site's own embed player. Screenshots and the recents
 * thumbnail are always blocked while it's open, and the embed can't navigate away
 * (blocks pop-under / redirect ads).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EmbedPlayerScreen(embedUrl: String, title: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    val secureSetting = LocalContainer.current.settings.secureScreen.collectAsState().value
    val host = remember(embedUrl) { Uri.parse(embedUrl).host.orEmpty() }
    // Embed players are a bare 16:9 player; full watch pages (sites without a usable embed) get the whole screen.
    val isEmbed = remember(embedUrl) { "embed" in embedUrl.lowercase() }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fullscreen by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
    val container = remember { mutableStateOf<FrameLayout?>(null) }

    // Always hide this screen from screenshots / recents; restore the user's choice on exit.
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!secureSetting) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // Fullscreen video: hide system bars and allow landscape.
    LaunchedEffect(fullscreen) {
        val w = activity?.window ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(w, w.decorView)
        val box = container.value
        val fs = fullscreen
        if (fs != null) {
            box?.addView(fs.first, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            box?.removeAllViews()
            ctl.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun close() {
        fullscreen?.second?.onCustomViewHidden()
        fullscreen = null
        onBack()
    }
    BackHandler { if (fullscreen != null) { fullscreen?.second?.onCustomViewHidden(); fullscreen = null } else close() }
    DisposableEffect(Unit) {
        onDispose {
            webView?.apply { stopLoading(); loadUrl("about:blank"); destroy() }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BarIconButton(Icons.AutoMirrored.Outlined.ArrowBackIos, "Close", tint = Color.White, onClick = ::close)
                Text(title, style = InkType.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AndroidView(
                    modifier = if (isEmbed) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize(),
                    factory = { c ->
                        WebView(c).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.setSupportMultipleWindows(false) // swallow window.open pop-ups
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            webViewClient = object : WebViewClient() {
                                // Stay on the embed's host; anything else is an ad redirect.
                                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                                    if (!req.isForMainFrame) return false
                                    return siteOf(req.url.host.orEmpty()) != siteOf(host)
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onShowCustomView(view: View, callback: CustomViewCallback) { fullscreen = view to callback }
                                override fun onHideCustomView() { fullscreen = null }
                            }
                            webView = this
                            loadUrl(embedUrl)
                        }
                    },
                )
            }
        }
        // Host for the fullscreen <video> view the WebView hands us.
        AndroidView(
            modifier = if (fullscreen != null) Modifier.fillMaxSize() else Modifier.size(0.dp),
            factory = { c -> FrameLayout(c).apply { setBackgroundColor(android.graphics.Color.BLACK); container.value = this } },
        )
    }
}

/** Last two labels of a host ("embed.redtube.com" -> "redtube.com"), enough to tell sites apart. */
private fun siteOf(host: String) = host.lowercase().split('.').takeLast(2).joinToString(".")

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
