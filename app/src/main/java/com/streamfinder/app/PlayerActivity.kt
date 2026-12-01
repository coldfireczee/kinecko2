package com.streamfinder.app

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.streamfinder.app.web.AdBlocker
import com.streamfinder.app.web.PlayerIsolator
import java.util.concurrent.atomic.AtomicInteger

/**
 * Otevře stránku filmu/seriálu na bombuj.si ve vestavěném prohlížeči a přehrává
 * přímo v něm. Blokuje vyskakovací okna, přesměrování na cizí weby a reklamní domény.
 */
class PlayerActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var blockedCounter: TextView
    private lateinit var viewToggle: TextView

    /** true = ukazuje se jen přehrávač, false = celá stránka bombuje */
    private var playerOnly = true

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private val blocked = AtomicInteger(0)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = findViewById(R.id.webView)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        progress = findViewById(R.id.loadingProgress)
        blockedCounter = findViewById(R.id.blockedCounter)
        viewToggle = findViewById(R.id.viewToggle)

        playerOnly = savedInstanceState?.getBoolean("player_only", true) ?: true
        updateToggleLabel()
        viewToggle.setOnClickListener {
            playerOnly = !playerOnly
            updateToggleLabel()
            webView.reload()
        }

        title = intent.getStringExtra("video_title") ?: "Video"
        val pageUrl = intent.getStringExtra("video_url").orEmpty()

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true) // přehrávače běží v iframech cizích domén
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Vyskakovací okna: povolíme "více oken", ale v onCreateWindow je zahodíme.
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
        }

        webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase()
                // intent://, market:// a podobné = skoro vždy reklama, která chce otevřít jinou appku
                if (scheme in setOf("about", "blob", "data", "javascript")) return false
                if (scheme != "http" && scheme != "https") return countBlocked()
                // Hlavní okno smí zůstat jen na bombuji; přesměrování jinam = reklama.
                if (request.isForMainFrame && !AdBlocker.isAllowedMainFrame(uri)) return countBlocked()
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (AdBlocker.isAd(request.url)) {
                    countBlocked()
                    return AdBlocker.emptyResponse()
                }
                return null
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                injectScripts(view)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                // Úklid spustíme už během načítání, ať překryv s reklamou ani neblikne.
                if (newProgress in 60..99) injectScripts(view)
            }

            // window.open / target=_blank → zahodit
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                countBlocked()
                return false
            }

            // Celá obrazovka pro video z přehrávače
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(view, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                fullscreenContainer.visibility = View.VISIBLE
                webView.visibility = View.INVISIBLE
                viewToggle.visibility = View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                setFullscreenUi(true)
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> exitFullscreen()
                    webView.canGoBack() -> webView.goBack()
                    else -> finish()
                }
            }
        })

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else if (pageUrl.isNotEmpty()) {
            webView.loadUrl(pageUrl)
        } else {
            finish()
        }
    }

    private fun injectScripts(view: WebView) {
        view.evaluateJavascript(AdBlocker.CLEANUP_JS, null)
        if (playerOnly) view.evaluateJavascript(PlayerIsolator.ISOLATE_JS, null)
    }

    private fun updateToggleLabel() {
        viewToggle.text = if (playerOnly) "Celá stránka" else "Jen přehrávač"
    }

    private fun countBlocked(): Boolean {
        val n = blocked.incrementAndGet()
        runOnUiThread {
            blockedCounter.visibility = View.VISIBLE
            blockedCounter.text = "🛡 $n"
        }
        return true
    }

    private fun exitFullscreen() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        webView.visibility = View.VISIBLE
        viewToggle.visibility = View.VISIBLE
        customViewCallback?.onCustomViewHidden()
        customView = null
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setFullscreenUi(false)
    }

    private fun setFullscreenUi(on: Boolean) {
        WindowCompat.setDecorFitsSystemWindows(window, !on)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
        outState.putBoolean("player_only", playerOnly)
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
        CookieManager.getInstance().flush() // ať zůstaneš přihlášený
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
