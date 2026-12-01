package com.streamfinder.app.web

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Jednoduchý blokovač reklam pro WebView: zahazuje požadavky na známé reklamní
 * a pop-under sítě a říká, kam smí hlavní okno přejít.
 */
object AdBlocker {

    /** Domény webu, které se smí otevřít v hlavním okně (bombuj střídá koncovky). */
    fun isAllowedMainFrame(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return host.contains("bombuj.")
    }

    /** Podřetězce hostů reklamních / pop-under / trackovacích sítí. */
    private val AD_HOST_PARTS = listOf(
        // Google reklamy
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google",
        "pagead2.", "adsbygoogle",
        // pop-under a „push“ sítě běžné na streamovacích webech
        "popads", "popcash", "propellerads", "propu.sh", "onclickads", "onclckads", "onclkds",
        "adsterra", "exoclick", "exosrv", "juicyads", "trafficjunky", "hilltopads", "clickadu",
        "adcash", "admaven", "ad-maven", "monetag", "galaksion", "richpush", "pushhouse",
        "a-ads.com", "adnxs.com", "rubiconproject", "pubmatic", "openx.net", "criteo",
        "taboola", "outbrain", "mgid.com", "revcontent", "bidvertiser", "clickaine",
        "realsrv.com", "tsyndicate.com", "magsrv.com", "dtscout.com", "dtscdn.com",
        "acscdn.com", "aclib", "highperformanceformat", "profitablegatecpm", "effectivegatecpm",
        "highcpmgate", "displayvertising", "zeroredirect", "redirectvoluum", "voluumtrk",
        "1xbet", "betano", "tipsport.cz/affil", "fortuna.cz/affil",
        // trackery
        "google-analytics.com", "googletagmanager.com", "hotjar.com", "yandex.ru/metrika",
        "mc.yandex", "facebook.net", "connect.facebook"
    )

    private val AD_PATH_PARTS = listOf("/pop.js", "/popunder", "/pop-under", "/ads.js", "/adframe", "/banner")

    fun isAd(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return false
        if (AD_HOST_PARTS.any { host.contains(it) }) return true
        val path = uri.path?.lowercase() ?: return false
        return AD_PATH_PARTS.any { path.contains(it) }
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /** CSS, které schová typické reklamní prvky. */
    const val HIDE_ADS_CSS = """
        ins.adsbygoogle, [id^='div-gpt-ad'],
        [class*='reklama'], [id*='reklama'], [class*='banner-ad'], [class*='popunder']
        { display: none !important; visibility: hidden !important; }
    """

    /**
     * JS spouštěný po načtení stránky: vloží CSS, a ~15 s opakovaně hledá
     * překryv „Zatvoriť reklamu“ a zavírá ho.
     */
    val CLEANUP_JS = """
        (function() {
          if (window.__kineckoClean) return; window.__kineckoClean = true;
          try {
            var st = document.createElement('style');
            st.textContent = "${HIDE_ADS_CSS.replace("\n", " ").trim()}";
            (document.head || document.documentElement).appendChild(st);
          } catch (e) {}
          function closeAds() {
            var els = document.querySelectorAll('a, button, div, span');
            for (var i = 0; i < els.length; i++) {
              var el = els[i];
              if (el.children.length > 3) continue;
              var t = (el.textContent || '').trim();
              if (/^zatvori[tť]\s+reklamu/i.test(t)) {
                var box = el.closest('[style*="fixed"], [style*="absolute"], [class*="reklam"], [id*="reklam"], [class*="overlay"], [class*="modal"]');
                try { el.click(); } catch (e) {}
                if (box && box !== document.body) box.style.display = 'none';
                var next = el.nextElementSibling;
                if (next) { try { next.click(); } catch (e) {} }
              }
            }
          }
          closeAds();
          var n = 0, timer = setInterval(function() { closeAds(); if (++n > 30) clearInterval(timer); }, 500);
          window.open = function() { return null; };
        })();
    """.trimIndent()
}
