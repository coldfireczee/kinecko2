package com.streamfinder.app

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.streamfinder.app.adapter.VideoAdapter
import com.streamfinder.app.model.VideoItem
import com.streamfinder.app.scraper.BombujScraper
import com.streamfinder.app.web.WebSearcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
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
    private lateinit var layoutManager: LinearLayoutManager
    private val scraper = BombujScraper()
    private lateinit var webSearcher: WebSearcher

    private var currentCategory = "filmy"
    private var currentQuery = ""

    // Stav prohlížení (bez hledání) – stránkování seznamu
    private var currentPage = 0
    private var hasMorePages = true
    private var isLoading = false
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        setupRecyclerView()
        setupListeners()

        webSearcher = WebSearcher(this)
        webSearcher.preload(scraper.searchPageUrl(BombujScraper.CATEGORY_FILM))

        // Hned po spuštění ukaž nejnovější filmy, ať obrazovka není prázdná.
        reload()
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
        searchButton.setOnClickListener { submitSearch() }

        searchEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                submitSearch()
                true
            } else false
        }

        tabFilms.setOnClickListener { selectCategory("filmy") }
        tabSeries.setOnClickListener { selectCategory("serialy") }

        swipeRefresh.setOnRefreshListener { reload() }
    }

    private fun setupRecyclerView() {
        videoAdapter = VideoAdapter { onVideoItemClicked(it) }
        layoutManager = LinearLayoutManager(this)
        recyclerView.layoutManager = layoutManager
        recyclerView.adapter = videoAdapter

        // Nekonečné scrollování v režimu prohlížení
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || isLoading || !hasMorePages || currentQuery.isNotEmpty()) return
                val lastVisible = layoutManager.findLastVisibleItemPosition()
                if (lastVisible >= videoAdapter.itemCount - 4) loadNextPage()
            }
        })
    }

    private fun selectCategory(category: String) {
        if (category == currentCategory) return
        currentCategory = category
        val films = category == "filmy"
        tabFilms.setBackgroundResource(if (films) R.drawable.tab_selected else R.drawable.tab_unselected)
        tabSeries.setBackgroundResource(if (films) R.drawable.tab_unselected else R.drawable.tab_selected)
        tabFilms.setTextColor(getColor(if (films) android.R.color.white else R.color.text_secondary))
        tabSeries.setTextColor(getColor(if (films) R.color.text_secondary else android.R.color.white))
        reload()
    }

    private fun submitSearch() {
        currentQuery = searchEditText.text.toString().trim()
        hideKeyboard()
        reload()
    }

    /** Prázdný dotaz = seznam nejnovějších, jinak hledání. */
    private fun reload() {
        loadJob?.cancel()
        isLoading = false
        currentPage = 0
        hasMorePages = true
        videoAdapter.submitList(emptyList())

        if (currentQuery.isEmpty()) loadNextPage() else performSearch()
    }

    private fun loadNextPage() {
        val page = currentPage + 1
        val category = currentCategory
        isLoading = true
        showLoading(firstPage = page == 1)

        loadJob = lifecycleScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    if (category == "filmy") scraper.listMovies(page) else scraper.listSeries(page)
                }
                val merged = (videoAdapter.currentList + items).distinctBy { it.videoUrl }
                val added = merged.size - videoAdapter.currentList.size
                currentPage = page
                if (added == 0) hasMorePages = false

                if (merged.isEmpty()) {
                    showEmpty("Seznam je prázdný – web možná změnil strukturu.")
                } else {
                    videoAdapter.submitList(merged)
                    showResults()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("MainActivity", "Načtení stránky $page selhalo", e)
                if (videoAdapter.itemCount == 0) {
                    showEmpty("Chyba při načítání: ${e.message}")
                } else {
                    Toast.makeText(this@MainActivity, "Chyba: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                isLoading = false
                hideLoading()
            }
        }
    }

    private fun performSearch() {
        val query = currentQuery
        val category = currentCategory
        isLoading = true
        showLoading(firstPage = true)

        loadJob = lifecycleScope.launch {
            try {
                val results = searchViaWeb(query, category)
                if (results.isEmpty()) {
                    showEmpty("Nic nenalezeno pro \"$query\"")
                } else {
                    videoAdapter.submitList(results)
                    showResults()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("MainActivity", "Hledání '$query' selhalo", e)
                showEmpty("Chyba při vyhledávání: ${e.message}")
            } finally {
                isLoading = false
                hideLoading()
            }
        }
    }

    /**
     * Hlavní cesta: vyhledávací pole webu ve skrytém WebView.
     * U seriálů zkusí nejdřív serialy.bombuj.si, pak společné hledání na www.
     * Když WebView selže úplně, zkusí přímý HTTP request (odhad parametrů).
     */
    private suspend fun searchViaWeb(query: String, category: String): List<VideoItem> {
        val cat = if (category == "filmy") BombujScraper.CATEGORY_FILM else BombujScraper.CATEGORY_SERIAL
        val pages = if (cat == BombujScraper.CATEGORY_SERIAL)
            listOf(scraper.searchPageUrl(BombujScraper.CATEGORY_SERIAL), scraper.searchPageUrl(BombujScraper.CATEGORY_FILM))
        else
            listOf(scraper.searchPageUrl(BombujScraper.CATEGORY_FILM))

        var lastError: Exception? = null
        var webAnswered = false
        for (page in pages) {
            try {
                val html = webSearcher.search(page, query)
                val items = withContext(Dispatchers.Default) { scraper.parseSearchHtml(html, page, cat) }
                Log.d("MainActivity", "Hledání přes web ($page): ${html.length} znaků HTML, ${items.size} položek")
                if (items.isNotEmpty()) return items
                if (html.isNotEmpty()) webAnswered = true
            } catch (e: TimeoutCancellationException) {
                Log.w("MainActivity", "Hledání přes web ($page) vypršelo")
                lastError = Exception("Web neodpověděl včas")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainActivity", "Hledání přes web ($page) selhalo", e)
                lastError = e
            }
        }

        // Web odpověděl, jen nic nenašel → opravdu nic není.
        if (webAnswered) return emptyList()

        // Záloha: přímý HTTP request
        return try {
            withContext(Dispatchers.IO) {
                if (cat == BombujScraper.CATEGORY_FILM) scraper.searchMovies(query) else scraper.searchSeries(query)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw lastError ?: e
        }
    }

    override fun onDestroy() {
        if (::webSearcher.isInitialized) webSearcher.destroy()
        super.onDestroy()
    }

    private fun onVideoItemClicked(videoItem: VideoItem) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra("video_url", videoItem.videoUrl)
            putExtra("video_title", videoItem.title)
        }
        startActivity(intent)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(searchEditText.windowToken, 0)
        searchEditText.clearFocus()
    }

    private fun showLoading(firstPage: Boolean) {
        if (firstPage && !swipeRefresh.isRefreshing) {
            progressBar.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
            emptyTextView.visibility = View.GONE
        }
    }

    private fun hideLoading() {
        progressBar.visibility = View.GONE
        swipeRefresh.isRefreshing = false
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
