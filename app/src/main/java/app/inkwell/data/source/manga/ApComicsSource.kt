package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: apcomics.org. */
class ApComicsSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://apcomics.org"
    override val id = "apcomics"
    override val name = "AP Comics (18+)"
    override val seriesPath = "manga"
}
