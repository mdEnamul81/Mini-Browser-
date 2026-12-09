package com.minibrowser.app

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

class ProfileEditorDialog(
    private val activity: MainActivity,
    private var profile: AntiDetectProfile,
    private val onSave: (AntiDetectProfile) -> Unit
) {
    private val ctx = activity
    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
    private fun bg(color: Int = Color.parseColor("#F5F5F7"), stroke: Int = Color.parseColor("#E0E0E0")) =
        GradientDrawable().apply { setColor(color); setStroke(dp(1), stroke); cornerRadius = dp(8).toFloat() }
    private fun label(text: String) = TextView(ctx).apply {
        this.text = text; textSize = 14f; setTextColor(Color.parseColor("#333333"))
        setPadding(0, dp(16), 0, dp(8))
    }
    private fun dropdown(text: String, onClick: () -> Unit) = TextView(ctx).apply {
        this.text = text; textSize = 16f; setTextColor(Color.BLACK)
        setPadding(dp(12), dp(14), dp(12), dp(14))
        background = bg()
        setCompoundDrawablesWithIntrinsicBounds(0, 0, android.R.drawable.arrow_down_float, 0)
        setOnClickListener { onClick() }
    }

    fun show() {
        val dialog = android.app.Dialog(ctx, android.R.style.Theme_Material_Light_NoActionBar)
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); setPadding(dp(16), dp(16), dp(16), dp(24)) }
        
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(16)) }
        header.addView(TextView(ctx).apply { text = "←"; textSize = 24f; setOnClickListener { dialog.dismiss() } })
        header.addView(TextView(ctx).apply { text = "Edit profile"; textSize = 20f; setTypeface(null, android.graphics.Typeface.BOLD); setPadding(dp(16), 0, 0, 0) })
        root.addView(header)

        root.addView(label("Profile name"))
        val nameInput = EditText(ctx).apply { setText(profile.name); background = bg(); setPadding(dp(12), dp(12), dp(12), dp(12)) }
        root.addView(nameInput)

        root.addView(label("Operating System"))
        val osView = dropdown(profile.os) {}
        osView.setOnClickListener {
            val osList = arrayOf("Android", "Windows", "macOS", "Linux")
            AlertDialog.Builder(ctx).setTitle("OS").setItems(osList) { _, i ->
                profile = profile.copy(os = osList[i])
                osView.text = osList[i]
            }.show()
        }
        root.addView(osView)

        root.addView(label("Device"))
        val deviceCard = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = bg(); setPadding(dp(16), dp(16), dp(16), dp(16)) }
        deviceCard.addView(TextView(ctx).apply { text = "Fingerprint"; textSize = 16f; setTypeface(null, android.graphics.Typeface.BOLD) })
        val fpText = TextView(ctx).apply { text = "Android • ${profile.cores} Cores •\n${profile.ram}GB RAM •\n${profile.width}x${profile.height}"; textSize = 14f; setTextColor(Color.GRAY); setPadding(0, dp(8), 0, dp(8)) }
        deviceCard.addView(fpText)
        val newFpBtn = TextView(ctx).apply {
            text = "✣ New Fingerprint"; textSize = 14f; setTextColor(Color.parseColor("#00A86B")); setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { setColor(Color.WHITE); setStroke(dp(1), Color.parseColor("#00A86B")); cornerRadius = dp(6).toFloat() }
            setOnClickListener {
                profile = profile.copy(cores = listOf(4,8,12,16).random(), ram = listOf(4,8,16).random(), width = listOf(412, 390, 360).random(), height = listOf(915, 844, 800).random())
                fpText.text = "Android • ${profile.cores} Cores •\n${profile.ram}GB RAM •\n${profile.width}x${profile.height}"
            }
        }
        deviceCard.addView(newFpBtn, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END })
        root.addView(deviceCard)

        root.addView(label("Proxy"))
        val proxyCard = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = bg(); setPadding(dp(16), dp(16), dp(16), dp(16)) }
        proxyCard.addView(TextView(ctx).apply { text = "Connection type"; textSize = 14f; setTextColor(Color.GRAY) })
        val rg = RadioGroup(ctx).apply { setPadding(0, dp(8), 0, dp(8)) }
        val rbGologin = RadioButton(ctx).apply { text = "Built-in Proxy"; isChecked = true }
        val rbCustom = RadioButton(ctx).apply { text = "Your proxy" }
        val rbNone = RadioButton(ctx).apply { text = "Without proxy"; isChecked = profile.proxyId == null }
        rg.addView(rbGologin); rg.addView(rbCustom); rg.addView(rbNone)
        proxyCard.addView(rg)
        root.addView(proxyCard)

        root.addView(label("Timezone"))
        val tzView = dropdown(profile.timezone) {}
        tzView.setOnClickListener {
            val tzList = arrayOf("Based on IP", "System timezone", "UTC (GMT+00:00)", "America/New_York (GMT-05:00)", "Asia/Dhaka (GMT+06:00)", "Asia/Tokyo (GMT+09:00)", "America/Los_Angeles (GMT-08:00)")
            AlertDialog.Builder(ctx).setTitle("Timezone").setItems(tzList) { _, i -> 
                val selected = tzList[i]
                profile = profile.copy(timezone = selected.substringBefore(" ("))
                tzView.text = selected
            }.show()
        }
        root.addView(tzView)

        root.addView(label("WebRTC"))
        val webrtcView = dropdown(profile.webrtc) {}
        webrtcView.setOnClickListener {
            val list = arrayOf("Based on IP", "Off", "Altered")
            AlertDialog.Builder(ctx).setTitle("WebRTC").setItems(list) { _, i ->
                profile = profile.copy(webrtc = list[i])
                webrtcView.text = list[i]
            }.show()
        }
        root.addView(webrtcView)

        root.addView(label("Advanced settings"))
        val advCard = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = bg(); setPadding(dp(16), dp(16), dp(16), dp(16)) }
        
        fun addField(title: String, value: String, isEdit: Boolean = true, onText: ((String) -> Unit)? = null, isSwitch: Boolean = false, switchVal: Boolean = false, onSwitch: ((Boolean) -> Unit)? = null) {
            advCard.addView(TextView(ctx).apply { text = title; textSize = 14f; setTextColor(Color.BLACK); setPadding(0, dp(8), 0, dp(4)) })
            if (isSwitch) {
                advCard.addView(Switch(ctx).apply { isChecked = switchVal; setOnCheckedChangeListener { _, b -> onSwitch?.invoke(b) } })
            } else if (isEdit) {
                advCard.addView(EditText(ctx).apply { setText(value); background = bg(); setPadding(dp(8), dp(8), dp(8), dp(8)); addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(s: android.text.Editable?) { onText?.invoke(s.toString()) }
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                }) })
            }
            advCard.addView(View(ctx).apply { setPadding(0, dp(8), 0, dp(8)) })
        }

        addField("Custom User-Agent", profile.userAgent, onText = { profile = profile.copy(userAgent = it) })
        addField("Start Page", profile.startPage, onText = { profile = profile.copy(startPage = it) })
        addField("Locale", profile.locale, onText = { profile = profile.copy(locale = it) })
        addField("Canvas Fingerprint Noise", "", isSwitch = true, switchVal = profile.canvasNoise, onSwitch = { profile = profile.copy(canvasNoise = it) })
        addField("WebGL Noise & Vendor Spoofing", "", isSwitch = true, switchVal = profile.webglNoise, onSwitch = { profile = profile.copy(webglNoise = it) })
        addField("AudioContext Frequency Noise", "", isSwitch = true, switchVal = profile.audioNoise, onSwitch = { profile = profile.copy(audioNoise = it) })
        addField("Do Not Track (DNT)", "", isSwitch = true, switchVal = profile.dnt, onSwitch = { profile = profile.copy(dnt = it) })
        
        root.addView(advCard)

        val saveBtn = Button(ctx).apply {
            text = "UPDATE PROFILE"; setTextColor(Color.WHITE); textSize = 16f
            background = GradientDrawable().apply { setColor(Color.parseColor("#00A86B")); cornerRadius = dp(8).toFloat() }
            setOnClickListener {
                profile = profile.copy(name = nameInput.text.toString())
                onSave(profile)
                dialog.dismiss()
            }
        }
        root.addView(saveBtn, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(24) })

        val scroll = ScrollView(ctx).apply { addView(root) }
        dialog.setContentView(scroll)
        dialog.show()
    }
}
