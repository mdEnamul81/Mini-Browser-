package com.minibrowser.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.github.shadowsocks.bg.Tun2proxy
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CopyOnWriteArraySet
import javax.net.ssl.HttpsURLConnection

object VpnState {
    @Volatile var proxyRequired = false
        private set
    val canBrowse: Boolean get() = online || (!proxyRequired && !busy)
    fun restore(context: android.content.Context) {
        proxyRequired = context.getSharedPreferences("browser_mode", 0).getBoolean("proxy_required", false)
        if (!online && !busy) detail = if (proxyRequired) "Proxy mode: browsing blocked until verified." else "Direct mode: your normal public IP is used."
    }
    fun setProxyRequired(context: android.content.Context, value: Boolean) {
        proxyRequired = value
        context.getSharedPreferences("browser_mode", 0).edit().putBoolean("proxy_required", value).commit()
    }
    @Volatile var online = false
        private set
    @Volatile var busy = false
        private set
    @Volatile var title = "Disconnected"
        private set
    @Volatile var detail = "Direct mode: your normal public IP is used."
        private set
    val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    fun publish(state: String, message: String, connected: Boolean, working: Boolean) {
        online = connected
        busy = working
        title = state
        detail = message
        if (Looper.myLooper() == Looper.getMainLooper()) listeners.forEach { it() }
        else handler.post { listeners.forEach { it() } }
    }
}

/** Local TCP relay: only the proxy transport sockets are exempt from the VPN.
 * The browser and its DNS requests remain on the per-app VPN.
 */
private class ProxyRelay(private val vpn: VpnService, private val remote: InetSocketAddress) {
    private val server = ServerSocket().apply { bind(InetSocketAddress("127.0.0.1", 0)) }
    private val pool = Executors.newCachedThreadPool()
    private val sockets = Collections.synchronizedSet(mutableSetOf<Socket>())
    @Volatile private var closed = false
    val port get() = server.localPort
    val connectedSockets = AtomicLong()
    @Volatile var lastError = ""
        private set

    fun start() {
        pool.execute {
            while (!closed) {
                try {
                    val client = server.accept()
                    sockets.add(client)
                    pool.execute { forward(client) }
                } catch (_: Exception) {
                    if (!closed) close()
                    break
                }
            }
        }
    }

    private fun forward(client: Socket) {
        val upstream = Socket(Proxy.NO_PROXY)
        sockets.add(upstream)
        try {
            if (closed) return
            // A new Java Socket may not have an initialized native descriptor.
            // Bind to an ephemeral local port first; do not connect before protect succeeds.
            upstream.bind(InetSocketAddress(0))
            if (!vpn.protect(upstream)) {
                lastError = "Android rejected proxy socket protection"
                return
            }
            upstream.connect(remote, 12000)
            connectedSockets.incrementAndGet()
            lastError = ""
            upstream.tcpNoDelay = true
            client.tcpNoDelay = true
            pool.execute {
                try {
                    client.getInputStream().copyTo(upstream.getOutputStream())
                    upstream.shutdownOutput()
                } catch (_: Exception) {
                    try { upstream.close() } catch (_: Exception) {}
                }
            }
            upstream.getInputStream().copyTo(client.getOutputStream())
        } catch (e: Exception) {
            if (!closed) lastError = when (e) {
                is java.net.SocketTimeoutException -> "Proxy server connection timed out"
                is java.net.ConnectException -> "Proxy server refused connection"
                else -> e.javaClass.simpleName
            }
            // A failed upstream socket is never replaced with a direct website connection.
        } finally {
            try { client.close() } catch (_: Exception) {}
            try { upstream.close() } catch (_: Exception) {}
            sockets.remove(client)
            sockets.remove(upstream)
        }
    }

    fun close() {
        closed = true
        try { server.close() } catch (_: Exception) {}
        synchronized(sockets) {
            sockets.forEach { try { it.close() } catch (_: Exception) {} }
            sockets.clear()
        }
        pool.shutdownNow()
    }
}

class ProxyVpnService : VpnService() {
    @Volatile private var stopping = false
    @Volatile private var explicitDisconnect = false
    @Volatile private var worker: Thread? = null
    @Volatile private var relay: ProxyRelay? = null
    @Volatile private var tunnel: ParcelFileDescriptor? = null
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var errorMessage: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            explicitDisconnect = true
            requestStop()
            if (worker?.isAlive != true) {
                VpnState.setProxyRequired(this, false)
                VpnState.publish("Disconnected", "Direct mode: your normal public IP is used.", false, false)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (worker?.isAlive == true) return START_NOT_STICKY
        try {
            startForeground(14, notification())
            val profile = ProxyProfile.fromJson(JSONObject(intent?.getStringExtra("profile") ?: error("No profile")))
            stopping = false
            explicitDisconnect = false
            VpnState.setProxyRequired(this, true)
            errorMessage = null
            VpnState.publish("Connecting", "Establishing private browser tunnel...", false, true)
            worker = Thread({ runTunnel(profile) }, "MiniBrowser-tunnel").apply { start() }
        } catch (_: Exception) {
            VpnState.publish("Error", "VPN service could not start", false, false)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("mini_vpn", "Mini Browser VPN", NotificationManager.IMPORTANCE_LOW))
        }
        val launch = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "mini_vpn") else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Mini Browser VPN").setContentText("Browser-only proxy tunnel")
            .setContentIntent(launch).setOngoing(true).build()
    }

    private fun runTunnel(profile: ProxyProfile) {
        try {
            // Resolve just the configured proxy endpoint before installing the VPN.
            val addresses = InetAddress.getAllByName(profile.host)
            val address = addresses.firstOrNull { it.address.size == 4 } ?: addresses.first()
            if (stopping) return
            val bridge = ProxyRelay(this, InetSocketAddress(address, profile.port))
            relay = bridge
            bridge.start()
            if (stopping) return
            val fd = Builder().setSession("Mini Browser").setMtu(1500)
                .addAddress("10.73.0.2", 24)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("8.8.8.8")
                .addAllowedApplication(packageName)
                .establish() ?: throw IllegalStateException("VPN permission unavailable")
            tunnel = fd
            if (stopping) return
            val auth = if (profile.username.isNotEmpty()) encodeCredential(profile.username) + ":" +
                encodeCredential(profile.password) + "@" else ""
            val proxyUrl = profile.protocol.lowercase() + "://" + auth + "127.0.0.1:" + bridge.port
            // JNI API exported by the pinned tun2proxy v0.8.7 Android library.
            val args = "tun2proxy-bin --tun-fd " + fd.fd +
                " --close-fd-on-drop false --proxy '" + proxyUrl + "' --dns virtual --dns-addr 8.8.8.8 --verbosity off"
            Thread({ verifyExit() }, "MiniBrowser-verify").start()
            val result = Tun2proxy.run(args, 1500.toChar())
            if (!stopping) errorMessage = "Tunnel ended (code " + result + ")"
        } catch (_: Throwable) {
            if (!stopping) errorMessage = "Could not establish proxy tunnel. Check the profile."
        } finally {
            stopping = true
            VpnState.publish("Disconnecting", "Browsing blocked", false, true)
            try { relay?.close() } catch (_: Exception) {}
            try { tunnel?.close() } catch (_: Exception) {}
            relay = null
            tunnel = null
            handler.post {
                val error = errorMessage
                if (explicitDisconnect) {
                    VpnState.setProxyRequired(this, false)
                    VpnState.publish("Disconnected", "Direct mode: your normal public IP is used.", false, false)
                } else {
                    VpnState.publish(if (error == null) "Disconnected" else "Error",
                        error ?: "Proxy mode: browsing blocked until verified.", false, false)
                }
                stopForeground(true)
                stopSelf()
            }
        }
    }

    private fun encodeCredential(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("'", "%27")

    // Use only our own VPN network. Never select the physical network as a fallback.
    private fun vpnNetwork(cm: ConnectivityManager): Network? {
        val candidates = listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()
        return candidates.distinct().firstOrNull { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true &&
                cm.getLinkProperties(net)?.linkAddresses?.any {
                    it.address.hostAddress == "10.73.0.2"
                } == true
        }
    }

    private data class ExitInfo(val ip: String, val country: String)

    private fun checkExit(network: Network, endpoint: String): ExitInfo {
        val connection = network.openConnection(URL(endpoint), Proxy.NO_PROXY) as HttpsURLConnection
        try {
            connection.connectTimeout = 9000
            connection.readTimeout = 9000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Connection", "close")
            connection.setRequestProperty("Accept", if (endpoint.contains("cdn-cgi")) "text/plain" else "application/json")
            if (connection.responseCode != 200) throw java.io.IOException("HTTP " + connection.responseCode)
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val info = if (endpoint.contains("cdn-cgi")) {
                val data = body.lineSequence().filter { it.contains('=') }
                    .associate { it.substringBefore('=') to it.substringAfter('=') }
                ExitInfo(data["ip"] ?: "", data["loc"] ?: "Unknown")
            } else {
                val json = JSONObject(body)
                if (json.has("success") && !json.optBoolean("success")) throw java.io.IOException("Lookup unavailable")
                ExitInfo(json.optString("ip"), json.optString("country_code", json.optString("country", "Unknown")))
            }
            if (!info.ip.matches(Regex("[0-9a-fA-F:.]{3,45}"))) throw java.io.IOException("Invalid exit address")
            return info
        } finally { connection.disconnect() }
    }

    private fun verifyExit() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        // Avoid depending exclusively on system DNS or a single IP information provider.
        val endpoints = listOf("https://ipwho.is/", "https://ipinfo.io/json",
            "https://www.cloudflare.com/cdn-cgi/trace", "https://1.1.1.1/cdn-cgi/trace")
        var endpointIndex = 0
        var lastFailure = "Waiting for Android VPN network"
        while (!stopping) {
            var verified = false
            val network = vpnNetwork(cm)
            if (network != null) {
                for (offset in endpoints.indices) {
                    if (stopping) return
                    val index = (endpointIndex + offset) % endpoints.size
                    try {
                        val before = relay?.connectedSockets?.get() ?: 0L
                        val info = checkExit(network, endpoints[index])
                        // An actual TLS response on the VPN plus a live upstream relay is required.
                        if (!stopping && vpnNetwork(cm) == network &&
                            (relay?.connectedSockets?.get() ?: 0L) > before) {
                            endpointIndex = index
                            val code = info.country.uppercase(java.util.Locale.ROOT)
                            val country = if (code.matches(Regex("[A-Z]{2}")) && code != "XX" && code != "T1")
                                java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH) + " (" + code + ")"
                            else "Unknown"
                            VpnState.publish("Connected", "Verified exit IP: " + info.ip + "\nCountry: " + country + "\nChecked: " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ENGLISH).format(java.util.Date()) + "\nRotating proxies may use different exit IPs for individual websites.", true, false)
                            verified = true
                            break
                        }
                        lastFailure = "VPN route changed during verification"
                    } catch (e: Exception) {
                        // Do not include exception text, URLs, or credentials in the user-visible status.
                        lastFailure = when (e) {
                            is java.net.UnknownHostException -> "DNS lookup failed"
                            is java.net.SocketTimeoutException -> "Proxy request timed out"
                            is javax.net.ssl.SSLException -> "TLS verification failed"
                            is java.net.ConnectException -> "Connection refused"
                            else -> e.javaClass.simpleName
                        }
                    }
                }
            } else { lastFailure = "Android VPN network is not ready" }
            if (stopping) return
            if (!verified) {
                val bridge = relay
                val count = bridge?.connectedSockets?.get() ?: 0L
                val diagnostic = if (bridge?.lastError?.isNotEmpty() == true) "Upstream: " + bridge.lastError
                    else if (count == 0L) "No upstream TCP connection yet"
                    else "Upstream TCP reached; proxy authentication or HTTPS may have failed"
                VpnState.publish("Reconnecting", "Proxy IP: —\nCountry: —\n" +
                    lastFailure + "\n" + diagnostic + "\nRetrying; browsing blocked.", false, true)
            }
            try { Thread.sleep(if (verified) 20000L else 3000L) } catch (_: InterruptedException) { return }
        }
    }

    private fun requestStop() {
        stopping = true
        VpnState.publish("Disconnecting", "Browsing blocked", false, true)
        val thread = worker
        if (thread != null && thread.isAlive) {
            Thread {
                while (thread.isAlive) {
                    try { Tun2proxy.stop() } catch (_: Throwable) {}
                    try { Thread.sleep(150) } catch (_: InterruptedException) { break }
                }
            }.start()
        }
        try { relay?.close() } catch (_: Exception) {}
    }

    override fun onRevoke() {
        requestStop()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (!stopping) requestStop()
        super.onDestroy()
    }
}
