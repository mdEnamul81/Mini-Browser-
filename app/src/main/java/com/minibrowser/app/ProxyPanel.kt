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
    fun show() {
        val profiles = try { store.read() } catch (_: Exception) {
            Toast.makeText(activity, "Could not read encrypted profiles", Toast.LENGTH_LONG).show()
            return
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (18 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val status = TextView(activity).apply {
            textSize = 16f
            setTextColor(Color.rgb(0, 110, 170))
            setPadding(0, 0, 0, 16)
        }
        column.addView(status)
        val picker = Spinner(activity)
        column.addView(picker)
        fun field(hint: String, input: Int = InputType.TYPE_CLASS_TEXT): EditText {
            return EditText(activity).apply {
                this.hint = hint
                inputType = input
                setSingleLine(true)
                column.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val name = field("Profile Name")
        val protocol = Spinner(activity)
        protocol.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, arrayOf("SOCKS5", "HTTP"))
        column.addView(protocol)
        val host = field("Server Host / IP", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val port = field("Port", InputType.TYPE_CLASS_NUMBER)
        val user = field("Username (optional)")
        val pass = field("Password (optional)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val testResult = TextView(activity).apply { textSize = 13f }
        column.addView(testResult)

        fun reload(selection: Int = 0) {
            picker.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
                listOf("+ New Profile") + profiles.map { it.name + " (" + it.protocol + ")" })
            picker.setSelection(selection)
        }
        fun fill(p: ProxyProfile?) {
            selectedId = p?.id
            name.setText(p?.name ?: "")
            host.setText(p?.host ?: "")
            port.setText(p?.port?.toString() ?: "")
            user.setText(p?.username ?: "")
            pass.setText(p?.password ?: "")
            protocol.setSelection(if (p?.protocol == "HTTP") 1 else 0)
        }
        picker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                fill(profiles.getOrNull(position - 1))
            }
        }
        reload()
        fun readForm(): ProxyProfile? {
            val h = host.text.toString().trim().removePrefix("[").removeSuffix("]")
            val p = port.text.toString().toIntOrNull()
            if (name.text.isBlank() || h.isEmpty() || h.any { it.isWhitespace() || it in "/@?#" } || p == null || p !in 1..65535) {
                testResult.text = "Enter a profile name, valid server host and port (1–65535)."
                return null
            }
            return ProxyProfile(selectedId ?: UUID.randomUUID().toString(), name.text.toString().trim(),
                protocol.selectedItem.toString(), h, p, user.text.toString(), pass.text.toString())
        }
        fun button(label: String, action: () -> Unit): Button {
            return Button(activity).apply {
                text = label
                isAllCaps = false
                setOnClickListener { action() }
                column.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val save = button("Save Profile") {
            val p = readForm()
            if (p != null) try {
                val next = profiles.filter { it.id != p.id } + p
                store.save(next)
                profiles.clear()
                profiles.addAll(next)
                reload(profiles.indexOfFirst { it.id == p.id } + 1)
                testResult.text = "Profile saved securely."
            } catch (_: Exception) { testResult.text = "Profile could not be saved." }
        }
        val delete = button("Delete Profile") {
            val id = selectedId
            if (id != null) try {
                val next = profiles.filter { it.id != id }
                store.save(next)
                profiles.clear()
                profiles.addAll(next)
                reload()
                fill(null)
                testResult.text = "Profile deleted."
            } catch (_: Exception) { testResult.text = "Profile could not be deleted." }
        }
        val test = button("Test Connection (TCP)") {
            val p = readForm()
            if (p != null) {
                testResult.text = "Testing proxy server..."
                Thread {
                    val message = try {
                        val start = System.nanoTime()
                        Socket().use { it.connect(InetSocketAddress(p.host, p.port), 8000) }
                        "Server reachable: " + ((System.nanoTime() - start) / 1000000) +
                            " ms (TCP only; proxy authentication is checked when connecting)."
                    } catch (_: Exception) { "Proxy server unreachable." }
                    activity.runOnUiThread { testResult.text = message }
                }.start()
            }
        }
        val connect = button("Connect") {
            val p = readForm()
            if (p != null) activity.connectProfile(p)
        }
        val disconnect = button("Disconnect") { activity.disconnectProxy() }
        column.addView(TextView(activity).apply {
            text = "Only Mini Browser traffic uses this VPN. Browsing requires a verified proxy. IP verification uses ipinfo.io. TCP proxy support; UDP/QUIC may not work. Proxy use does not guarantee anonymity."
            textSize = 12f
        })
        val refresh: () -> Unit = {
            status.text = VpnState.title + "\n" + VpnState.detail
            connect.isEnabled = !VpnState.online && !VpnState.busy
            disconnect.isEnabled = VpnState.online || VpnState.busy
            test.isEnabled = !VpnState.online && !VpnState.busy
            save.isEnabled = !VpnState.busy
            delete.isEnabled = !VpnState.busy
        }
        val scroll = ScrollView(activity).apply { addView(column, ViewGroup.LayoutParams(-1, -2)) }
        val dialog = AlertDialog.Builder(activity).setTitle("Mini VPN").setView(scroll)
            .setPositiveButton("Close", null).create()
        VpnState.listeners.add(refresh)
        dialog.setOnDismissListener { VpnState.listeners.remove(refresh) }
        refresh()
        dialog.show()
    }
}
