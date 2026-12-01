package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: nhentaiyaoi.com. */
class NHentaiYaoiSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://nhentaiyaoi.com"
    override val id = "nhentaiyaoi"
    override val name = "nHentai Yaoi (18+)"
    override val seriesPath = "manga"
}
