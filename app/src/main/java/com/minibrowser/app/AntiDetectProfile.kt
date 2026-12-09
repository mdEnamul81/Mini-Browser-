package com.minibrowser.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AntiDetectProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Default Profile",
    val os: String = "Android",
    val userAgent: String = "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
    val startPage: String = "https://www.google.com",
    val locale: String = "en-US",
    val timezone: String = "Based on IP",
    val geolocation: String = "Based on IP",
    val webrtc: String = "Based on IP",
    val cores: Int = 8,
    val ram: Int = 8,
    val width: Int = 412,
    val height: Int = 915,
    val canvasNoise: Boolean = true,
    val webglNoise: Boolean = true,
    val audioNoise: Boolean = true,
    val dnt: Boolean = true,
    val proxyId: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("os", os); put("userAgent", userAgent)
        put("startPage", startPage); put("locale", locale); put("timezone", timezone)
        put("geolocation", geolocation); put("webrtc", webrtc); put("cores", cores)
        put("ram", ram); put("width", width); put("height", height)
        put("canvasNoise", canvasNoise); put("webglNoise", webglNoise)
        put("audioNoise", audioNoise); put("dnt", dnt); put("proxyId", proxyId ?: "")
    }
    companion object {
        fun fromJson(j: JSONObject) = AntiDetectProfile(
            id = j.optString("id", UUID.randomUUID().toString()),
            name = j.optString("name", "Profile"),
            os = j.optString("os", "Android"),
            userAgent = j.optString("userAgent", ""),
            startPage = j.optString("startPage", "https://www.google.com"),
            locale = j.optString("locale", "en-US"),
            timezone = j.optString("timezone", "Based on IP"),
            geolocation = j.optString("geolocation", "Based on IP"),
            webrtc = j.optString("webrtc", "Based on IP"),
            cores = j.optInt("cores", 8),
            ram = j.optInt("ram", 8),
            width = j.optInt("width", 412),
            height = j.optInt("height", 915),
            canvasNoise = j.optBoolean("canvasNoise", true),
            webglNoise = j.optBoolean("webglNoise", true),
            audioNoise = j.optBoolean("audioNoise", true),
            dnt = j.optBoolean("dnt", true),
            proxyId = j.optString("proxyId").takeIf { it.isNotEmpty() }
        )
    }
}

class AntiDetectProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("anti_detect_profiles", Context.MODE_PRIVATE)
    fun save(profile: AntiDetectProfile) {
        val list = loadAll().toMutableList()
        val index = list.indexOfFirst { it.id == profile.id }
        if (index >= 0) list[index] = profile else list.add(profile)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("profiles", arr.toString()).apply()
        prefs.edit().putString("active_id", profile.id).apply()
    }
    fun loadAll(): List<AntiDetectProfile> {
        val json = prefs.getString("profiles", "[]") ?: "[]"
        val list = mutableListOf<AntiDetectProfile>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) list.add(AntiDetectProfile.fromJson(arr.getJSONObject(i)))
        } catch (_: Exception) {}
        return list.ifEmpty { listOf(AntiDetectProfile()) }
    }
    fun getActive(): AntiDetectProfile {
        val id = prefs.getString("active_id", "") ?: ""
        return loadAll().firstOrNull { it.id == id } ?: loadAll().first()
    }
    fun setActive(id: String) = prefs.edit().putString("active_id", id).apply()
}
