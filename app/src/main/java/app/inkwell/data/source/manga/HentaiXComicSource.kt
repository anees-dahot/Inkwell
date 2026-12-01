package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), Madara theme: hentaixcomic.com. */
class HentaiXComicSource(client: OkHttpClient) : AdultMadaraSource(client) {
    override val baseUrl = "https://hentaixcomic.com"
    override val id = "hentaixcomic"
    override val name = "HentaiXComic (18+)"
    override val seriesPath = "manga"
}
