package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: hentai1.io. */
class Hentai1Source(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://hentai1.io"
    override val id = "hentai1"
    override val name = "Hentai1 (18+)"
    override val seriesPath = "manga"
}
