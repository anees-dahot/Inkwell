package app.inkwell.data.video

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Seek thumbnails: grabs frames from the lowest-quality MP4 stream (if the video has one) with
 * MediaMetadataRetriever. Frames are cached per 10 second bucket. When there is no MP4, or the
 * retriever can't open it, [frameAt] just returns null and the UI shows only the time bubble.
 */
class SeekPreview(streams: List<VideoStream>) {
    private val stream: VideoStream? = streams.filter { !it.hls }
        .minByOrNull { if (it.height > 0) it.height else Int.MAX_VALUE }

    private val cache = LruCache<Long, Bitmap>(48)
    private val lock = Mutex()
    private var retriever: MediaMetadataRetriever? = null
    @Volatile private var broken = false
    @Volatile private var closed = false

    val available: Boolean get() = stream != null && !broken

    private fun bucket(ms: Long) = (ms.coerceAtLeast(0) / BUCKET_MS)

    /** Cached frame for this position, no IO. */
    fun cachedAt(ms: Long): Bitmap? = cache.get(bucket(ms))

    suspend fun frameAt(ms: Long): Bitmap? {
        val s = stream ?: return null
        if (broken || closed) return null
        val b = bucket(ms)
        cache.get(b)?.let { return it }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (broken || closed) return@withLock null
                cache.get(b)?.let { return@withLock it }
                runCatching {
                    val r = retriever ?: MediaMetadataRetriever().also {
                        it.setDataSource(s.url, s.headers)
                        retriever = it
                    }
                    val t = b * BUCKET_MS * 1000L
                    val bmp = if (android.os.Build.VERSION.SDK_INT >= 27)
                        r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
                    else r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) cache.put(b, bmp)
                    bmp
                }.getOrElse {
                    broken = true
                    runCatching { retriever?.release() }
                    retriever = null
                    null
                }
            }
        }
    }

    fun close() {
        closed = true
        CoroutineScope(Dispatchers.IO).launch {
            lock.withLock {
                runCatching { retriever?.release() }
                retriever = null
            }
        }
    }

    private companion object { const val BUCKET_MS = 10_000L }
}
