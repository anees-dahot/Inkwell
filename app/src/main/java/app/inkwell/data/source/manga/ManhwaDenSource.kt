package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+) manhwa, Madara theme: manhwaden.com. */
class ManhwaDenSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://manhwaden.com"
    override val id = "manhwaden"
    override val name = "ManhwaDen (18+)"
    override val seriesPath = "manga"
}
