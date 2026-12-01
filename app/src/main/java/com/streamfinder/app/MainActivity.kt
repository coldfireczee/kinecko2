package com.streamfinder.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.streamfinder.app.adapter.VideoAdapter
import com.streamfinder.app.model.VideoItem
import com.streamfinder.app.scraper.BombujScraper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var searchEditText: EditText
    private lateinit var searchButton: Button
    private lateinit var recyclerView: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var emptyTextView: TextView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var tabFilms: Button
    private lateinit var tabSeries: Button

    private lateinit var videoAdapter: VideoAdapter
    private val scraper = BombujScraper()

    private var currentCategory = "filmy"
    private var currentQuery = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        setupListeners()
        setupRecyclerView()
    }

    private fun initViews() {
        searchEditText = findViewById(R.id.searchEditText)
        searchButton = findViewById(R.id.searchButton)
        recyclerView = findViewById(R.id.recyclerView)
        progressBar = findViewById(R.id.progressBar)
        emptyTextView = findViewById(R.id.emptyTextView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        tabFilms = findViewById(R.id.tabFilms)
        tabSeries = findViewById(R.id.tabSeries)
    }

    private fun setupListeners() {
        searchButton.setOnClickListener {
            performSearch()
        }

        searchEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch()
                return@setOnEditorActionListener true
            }
            false
        }

        tabFilms.setOnClickListener {
            currentCategory = "filmy"
            tabFilms.setBackgroundResource(R.drawable.tab_selected)
            tabSeries.setBackgroundResource(R.drawable.tab_unselected)
            if (currentQuery.isNotEmpty()) performSearch()
        }

        tabSeries.setOnClickListener {
            currentCategory = "serialy"
            tabSeries.setBackgroundResource(R.drawable.tab_selected)
            tabFilms.setBackgroundResource(R.drawable.tab_unselected)
            if (currentQuery.isNotEmpty()) performSearch()
        }

        swipeRefresh.setOnRefreshListener {
            if (currentQuery.isNotEmpty()) {
                performSearch()
            }
            swipeRefresh.isRefreshing = false
        }
    }

    private fun setupRecyclerView() {
        videoAdapter = VideoAdapter { videoItem ->
            onVideoItemClicked(videoItem)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = videoAdapter
    }

    private fun performSearch() {
        currentQuery = searchEditText.text.toString().trim()
        if (currentQuery.isEmpty()) {
            Toast.makeText(this, "Zadejte název filmu nebo seriálu", Toast.LENGTH_SHORT).show()
            return
        }

        showLoading(true)

        lifecycleScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    when (currentCategory) {
                        "filmy" -> scraper.searchMovies(currentQuery)
                        "serialy" -> scraper.searchSeries(currentQuery)
                        else -> emptyList()
                    }
                }

                if (results.isEmpty()) {
                    showEmpty("Nic nenalezeno pro \"$currentQuery\"")
                } else {
                    videoAdapter.submitList(results)
                    showResults()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showEmpty("Chyba při vyhledávání: ${e.message}")
            } finally {
                showLoading(false)
            }
        }
    }

    private fun onVideoItemClicked(videoItem: VideoItem) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra("video_url", videoItem.videoUrl)
            putExtra("video_title", videoItem.title)
        }
        startActivity(intent)
    }

    private fun showLoading(isLoading: Boolean) {
        progressBar.visibility = if (isLoading) View.VISIBLE else View.GONE
        if (isLoading) {
            recyclerView.visibility = View.GONE
            emptyTextView.visibility = View.GONE
        }
    }

    private fun showResults() {
        recyclerView.visibility = View.VISIBLE
        emptyTextView.visibility = View.GONE
    }

    private fun showEmpty(message: String) {
        recyclerView.visibility = View.GONE
        emptyTextView.visibility = View.VISIBLE
        emptyTextView.text = message
    }
}
