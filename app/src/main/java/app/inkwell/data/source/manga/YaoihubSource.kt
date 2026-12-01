package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: yaoihub.org. */
class YaoihubSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://yaoihub.org"
    override val id = "yaoihub"
    override val name = "Yaoihub (18+)"
    override val seriesPath = "read"
}
