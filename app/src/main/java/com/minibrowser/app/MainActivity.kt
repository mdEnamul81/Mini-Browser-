package com.minibrowser.app

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.net.VpnService
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var browser: WebView
    private lateinit var pageProgress: ProgressBar
    private var pendingProfile: ProxyProfile? = null
    private val vpnListener: () -> Unit = {
        if (::browser.isInitialized) {
            browser.settings.blockNetworkLoads = !VpnState.online
            if (!VpnState.online) {
                browser.stopLoading()
            }
        }
    }
    private val home = "https://www.google.com"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the app content below Android's status bar; never draw the URL field underneath it.
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.statusBarColor = Color.rgb(7, 18, 43)
        window.navigationBarColor = Color.rgb(7, 18, 43)
        window.decorView.systemUiVisibility = 0
        buildScreen()
        VpnState.listeners.add(vpnListener)
        browser.settings.blockNetworkLoads = !VpnState.online
        showHome()
    }

    private fun buildScreen() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(4, 12, 30))
            // Apply system bar insets so controls never overlap the Android status/navigation bars.
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                insets
            }
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pageProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
        }
        column.addView(pageProgress, LinearLayout.LayoutParams(-1, dp(3)))

        browser = WebView(this).apply {
            setBackgroundColor(Color.rgb(4, 12, 30))
            settings.javaScriptEnabled = true
            settings.setGeolocationEnabled(false)
            settings.blockNetworkLoads = !VpnState.online
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    if (uri.scheme != "http" && uri.scheme != "https") return true
                    if (!VpnState.online) {
                        Toast.makeText(this@MainActivity, if (VpnState.busy) "Proxy verification in progress" else "Connect a proxy first", Toast.LENGTH_SHORT).show()
                        return true
                    }
                    return false
                }
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    if (!VpnState.online && request?.url?.scheme in listOf("http", "https")) {
                        return WebResourceResponse("text/plain", "UTF-8", 403, "Proxy required",
                            emptyMap(), java.io.ByteArrayInputStream("Connect a proxy first.".toByteArray()))
                    }
                    return null
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                    callback?.invoke(origin, false, false)
                }
                override fun onProgressChanged(view: WebView?, value: Int) {
                    pageProgress.progress = value
                    pageProgress.visibility = if (value in 1..99) View.VISIBLE else View.GONE
                }
            }
            setDownloadListener { _, _, _, _, _ ->
                Toast.makeText(this@MainActivity, "External downloads disabled in proxy-only mode", Toast.LENGTH_LONG).show()
            }
        }
        column.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(-1, -1))

        // Compact floating shortcut rail, similar to the supplied ANP Browser recording.
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(5))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(9, 27, 57))
                setStroke(dp(1), Color.rgb(0, 190, 255))
                cornerRadius = dp(16).toFloat()
            }
        }
        val shortcuts = listOf(
            "⌂\nHome" to { showHome() },
            "⬇\nDownl..." to { showDownloads() },
            "◉\nVPN" to { ProxyPanel(this).show() },
            "◎\nProfile" to { showMenu() }
        )
        shortcuts.forEach { (label, action) ->
            rail.addView(TextView(this).apply {
                text = label; textSize = 10f; gravity = Gravity.CENTER
                setTextColor(Color.WHITE); setPadding(dp(7), dp(8), dp(7), dp(8))
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(dp(68), dp(56)))
        }
        val railParams = FrameLayout.LayoutParams(dp(76), -2, Gravity.RIGHT or Gravity.CENTER_VERTICAL)
        railParams.rightMargin = dp(3)
        root.addView(rail, railParams)
        setContentView(root)
    }

    private fun showHome() {
        browser.loadDataWithBaseURL(null, homeHtml(), "text/html", "UTF-8", null)
    }

    private fun homeHtml() = """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
        *{box-sizing:border-box}body{margin:0;min-height:100vh;color:#fff;font-family:Arial,sans-serif;
        background:radial-gradient(ellipse at 50% 65%,#006b82 0%,#071a3c 42%,#030b20 100%);overflow-x:hidden}
        .wrap{padding:54px 22px 40px;text-align:center}.logo{width:154px;height:154px;border:2px solid #00c9ff;
        border-radius:50%;margin:8px auto 22px;display:flex;align-items:center;justify-content:center;
        box-shadow:0 0 28px #007ca8,inset 0 0 25px #142f77}
        .mark{font-size:62px;font-weight:bold;color:#8bdcff;text-shadow:0 0 14px #5c4dff}
        h1{font-size:25px;letter-spacing:4px;margin:0 0 5px} .sub{color:#a8c7e9;letter-spacing:5px;font-size:12px}
        form{display:flex;margin:30px auto 18px;max-width:520px;background:#f8fbff;border-radius:30px;padding:5px 8px}
        input{border:0;outline:0;background:transparent;color:#111;padding:12px;font-size:16px;min-width:0;flex:1}
        button{border:0;border-radius:24px;background:#087de2;color:white;padding:0 18px;font-size:15px}
        .links{display:flex;justify-content:center;gap:12px;flex-wrap:wrap;margin-top:20px}
        .links a{color:white;text-decoration:none;background:#102d58;border:1px solid #087ba8;border-radius:12px;padding:10px 13px;font-size:13px}
        .hint{color:#9bb8d8;font-size:12px;margin-top:30px}
        </style></head><body><div class="wrap"><div class="logo"><div><div class="mark">M</div><h1>Mini</h1><div class="sub">B R O W S E R</div></div></div>
        <form onsubmit="event.preventDefault();let q=document.getElementById('q').value.trim();if(q){if(/^https?:\\/\\//i.test(q)){location.href=q}else if(/^[^\\s]+\\.[^\\s]+$/.test(q)){location.href='https://'+q}else{location.href='https://www.google.com/search?q='+encodeURIComponent(q)}}">
        <input id="q" placeholder="Search or enter website"><button type="submit">Search</button></form>
        <div class="links"><a href="https://www.google.com">Google</a><a href="https://www.youtube.com">YouTube</a><a href="https://www.facebook.com">Facebook</a><a href="https://mail.google.com">Gmail</a><a href="https://www.instagram.com">Instagram</a></div>
        <div class="hint">Fast · Simple · Private browsing</div></div></body></html>
    """.trimIndent()

    fun connectProfile(profile: ProxyProfile) {
        if (VpnState.busy || VpnState.online) return
        val permission = VpnService.prepare(this)
        if (permission != null) {
            pendingProfile = profile
            startActivityForResult(permission, 101)
        } else launchProxy(profile)
    }

    @Deprecated("Android VPN permission result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 101) {
            val profile = pendingProfile
            pendingProfile = null
            if (resultCode == RESULT_OK && profile != null) launchProxy(profile)
        }
    }

    private fun launchProxy(profile: ProxyProfile) {
        VpnState.publish("Connecting", "Starting VPN service...", false, true)
        try {
            val intent = Intent(this, ProxyVpnService::class.java).putExtra("profile", profile.json().toString())
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (_: Exception) {
            VpnState.publish("Error", "Could not start VPN service", false, false)
        }
    }

    fun disconnectProxy() {
        VpnState.publish("Disconnecting", "Browsing blocked", false, true)
        try { startService(Intent(this, ProxyVpnService::class.java).setAction("STOP")) }
        catch (_: Exception) { VpnState.publish("Disconnected", "Browsing blocked", false, false) }
    }

    private fun showDownloads() {
        browser.loadDataWithBaseURL(null, "<html><body style='background:#071225;color:white;font-family:Arial;padding:24px'><h2>Downloads</h2><p>Downloaded files are available in your phone's Downloads folder.</p></body></html>", "text/html", "UTF-8", null)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        val target = when {
            value.startsWith("https://") || value.startsWith("http://") -> value
            value.contains(" ") || !value.contains(".") -> "https://www.google.com/search?q=" + Uri.encode(value)
            else -> "https://$value"
        }
        if (VpnState.online) browser.loadUrl(target) else Toast.makeText(this, "Connect a proxy first", Toast.LENGTH_SHORT).show()
    }

    private fun showMenu() {
        val choices = arrayOf("Home", "Share page", "Clear browsing data", "About")
        android.app.AlertDialog.Builder(this).setTitle("Mini Browser").setItems(choices) { _, i ->
            when (i) {
                0 -> showHome()
                1 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, browser.url ?: "")
                }, "Share page"))
                2 -> {
                    browser.clearHistory(); browser.clearCache(true)
                    CookieManager.getInstance().removeAllCookies(null)
                    Toast.makeText(this, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                }
                3 -> android.app.AlertDialog.Builder(this).setMessage("Mini Browser 1.4")
                    .setPositiveButton("OK", null).show()
            }
        }.show()
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        if (::browser.isInitialized && browser.canGoBack()) browser.goBack() else showHome()
    }

    override fun onDestroy() {
        VpnState.listeners.remove(vpnListener)
        if (::browser.isInitialized) browser.destroy()
        super.onDestroy()
    }
}