package app.inkwell.data.video

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class SavedVideo(
    val sourceId: String,
    val id: String,
    val title: String,
    val thumb: String? = null,
    val embedUrl: String? = null,
    val pageUrl: String,
    val length: String = "",
    val views: Long = 0,
    val rating: String = "",
    val tags: List<String> = emptyList(),
    val addedAt: Long = 0,
) {
    fun toItem() = VideoItem(id, title, thumb, embedUrl, pageUrl, length, views, rating, tags)
}

@Serializable
data class HistoryEntry(val video: SavedVideo, val watchedAt: Long, val positionMs: Long, val durationMs: Long) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    /** Worth offering "continue": past 10s and under 95%. */
    val resumable: Boolean get() = positionMs > 10_000 && (durationMs <= 0 || positionMs < durationMs * 0.95)
}

fun VideoItem.toSaved(sourceId: String, addedAt: Long = 0) =
    SavedVideo(sourceId, id, title, thumb, embedUrl, pageUrl, length, views, rating, tags, addedAt)

/** Favourites and watch history for the 18+ video section. */
class VideoLibrary(context: Context, private val incognito: () -> Boolean) {
    private val sp = context.applicationContext.getSharedPreferences("video_library", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val favSer = ListSerializer(SavedVideo.serializer())
    private val histSer = ListSerializer(HistoryEntry.serializer())

    private val _favourites = MutableStateFlow(load("favourites", favSer))
    val favourites: StateFlow<List<SavedVideo>> = _favourites
    private val _history = MutableStateFlow(load("history", histSer))
    val history: StateFlow<List<HistoryEntry>> = _history

    private fun <T> load(key: String, ser: kotlinx.serialization.KSerializer<List<T>>): List<T> =
        runCatching { json.decodeFromString(ser, sp.getString(key, null) ?: "[]") }.getOrDefault(emptyList())

    @Synchronized private fun saveFav(l: List<SavedVideo>) {
        _favourites.value = l; sp.edit().putString("favourites", json.encodeToString(favSer, l)).apply()
    }
    @Synchronized private fun saveHist(l: List<HistoryEntry>) {
        _history.value = l; sp.edit().putString("history", json.encodeToString(histSer, l)).apply()
    }

    fun isFavourite(sourceId: String, id: String) = _favourites.value.any { it.sourceId == sourceId && it.id == id }

    fun toggleFavourite(sourceId: String, v: VideoItem) {
        val cur = _favourites.value
        if (cur.any { it.sourceId == sourceId && it.id == v.id }) saveFav(cur.filterNot { it.sourceId == sourceId && it.id == v.id })
        else saveFav(listOf(v.toSaved(sourceId, System.currentTimeMillis())) + cur)
    }

    fun positionFor(sourceId: String, id: String): HistoryEntry? =
        _history.value.firstOrNull { it.video.sourceId == sourceId && it.video.id == id }

    /** Records progress; no-op in incognito. */
    fun recordProgress(video: SavedVideo, positionMs: Long, durationMs: Long) {
        if (incognito()) return
        val rest = _history.value.filterNot { it.video.sourceId == video.sourceId && it.video.id == video.id }
        saveHist((listOf(HistoryEntry(video, System.currentTimeMillis(), positionMs, durationMs)) + rest).take(300))
    }

    fun removeFromHistory(sourceId: String, id: String) =
        saveHist(_history.value.filterNot { it.video.sourceId == sourceId && it.video.id == id })

    fun clearHistory() = saveHist(emptyList())
}
