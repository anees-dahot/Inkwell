package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Yuri manga incl. 18+, Madara theme: lilymanga.net. */
class LilyMangaSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://lilymanga.net"
    override val id = "lilymanga"
    override val name = "LilyManga (18+)"
    override val seriesPath = "comic"
}
