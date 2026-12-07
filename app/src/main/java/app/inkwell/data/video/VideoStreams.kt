package app.inkwell.data.video

import app.inkwell.data.source.ScraperSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException

/** One playable stream of a video, for the native player. */
data class VideoStream(
    val url: String,
    /** e.g. "1080p", "720p", "Auto" */
    val label: String,
    val hls: Boolean,
    /** Headers the CDN wants (Referer, cookies). */
    val headers: Map<String, String>,
) {
    /** Height for sorting, 0 for adaptive / unknown. */
    val height: Int get() = Regex("""(\d{3,4})p?""").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
}

/**
 * Pulls direct stream urls (HLS / MP4) out of a video's watch page so the app can play it in
 * its own player instead of the site's ad-filled embed. Each site has a dedicated path
 * (mirroring how yt-dlp does it) and every site falls back to scanning the page for
 * .m3u8 / .mp4 urls.
 */
object VideoStreams {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Resolved streams per page, so reopening a video (or the player after rotation) is instant.
    // Kept short: stream urls are signed and expire.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<VideoStream>>>()
    private const val TTL = 15 * 60_000L

    suspend fun resolve(client: OkHttpClient, sourceId: String, pageUrl: String, fresh: Boolean = false): List<VideoStream> {
        val now = System.currentTimeMillis()
        if (!fresh) cache[pageUrl]?.let { (t, v) -> if (now - t < TTL && v.isNotEmpty()) return v }
        return resolveNow(client, sourceId, pageUrl).also { if (it.isNotEmpty()) cache[pageUrl] = now to it }
    }

    /** Best first: adaptive HLS, then MP4s from highest to lowest quality. */
    private suspend fun resolveNow(client: OkHttpClient, sourceId: String, pageUrl: String): List<VideoStream> = withContext(Dispatchers.IO) {
        val referer = pageUrl
        val cookie = when (sourceId) {
            "pornhub" -> "age_verified=1; accessAgeDisclaimerPH=1; platform=pc"
            "youporn", "redtube" -> "age_verified=1"
            else -> null
        }
        val html = get(client, pageUrl, referer, cookie)
        val headers = buildMap {
            put("Referer", pageUrl)
            put("User-Agent", ScraperSource.globalUserAgent)
        }
        val found = runCatching {
            when (sourceId) {
                "eporner" -> eporner(client, pageUrl, html, headers)
                "xvideos", "xnxx" -> xvideos(html, headers)
                "pornhub", "redtube", "youporn" -> mediaDefinitions(client, html, pageUrl, cookie, headers)
                "rule34video" -> kvsDownloads(html, pageUrl, headers)
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
        val all = found.ifEmpty { scan(html, headers) }
        all.distinctBy { it.url }.sortedWith(compareByDescending<VideoStream> { it.hls && it.height == 0 }.thenByDescending { it.height })
    }

    private fun get(client: OkHttpClient, url: String, referer: String, cookie: String? = null, ajax: Boolean = false): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", ScraperSource.globalUserAgent)
            .header("Referer", referer)
            .header("Accept-Language", "en-US,en;q=0.9")
            .apply { if (cookie != null) header("Cookie", cookie); if (ajax) header("X-Requested-With", "XMLHttpRequest") }
            .build()
        return client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("${req.url.host} returned HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
    }

    private fun unescape(s: String) = s.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&")

    // ------------------------------------------------------------ Eporner

    /** Eporner: page holds a 32-hex hash; its base-36 form unlocks the xhr/video JSON. */
    private fun eporner(client: OkHttpClient, pageUrl: String, html: String, headers: Map<String, String>): List<VideoStream> {
        val vid = Regex("""video-([A-Za-z0-9]+)""").find(pageUrl)?.groupValues?.get(1)
            ?: Regex("""vid\s*[:=]\s*["']([A-Za-z0-9]+)""").find(html)?.groupValues?.get(1) ?: return emptyList()
        val hash = Regex("""hash\s*[:=]\s*["']([\da-f]{32})""").find(html)?.groupValues?.get(1) ?: return emptyList()
        val calc = (0 until 32 step 8).joinToString("") { java.lang.Long.parseLong(hash.substring(it, it + 8), 16).toString(36) }
        val url = "https://www.eporner.com/xhr/video/$vid?hash=$calc&device=generic&domain=www.eporner.com&fallback=false&embed=false&supportedFormats=hls,mp4&_=${System.currentTimeMillis()}"
        val obj = json.parseToJsonElement(get(client, url, pageUrl, ajax = true)).jsonObject
        val sources = obj["sources"] as? JsonObject ?: return emptyList()
        val out = mutableListOf<VideoStream>()
        (sources["hls"] as? JsonObject)?.values?.forEach { v ->
            (v as? JsonObject)?.str("src")?.let { out += VideoStream(it, "Auto", true, headers) }
        }
        (sources["mp4"] as? JsonObject)?.forEach { (label, v) ->
            (v as? JsonObject)?.str("src")?.let { out += VideoStream(it, (v.str("labelShort") ?: label).substringBefore('(').trim(), false, headers) }
        }
        return out
    }

    // ------------------------------------------------------------ XVideos / XNXX

    private fun xvideos(html: String, headers: Map<String, String>): List<VideoStream> {
        val out = mutableListOf<VideoStream>()
        Regex("""setVideoHLS\(['"]([^'"]+)['"]""").find(html)?.let { out += VideoStream(unescape(it.groupValues[1]), "Auto", true, headers) }
        Regex("""setVideoUrlHigh\(['"]([^'"]+)['"]""").find(html)?.let { out += VideoStream(unescape(it.groupValues[1]), "High", false, headers) }
        Regex("""setVideoUrlLow\(['"]([^'"]+)['"]""").find(html)?.let { out += VideoStream(unescape(it.groupValues[1]), "Low", false, headers) }
        return out
    }

    // ------------------------------------------------------------ Pornhub / RedTube / YouPorn

    /**
     * The Aylo sites put a "mediaDefinitions" array in the page. HLS entries point straight at an
     * m3u8; "mp4" entries point at a small JSON endpoint that lists one mp4 per quality.
     */
    private fun mediaDefinitions(client: OkHttpClient, html: String, pageUrl: String, cookie: String?, headers: Map<String, String>): List<VideoStream> {
        val start = html.indexOf("\"mediaDefinitions\"").takeIf { it >= 0 } ?: html.indexOf("mediaDefinitions").takeIf { it >= 0 } ?: return emptyList()
        val arr = balanced(html, html.indexOf('[', start)) ?: return emptyList()
        val defs = runCatching { json.parseToJsonElement(arr) as JsonArray }.getOrNull() ?: return emptyList()
        val out = mutableListOf<VideoStream>()
        val base = pageUrl.toHttpUrlOrNull()
        for (d in defs) {
            val o = d as? JsonObject ?: continue
            val raw = o.str("videoUrl")?.takeIf { it.isNotBlank() } ?: continue
            val url = base?.resolve(unescape(raw))?.toString() ?: unescape(raw)
            val format = o.str("format").orEmpty()
            val quality = when (val q = o["quality"]) { is JsonArray -> ""; else -> q.str().orEmpty() }
            when {
                format == "hls" || ".m3u8" in url -> out += VideoStream(url, if (quality.isBlank()) "Auto" else "${quality}p", true, headers)
                format == "mp4" && ".mp4" !in url.substringBefore('?') -> runCatching {
                    val list = json.parseToJsonElement(get(client, url, pageUrl, cookie, ajax = true)) as JsonArray
                    list.forEach { e ->
                        val m = e as? JsonObject ?: return@forEach
                        m.str("videoUrl")?.let { out += VideoStream(unescape(it), "${m.str("quality").orEmpty()}p", false, headers) }
                    }
                }
                else -> out += VideoStream(url, if (quality.isBlank()) "MP4" else "${quality}p", false, headers)
            }
        }
        return out
    }

    /** Returns the JSON array/object starting at [from] by matching brackets (string-aware). */
    private fun balanced(s: String, from: Int): String? {
        if (from < 0) return null
        val open = s[from]; val close = if (open == '[') ']' else '}'
        var depth = 0; var inStr = false; var esc = false
        for (i in from until s.length) {
            val c = s[i]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            when (c) { '"' -> inStr = true; open -> depth++; close -> { depth--; if (depth == 0) return s.substring(from, i + 1) } }
        }
        return null
    }

    // ------------------------------------------------------------ KVS (Rule34Video)

    private fun kvsDownloads(html: String, pageUrl: String, headers: Map<String, String>): List<VideoStream> =
        Jsoup.parse(html, pageUrl).select("a[href*=download=true], a[href*=.mp4]").mapNotNull { a ->
            val href = a.absUrl("href").takeIf { ".mp4" in it } ?: return@mapNotNull null
            val label = Regex("""(\d{3,4})p""").find(a.text() + " " + href)?.value ?: "MP4"
            VideoStream(href, label, false, headers)
        }

    // ------------------------------------------------------------ generic fallback

    private val URL_RE = Regex("""https?:(?:\\?/){2}[^"'\s<>()]+?\.(m3u8|mp4)(?:\?[^"'\s<>()]*)?""")

    /** Last resort: any .m3u8 / .mp4 url in the page (escaped JSON included). */
    private fun scan(html: String, headers: Map<String, String>): List<VideoStream> =
        URL_RE.findAll(html).map { unescape(it.value) }
            .filterNot { "preview" in it || "thumb" in it || "trailer" in it }
            .distinct().take(12)
            .map { u ->
                val hls = ".m3u8" in u
                val label = if (hls) "Auto" else Regex("""(\d{3,4})[pP]""").find(u)?.value?.lowercase() ?: "MP4"
                VideoStream(u, label, hls, headers)
            }.toList()

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.str(k: String) = this[k].str()
}
