package com.streamfinder.app.scraper

import android.util.Log
import com.streamfinder.app.model.VideoItem
import org.jsoup.Connection
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URI

/**
 * Scraper pro bombuj.si.
 *
 * Struktura webu (ověřeno 12/2026):
 *  - filmy:   https://www.bombuj.si          detail = /online-film-{slug}
 *             seznam = /zanre/obr/all.php?page=N&sort=id&title=1&zaner=all  (16 filmů / stránka)
 *             obálka = /images/covers/all/{slug}.jpg
 *  - seriály: https://serialy.bombuj.si      detail = /serial-{slug}
 *             seznam = /zoznam-serialov/podla-zanru/index.php?page=N&zaner=all&sort=id&nazov=1&dab=
 *             obálka = /images/covers/{slug}.jpg
 *  - hledání: živé AJAX vyhledávání (POST na náhodně pojmenovaný .php soubor, např.
 *             4154q37rpc4dsvbp.php). Endpoint i název parametru se zjišťují za běhu
 *             ze skriptů na úvodní stránce, takže přežijí i přejmenování souboru.
 */
class BombujScraper {

    companion object {
        private const val TAG = "BombujScraper"

        const val MOVIES_BASE = "https://www.bombuj.si"
        const val SERIES_BASE = "https://serialy.bombuj.si"

        private const val MOVIES_HOME = "$MOVIES_BASE/uvod.php"
        private const val SERIES_HOME = "$SERIES_BASE/"

        // Poslední známý endpoint (z DevTools) – použije se, když ho nenajdeme ve skriptech.
        private const val MOVIES_SEARCH_FALLBACK = "$MOVIES_BASE/4154q37rpc4dsvbp.php"

        // Když neznáme název parametru, pošleme dotaz pod všemi běžnými jmény.
        // PHP si vezme ten svůj a ostatní ignoruje.
        private val SEARCH_PARAM_GUESSES = listOf(
            "queryString", "q", "query", "search", "searchText", "text", "term",
            "hladaj", "hladat", "hladanie", "vyraz", "dotaz", "nazov", "keyword", "s"
        )

        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val TIMEOUT = 15000

        const val CATEGORY_FILM = "film"
        const val CATEGORY_SERIAL = "serial"

        private val FILM_PATH = Regex("""/online-film-([a-z0-9][a-z0-9-]*)""", RegexOption.IGNORE_CASE)
        private val SERIAL_PATH = Regex("""/serial-([a-z0-9][a-z0-9-]*)""", RegexOption.IGNORE_CASE)
        private val YEAR_IN_SLUG = Regex("""-((?:19|20)\d{2})$""")
        private val TITLE_WITH_YEAR = Regex("""^(.+?)\s*\(((?:19|20)\d{2})\)""")
        private val TRAILING_BADGES = Regex("""\s+((?:CZ|SK|EN|TIT|DAB)\b.*?)?\s*(\d{1,3}\s*%)?\s*$""")
    }

    private data class SearchEndpoint(val url: String, val param: String?)

    private val endpointCache = mutableMapOf<String, SearchEndpoint?>()

    // ==================== SEZNAMY ====================

    fun listMovies(page: Int): List<VideoItem> {
        val url = "$MOVIES_BASE/zanre/obr/all.php?page=$page&sort=id&title=1&zaner=all"
        return parseItems(fetchDocument(url), CATEGORY_FILM)
    }

    fun listSeries(page: Int): List<VideoItem> {
        val url = "$SERIES_BASE/zoznam-serialov/podla-zanru/index.php?page=$page&zaner=all&sort=id&nazov=1&dab="
        return parseItems(fetchDocument(url), CATEGORY_SERIAL)
    }

    // ==================== HLEDÁNÍ ====================

    fun searchMovies(query: String): List<VideoItem> =
        search(MOVIES_HOME, query, MOVIES_SEARCH_FALLBACK, CATEGORY_FILM)

    fun searchSeries(query: String): List<VideoItem> {
        // Seriály mají vlastní subdoménu. Když tam vyhledávání nenajdeme,
        // zkusíme společné vyhledávání na www (může vracet i seriály).
        val own = try {
            search(SERIES_HOME, query, null, CATEGORY_SERIAL)
        } catch (e: IOException) {
            Log.w(TAG, "Hledání na serialy.bombuj.si selhalo: ${e.message}")
            emptyList()
        }
        if (own.isNotEmpty()) return own
        return search(MOVIES_HOME, query, MOVIES_SEARCH_FALLBACK, CATEGORY_SERIAL)
    }

    private fun search(homeUrl: String, query: String, fallbackEndpoint: String?, category: String): List<VideoItem> {
        val endpoint = discoverSearchEndpoint(homeUrl)
            ?: fallbackEndpoint?.let { SearchEndpoint(it, null) }
            ?: return emptyList()

        val conn = baseConnection(endpoint.url)
            .method(Connection.Method.POST)
            .referrer(homeUrl)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", originOf(homeUrl))

        if (endpoint.param != null) {
            conn.data(endpoint.param, query)
        } else {
            SEARCH_PARAM_GUESSES.forEach { conn.data(it, query) }
        }

        val response = conn.execute()
        checkStatus(response, endpoint.url)
        Log.d(TAG, "Hledání '$query' -> ${endpoint.url} (param=${endpoint.param ?: "odhad"}), ${response.bodyAsBytes().size} B")

        return parseItems(response.parse(), null).filter { it.category == category }
    }

    /**
     * Najde ve skriptech úvodní stránky AJAX volání vyhledávání: URL .php souboru a název parametru.
     */
    private fun discoverSearchEndpoint(homeUrl: String): SearchEndpoint? {
        synchronized(endpointCache) {
            if (endpointCache.containsKey(homeUrl)) return endpointCache[homeUrl]
        }

        val found = try {
            val doc = fetchDocument(homeUrl)
            val scripts = doc.select("script:not([src])").joinToString("\n") { it.data() }
            findEndpointInJs(scripts)?.let { (rel, param) ->
                SearchEndpoint(URI(homeUrl).resolve(rel).toString(), param)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Nepodařilo se zjistit endpoint hledání z $homeUrl: ${e.message}")
            null
        }

        Log.d(TAG, "Endpoint hledání pro $homeUrl: $found")
        synchronized(endpointCache) { endpointCache[homeUrl] = found }
        return found
    }

    private fun findEndpointInJs(js: String): Pair<String, String?>? {
        // $.post("x.php", {param: ...})  /  $.post("x.php", "param=" + ...)
        Regex("""\$\.(?:post|get)\(\s*["']([^"']+\.php)["']\s*,\s*(?:\{\s*["']?(\w+)["']?\s*:|["'](\w+)=)""")
            .find(js)?.let { m ->
                return m.groupValues[1] to (m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { null })
            }

        // $.ajax({ url: "x.php", ..., data: {param: ...} | data: "param=" })
        Regex("""url\s*:\s*["']([^"']+\.php)["']""").find(js)?.let { m ->
            val tail = js.substring(m.range.last, minOf(js.length, m.range.last + 600))
            val param = Regex("""data\s*:\s*(?:\{\s*["']?(\w+)["']?\s*:|["'](\w+)=)""").find(tail)
                ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            return m.groupValues[1] to param
        }

        // XMLHttpRequest: xhr.open("POST", "x.php") ... xhr.send("param=" + ...)
        Regex("""\.open\(\s*["']POST["']\s*,\s*["']([^"']+\.php)["']""", RegexOption.IGNORE_CASE).find(js)?.let { m ->
            val tail = js.substring(m.range.last, minOf(js.length, m.range.last + 800))
            val param = Regex("""\.send\(\s*["'](\w+)=""").find(tail)?.groupValues?.get(1)
            return m.groupValues[1] to param
        }

        // fetch("x.php", {method: "POST", body: "param=" ...})
        Regex("""fetch\(\s*["']([^"']+\.php)["']""").find(js)?.let { m ->
            val tail = js.substring(m.range.last, minOf(js.length, m.range.last + 800))
            val param = Regex("""["'](\w+)=""").find(tail)?.groupValues?.get(1)
            return m.groupValues[1] to param
        }

        return null
    }

    // ==================== PARSOVÁNÍ ====================

    private class Builder(val url: String, val slug: String, val category: String) {
        var title: String? = null
        var year: String? = null
        var badge: String? = null
        var thumb: String? = null
    }

    /**
     * Projde všechny odkazy na stránce a poskládá z nich položky podle tvaru URL
     * (/online-film-… = film, /serial-… = seriál). Jedna položka mívá víc odkazů
     * (obrázek + název), proto se slučují podle slugu.
     *
     * @param onlyCategory když není null, vrátí jen položky dané kategorie
     */
    private fun parseItems(doc: Document, onlyCategory: String?): List<VideoItem> {
        val items = LinkedHashMap<String, Builder>()

        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").ifEmpty { a.attr("href") }.substringBefore('#')
            val (category, slug) = classify(href) ?: continue
            if (onlyCategory != null && category != onlyCategory) continue

            val b = items.getOrPut("$category:$slug") { Builder(href, slug, category) }

            val img = a.selectFirst("img")
            if (b.thumb == null && img != null) b.thumb = imageSrc(img)

            val rawTitle = (a.selectFirst("h1, h2, h3, h4, h5, b, strong, [class*=title], [class*=nazov]")?.text()
                ?: a.text()).trim()
                .ifEmpty { img?.attr("alt")?.trim().orEmpty() }
                .ifEmpty { a.attr("title").trim() }

            if (rawTitle.isNotEmpty()) {
                val (title, year, badge) = cleanTitle(rawTitle)
                // Preferuj kratší „čistý“ název před dlouhým textem celé kartičky.
                if (title.isNotEmpty() && (b.title == null || title.length < b.title!!.length)) b.title = title
                if (b.year == null) b.year = year
                if (b.badge == null) b.badge = badge
            }
        }

        return items.values.map { b ->
            VideoItem(
                title = b.title ?: humanize(b.slug),
                thumbnailUrl = b.thumb ?: coverFromSlug(b.slug, b.category),
                videoUrl = b.url,
                year = b.year ?: YEAR_IN_SLUG.find(b.slug)?.groupValues?.get(1),
                quality = b.badge,
                category = b.category
            )
        }
    }

    private fun classify(url: String): Pair<String, String>? {
        if (!url.contains("bombuj.", ignoreCase = true)) return null
        FILM_PATH.find(url)?.let { return CATEGORY_FILM to it.groupValues[1].lowercase() }
        SERIAL_PATH.find(url)?.let { return CATEGORY_SERIAL to it.groupValues[1].lowercase() }
        return null
    }

    /** "Street Fighter CZ 65%" -> ("Street Fighter", null, "CZ 65%"),
     *  "Peníze těch tupců (2023) Životopisný / …" -> ("Peníze těch tupců", "2023", null) */
    private fun cleanTitle(raw: String): Triple<String, String?, String?> {
        val text = raw.replace(Regex("""\s+"""), " ").trim()

        TITLE_WITH_YEAR.find(text)?.let { m ->
            return Triple(m.groupValues[1].trim(), m.groupValues[2], null)
        }

        val badgeMatch = TRAILING_BADGES.find(text)
        val badge = badgeMatch?.value?.trim()?.takeIf { it.isNotEmpty() }
        val title = if (badge != null) text.substring(0, badgeMatch.range.first).trim() else text
        return Triple(title.ifEmpty { text }, null, badge)
    }

    private fun imageSrc(img: Element): String? {
        for (attr in listOf("data-src", "data-original", "data-lazy", "src")) {
            val v = img.absUrl(attr).ifEmpty { img.attr(attr) }
            if (v.startsWith("http") && !v.contains("ajax-loader") && !v.startsWith("data:")) return v
        }
        return null
    }

    private fun coverFromSlug(slug: String, category: String): String =
        if (category == CATEGORY_SERIAL) "$SERIES_BASE/images/covers/$slug.jpg"
        else "$MOVIES_BASE/images/covers/all/$slug.jpg"

    private fun humanize(slug: String): String =
        slug.replace(YEAR_IN_SLUG, "").replace('-', ' ').replaceFirstChar { it.uppercase() }

    // ==================== PŘEHRÁVÁNÍ ====================

    /**
     * Z detailní stránky se pokusí vytáhnout přímou URL streamu (video tag, iframe, skripty).
     */
    fun resolveVideoUrl(pageUrl: String): String? {
        return try {
            val doc = fetchDocument(makeFullUrl(pageUrl))

            findDirectVideo(doc)?.let { return it }

            findPlayerPageUrl(doc)?.let { playerPageUrl ->
                findDirectVideo(fetchDocument(playerPageUrl))?.let { return it }
            }

            findVideoIframe(doc)?.let { return resolveEmbeddedVideo(it) }

            null
        } catch (e: Exception) {
            Log.e(TAG, "resolveVideoUrl($pageUrl) selhalo", e)
            null
        }
    }

    private fun findDirectVideo(doc: Document): String? {
        doc.selectFirst("video source[src], source[src], video[src]")?.let {
            val src = it.absUrl("src").ifEmpty { it.attr("src") }
            if (src.isNotEmpty()) return src
        }
        return null
    }

    private fun findPlayerPageUrl(doc: Document): String? =
        doc.selectFirst("a[href*=play], a[href*=player], a[href*=watch], a[href*=prehrat]")?.let {
            makeFullUrl(it.absUrl("href").ifEmpty { it.attr("href") })
        }

    private fun findVideoIframe(doc: Document): String? {
        for (iframe in doc.select("iframe[src]")) {
            val src = iframe.absUrl("src").ifEmpty { iframe.attr("src") }
            if (src.isNotEmpty() && !src.contains("google") && !src.contains("analytics")) return src
        }
        return null
    }

    private fun resolveEmbeddedVideo(url: String, depth: Int = 0): String? {
        if (depth > 5) return null
        return try {
            val doc = fetchDocument(url)

            findDirectVideo(doc)?.let { return it }
            findVideoUrlInScripts(doc)?.let { return it }

            doc.selectFirst("[data-src*=http], [data-video*=http], [data-url*=http]")?.let { el ->
                val src = el.attr("data-src").ifEmpty { el.attr("data-video").ifEmpty { el.attr("data-url") } }
                if (src.isNotEmpty()) return src
            }

            doc.selectFirst("iframe[src]")?.let { el ->
                val next = el.absUrl("src").ifEmpty { el.attr("src") }
                if (next.isNotEmpty()) return resolveEmbeddedVideo(next, depth + 1)
            }
            null
        } catch (e: Exception) {
            Log.e(TAG, "resolveEmbeddedVideo($url) selhalo", e)
            null
        }
    }

    private fun findVideoUrlInScripts(doc: Document): String? {
        val patterns = listOf(
            Regex("""(?:file|source|src|url|video|stream)\s*[:=]\s*['"]([^'"]+\.(?:m3u8|mp4|webm|mkv)[^'"]*)['"]""", RegexOption.IGNORE_CASE),
            Regex("""(https?://[^\s"'<>]+\.(?:m3u8|mp4|webm)[^\s"'<>]*)""", RegexOption.IGNORE_CASE),
        )
        for (script in doc.select("script")) {
            val content = script.data()
            if (content.isEmpty()) continue
            for (p in patterns) {
                val url = p.find(content)?.groupValues?.get(1)
                if (url != null && url.startsWith("http")) return url
            }
        }
        return null
    }

    // ==================== SÍŤ ====================

    private fun makeFullUrl(url: String): String = when {
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "$MOVIES_BASE$url"
        else -> "$MOVIES_BASE/$url"
    }

    private fun originOf(url: String): String = URI(url).let { "${it.scheme}://${it.host}" }

    private fun baseConnection(url: String): Connection =
        Jsoup.connect(url)
            .userAgent(USER_AGENT)
            .header("Accept-Language", "cs-CZ,cs;q=0.9,sk;q=0.8,en;q=0.7")
            .timeout(TIMEOUT)
            .followRedirects(true)
            .ignoreHttpErrors(true)
            .ignoreContentType(true)
            .maxBodySize(0)

    /** Stáhne stránku; při HTTP chybě vyhodí výjimku místo tichého parsování chybové stránky. */
    private fun fetchDocument(url: String): Document {
        val response = baseConnection(url).referrer("$MOVIES_BASE/").execute()
        checkStatus(response, url)
        return response.parse()
    }

    private fun checkStatus(response: Connection.Response, url: String) {
        if (response.statusCode() !in 200..299) {
            throw IOException("HTTP ${response.statusCode()} pro $url")
        }
    }
}
