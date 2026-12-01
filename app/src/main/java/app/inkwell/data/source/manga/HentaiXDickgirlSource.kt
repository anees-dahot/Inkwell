package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: hentaixdickgirl.com. */
class HentaiXDickgirlSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://hentaixdickgirl.com"
    override val id = "hentaixdickgirl"
    override val name = "HentaiXDickgirl (18+)"
    override val seriesPath = "manga"
}
