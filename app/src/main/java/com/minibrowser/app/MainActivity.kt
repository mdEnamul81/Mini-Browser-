package com.minibrowser.app

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import android.webkit.*

class MainActivity : Activity() {
    private lateinit var browser: WebView
    private lateinit var address: EditText
    private lateinit var pageProgress: ProgressBar
    private val home = "https://www.google.com"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 32, 78)
        buildScreen()
        browser.loadUrl(home)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 6, 8, 6); setBackgroundColor(Color.rgb(12, 32, 78))
        }
        bar.addView(TextView(this).apply { text = "🌐"; textSize = 22f; setPadding(0,0,8,0); setTextColor(Color.WHITE) })
        address = EditText(this).apply {
            hint = "Search or enter website"; textSize = 14f; setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO; setPadding(12,0,8,0)
            setBackgroundColor(Color.WHITE); setTextColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(0, 48, 1f)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) { navigate(this.text.toString()); true } else false
            }
        }
        bar.addView(address)
        bar.addView(makeButton("Go") { navigate(address.text.toString()) })
        root.addView(bar)

        pageProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; visibility = View.GONE }
        root.addView(pageProgress, LinearLayout.LayoutParams(-1, 3))
        browser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    return if (uri.scheme == "http" || uri.scheme == "https") false else {
                        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Exception) {}; true
                    }
                }
                override fun onPageFinished(view: WebView?, url: String?) { address.setText(url ?: "") }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, value: Int) {
                    this@MainActivity.pageProgress.progress = value
                    this@MainActivity.pageProgress.visibility = if (value in 1..99) View.VISIBLE else View.GONE
                }
            }
            setDownloadListener { url, agent, disposition, mime, _ ->
                try {
                    val name = URLUtil.guessFileName(url, disposition, mime)
                    val req = DownloadManager.Request(Uri.parse(url)).addRequestHeader("User-Agent", agent)
                        .setMimeType(mime).setTitle(name)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                    Toast.makeText(this@MainActivity, "Download started", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) { Toast.makeText(this@MainActivity, "Download failed", Toast.LENGTH_SHORT).show() }
            }
        }
        root.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER; setBackgroundColor(Color.rgb(244,247,252)) }
        nav.addView(makeButton("‹") { if (browser.canGoBack()) browser.goBack() })
        nav.addView(makeButton("›") { if (browser.canGoForward()) browser.goForward() })
        nav.addView(makeButton("⌂") { browser.loadUrl(home) })
        nav.addView(makeButton("↻") { browser.reload() })
        nav.addView(makeButton("⋮") { showMenu() })
        root.addView(nav)
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 16f; minWidth = 48; setPadding(4,0,4,0)
        layoutParams = LinearLayout.LayoutParams(0, 48, 1f); setOnClickListener { action() }
    }

    private fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        val target = when {
            value.startsWith("https://") || value.startsWith("http://") -> value
            value.contains(" ") || !value.contains(".") -> "https://www.google.com/search?q=" + Uri.encode(value)
            else -> "https://$value"
        }
        browser.loadUrl(target)
    }

    private fun showMenu() {
        val choices = arrayOf("Home", "Share page", "Clear browsing data", "About")
        android.app.AlertDialog.Builder(this).setTitle("Mini Browser").setItems(choices) { _, i ->
            when (i) {
                0 -> browser.loadUrl(home)
                1 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, browser.url ?: "")
                }, "Share page"))
                2 -> {
                    browser.clearHistory(); browser.clearCache(true)
                    CookieManager.getInstance().removeAllCookies(null)
                    Toast.makeText(this, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                }
                3 -> android.app.AlertDialog.Builder(this).setMessage("Mini Browser 1.0")
                    .setPositiveButton("OK", null).show()
            }
        }.show()
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() { if (::browser.isInitialized && browser.canGoBack()) browser.goBack() else super.onBackPressed() }

    override fun onDestroy() { if (::browser.isInitialized) browser.destroy(); super.onDestroy() }
}
