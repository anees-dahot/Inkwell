package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: manga18x.net. */
class Manga18xSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://manga18x.net"
    override val id = "manga18x"
    override val name = "Manga 18x (18+)"
    override val seriesPath = "manga"
}
