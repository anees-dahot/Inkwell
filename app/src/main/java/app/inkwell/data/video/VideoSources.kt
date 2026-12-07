package app.inkwell.data.video

import app.inkwell.data.source.ImageReferers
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
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URLEncoder

/** A site that lists 18+ videos. */
interface VideoSource {
    val id: String
    val name: String
    /** Sorts this site supports for browsing without a search query. */
    val sorts: List<VideoSort>
    /** [page] starts at 1. */
    suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage
}

object VideoSources {
    fun all(client: OkHttpClient): List<VideoSource> = listOf(
        EpornerApi(client),
        XHamsterSource(client),
        XVideosSource(client),
        XnxxSource(client),
        PornhubSource(client),
        RedTubeSource(client),
        YouPornSource(client),
        Rule34VideoSource(client),
    )
}

// ---------------------------------------------------------------- shared helpers

private fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8")

private suspend fun OkHttpClient.fetch(url: String, referer: String, cookie: String? = null): String = withContext(Dispatchers.IO) {
    val req = Request.Builder().url(url)
        .header("User-Agent", ScraperSource.globalUserAgent)
        .header("Referer", referer)
        .header("Accept-Language", "en-US,en;q=0.9")
        .apply { if (cookie != null) header("Cookie", cookie) }
        .build()
    newCall(req).execute().use { r ->
        if (!r.isSuccessful) throw IOException("${req.url.host} returned HTTP ${r.code}")
        r.body?.string() ?: throw IOException("Empty response")
    }
}

private val DURATION = Regex("""\b(\d{1,2}:)?\d{1,2}:\d{2}\b|\b\d+\s?(min|mins|h|sec)\b""", RegexOption.IGNORE_CASE)
private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Generic listing parser for tube sites: finds every link to a video page (by [link]
 * regex, group 1 = video id), walks up to the card that holds only that video, and takes
 * the title, thumbnail and duration from it. Survives most markup changes.
 */
private fun parseCards(
    doc: Document,
    link: Regex,
    base: String,
    embed: (id: String, href: String) -> String?,
): List<VideoItem> {
    val seen = LinkedHashMap<String, VideoItem>()
    for (a in doc.select("a[href]")) {
        val href = a.absUrl("href").ifBlank { a.attr("href") }
        val id = link.find(href)?.groupValues?.get(1) ?: continue
        if (id in seen) continue
        var card: Element = a
        for (step in 0 until 5) {
            val p = card.parent() ?: break
            val ids = p.select("a[href]").mapNotNullTo(HashSet()) { link.find(it.absUrl("href").ifBlank { it.attr("href") })?.groupValues?.get(1) }
            if (ids.size > 1) break
            card = p
        }
        val img = card.selectFirst("img")
        val thumb = img?.let { i ->
            listOf("data-src", "data-original", "data-thumb_url", "data-mediumthumb", "data-thumb", "data-poster", "src")
                .map { i.absUrl(it).ifBlank { i.attr(it) } }
                .firstOrNull { it.startsWith("http") && !it.startsWith("data:") }
        }
        val title = listOf(
            a.attr("title"), card.select("a[title]").firstOrNull { link.containsMatchIn(it.attr("href")) }?.attr("title").orEmpty(),
            card.selectFirst("[class*=title]")?.text().orEmpty(), img?.attr("alt").orEmpty(), a.text(),
        ).map { it.replace(DURATION, "").trim() }.firstOrNull { it.length > 3 } ?: continue
        val duration = card.selectFirst("[class*=duration], [class*=time], .length")?.text()?.trim()
            ?.takeIf { DURATION.containsMatchIn(it) } ?: DURATION.find(card.text())?.value.orEmpty()
        seen[id] = VideoItem(
            id = id, title = title, thumb = ImageReferers.register(thumb, base),
            embedUrl = embed(id, href), pageUrl = href, length = duration,
            views = 0, rating = "", tags = emptyList(),
        )
    }
    return seen.values.toList()
}

private fun page(items: List<VideoItem>, page: Int) = VideoPage(items, page, if (items.isEmpty()) page else page + 1)

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
private fun JsonObject.str(k: String) = this[k].str()

// ---------------------------------------------------------------- xHamster

class XHamsterSource(private val client: OkHttpClient) : VideoSource {
    override val id = "xhamster"
    override val name = "xHamster"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR, VideoSort.TOP_RATED, VideoSort.WEEKLY)
    private val base = "https://xhamster.com"
    private val link = Regex("""xhamster\.[a-z.]+/videos/[^/?#"]*?-([a-zA-Z0-9]+)(?:[/?#]|$)""")

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val url = if (query.isNotBlank()) "$base/search/${enc(query)}?page=$page"
        else when (sort) {
            VideoSort.POPULAR -> "$base/most-viewed/$page"
            VideoSort.TOP_RATED -> "$base/best/$page"
            VideoSort.WEEKLY -> "$base/best/weekly/$page"
            else -> "$base/newest/$page"
        }
        val doc = Jsoup.parse(client.fetch(url, "$base/"), url)
        // xHamster's embed only takes old numeric ids, so play the (mobile-friendly) watch page.
        return page(parseCards(doc, link, "$base/") { _, _ -> null }, page)
    }
}

// ---------------------------------------------------------------- XVideos / XNXX (same platform)

class XVideosSource(private val client: OkHttpClient) : VideoSource {
    override val id = "xvideos"
    override val name = "XVideos"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR, VideoSort.TOP_RATED, VideoSort.LONGEST)
    private val base = "https://www.xvideos.com"

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val p = page - 1
        val url = if (query.isNotBlank()) {
            val s = when (sort) { VideoSort.LATEST -> "uploaddate"; VideoSort.POPULAR -> "views"; VideoSort.TOP_RATED -> "rating"; VideoSort.LONGEST -> "length"; else -> "relevance" }
            "$base/?k=${enc(query)}&sort=$s&p=$p"
        } else when (sort) {
            VideoSort.POPULAR, VideoSort.TOP_RATED -> "$base/best/$p"
            VideoSort.LONGEST -> "$base/?k=hd&sort=length&p=$p"
            else -> if (p == 0) "$base/" else "$base/new/$p"
        }
        val doc = Jsoup.parse(client.fetch(url, "$base/"), url)
        return page(parseXv(doc, base, "embedframe"), page)
    }
}

class XnxxSource(private val client: OkHttpClient) : VideoSource {
    override val id = "xnxx"
    override val name = "XNXX"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR)
    private val base = "https://www.xnxx.com"

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val p = page - 1
        val url = when {
            query.isNotBlank() -> "$base/search/${enc(query).replace("+", "%20")}/$p"
            sort == VideoSort.POPULAR -> "$base/best/$p"
            else -> "$base/todays-selection/$p"
        }
        val doc = Jsoup.parse(client.fetch(url, "$base/"), url)
        return page(parseXv(doc, base, "embedframe"), page)
    }
}

/** XVideos/XNXX cards carry the numeric id in data-id; fall back to the generic parser. */
private fun parseXv(doc: Document, base: String, embedPath: String): List<VideoItem> {
    val cards = doc.select("div.thumb-block[data-id], div[id^=video_][data-id]")
    val items = cards.mapNotNull { c ->
        val id = c.attr("data-id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val a = c.selectFirst("p.title a, .thumb-under a[title], a[title]") ?: c.selectFirst("a[href]") ?: return@mapNotNull null
        val img = c.selectFirst("img")
        val thumb = img?.let { i -> listOf("data-src", "src").map { i.absUrl(it) }.firstOrNull { it.startsWith("http") && "lightbox" !in it } }
        val title = (a.attr("title").ifBlank { a.text() }).replace(DURATION, "").trim()
        if (title.isBlank()) return@mapNotNull null
        VideoItem(
            id = id, title = title, thumb = ImageReferers.register(thumb, "$base/"),
            embedUrl = "$base/$embedPath/$id", pageUrl = a.absUrl("href"),
            length = c.selectFirst(".duration, .metadata")?.text()?.let { DURATION.find(it)?.value }.orEmpty(),
            views = 0, rating = "", tags = emptyList(),
        )
    }
    if (items.isNotEmpty()) return items.distinctBy { it.id }
    return parseCards(doc, Regex("""/video[.-]?(\d+)"""), "$base/") { id, _ -> "$base/$embedPath/$id" }
}

// ---------------------------------------------------------------- Pornhub / RedTube / YouPorn (webmaster APIs)

class PornhubSource(private val client: OkHttpClient) : VideoSource {
    override val id = "pornhub"
    override val name = "Pornhub"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR, VideoSort.TOP_RATED)
    private val base = "https://www.pornhub.com"
    private val cookie = "age_verified=1; accessAgeDisclaimerPH=1; platform=pc"

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val ordering = when (sort) { VideoSort.POPULAR -> "mostviewed"; VideoSort.TOP_RATED -> "rating"; else -> "newest" }
        val url = "$base/webmasters/search".toHttpUrl().newBuilder()
            .addQueryParameter("search", query.trim())
            .addQueryParameter("page", page.toString())
            .addQueryParameter("ordering", ordering)
            .addQueryParameter("thumbsize", "large_hd")
            .build().toString()
        val body = client.fetch(url, "$base/", cookie)
        val vids = (lenientJson.parseToJsonElement(body).jsonObject["videos"] as? JsonArray).orEmpty()
        val items = vids.mapNotNull { e ->
            val v = e as? JsonObject ?: return@mapNotNull null
            val key = v.str("video_id") ?: return@mapNotNull null
            VideoItem(
                id = key, title = v.str("title").orEmpty(),
                thumb = ImageReferers.register(v.str("default_thumb"), "$base/"),
                embedUrl = "$base/embed/$key", pageUrl = v.str("url") ?: "$base/view_video.php?viewkey=$key",
                length = v.str("duration").orEmpty(), views = v.str("views")?.toLongOrNull() ?: 0,
                rating = v.str("rating")?.toDoubleOrNull()?.let { "%.0f%%".format(it) }.orEmpty(),
                tags = (v["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("tag_name") }.take(12),
            )
        }
        return page(items, page)
    }
}

class RedTubeSource(private val client: OkHttpClient) : VideoSource {
    override val id = "redtube"
    override val name = "RedTube"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR, VideoSort.TOP_RATED)

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val ordering = when (sort) { VideoSort.POPULAR -> "mostviewed"; VideoSort.TOP_RATED -> "rating"; else -> "newest" }
        val url = "https://api.redtube.com/".toHttpUrl().newBuilder()
            .addQueryParameter("data", "redtube.Videos.searchVideos")
            .addQueryParameter("output", "json")
            .addQueryParameter("search", query.trim())
            .addQueryParameter("ordering", ordering)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("thumbsize", "big")
            .build().toString()
        val body = client.fetch(url, "https://www.redtube.com/")
        val vids = (lenientJson.parseToJsonElement(body).jsonObject["videos"] as? JsonArray).orEmpty()
        val items = vids.mapNotNull { e ->
            val v = (e as? JsonObject)?.let { it["video"] as? JsonObject ?: it } ?: return@mapNotNull null
            val id = v.str("video_id") ?: return@mapNotNull null
            VideoItem(
                id = id, title = v.str("title").orEmpty(),
                thumb = ImageReferers.register(v.str("default_thumb") ?: v.str("thumb"), "https://www.redtube.com/"),
                embedUrl = "https://embed.redtube.com/?id=$id", pageUrl = v.str("url") ?: "https://www.redtube.com/$id",
                length = v.str("duration").orEmpty(), views = v.str("views")?.toLongOrNull() ?: 0,
                rating = v.str("rating")?.toDoubleOrNull()?.let { "%.1f".format(it) }.orEmpty(),
                tags = (v["tags"] as? JsonArray).orEmpty().mapNotNull { t -> (t as? JsonObject)?.str("tag_name") ?: t.str() }.take(12),
            )
        }
        return page(items, page)
    }
}

class YouPornSource(private val client: OkHttpClient) : VideoSource {
    override val id = "youporn"
    override val name = "YouPorn"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR, VideoSort.TOP_RATED)
    private val base = "https://www.youporn.com"
    private val cookie = "age_verified=1"
    private val link = Regex("""youporn\.com/watch/(\d+)""")

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val url = if (query.isNotBlank()) {
            val s = when (sort) { VideoSort.LATEST -> "time"; VideoSort.POPULAR -> "views"; VideoSort.TOP_RATED -> "rating"; else -> "relevance" }
            "$base/search/$s/?query=${enc(query)}&page=$page"
        } else when (sort) {
            VideoSort.POPULAR -> "$base/most_viewed/?page=$page"
            VideoSort.TOP_RATED -> "$base/top_rated/?page=$page"
            else -> "$base/browse/time/?page=$page"
        }
        val doc = Jsoup.parse(client.fetch(url, "$base/", cookie), url)
        return page(parseCards(doc, link, "$base/") { id, _ -> "$base/embed/$id" }, page)
    }
}

// ---------------------------------------------------------------- Rule34Video (animated / 3D, KVS platform)

class Rule34VideoSource(private val client: OkHttpClient) : VideoSource {
    override val id = "rule34video"
    override val name = "Rule34Video (animated)"
    override val sorts = listOf(VideoSort.LATEST, VideoSort.POPULAR, VideoSort.TOP_RATED)
    private val base = "https://rule34video.com"
    private val link = Regex("""rule34video\.com/videos?/(\d+)/""")

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage {
        val from = "%02d".format(page)
        val url = if (query.isNotBlank()) {
            val q = query.trim().replace(Regex("\\s+"), "-").let(::enc)
            "$base/search/$q/?mode=async&function=get_block&block_id=custom_list_videos_videos_list_search&q=${enc(query)}&from_videos=$from"
        } else when (sort) {
            VideoSort.POPULAR -> "$base/most-popular/$page/"
            VideoSort.TOP_RATED -> "$base/top-rated/$page/"
            else -> "$base/latest-updates/$page/"
        }
        val doc = Jsoup.parse(client.fetch(url, "$base/"), base)
        return page(parseCards(doc, link, "$base/") { id, _ -> "$base/embed/$id" }, page)
    }
}
