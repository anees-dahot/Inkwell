package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: doujindistrict.com. */
class DoujinDistrictSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://doujindistrict.com"
    override val id = "doujindistrict"
    override val name = "DoujinDistrict (18+)"
    override val seriesPath = "manga"
}
