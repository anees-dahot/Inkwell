package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: mangacrazy.net. */
class MangaCrazySource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://mangacrazy.net"
    override val id = "mangacrazy"
    override val name = "MangaCrazy (18+)"
    override val seriesPath = "manga"
}
