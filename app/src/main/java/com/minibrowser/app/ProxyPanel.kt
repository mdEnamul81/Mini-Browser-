package com.minibrowser.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.util.Base64
import android.view.ViewGroup
import android.widget.*
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ProxyProfile(
    val id: String, val name: String, val protocol: String, val host: String,
    val port: Int, val username: String, val password: String
) {
    fun json() = JSONObject().put("id", id).put("name", name).put("protocol", protocol)
        .put("host", host).put("port", port).put("username", username).put("password", password)
    companion object {
        fun fromJson(j: JSONObject) = ProxyProfile(j.getString("id"), j.getString("name"),
            j.getString("protocol"), j.getString("host"), j.getInt("port"),
            j.optString("username"), j.optString("password"))
    }
}

private class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("mini_proxy_profiles", Context.MODE_PRIVATE)
    private val alias = "MiniBrowserProfilesAES"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun lastId(): String? = prefs.getString("selected_id", null)
    fun select(id: String?) { prefs.edit().putString("selected_id", id).apply() }

    fun read(): MutableList<ProxyProfile> {
        val encrypted = prefs.getString("profiles", null) ?: return mutableListOf()
        val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        val arr = JSONArray(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        return MutableList(arr.length()) { i -> ProxyProfile.fromJson(arr.getJSONObject(i)) }
    }

    fun save(profiles: List<ProxyProfile>) {
        val arr = JSONArray()
        profiles.forEach { arr.put(it.json()) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.iv + cipher.doFinal(arr.toString().toByteArray(Charsets.UTF_8))
        if (!prefs.edit().putString("profiles", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
            error("Save failed")
    }
}

class ProxyPanel(private val activity: MainActivity) {
    private val store = ProfileStore(activity)
    private var selectedId: String? = null
    private val bg = Color.rgb(11,17,36)
    private val fieldBg = Color.rgb(15,24,45)
    private val cyan = Color.rgb(52,193,243)
    private val blue = Color.rgb(0,139,222)
    private val muted = Color.rgb(170,184,208)
    private fun dp(n: Int) = (activity.resources.displayMetrics.density * n).toInt()
    private fun shape(fill: Int, stroke: Int, radius: Int = 12) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(fill); setStroke(dp(1), stroke); cornerRadius = dp(radius).toFloat()
        }

    fun show() {
        val profiles = try { store.read() } catch (_: Exception) {
            Toast.makeText(activity, "Could not read encrypted profiles", Toast.LENGTH_LONG).show()
            return
        }
        val dialog = android.app.Dialog(activity, android.R.style.Theme_Material_NoActionBar)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            setBackgroundColor(bg)
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE, centered: Boolean = false): TextView =
            TextView(activity).apply {
                text = value; textSize = size; setTextColor(color)
                if (centered) gravity = android.view.Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
            }
        fun add(view: android.view.View, height: Int = -2) {
            column.addView(view, LinearLayout.LayoutParams(-1, if (height < 0) height else dp(height)).apply { bottomMargin = dp(10) })
        }
        fun button(value: String, filled: Boolean = false, action: () -> Unit): Button =
            Button(activity).apply {
                text = value; isAllCaps = false; textSize = 15f
                setTextColor(if (filled) Color.WHITE else cyan)
                background = shape(if (filled) blue else bg, blue)
                setOnClickListener { action() }
            }
        fun pair(a: android.view.View, b: android.view.View, weightA: Float = 1f, weightB: Float = 1f): LinearLayout =
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(a, LinearLayout.LayoutParams(0, dp(54), weightA).apply { rightMargin = dp(8) })
                addView(b, LinearLayout.LayoutParams(0, dp(54), weightB))
            }
        add(label("⛨ Mini VPN", 25f, cyan, true))
        val power = TextView(activity).apply {
            gravity = android.view.Gravity.CENTER
            textSize = 19f
            setTextColor(Color.WHITE)
        }
        val ring = android.widget.FrameLayout(activity).apply {
            background = shape(fieldBg, Color.rgb(58,79,170), 200)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            addView(android.widget.FrameLayout(activity).apply {
                background = shape(bg, cyan, 200)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                power.background = shape(fieldBg, Color.rgb(113,94,222), 200)
                addView(power, android.widget.FrameLayout.LayoutParams(-1,-1))
            }, android.widget.FrameLayout.LayoutParams(-1,-1))
        }
        column.addView(ring, LinearLayout.LayoutParams(dp(196),dp(196)).apply {
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            topMargin = dp(12); bottomMargin = dp(16)
        })
        val status = label("Not Connected", 17f, muted, true)
        add(status)
        val info = label("Proxy IP: —\nCountry: —", 16f, Color.WHITE).apply {
            background = shape(bg, Color.rgb(32,89,127))
            setPadding(dp(14),dp(12),dp(14),dp(12))
        }
        add(info)
        val picker = button("Select Profile") {}
        add(picker, 54)
        add(label("Proxy Profile", 19f))
        fun field(hint: String, input: Int = InputType.TYPE_CLASS_TEXT): EditText =
            EditText(activity).apply {
                this.hint = hint; inputType = input; setSingleLine(true)
                setTextColor(Color.WHITE); setHintTextColor(muted); textSize = 15f
                background = shape(fieldBg, Color.rgb(47,61,86))
                setPadding(dp(12),0,dp(12),0)
            }
        val name = field("Profile Name")
        var protocol = "SOCKS5"
        val socks = button("SOCKS5", true) {}
        val http = button("HTTP") {}
        fun protocolUI(value: String) {
            protocol = value
            socks.background = shape(if (value == "SOCKS5") blue else bg, blue)
            http.background = shape(if (value == "HTTP") blue else bg, blue)
            socks.setTextColor(if (value == "SOCKS5") Color.WHITE else cyan)
            http.setTextColor(if (value == "HTTP") Color.WHITE else cyan)
        }
        socks.setOnClickListener { protocolUI("SOCKS5") }
        http.setOnClickListener { protocolUI("HTTP") }
        add(pair(socks,http))
        add(name, 56)
        val host = field("Server Host / IP", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val port = field("Port", InputType.TYPE_CLASS_NUMBER)
        add(pair(host,port,2.3f,1f))
        val user = field("Username (Optional)")
        add(user,56)
        val pass = field("Password (Optional)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        pass.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        var visible = false
        val eye = button("Show") {}
        eye.setOnClickListener {
            visible = !visible
            pass.transformationMethod = if (visible) null else android.text.method.PasswordTransformationMethod.getInstance()
            pass.setSelection(pass.text.length)
            eye.text = if (visible) "Hide" else "Show"
        }
        add(pair(pass,eye,3f,1f))
        val result = label("", 13f, muted)
        fun fill(p: ProxyProfile?) {
            selectedId = p?.id
            store.select(selectedId)
            picker.text = p?.let { it.name + " (" + it.protocol + ")  ▾" } ?: "+ New Profile  ▾"
            name.setText(p?.name ?: "")
            host.setText(p?.host ?: "")
            port.setText(p?.port?.toString() ?: "")
            user.setText(p?.username ?: "")
            pass.setText(p?.password ?: "")
            pass.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            protocolUI(p?.protocol ?: "SOCKS5")
        }
        picker.setOnClickListener {
            val choices = (listOf("+ New Profile") + profiles.map { it.name + " (" + it.protocol + ")" }).toTypedArray()
            AlertDialog.Builder(activity).setTitle("Saved Profiles").setItems(choices) { _, index ->
                fill(profiles.getOrNull(index - 1)); result.text = ""
            }.show()
        }
        fill(profiles.firstOrNull { it.id == store.lastId() } ?: profiles.lastOrNull())
        fun readForm(): ProxyProfile? {
            val h = host.text.toString().trim().removePrefix("[").removeSuffix("]")
            val p = port.text.toString().trim().toIntOrNull()
            if (name.text.isBlank() || h.isEmpty() || h.any { it.isWhitespace() || it in "/@?#" } || p == null || p !in 1..65535) {
                result.text = "Enter a profile name, valid host and port."
                return null
            }
            return ProxyProfile(selectedId ?: UUID.randomUUID().toString(), name.text.toString().trim(),
                protocol, h, p, user.text.toString(), pass.text.toString())
        }
        fun persist(p: ProxyProfile): Boolean = try {
            val next = profiles.filter { it.id != p.id } + p
            store.save(next); profiles.clear(); profiles.addAll(next); fill(p)
            result.text = "Profile saved securely."
            true
        } catch (_: Exception) { result.text = "Profile could not be saved."; false }
        val save = button("Save & Add",true) { readForm()?.let { persist(it) } }
        val test = button("Test Ping") {
            val p = readForm()
            if (p != null) {
                result.text = "Testing server..."
                Thread {
                    val message = try {
                        val start = System.nanoTime()
                        Socket().use { it.connect(InetSocketAddress(p.host,p.port),8000) }
                        "TCP reachable: " + ((System.nanoTime()-start)/1000000) + " ms"
                    } catch (_: Exception) { "Server unreachable." }
                    activity.runOnUiThread { result.text = message }
                }.start()
            }
        }
        add(pair(test,save))
        add(result)
        val delete = button("Delete Profile") {
            val id = selectedId
            if (id != null) AlertDialog.Builder(activity).setTitle("Delete profile?")
                .setNegativeButton("Cancel",null).setPositiveButton("Delete") { _,_ ->
                    try {
                        val next = profiles.filter { it.id != id }
                        store.save(next); profiles.clear(); profiles.addAll(next); fill(profiles.lastOrNull())
                        result.text = "Profile deleted."
                    } catch (_: Exception) { result.text = "Could not delete profile." }
                }.show()
        }
        add(delete,48)
        power.setOnClickListener {
            if (VpnState.busy || VpnState.online) activity.disconnectProxy()
            else readForm()?.let { if (persist(it)) activity.connectProfile(it) }
        }
        val checkIp = button("Check IP in Browser") { dialog.dismiss(); activity.openIpCheck() }
        add(checkIp,48)
        val direct = button("Use Direct Mode") { activity.disconnectProxy() }
        add(direct,48)
        add(button("Close") { dialog.dismiss() },48)
        val refresh: () -> Unit = {
            val active = VpnState.busy || VpnState.online
            power.text = if (active) "⏻\nDISCONNECT" else "⏻\nCONNECT"
            status.text = "● " + VpnState.title
            status.setTextColor(if (VpnState.online) Color.rgb(74,222,128) else muted)
            info.text = VpnState.detail
            direct.visibility = if (VpnState.proxyRequired && !active) android.view.View.VISIBLE else android.view.View.GONE
            checkIp.isEnabled = VpnState.canBrowse
            listOf(name,host,port,user,pass,socks,http,picker,save,delete,test).forEach {
                it.isEnabled = !active; it.alpha = if (active) 0.55f else 1f
            }
        }
        val scroll = ScrollView(activity).apply { setBackgroundColor(bg); addView(column,ViewGroup.LayoutParams(-1,-2)) }
        dialog.setContentView(scroll)
        dialog.window?.statusBarColor = bg
        dialog.window?.navigationBarColor = bg
        VpnState.listeners.add(refresh)
        dialog.setOnDismissListener { VpnState.listeners.remove(refresh) }
        refresh()
        dialog.show()
    }
}
