package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), MangaThemesia theme: hentaidesi.com. */
class HentaiDesiSource(client: OkHttpClient) : MangaThemesiaSource(client) {
    override val baseUrl = "https://hentaidesi.com"
    override val id = "hentaidesi"
    override val name = "Hentai Desi (18+)"
}
