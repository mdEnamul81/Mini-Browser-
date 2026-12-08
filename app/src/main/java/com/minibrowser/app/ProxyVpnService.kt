package com.minibrowser.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import java.util.concurrent.CopyOnWriteArraySet
import javax.net.ssl.HttpsURLConnection

object VpnState {
    @Volatile var online = false
        private set
    @Volatile var busy = false
        private set
    @Volatile var title = "Disconnected"
        private set
    @Volatile var detail = "Browsing blocked until a proxy is verified"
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
        val upstream = Socket()
        sockets.add(upstream)
        try {
            if (closed || !vpn.protect(upstream)) throw IllegalStateException("Proxy socket protection failed")
            upstream.connect(remote, 12000)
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
        } catch (_: Exception) {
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
    @Volatile private var worker: Thread? = null
    @Volatile private var relay: ProxyRelay? = null
    @Volatile private var tunnel: ParcelFileDescriptor? = null
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var errorMessage: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            requestStop()
            if (worker?.isAlive != true) {
                VpnState.publish("Disconnected", "Browsing blocked", false, false)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (worker?.isAlive == true) return START_NOT_STICKY
        try {
            startForeground(14, notification())
            val profile = ProxyProfile.fromJson(JSONObject(intent?.getStringExtra("profile") ?: error("No profile")))
            stopping = false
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
            val auth = if (profile.username.isNotEmpty()) Uri.encode(profile.username) + ":" +
                Uri.encode(profile.password) + "@" else ""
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
                VpnState.publish(if (error == null) "Disconnected" else "Error",
                    error ?: "Browsing blocked", false, false)
                stopForeground(true)
                stopSelf()
            }
        }
    }

    private fun verifyExit() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        while (!stopping) {
            var verified = false
            for (endpoint in listOf("https://ipinfo.io/json", "https://ipwho.is/")) {
                if (stopping) return
                try {
                    val network = cm.activeNetwork ?: throw IllegalStateException("No active network")
                    if (cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true)
                        throw IllegalStateException("VPN network not active")
                    val connection = network.openConnection(URL(endpoint), Proxy.NO_PROXY) as HttpsURLConnection
                    try {
                        connection.connectTimeout = 12000
                        connection.readTimeout = 12000
                        connection.instanceFollowRedirects = false
                        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                        val ip = json.getString("ip")
                        val country = json.optString("country_code", json.optString("country", "Unknown"))
                        if (ip.isBlank()) throw IllegalStateException("No exit IP")
                        if (!stopping && cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                            VpnState.publish("Connected", "Proxy IP: " + ip + "\nCountry: " + country, true, false)
                            verified = true
                            break
                        }
                    } finally { connection.disconnect() }
                } catch (_: Exception) {}
            }
            if (stopping) return
            if (!verified) {
                VpnState.publish("Reconnecting", "Proxy IP: —\nCountry: —\nVerification unavailable. Retrying; browsing blocked.", false, true)
            }
            try { Thread.sleep(if (verified) 30000L else 5000L) } catch (_: InterruptedException) { return }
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
