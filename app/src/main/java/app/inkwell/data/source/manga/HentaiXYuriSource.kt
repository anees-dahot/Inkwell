package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+) yuri manga, Madara theme: hentaixyuri.com. */
class HentaiXYuriSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://hentaixyuri.com"
    override val id = "hentaixyuri"
    override val name = "HentaiXYuri (18+)"
    override val seriesPath = "manga"
}
