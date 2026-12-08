package com.minibrowser.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Local display preferences only: IDs never reach websites or network headers. */
internal data class BrowserDisplayProfile(val key: String, val id: String, val name: String)

internal class BrowserDisplayProfiles(private val context: Context) {
    private val prefs = context.getSharedPreferences("browser_display_profiles", Context.MODE_PRIVATE)
    private val records = mutableListOf<BrowserDisplayProfile>()
    private var activeKey = ""

    init {
        try {
            val json = JSONArray(prefs.getString("records", "[]") ?: "[]")
            for (i in 0 until json.length()) {
                val item = json.getJSONObject(i)
                records.add(BrowserDisplayProfile(item.getString("key"), item.getString("id"), item.getString("name")))
            }
        } catch (_: Exception) { records.clear() }
        if (records.isEmpty()) records.add(BrowserDisplayProfile("default", newId(), "Default"))
        activeKey = prefs.getString("active", "") ?: ""
        if (records.none { it.key == activeKey }) activeKey = records.first().key
        persist()
    }

    private fun newId(): String = UUID.randomUUID().toString()
    val active: BrowserDisplayProfile get() = records.first { it.key == activeKey }
    fun all(): List<BrowserDisplayProfile> = records.toList()
    private fun persist() {
        val json = JSONArray()
        records.forEach { json.put(JSONObject().put("key", it.key).put("id", it.id).put("name", it.name)) }
        prefs.edit().putString("records", json.toString()).putString("active", activeKey).apply()
    }
    fun displayPrefs() = context.getSharedPreferences(
        if (active.key == "default") "profile_display" else "profile_display_" + active.key,
        Context.MODE_PRIVATE
    )
    fun create(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || records.size >= 50) return false
        val p = BrowserDisplayProfile(newId(), newId(), clean.take(60))
        records.add(p); activeKey = p.key; persist(); return true
    }
    fun switchTo(key: String) {
        if (records.any { it.key == key }) { activeKey = key; persist() }
    }
    fun rename(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val i = records.indexOfFirst { it.key == activeKey }
        records[i] = records[i].copy(name = clean.take(60))
        persist(); return true
    }
    fun regenerateId() {
        val i = records.indexOfFirst { it.key == activeKey }
        records[i] = records[i].copy(id = newId())
        persist()
    }
    fun deleteActive(): Boolean {
        if (records.size <= 1) return false
        displayPrefs().edit().clear().apply()
        records.removeAll { it.key == activeKey }
        activeKey = records.first().key
        persist(); return true
    }
}
