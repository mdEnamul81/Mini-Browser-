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
    private var lastBrowseAllowed = true
    private var lastProxyMode = false
    private lateinit var modeLabel: TextView
    private val displayProfiles by lazy { BrowserDisplayProfiles(this) }
    private val profilePrefs get() = displayProfiles.displayPrefs()
    private val vpnListener: () -> Unit = {
        if (::browser.isInitialized) {
            val allowed = VpnState.canBrowse
            val modeChanged = lastProxyMode != VpnState.proxyRequired
            browser.settings.blockNetworkLoads = !allowed
            if (!allowed || modeChanged) {
                browser.stopLoading()
                if (modeChanged || lastBrowseAllowed) {
                    showHome()
                    browser.clearHistory()
                }
            }
            lastBrowseAllowed = allowed
            lastProxyMode = VpnState.proxyRequired
            updateModeLabel()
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
        VpnState.restore(this)
        lastBrowseAllowed = VpnState.canBrowse
        lastProxyMode = VpnState.proxyRequired
        buildScreen()
        applyDisplaySettings()
        if (profilePrefs.getBoolean("clear_local_on_exit", false)) clearLocalHistory()
        VpnState.listeners.add(vpnListener)
        browser.settings.blockNetworkLoads = !VpnState.canBrowse
        updateModeLabel()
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
        modeLabel = TextView(this).apply {
            gravity = Gravity.CENTER; textSize = 11f; setPadding(dp(6),dp(4),dp(6),dp(4)); setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(9,27,57))
            setOnClickListener { ProxyPanel(this@MainActivity).show() }
        }
        column.addView(modeLabel, LinearLayout.LayoutParams(-1, -2))

        browser = WebView(this).apply {
            setBackgroundColor(Color.rgb(4, 12, 30))
            settings.javaScriptEnabled = true
            settings.setGeolocationEnabled(false)
            settings.blockNetworkLoads = !VpnState.canBrowse
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    return handleNavigation(uri, request.isForMainFrame)
                }
                @Deprecated("Legacy WebView navigation")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    return if (url == null) true else handleNavigation(Uri.parse(url), true)
                }
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    if (!VpnState.canBrowse && request?.url?.scheme in listOf("http", "https")) {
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
            setDownloadListener { url, agent, disposition, mime, _ ->
                if (VpnState.proxyRequired || !VpnState.canBrowse) {
                    Toast.makeText(this@MainActivity, "External downloads disabled in proxy mode", Toast.LENGTH_LONG).show()
                } else try {
                    val uri = Uri.parse(url)
                    if (uri.scheme != "https" && uri.scheme != "http") throw IllegalArgumentException()
                    val name = URLUtil.guessFileName(url, disposition, mime)
                    val req = DownloadManager.Request(uri).addRequestHeader("User-Agent", agent ?: "")
                        .setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                    Toast.makeText(this@MainActivity, "Download started", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Download failed", Toast.LENGTH_SHORT).show()
                }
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
            "◎\nProfile" to { showProfileList() }
        )
        shortcuts.forEach { (label, action) ->
            rail.addView(TextView(this).apply {
                text = label; textSize = 10f; gravity = Gravity.CENTER
                setTextColor(Color.WHITE); setPadding(dp(7), dp(8), dp(7), dp(8))
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(dp(68), dp(56)))
        }
        val railWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val toggle = TextView(this).apply {
            gravity = Gravity.CENTER; textSize = 22f; setTextColor(Color.rgb(85,205,255))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(9,27,57)); setStroke(dp(1),Color.rgb(0,125,170)); cornerRadius = dp(8).toFloat()
            }
        }
        railWrap.addView(toggle, LinearLayout.LayoutParams(dp(24),dp(44)))
        railWrap.addView(rail, LinearLayout.LayoutParams(dp(76),-2))
        val menuPrefs = getSharedPreferences("browser_ui", MODE_PRIVATE)
        var expanded = menuPrefs.getBoolean("rail_expanded", true)
        fun applyRail() {
            rail.visibility = if (expanded) View.VISIBLE else View.GONE
            toggle.text = if (expanded) "›" else "‹"
            toggle.contentDescription = if (expanded) "Hide shortcuts" else "Show shortcuts"
        }
        toggle.setOnClickListener {
            expanded = !expanded
            menuPrefs.edit().putBoolean("rail_expanded", expanded).apply()
            applyRail()
        }
        applyRail()
        val railParams = FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT or Gravity.CENTER_VERTICAL)
        railParams.rightMargin = dp(2)
        root.addView(railWrap, railParams)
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
        h1{font-size:25px;letter-spacing:4px;margin:0 0 5px} .sub{color:#a8c7e9;letter-spacing:3px;font-size:11px;white-space:nowrap}
        form{display:flex;margin:30px auto 18px;max-width:520px;background:#f8fbff;border-radius:30px;padding:5px 8px}
        input{border:0;outline:0;background:transparent;color:#111;padding:12px;font-size:16px;min-width:0;flex:1}
        button{border:0;border-radius:24px;background:#087de2;color:white;padding:0 18px;font-size:15px}
        .shortcuts{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:6px;max-width:420px;margin:25px auto 0}
        .shortcut{display:flex;flex-direction:column;align-items:center;gap:8px;text-decoration:none;color:#e5efff;font-size:clamp(10px,2.9vw,12px);white-space:nowrap;min-width:0}
        .shortcut-icon{display:flex;align-items:center;justify-content:center;width:46px;height:46px;max-width:100%;border-radius:14px;background:#f8fbff;box-shadow:0 3px 12px #020c20a0}
        .shortcut-icon svg{width:28px;height:28px;display:block}
        .shortcut:active .shortcut-icon{transform:scale(.94)}
        .shortcut:focus-visible{outline:2px solid #00c9ff;border-radius:10px}
        .hint{color:#9bb8d8;font-size:12px;margin-top:30px}
        </style></head><body><div class="wrap"><div class="logo"><div><div class="mark">M</div><h1>Mini</h1><div class="sub">BROWSER</div></div></div>
        <form onsubmit="event.preventDefault();let q=document.getElementById('q').value.trim();if(q)location.href='mini://search?q='+encodeURIComponent(q)">
        <input id="q" type="text" enterkeyhint="go" autocomplete="off" placeholder="Search or enter URL"><button type="submit">Search</button></form>
        <div class="shortcuts" aria-label="Website shortcuts">
          <a class="shortcut" href="https://www.google.com/"><span class="shortcut-icon"><svg viewBox="0 0 48 48" aria-hidden="true">
            <path fill="#4285F4" d="M43.61 24.46c0-1.37-.12-2.69-.35-3.96H24v7.49h11a9.4 9.4 0 0 1-4.08 6.17v5.19h6.61c3.87-3.56 6.08-8.81 6.08-14.89z"/>
            <path fill="#34A853" d="M24 44c5.51 0 10.13-1.83 13.51-4.96l-6.61-5.19c-1.84 1.23-4.2 1.96-6.9 1.96-5.31 0-9.82-3.59-11.43-8.42H5.74v5.32A20 20 0 0 0 24 44z"/>
            <path fill="#FBBC05" d="M12.57 27.39a12 12 0 0 1 0-6.78v-5.32H5.74a20 20 0 0 0 0 17.42z"/>
            <path fill="#EA4335" d="M24 12.19c3 0 5.69 1.03 7.81 3.04l5.86-5.86A19.17 19.17 0 0 0 24 4 20 20 0 0 0 5.74 15.29l6.83 5.32C14.18 15.78 18.69 12.19 24 12.19z"/>
          </svg></span><span>Google</span></a>
          <a class="shortcut" href="https://www.youtube.com/"><span class="shortcut-icon"><svg viewBox="0 0 48 48" aria-hidden="true"><rect x="2" y="9" width="44" height="30" rx="9" fill="#FF0033"/><path d="M20 16.5 33 24 20 31.5z" fill="white"/></svg></span><span>YouTube</span></a>
          <a class="shortcut" href="https://www.facebook.com/"><span class="shortcut-icon"><svg viewBox="0 0 48 48" aria-hidden="true"><circle cx="24" cy="24" r="22" fill="#0866FF"/><path d="M27.5 46V28h6l.9-7h-6.9v-4.4c0-2 .6-3.4 3.5-3.4h3.7V7.1c-.6-.1-2.8-.3-5.4-.3-5.4 0-9.1 3.3-9.1 9.3V21h-6.1v7h6.1v18z" fill="white"/></svg></span><span>Facebook</span></a>
          <a class="shortcut" href="https://mail.google.com/"><span class="shortcut-icon"><svg viewBox="0 0 48 48" aria-hidden="true"><path fill="#4285F4" d="M4 13 12 19V39H6a2 2 0 0 1-2-2z"/><path fill="#34A853" d="M36 19 44 13V37a2 2 0 0 1-2 2h-6z"/><path fill="#EA4335" d="M12 10 24 19 36 10V20L24 29 12 20z"/><path fill="#C5221F" d="M4 13V11c0-4 4-5 7-3l1 2v10z"/><path fill="#FBBC04" d="m36 10 1-2c3-2 7-1 7 3v2l-8 7z"/></svg></span><span>Gmail</span></a>
          <a class="shortcut" href="https://www.instagram.com/"><span class="shortcut-icon"><svg viewBox="0 0 48 48" aria-hidden="true"><defs><radialGradient id="ig" cx="25%" cy="100%" r="120%"><stop stop-color="#FEDA75"/><stop offset=".35" stop-color="#FA7E1E"/><stop offset=".62" stop-color="#D62976"/><stop offset="1" stop-color="#4F5BD5"/></radialGradient></defs><rect x="2" y="2" width="44" height="44" rx="13" fill="url(#ig)"/><rect x="11" y="11" width="26" height="26" rx="8" fill="none" stroke="white" stroke-width="3"/><circle cx="24" cy="24" r="6.5" fill="none" stroke="white" stroke-width="3"/><circle cx="33" cy="15.5" r="1.8" fill="white"/></svg></span><span>Instagram</span></a>
        </div>
        <div style="margin-top:24px"><a href="mini://google-account" style="display:inline-block;color:#b7e9ff;text-decoration:none;border:1px solid #387797;border-radius:12px;padding:12px 16px;font-size:14px">Create Google Account</a></div>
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
        VpnState.setProxyRequired(this, true)
        VpnState.publish("Connecting", "Starting VPN service...", false, true)
        try {
            val intent = Intent(this, ProxyVpnService::class.java).putExtra("profile", profile.json().toString())
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (_: Exception) {
            VpnState.publish("Error", "Could not start VPN service", false, false)
        }
    }

    fun disconnectProxy() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Switch to Direct Mode?")
            .setMessage("Disconnect the proxy and use your normal internet connection? Websites will see your normal public IP.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Disconnect") { _, _ ->
                if (!VpnState.busy && !VpnState.online) {
                    VpnState.setProxyRequired(this, false)
                    VpnState.publish("Disconnected", "Direct mode: your normal public IP is used.", false, false)
                } else {
                    VpnState.publish("Disconnecting", "Browsing blocked", false, true)
                    try { startService(Intent(this, ProxyVpnService::class.java).setAction("STOP")) }
                    catch (_: Exception) { VpnState.publish("Error", "Disconnect failed; browsing remains blocked.", false, false) }
                }
            }.show()
    }

    private fun updateModeLabel() {
        if (!::modeLabel.isInitialized) return
        modeLabel.text = when {
            VpnState.online -> "● Proxy Connected"
            VpnState.proxyRequired -> "● Proxy mode — browsing blocked"
            else -> "● Direct Mode — normal IP"
        }
        modeLabel.setTextColor(if (VpnState.online) Color.rgb(74,222,128) else Color.rgb(186,207,235))
    }

    private fun handleNavigation(uri: Uri, mainFrame: Boolean): Boolean {
        if (uri.scheme == "mini" && uri.host == "google-account") {
            if (mainFrame) openGoogleAccount()
            return true
        }
        if (uri.scheme == "mini" && uri.host == "search") {
            if (mainFrame) navigate(uri.getQueryParameter("q") ?: "")
            return true
        }
        if (uri.scheme != "http" && uri.scheme != "https") return true
        if (!VpnState.canBrowse) {
            if (mainFrame) Toast.makeText(this, "Proxy not verified; browsing blocked", Toast.LENGTH_SHORT).show()
            return true
        }
        return false
    }

    private fun openGoogleAccount() {
        if (VpnState.proxyRequired || VpnState.busy || VpnState.online) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Google Account")
                .setMessage("For account creation, use your normal connection. Mini Browser proxy is not applied to external browsers. Disconnect the proxy yourself before opening Google.")
                .setPositiveButton("OK", null).show()
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Create Google Account")
            .setMessage("Open Google's official signup page in your normal browser? You will complete Google's verification there. Mini Browser will not collect your password or verification code.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open browser") { _, _ ->
                if (VpnState.proxyRequired || VpnState.busy || VpnState.online) {
                    Toast.makeText(this, "Disconnect the proxy before opening Google", Toast.LENGTH_LONG).show()
                } else try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://accounts.google.com/signup"))
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                    startActivity(intent)
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(this, "Install or enable a supported browser", Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    fun openIpCheck() {
        if (VpnState.canBrowse) navigate("https://ipinfo.io/")
        else Toast.makeText(this, "Proxy not verified; browsing blocked", Toast.LENGTH_SHORT).show()
    }

    private fun showDownloads() {
        browser.loadDataWithBaseURL(null, "<html><body style='background:#071225;color:white;font-family:Arial;padding:24px'><h2>Downloads</h2><p>Downloaded files are available in your phone's Downloads folder.</p></body></html>", "text/html", "UTF-8", null)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        val target = when {
            value.startsWith("https://", true) || value.startsWith("http://", true) -> value
            value.none { it.isWhitespace() } &&
                (value.substringBefore('/').substringBefore(':').contains('.') ||
                    value.startsWith("localhost")) -> "https://" + value
            else -> "https://www.google.com/search?q=" + Uri.encode(value)
        }
        if (VpnState.canBrowse) browser.loadUrl(target)
        else Toast.makeText(this, "Proxy not verified; browsing blocked", Toast.LENGTH_SHORT).show()
    }

    private fun applyDisplaySettings() {
        if (!::browser.isInitialized) return
        val wide = profilePrefs.getBoolean("wide_layout", false)
        browser.settings.useWideViewPort = true
        browser.settings.loadWithOverviewMode = wide
        browser.settings.builtInZoomControls = wide
        browser.settings.displayZoomControls = false
        browser.settings.textZoom = profilePrefs.getInt("text_zoom", 100).coerceIn(75, 150)
        // Display settings only. Do not override device identifiers or user agent.
    }

    private fun clearLocalHistory() {
        if (::browser.isInitialized) {
            browser.clearHistory()
            browser.clearCache(true)
            browser.clearFormData()
        }
    }

    private fun profileLocale(): java.util.Locale =
        java.util.Locale.forLanguageTag(profilePrefs.getString("clock_language", "en") ?: "en")

    private fun profileClock(): String {
        val id = profilePrefs.getString("clock_zone", "System") ?: "System"
        val zone = if (id == "System") java.util.TimeZone.getDefault() else java.util.TimeZone.getTimeZone(id)
        val fmt = java.text.SimpleDateFormat("EEE, dd MMM yyyy  HH:mm z", profileLocale())
        fmt.timeZone = zone
        return fmt.format(java.util.Date()) + "\nDisplay zone: " + zone.id
    }

    private fun chooseDisplayZone() {
        val ids = listOf("System") + java.util.TimeZone.getAvailableIDs().filter { it.contains('/') }.sorted()
        val current = profilePrefs.getString("clock_zone", "System")
        android.app.AlertDialog.Builder(this)
            .setTitle("Time Zone (display only)")
            .setSingleChoiceItems(ids.toTypedArray(), ids.indexOf(current).coerceAtLeast(0)) { d, i ->
                profilePrefs.edit().putString("clock_zone", ids[i]).apply()
                d.dismiss(); showMenu()
            }.setNegativeButton("Cancel") { _, _ -> showMenu() }.show()
    }

    private fun editProfileName(create: Boolean, parent: android.app.Dialog) {
        val input = EditText(this).apply {
            hint = "Profile name"
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
            if (!create) setText(displayProfiles.active.name)
        }
        val editor = android.app.AlertDialog.Builder(this)
            .setTitle(if (create) "Create New Profile" else "Rename Profile")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null).create()
        editor.setOnShowListener {
            editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString()
                val ok = if (create) displayProfiles.create(name) else displayProfiles.rename(name)
                if (!ok) input.error = "Enter a name (maximum 50 profiles)"
                else {
                    applyDisplaySettings()
                    editor.dismiss(); parent.dismiss(); showMenu()
                }
            }
        }
        editor.show()
    }

    private fun openProfileEditor(create: Boolean, parent: android.app.Dialog) {
        val p = profilePrefs
        val initial = if(create) ProfileEditorValues("","","System","en",false,100)
        else ProfileEditorValues(displayProfiles.active.name,p.getString("start_page","") ?: "",
            p.getString("clock_zone","System") ?: "System",p.getString("clock_language","en") ?: "en",
            p.getBoolean("wide_layout",false),p.getInt("text_zoom",100))
        ProfileEditorDialog(this,initial,create) { values ->
            val saved = if(create) displayProfiles.create(values.name) else displayProfiles.rename(values.name)
            if(saved) {
                profilePrefs.edit().putString("start_page",values.startPage)
                    .putString("clock_zone",values.clockZone).putString("clock_language",values.clockLanguage)
                    .putBoolean("wide_layout",values.wideLayout).putInt("text_zoom",values.textZoom).apply()
                applyDisplaySettings()
                parent.dismiss()
                showProfileList()
            }
            saved
        }.show()
    }

    private fun openProfileStartPage() {
        val url = profilePrefs.getString("start_page","") ?: ""
        if(url.isBlank()) showHome()
        else if(VpnState.canBrowse) navigate(url)
        else {
            showHome()
            Toast.makeText(this,"Proxy not verified; browsing blocked",Toast.LENGTH_SHORT).show()
        }
    }

    private fun showProfileList() {
        val bg = Color.rgb(10,17,30)
        val muted = Color.rgb(168,186,208)
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18),dp(24),dp(18),dp(24))
            setBackgroundColor(bg)
        }
        fun textLabel(value: String, size: Float, color: Int) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            setPadding(0,dp(4),0,dp(4))
        }
        fun button(value: String, action: () -> Unit) = Button(this).apply {
            text = value; isAllCaps = false; setTextColor(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(68,62,145)); cornerRadius = dp(10).toFloat()
            }
            setOnClickListener { action() }
        }
        body.addView(textLabel("Browser Profiles",25f,Color.WHITE))
        body.addView(textLabel(displayProfiles.all().size.toString() + " configured · Local display preferences",13f,muted))
        body.addView(button("+ New Profile") {
            openProfileEditor(true,dialog)
        },LinearLayout.LayoutParams(-1,dp(48)).apply { topMargin = dp(12); bottomMargin = dp(12) })
        for (profile in displayProfiles.all()) {
            val active = profile.key == displayProfiles.active.key
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14),dp(12),dp(14),dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.rgb(20,31,49))
                    setStroke(dp(1), if (active) Color.rgb(43,174,141) else Color.rgb(48,65,89))
                    cornerRadius = dp(14).toFloat()
                }
            }
            card.addView(textLabel(profile.name,18f,Color.WHITE))
            card.addView(textLabel(if(active) "● Active" else "Saved profile",13f,
                if(active) Color.rgb(85,222,160) else muted))
            card.addView(textLabel("Local display profile",12f,muted))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(button(if(active) "Open" else "Use Profile") {
                displayProfiles.switchTo(profile.key)
                applyDisplaySettings()
                dialog.dismiss()
                openProfileStartPage()
            },LinearLayout.LayoutParams(0,dp(44),1f).apply { marginEnd = dp(8) })
            actions.addView(button(if(active) "Edit" else "Use & Edit") {
                displayProfiles.switchTo(profile.key)
                applyDisplaySettings()
                dialog.dismiss()
                showMenu()
            },LinearLayout.LayoutParams(0,dp(44),1f))
            card.addView(actions)
            body.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(12) })
        }
        body.addView(textLabel("Profiles share website sessions and network settings. They do not change device identity.",13f,muted))
        body.addView(button("VPN / Proxy Settings") { dialog.dismiss(); ProxyPanel(this).show() },LinearLayout.LayoutParams(-1,dp(48)).apply { topMargin = dp(8) })
        body.addView(button("Close") { dialog.dismiss() },LinearLayout.LayoutParams(-1,dp(48)).apply { topMargin = dp(8) })
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg); addView(body,android.view.ViewGroup.LayoutParams(-1,-2))
        }
        dialog.setContentView(scroll)
        dialog.window?.statusBarColor = bg
        dialog.window?.navigationBarColor = bg
        dialog.show()
    }

    private fun showMenu() {
        val bg = Color.rgb(11,17,36)
        val cyan = Color.rgb(52,193,243)
        val muted = Color.rgb(170,184,208)
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20),dp(18),dp(20),dp(24))
            setBackgroundColor(bg)
        }
        fun label(t: String, size: Float = 14f, color: Int = muted): TextView =
            TextView(this).apply { text = t; textSize = size; setTextColor(color); setPadding(0,dp(8),0,dp(8)) }
        fun action(t: String, run: () -> Unit) {
            val v = Button(this).apply {
                text = t; isAllCaps = false; setTextColor(Color.WHITE)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.rgb(19,35,61)); setStroke(dp(1),Color.rgb(32,89,127)); cornerRadius = dp(10).toFloat()
                }
                setOnClickListener { run() }
            }
            body.addView(v,LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin = dp(8) })
        }
        body.addView(label("Edit Profile",25f,cyan))
        action("‹ All Profiles") { dialog.dismiss(); showProfileList() }
        action("Edit Name, Start Page & Display") { openProfileEditor(false,dialog) }
        body.addView(label("Browser Profiles",18f,cyan))
        body.addView(label("Active profile: " + displayProfiles.active.name,16f,Color.WHITE))
        val localId = label("Browser Profile ID:\n" + displayProfiles.active.id,14f,Color.WHITE)
        localId.setTextIsSelectable(true)
        body.addView(localId)
        body.addView(label("Local display preferences only. Profiles share website sessions and do not change phone identifiers, browser fingerprints, network identity or cookies."))
        action("Create New Profile") { editProfileName(true,dialog) }
        action("Switch Profile") {
            val profiles = displayProfiles.all()
            android.app.AlertDialog.Builder(this).setTitle("Switch Profile")
                .setSingleChoiceItems(profiles.map { it.name }.toTypedArray(),
                    profiles.indexOfFirst { it.key == displayProfiles.active.key }) { d,i ->
                    displayProfiles.switchTo(profiles[i].key)
                    applyDisplaySettings()
                    d.dismiss(); dialog.dismiss(); showMenu()
                }.setNegativeButton("Cancel",null).show()
        }
        action("Rename Profile") { editProfileName(false,dialog) }
        action("Generate New Profile ID") {
            android.app.AlertDialog.Builder(this).setTitle("Change local profile ID?")
                .setMessage("Only the local label ID changes. Existing website sessions and settings stay the same.")
                .setNegativeButton("Cancel",null).setPositiveButton("Generate") { _,_ ->
                    displayProfiles.regenerateId()
                    localId.text = "Browser Profile ID:\n" + displayProfiles.active.id
                    Toast.makeText(this,"Local profile ID saved",Toast.LENGTH_SHORT).show()
                }.show()
        }
        action("Delete Profile") {
            if (displayProfiles.all().size <= 1) {
                Toast.makeText(this,"Keep at least one profile",Toast.LENGTH_SHORT).show()
            } else android.app.AlertDialog.Builder(this).setTitle("Delete this display profile?")
                .setMessage("Only this profile's saved display preferences will be removed.")
                .setNegativeButton("Cancel",null).setPositiveButton("Delete") { _,_ ->
                    displayProfiles.deleteActive()
                    applyDisplaySettings()
                    dialog.dismiss(); showMenu()
                }.show()
        }
        body.addView(label("Changes are saved automatically."))
        body.addView(label("Connection",18f,cyan))
        val connection = label(VpnState.title + "\n" + VpnState.detail)
        body.addView(connection)
        val refresh: () -> Unit = { connection.text = VpnState.title + "\n" + VpnState.detail }
        action("VPN / Proxy Profiles") { dialog.dismiss(); ProxyPanel(this).show() }
        action("Check IP in Browser") { dialog.dismiss(); openIpCheck() }
        action("Create Google Account") { dialog.dismiss(); openGoogleAccount() }
        body.addView(label("Clock & Language",18f,cyan))
        body.addView(label(profileClock(),16f,Color.WHITE))
        body.addView(label("Clock and date display only. Websites and the Android system retain their actual time zone and language."))
        action("Choose Time Zone") { dialog.dismiss(); chooseDisplayZone() }
        action("Clock Language") {
            val tags = arrayOf("en","bn","ru","de","fr","es","ar","hi")
            val labels = arrayOf("English","বাংলা","Русский","Deutsch","Français","Español","العربية","हिन्दी")
            val selected = tags.indexOf(profilePrefs.getString("clock_language","en")).coerceAtLeast(0)
            android.app.AlertDialog.Builder(this).setTitle("Clock language")
                .setSingleChoiceItems(labels,selected) { d,i ->
                    profilePrefs.edit().putString("clock_language",tags[i]).apply()
                    d.dismiss(); dialog.dismiss(); showMenu()
                }.setNegativeButton("Cancel",null).show()
        }
        body.addView(label("Device Information",18f,cyan))
        body.addView(label("Manufacturer: " + android.os.Build.MANUFACTURER +
            "\nModel: " + android.os.Build.MODEL +
            "\nAndroid: " + android.os.Build.VERSION.RELEASE +
            "\nSystem time zone: " + java.util.TimeZone.getDefault().id +
            "\nSystem language: " + java.util.Locale.getDefault().displayLanguage))
        body.addView(label("Actual device information. No device identity or fingerprint is modified."))
        body.addView(label("Browser Display",18f,cyan))
        val layout = Switch(this).apply {
            text = "Wide page layout & zoom"; setTextColor(Color.WHITE)
            isChecked = profilePrefs.getBoolean("wide_layout",false)
            setOnCheckedChangeListener { _,checked ->
                profilePrefs.edit().putBoolean("wide_layout",checked).apply()
                applyDisplaySettings()
            }
        }
        body.addView(layout)
        val zoomText = label("Text size: " + profilePrefs.getInt("text_zoom",100) + "%")
        body.addView(zoomText)
        body.addView(SeekBar(this).apply {
            max = 75; progress = profilePrefs.getInt("text_zoom",100).coerceIn(75,150)-75
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    val percent = value+75
                    zoomText.text = "Text size: " + percent + "%"
                    if (fromUser) {
                        profilePrefs.edit().putInt("text_zoom",percent).apply()
                        applyDisplaySettings()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
        body.addView(label("Privacy",18f,cyan))
        body.addView(label("Website location access: Blocked\nProxy mode blocks browsing when the VPN is not verified."))
        val cleanup = Switch(this).apply {
            text = "Clear local history and cache on close"; setTextColor(Color.WHITE)
            isChecked = profilePrefs.getBoolean("clear_local_on_exit",false)
            setOnCheckedChangeListener { _,checked ->
                profilePrefs.edit().putBoolean("clear_local_on_exit",checked).apply()
            }
        }
        body.addView(cleanup)
        body.addView(label("Also clears local history and cache on the next launch. This is not a separate incognito profile and does not hide activity from websites."))
        action("Clear History & Cache") {
            android.app.AlertDialog.Builder(this).setTitle("Clear history and cache?")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear") { _,_ ->
                    clearLocalHistory()
                    Toast.makeText(this,"Local browsing data cleared",Toast.LENGTH_SHORT).show()
                }.show()
        }
        action("Clear Cookies & Site Data") {
            android.app.AlertDialog.Builder(this).setTitle("Clear cookies and site data?")
                .setMessage("This signs you out of websites in Mini Browser.")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear") { _,_ ->
                    browser.stopLoading()
                    android.webkit.WebStorage.getInstance().deleteAllData()
                    CookieManager.getInstance().removeAllCookies {
                        CookieManager.getInstance().flush()
                        Toast.makeText(this,"Cookies and site data cleared",Toast.LENGTH_SHORT).show()
                    }
                    showHome()
                }.show()
        }
        action("Home") { dialog.dismiss(); showHome() }
        action("Share Page") {
            val url = browser.url ?: ""
            if (url.startsWith("https://") || url.startsWith("http://"))
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT,url)
                },"Share page"))
        }
        body.addView(label("Mini Browser 2.3",13f))
        action("Save & Close") { dialog.dismiss(); showProfileList() }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg); addView(body, android.view.ViewGroup.LayoutParams(-1,-2))
        }
        dialog.setContentView(scroll)
        dialog.window?.statusBarColor = bg
        dialog.window?.navigationBarColor = bg
        VpnState.listeners.add(refresh)
        dialog.setOnDismissListener { VpnState.listeners.remove(refresh) }
        dialog.show()
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        if (::browser.isInitialized && browser.canGoBack()) browser.goBack() else showHome()
    }

    override fun onDestroy() {
        VpnState.listeners.remove(vpnListener)
        if (::browser.isInitialized) {
            if (isFinishing && profilePrefs.getBoolean("clear_local_on_exit",false)) clearLocalHistory()
            browser.destroy()
        }
        super.onDestroy()
    }
}