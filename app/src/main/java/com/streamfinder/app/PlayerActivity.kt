package com.streamfinder.app

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.PlayerView
import com.streamfinder.app.scraper.BombujScraper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

class PlayerActivity : AppCompatActivity() {

    private lateinit var playerView: PlayerView
    private lateinit var loadingProgress: ProgressBar
    private lateinit var errorText: TextView
    private var player: ExoPlayer? = null
    private val scraper = BombujScraper()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        playerView = findViewById(R.id.playerView)
        loadingProgress = findViewById(R.id.loadingProgress)
        errorText = findViewById(R.id.errorText)

        val videoUrl = intent.getStringExtra("video_url") ?: ""
        val videoTitle = intent.getStringExtra("video_title") ?: "Video"

        title = videoTitle

        if (videoUrl.isNotEmpty()) {
            loadAndPlayVideo(videoUrl)
        } else {
            showError("Neplatná URL videa")
        }
    }

    private fun loadAndPlayVideo(pageUrl: String) {
        loadingProgress.visibility = View.VISIBLE

        lifecycleScope.launch {
            try {
                val streamUrl = withContext(Dispatchers.IO) {
                    scraper.resolveVideoUrl(pageUrl)
                }

                if (streamUrl != null) {
                    initializePlayer(streamUrl)
                } else {
                    showError("Nepodařilo se nalézt video stream")
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showError("Chyba: ${e.message}")
            } finally {
                loadingProgress.visibility = View.GONE
            }
        }
    }

    private fun initializePlayer(videoUri: String) {
        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            playerView.player = exoPlayer

            val okHttpClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        .header("Referer", "https://bombuj.si/")
                        .build()
                    chain.proceed(request)
                }
                .build()

            val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)

            val mediaItem = MediaItem.fromUri(Uri.parse(videoUri))

            if (videoUri.contains(".m3u8")) {
                val mediaSource: MediaSource = HlsMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(mediaItem)
                exoPlayer.setMediaSource(mediaSource)
            } else {
                exoPlayer.setMediaItem(mediaItem)
            }

            exoPlayer.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    showError("Chyba přehrávání: ${error.message}")
                }
            })

            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    private fun showError(message: String) {
        loadingProgress.visibility = View.GONE
        errorText.visibility = View.VISIBLE
        errorText.text = message
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onResume() {
        super.onResume()
        player?.play()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
