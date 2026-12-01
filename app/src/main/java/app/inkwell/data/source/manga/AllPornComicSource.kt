package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: allporncomic.io. */
class AllPornComicSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://allporncomic.io"
    override val id = "allporncomic"
    override val name = "AllPornComic (18+)"
    override val seriesPath = "manga"
}
