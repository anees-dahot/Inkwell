package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+) manhwa, MangaThemesia theme: hentai20.io. */
class Hentai20Source(client: OkHttpClient) : MangaThemesiaSource(client) {
    override val baseUrl = "https://hentai20.io"
    override val id = "hentai20"
    override val name = "Hentai20 (18+)"
}
