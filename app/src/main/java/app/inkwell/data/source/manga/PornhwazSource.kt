package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: pornhwaz.com. */
class PornhwazSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://www.pornhwaz.com"
    override val id = "pornhwaz"
    override val name = "Pornhwaz (18+)"
    override val seriesPath = "webtoon"
}
