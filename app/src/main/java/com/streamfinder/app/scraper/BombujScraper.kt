package com.streamfinder.app.scraper

import com.streamfinder.app.model.VideoItem
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class BombujScraper {

    companion object {
        private const val BASE_URL = "https://bombuj.si"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val REFERER = "https://bombuj.si/"
        private const val TIMEOUT = 15000
    }

    // ==================== SEARCH ====================

    /**
     * Vyhledá filmy
     */
    fun searchMovies(query: String): List<VideoItem> {
        return try {
            val searchUrl = "$BASE_URL/search?dotaz=${encodeQuery(query)}&type=filmy"
            val doc = fetchDocument(searchUrl)
            parseSearchResults(doc, "film")
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /**
     * Vyhledá seriály
     */
    fun searchSeries(query: String): List<VideoItem> {
        return try {
            val searchUrl = "$BASE_URL/search?dotaz=${encodeQuery(query)}&type=serialy"
            val doc = fetchDocument(searchUrl)
            parseSearchResults(doc, "serial")
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    // ==================== VIDEO RESOLUTION ====================

    /**
     * Z detailní stránky filmu/seriálu získá přímou URL na video stream.
     * Postup:
     * 1. Otevře detailní stránku
     * 2. Najde tlačítko/odkaz pro přehrání
     * 3. Otevře stránku přehrávače
     * 4. Najde iframe s video playerem
     * 5. Extrahuje přímou URL streamu (m3u8, mp4, apod.)
     */
    fun resolveVideoUrl(pageUrl: String): String? {
        return try {
            val fullUrl = makeFullUrl(pageUrl)
            val doc = fetchDocument(fullUrl)

            // Krok 1: Zkus najít přímé video na stránce
            val directVideo = findDirectVideo(doc)
            if (directVideo != null) return directVideo

            // Krok 2: Najdi odkaz na stránku přehrávače
            val playerPageUrl = findPlayerPageUrl(doc)
            if (playerPageUrl != null) {
                val playerDoc = fetchDocument(playerPageUrl)
                val playerVideo = findDirectVideo(playerDoc)
                if (playerVideo != null) return playerVideo
            }

            // Krok 3: Zkus najít iframe s video hostingem
            val iframeUrl = findVideoIframe(doc)
            if (iframeUrl != null) {
                return resolveEmbeddedVideo(iframeUrl)
            }

            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // ==================== PARSING ====================

    /**
     * Parsuje výsledky vyhledávání z HTML dokumentu
     */
    private fun parseSearchResults(doc: Document, category: String): List<VideoItem> {
        val results = mutableListOf<VideoItem>()

        // Selektory pro různé možné struktury stránky
        val selectors = listOf(
            ".movie-card",
            ".film-card",
            ".result-item",
            ".search-result",
            ".item",
            ".card",
            "article",
            ".post",
            ".entry"
        )

        var items: List<Element> = emptyList()
        for (selector in selectors) {
            items = doc.select(selector)
            if (items.isNotEmpty()) break
        }

        // Pokud jsme nenašli nic specifického, zkusíme obecné odkazy
        if (items.isEmpty()) {
            val links = doc.select("a[href*=/filmy/], a[href*=/serialy/], a[href*=/film/], a[href*=/serial/]")
            val seenUrls = mutableSetOf<String>()

            for (link in links) {
                val href = link.attr("abs:href").ifEmpty { link.attr("href") }
                val fullUrl = makeFullUrl(href)

                if (fullUrl in seenUrls) continue
                seenUrls.add(fullUrl)

                val title = link.text().trim()
                if (title.isNotEmpty() && title.length > 2) {
                    val img = link.select("img").firstOrNull()
                    val thumbnail = img?.let { getBestImageSrc(it) }

                    results.add(
                        VideoItem(
                            title = title,
                            thumbnailUrl = thumbnail,
                            videoUrl = fullUrl,
                            category = category
                        )
                    )
                }
            }
        } else {
            for (item in items) {
                try {
                    val videoItem = parseItem(item, category)
                    if (videoItem != null) {
                        results.add(videoItem)
                    }
                } catch (e: Exception) {
                    continue
                }
            }
        }

        return results.distinctBy { it.videoUrl }
    }

    /**
     * Parsuje jeden výsledek vyhledávání
     */
    private fun parseItem(item: Element, category: String): VideoItem? {
        // Najdi titulek
        val titleElement = item.select("h2, h3, h4, .title, .name, a").firstOrNull()
        val title = titleElement?.text()?.trim() ?: return null
        if (title.isEmpty()) return null

        // Najdi odkaz
        val linkElement = item.select("a[href]").firstOrNull() ?: return null
        val href = linkElement.attr("abs:href").ifEmpty { linkElement.attr("href") }
        val fullUrl = makeFullUrl(href)

        // Najdi obrázek
        val imgElement = item.select("img").firstOrNull()
        val thumbnail = imgElement?.let { getBestImageSrc(it) }

        // Najdi rok
        val yearElement = item.select(".year, .date, [class*=year]").firstOrNull()
        val year = yearElement?.text()?.trim()?.let {
            val yearRegex = Regex("\\d{4}")
            yearRegex.find(it)?.value
        }

        // Najdi kvalitu
        val qualityElement = item.select(".quality, .hd, .badge, [class*=quality], [class*=hd]").firstOrNull()
        val quality = qualityElement?.text()?.trim()

        return VideoItem(
            title = title,
            thumbnailUrl = thumbnail,
            videoUrl = fullUrl,
            year = year,
            quality = quality,
            category = category
        )
    }

    /**
     * Najde přímé video na stránce (source, video element)
     */
    private fun findDirectVideo(doc: Document): String? {
        // Video element se source
        val source = doc.select("video source[src], source[src]").firstOrNull()
        if (source != null) {
            val src = source.attr("abs:src").ifEmpty { source.attr("src") }
            if (src.isNotEmpty()) return src
        }

        // Video element přímo
        val video = doc.select("video[src]").firstOrNull()
        if (video != null) {
            val src = video.attr("abs:src").ifEmpty { video.attr("src") }
            if (src.isNotEmpty()) return src
        }

        return null
    }

    /**
     * Najde URL stránky přehrávače
     */
    private fun findPlayerPageUrl(doc: Document): String? {
        val playerLinks = doc.select("a[href*=play], a[href*=player], a[href*=watch], a[href*=prehrat]")
        val link = playerLinks.firstOrNull()
        return link?.let {
            val href = it.attr("abs:href").ifEmpty { it.attr("href") }
            makeFullUrl(href)
        }
    }

    /**
     * Najde iframe s video hostingem
     */
    private fun findVideoIframe(doc: Document): String? {
        val iframes = doc.select("iframe[src]")
        for (iframe in iframes) {
            val src = iframe.attr("abs:src").ifEmpty { iframe.attr("src") }
            if (src.isNotEmpty() && !src.contains("google") && !src.contains("analytics")) {
                return src
            }
        }
        return null
    }

    /**
     * Rekurzivně řeší vnořené video stránky (iframe → iframe → stream)
     */
    private fun resolveEmbeddedVideo(url: String, depth: Int = 0): String? {
        if (depth > 5) return null // Ochrana před nekonečnou rekurzí

        return try {
            val doc = fetchDocument(url)

            // Přímý video source
            val directVideo = findDirectVideo(doc)
            if (directVideo != null) return directVideo

            // Hledej v JavaScriptu
            val jsVideoUrl = findVideoUrlInScripts(doc)
            if (jsVideoUrl != null) return jsVideoUrl

            // Hledej v data atribitech
            val dataVideo = doc.select("[data-src*=http], [data-video*=http], [data-url*=http]").firstOrNull()
            if (dataVideo != null) {
                val src = dataVideo.attr("data-src").ifEmpty {
                    dataVideo.attr("data-video").ifEmpty { dataVideo.attr("data-url") }
                }
                if (src.isNotEmpty()) return src
            }

            // Další iframe
            val nextIframe = doc.select("iframe[src]").firstOrNull()
            if (nextIframe != null) {
                val nextUrl = nextIframe.attr("abs:src").ifEmpty { nextIframe.attr("src") }
                if (nextUrl.isNotEmpty()) {
                    return resolveEmbeddedVideo(nextUrl, depth + 1)
                }
            }

            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Hledá video URL v JavaScript kódu na stránce
     */
    private fun findVideoUrlInScripts(doc: Document): String? {
        val scripts = doc.select("script")
        for (script in scripts) {
            val content = script.html()
            if (content.isEmpty()) continue

            // Hledej různé formáty video URL
            val patterns = listOf(
                // file: 'url' nebo source: 'url'
                Regex("""(?:file|source|src|url|video|stream)\s*[:=]\s*['"]([^'"]+\.(?:m3u8|mp4|webm|mkv)[^'"]*)['"]""", RegexOption.IGNORE_CASE),
                // Přímé URL s příponou
                Regex("""(https?://[^\s"'<>\']+\.(?:m3u8|mp4|webm)[^\s"'<>\']*)""", RegexOption.IGNORE_CASE),
                // Embed URL pattern
                Regex("""embed['"]\s*:\s*['"](https?://[^'"]+)['"]""", RegexOption.IGNORE_CASE),
                // HLS stream
                Regex("""(https?://[^\s"'<>\']+\.m3u8[^\s"'<>\']*)""", RegexOption.IGNORE_CASE),
            )

            for (pattern in patterns) {
                val match = pattern.find(content)
                if (match != null) {
                    val url = match.groupValues[1]
                    if (url.isNotEmpty() && url.startsWith("http")) {
                        return url
                    }
                }
            }
        }
        return null
    }

    // ==================== UTILITIES ====================

    /**
     * Získá nejlepší dostupný src obrázku
     */
    private fun getBestImageSrc(img: Element): String? {
        val srcCandidates = listOf(
            img.attr("data-src"),
            img.attr("data-original"),
            img.attr("data-lazy"),
            img.attr("data-srcset")?.split(",")?.firstOrNull()?.trim()?.split(" ")?.firstOrNull(),
            img.attr("src")
        )

        for (src in srcCandidates) {
            if (src != null && src.isNotEmpty() && src.startsWith("http")) {
                return src
            }
        }
        return null
    }

    /**
     * Vytvoří plnou URL z relativní nebo absolutní
     */
    private fun makeFullUrl(url: String): String {
        return when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "$BASE_URL$url"
            else -> "$BASE_URL/$url"
        }
    }

    /**
     * URL-encoduje query string
     */
    private fun encodeQuery(query: String): String {
        return java.net.URLEncoder.encode(query, "UTF-8")
    }

    /**
     * Stáhne HTML dokument
     */
    private fun fetchDocument(url: String): Document {
        return Jsoup.connect(url)
            .userAgent(USER_AGENT)
            .referrer(REFERER)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
            .header("Accept-Language", "cs-CZ,cs;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Accept-Encoding", "gzip, deflate")
            .header("Connection", "keep-alive")
            .timeout(TIMEOUT)
            .followRedirects(true)
            .ignoreHttpErrors(true)
            .get()
    }
}
