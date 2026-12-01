package com.streamfinder.app.web

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Vyhledávání přes skutečné vyhledávací pole bombuje.
 *
 * Web hledá živě přes AJAX (POST na náhodně pojmenovaný .php). Místo hádání
 * parametrů načteme stránku v neviditelném WebView, vepíšeme dotaz do jejího
 * pole, necháme její vlastní JS udělat request a přečteme HTML, které vloží
 * do našeptávače.
 *
 * Volat jen z hlavního vlákna.
 */
@SuppressLint("SetJavaScriptEnabled")
class WebSearcher(activity: Activity) {

    companion object {
        private const val TAG = "WebSearcher"
        private const val RESULT_TIMEOUT_MS = 9000L
        private const val POLL_MS = 300L
    }

    private val webView = WebView(activity)
    private var loadedUrl: String? = null
    private var pageReady = false
    private val readyWaiters = mutableListOf<() -> Unit>()

    init {
        CookieManager.getInstance().setAcceptCookie(true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkImage = true // obrázky nepotřebujeme, zrychlí to načtení
            javaScriptCanOpenWindowsAutomatically = false
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (AdBlocker.isAd(request.url)) AdBlocker.emptyResponse() else null

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && !AdBlocker.isAllowedMainFrame(request.url)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                pageReady = false
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pageReady = true
                val waiters = readyWaiters.toList()
                readyWaiters.clear()
                waiters.forEach { it() }
            }
        }

        // WebView musí být v hierarchii, jinak ho systém může uspat.
        // Dáme ho pod obsah aktivity, průhledný a bez dotyků.
        webView.alpha = 0f
        webView.isClickable = false
        webView.isFocusable = false
        webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        activity.findViewById<ViewGroup>(android.R.id.content).addView(
            webView, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    /** Předem načte stránku, ať je první hledání rychlé. */
    fun preload(homeUrl: String) {
        if (loadedUrl != homeUrl) {
            loadedUrl = homeUrl
            pageReady = false
            webView.loadUrl(homeUrl)
        }
    }

    /** Vrátí HTML našeptávače s výsledky (může být prázdné). */
    suspend fun search(homeUrl: String, query: String): String = withTimeout(25000) {
        ensureLoaded(homeUrl)
        delay(300) // ať si stránka stihne navázat své handlery

        val started = evaluate(startSearchJs(query))
        Log.d(TAG, "Start hledání '$query' na $homeUrl: $started")
        if (started != "ok") throw IllegalStateException("Na stránce nebylo nalezeno vyhledávací pole ($started)")

        var last = ""
        var stableRounds = 0
        val deadline = System.currentTimeMillis() + RESULT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            delay(POLL_MS)
            val html = evaluate(COLLECT_JS)
            val hasResults = html.contains("online-film-") || html.contains("serial-")
            if (hasResults && html == last) {
                if (++stableRounds >= 2) return@withTimeout html
            } else {
                stableRounds = 0
            }
            last = html
        }
        last
    }

    private suspend fun ensureLoaded(homeUrl: String) {
        if (loadedUrl == homeUrl && pageReady) return
        suspendCancellableCoroutine { cont ->
            readyWaiters.add { if (cont.isActive) cont.resume(Unit) }
            if (loadedUrl != homeUrl) {
                loadedUrl = homeUrl
                pageReady = false
                webView.loadUrl(homeUrl)
            }
        }
    }

    private suspend fun evaluate(js: String): String = suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(js) { raw ->
            val value = try {
                (JSONTokener(raw).nextValue() as? String).orEmpty()
            } catch (e: Exception) {
                ""
            }
            if (cont.isActive) cont.resume(value)
        }
    }

    private fun startSearchJs(query: String): String {
        val q = org.json.JSONObject.quote(query)
        return """
            (function(q) {
              var inputs = [].slice.call(document.querySelectorAll(
                'input[type=text], input[type=search], input:not([type])'));
              if (!inputs.length) return 'noinput';
              var inp = inputs.filter(function(i) {
                return /hlad|h[lľ]ada|search|dotaz|query|^q$|vyhl/i.test(
                  (i.name || '') + ' ' + (i.id || '') + ' ' + (i.placeholder || '') + ' ' + (i.className || ''));
              })[0] || inputs[0];

              // Zachytáváme všechno, co stránka po napsání dotazu vloží do DOM.
              if (window.__kObs) window.__kObs.disconnect();
              window.__kAdded = [];
              window.__kObs = new MutationObserver(function(muts) {
                muts.forEach(function(m) {
                  m.addedNodes.forEach(function(n) { if (n.nodeType === 1) window.__kAdded.push(n); });
                });
              });
              window.__kObs.observe(document.body, { childList: true, subtree: true });

              inp.focus();
              inp.value = q;
              ['keydown', 'keypress', 'input', 'keyup', 'change'].forEach(function(t) {
                var ev = t.indexOf('key') === 0
                  ? new KeyboardEvent(t, { bubbles: true, key: q.slice(-1) })
                  : new Event(t, { bubbles: true });
                inp.dispatchEvent(ev);
              });
              if (window.jQuery) { try { jQuery(inp).trigger('keyup').trigger('input'); } catch (e) {} }
              return 'ok';
            })($q);
        """.trimIndent()
    }

    private val COLLECT_JS = """
        (function() {
          var seen = [], html = '';
          (window.__kAdded || []).forEach(function(n) {
            if (!n.isConnected) return;
            for (var i = 0; i < seen.length; i++) if (seen[i].contains(n)) return;
            seen.push(n);
          });
          seen.forEach(function(n) { html += n.outerHTML; });
          return html;
        })();
    """.trimIndent()

    fun destroy() {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }
}
