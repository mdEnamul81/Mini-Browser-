package com.minibrowser.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.*
import java.util.TimeZone

/** Edits local presentation preferences; never changes website identity or network headers. */
internal data class ProfileEditorValues(
    val name: String,
    val startPage: String,
    val clockZone: String,
    val clockLanguage: String,
    val wideLayout: Boolean,
    val textZoom: Int
)

internal class ProfileEditorDialog(
    private val ctx: Context,
    private val initial: ProfileEditorValues,
    private val creating: Boolean,
    private val onSave: (ProfileEditorValues) -> Boolean
) {
    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
    private fun background() = GradientDrawable().apply {
        setColor(Color.rgb(245,245,247))
        setStroke(dp(1),Color.rgb(220,225,231))
        cornerRadius = dp(10).toFloat()
    }
    fun show() {
        val dialog = android.app.Dialog(ctx,android.R.style.Theme_Material_Light_NoActionBar)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(18),dp(12),dp(18),dp(24))
        }
        fun label(t: String, size: Float = 14f) = TextView(ctx).apply {
            text = t; textSize = size; setTextColor(Color.rgb(38,44,55))
            setPadding(0,dp(16),0,dp(8))
        }
        fun field(t: String, hintText: String) = EditText(ctx).apply {
            setText(t); hint = hintText; setSingleLine(true)
            setTextColor(Color.BLACK); setHintTextColor(Color.DKGRAY)
            background = this@ProfileEditorDialog.background()
            setPadding(dp(12),dp(12),dp(12),dp(12))
        }
        fun selection(t: String) = TextView(ctx).apply {
            text = t; textSize = 16f; setTextColor(Color.BLACK)
            background = this@ProfileEditorDialog.background()
            setPadding(dp(12),dp(14),dp(12),dp(14))
            setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0)
        }
        root.addView(Button(ctx).apply {
            text = "‹ Back"; isAllCaps = false
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(label(if(creating) "New profile" else "Edit profile",24f))
        root.addView(label("Profile name"))
        val name = field(initial.name,"Profile name").apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        }
        root.addView(name)
        root.addView(label("Device information"))
        root.addView(label(android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL +
            "\nAndroid " + android.os.Build.VERSION.RELEASE + "\nActual device information",14f).apply {
            background = this@ProfileEditorDialog.background()
            setPadding(dp(12),dp(12),dp(12),dp(12))
        })
        root.addView(label("Start page (optional HTTPS URL)"))
        val start = field(initial.startPage,"https://example.com").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(start)
        root.addView(label("Clock time zone — display only"))
        var zone = initial.clockZone
        val zoneView = selection(zone)
        zoneView.setOnClickListener {
            val options = listOf("System") + TimeZone.getAvailableIDs().filter { it.contains('/') }.sorted()
            AlertDialog.Builder(ctx,android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Display time zone").setSingleChoiceItems(options.toTypedArray(),options.indexOf(zone).coerceAtLeast(0)) { d,i ->
                    zone = options[i]; zoneView.text = zone; d.dismiss()
                }.setNegativeButton("Cancel",null).show()
        }
        root.addView(zoneView)
        root.addView(label("Clock language — display only"))
        val tags = arrayOf("en","bn","bg","ru","de","fr","es","ar","hi")
        val languages = arrayOf("English","বাংলা","Български","Русский","Deutsch","Français","Español","العربية","हिन्दी")
        var language = initial.clockLanguage
        val languageView = selection(languages.getOrElse(tags.indexOf(language)) { language })
        languageView.setOnClickListener {
            AlertDialog.Builder(ctx,android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Clock language").setSingleChoiceItems(languages,tags.indexOf(language).coerceAtLeast(0)) { d,i ->
                    language = tags[i]; languageView.text = languages[i]; d.dismiss()
                }.setNegativeButton("Cancel",null).show()
        }
        root.addView(languageView)
        root.addView(label("Advanced settings",18f))
        val wide = Switch(ctx).apply { text = "Wide layout and zoom"; setTextColor(Color.BLACK); isChecked = initial.wideLayout }
        root.addView(wide)
        var zoom = initial.textZoom.coerceIn(75,150)
        val zoomLabel = label("Text size: " + zoom + "%")
        root.addView(zoomLabel)
        root.addView(SeekBar(ctx).apply {
            max = 75; progress = zoom - 75
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?,value: Int,fromUser: Boolean) {
                    zoom = value+75; zoomLabel.text = "Text size: " + zoom + "%"
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
        root.addView(label("Profiles share website sessions. Device identifiers, website time zone, proxy and browser identity are unchanged.",12f))
        val save = Button(ctx).apply {
            text = if(creating) "SAVE PROFILE" else "UPDATE PROFILE"
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.rgb(0,140,96)); cornerRadius = dp(10).toFloat() }
            setOnClickListener {
                val n = name.text.toString().trim()
                val url = start.text.toString().trim()
                if(n.isEmpty()) { name.error = "Enter a profile name"; return@setOnClickListener }
                if(url.isNotEmpty()) {
                    val uri = Uri.parse(url)
                    if(!uri.scheme.equals("https",true) || uri.host.isNullOrBlank() || uri.userInfo != null || url.any { it.isWhitespace() }) {
                        start.error = "Enter a valid HTTPS URL"; return@setOnClickListener
                    }
                }
                if(onSave(ProfileEditorValues(n,url,zone,language,wide.isChecked,zoom))) dialog.dismiss()
                else Toast.makeText(ctx,"Could not save profile (maximum 50)",Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(save,LinearLayout.LayoutParams(-1,dp(50)).apply { topMargin = dp(18) })
        val scroll = ScrollView(ctx).apply {
            setBackgroundColor(Color.WHITE)
            setOnApplyWindowInsetsListener { view,insets ->
                view.setPadding(0,insets.systemWindowInsetTop,0,insets.systemWindowInsetBottom)
                insets
            }
            addView(root)
        }
        dialog.setContentView(scroll)
        dialog.window?.statusBarColor = Color.WHITE
        dialog.window?.navigationBarColor = Color.WHITE
        dialog.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            (if(android.os.Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        dialog.show()
    }
}
