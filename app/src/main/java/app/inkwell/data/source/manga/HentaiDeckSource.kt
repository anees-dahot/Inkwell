package app.inkwell.data.source.manga

import okhttp3.OkHttpClient

/** Adult (18+), MangaThemesia theme: hentaideck.com. */
class HentaiDeckSource(client: OkHttpClient) : MangaThemesiaSource(client) {
    override val baseUrl = "https://hentaideck.com"
    override val id = "hentaideck"
    override val name = "HentaiDeck (18+)"
}
