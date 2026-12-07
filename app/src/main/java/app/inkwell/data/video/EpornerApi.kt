package app.inkwell.data.video

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A playable 18+ video. Played through the site's own embed player. */
data class VideoItem(
    val id: String,
    val title: String,
    val thumb: String?,
    /** Embed player url; null = play the watch page itself. */
    val embedUrl: String?,
    val pageUrl: String,
    val length: String,
    val views: Long,
    val rating: String,
    val tags: List<String>,
)

data class VideoPage(val items: List<VideoItem>, val page: Int, val totalPages: Int) {
    val hasMore get() = page < totalPages
}

enum class VideoSort(val label: String) {
    LATEST("Latest"), POPULAR("Popular"), TOP_RATED("Top rated"), WEEKLY("This week"), LONGEST("Longest"),
}

/** Eporner's official public API v2: https://www.eporner.com/api/v2/ */
class EpornerApi(private val client: OkHttpClient) : VideoSource {
    override val id = "eporner"
    override val name = "Eporner"
    override val sorts = VideoSort.entries.toList()
    private fun key(s: VideoSort) = when (s) {
        VideoSort.LATEST -> "latest"; VideoSort.POPULAR -> "most-popular"; VideoSort.TOP_RATED -> "top-rated"
        VideoSort.WEEKLY -> "top-weekly"; VideoSort.LONGEST -> "longest"
    }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    @Serializable private data class Thumb(val src: String? = null)
    @Serializable private data class Video(
        val id: String = "",
        val title: String = "",
        val keywords: String = "",
        val views: Long = 0,
        val rate: String = "",
        val url: String = "",
        val embed: String = "",
        val length_min: String = "",
        val default_thumb: Thumb? = null,
    )
    @Serializable private data class Search(
        val page: Int = 1,
        val total_pages: Int = 1,
        val videos: List<Video> = emptyList(),
    )

    override suspend fun search(query: String, sort: VideoSort, page: Int): VideoPage = withContext(Dispatchers.IO) {
        val url = "$BASE/video/search/".toHttpUrl().newBuilder()
            .addQueryParameter("query", query.trim().ifBlank { "all" })
            .addQueryParameter("per_page", "30")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("thumbsize", "big")
            .addQueryParameter("order", key(sort))
            .addQueryParameter("lq", "1")
            .addQueryParameter("format", "json")
            .build()
        val body = client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Eporner returned HTTP ${r.code}")
            r.body?.string() ?: throw IOException("Empty response")
        }
        val s = json.decodeFromString(Search.serializer(), body)
        VideoPage(
            items = s.videos.filter { it.embed.isNotBlank() }.map { v ->
                VideoItem(
                    id = v.id,
                    title = v.title,
                    thumb = v.default_thumb?.src,
                    embedUrl = v.embed,
                    pageUrl = v.url,
                    length = v.length_min,
                    views = v.views,
                    rating = v.rate,
                    tags = v.keywords.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(12),
                )
            },
            page = s.page,
            totalPages = s.total_pages,
        )
    }

    private companion object { const val BASE = "https://www.eporner.com/api/v2" }
}
