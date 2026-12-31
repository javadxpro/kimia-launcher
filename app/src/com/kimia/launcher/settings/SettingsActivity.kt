package com.kimia.launcher.settings

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.kimia.launcher.MainActivity
import com.kimia.launcher.R
import com.kimia.launcher.data.LauncherPrefs
import com.kimia.launcher.ui.Design

/**
 * KIMIA settings — pure framework Views (no androidx preferences), every value
 * persisted immediately through LauncherPrefs.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: LauncherPrefs
    private var scroll: LinearLayout? = null

    private val REQ_CREATE_BACKUP = 101
    private val REQ_OPEN_BACKUP = 102

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LauncherPrefs(this)

        val scrollHost = android.widget.ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        scrollHost.addView(content, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scrollHost)
        scroll = content

        buildUi(content)
    }

    private fun buildUi(content: LinearLayout) {
        content.removeAllViews()

        title(str("settings_title"), content)

        // ---------- home grid ----------
        section(str("label_grid"), content)
        seek(content, str("label_columns"), prefs.gridColumns, 3, 8) { v ->
            prefs.gridColumns = v
        }
        seek(content, str("label_rows"), prefs.gridRows, 3, 9) { v ->
            prefs.gridRows = v
        }
        seek(content, str("label_icon_size"), prefs.iconSizeDp, 36, 84) { v ->
            prefs.iconSizeDp = v
        }
        toggle(content, str("label_label_visibility"), prefs.showLabels) { v ->
            prefs.showLabels = v
        }
        toggle(content, "Clock", prefs.showClock) { v ->
            prefs.showClock = v
        }
        seek(content, "Label text size (sp)", prefs.labelTextSize, 10, 16) { v ->
            prefs.labelTextSize = v
        }
        iconShapePicker(content)

        // ---------- appearance ----------
        section(str("label_appearance"), content)
        toggle(content, str("label_blur"), prefs.blurEnabled) { v ->
            prefs.blurEnabled = v
        }
        seek(content, str("label_blur_intensity"), prefs.blurIntensity, 2, 60) { v ->
            prefs.blurIntensity = v
        }
        seek(content, str("label_panel_opacity"), prefs.panelOpacity, 10, 100) { v ->
            prefs.panelOpacity = v
        }
        motion(content, str("label_motion"), prefs.motionIntensity)
        darkMode(content)
        accentPicker(content)

        // ---------- gestures ----------
        section(str("label_gestures"), content)
        gesturePicker(content, str("label_swipe_up"), prefs.gestureSwipeUp) { v ->
            prefs.gestureSwipeUp = v
        }
        gesturePicker(content, str("label_swipe_down"), prefs.gestureSwipeDown) { v ->
            prefs.gestureSwipeDown = v
        }
        gesturePicker(content, str("label_double_tap"), prefs.gestureDoubleTap) { v ->
            prefs.gestureDoubleTap = v
        }

        // ---------- drawer ----------
        section(str("label_drawer"), content)
        seek(content, str("label_drawer_columns"), prefs.drawerColumns, 3, 8) { v ->
            prefs.drawerColumns = v
        }
        toggle(content, str("label_drawer_alphabetical"), prefs.drawerAlphabetical) { v ->
            prefs.drawerAlphabetical = v
        }
        toggle(content, str("label_folder_style") + " · " + str("folder_glass"), prefs.folderGlassStyle) { v ->
            prefs.folderGlassStyle = v
        }

        button("Wallpaper", content) {
            try {
                startActivity(Intent("android.intent.action.CHANGE_WALLPAPER"))
            } catch (t: Throwable) {
                try {
                    startActivity(Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                } catch (t2: Throwable) {
                }
            }
        }

        // ---------- notification badges ----------
        section("Notification badges", content)
        button("Open badge (listener) settings", content) {
            try {
                startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            } catch (t: Throwable) {
            }
        }

        // ---------- backup & restore ----------
        section(str("label_backup_restore"), content)
        button(str("backup"), content) { createBackup() }
        button(str("restore"), content) { openBackup() }
        button(str("reset_layout"), content) {
            prefs.saveWorkspace(listOf(mutableListOf()))
            Toast.makeText(this, str("apply"), Toast.LENGTH_SHORT).show()
        }

        // ---------- about ----------
        section(str("label_about"), content)
        text(content, str("about_text"))

        button("Apply & return", content) {
            setResultOkAndFinish()
        }
    }

    private fun setResultOkAndFinish() {
        setResult(RESULT_OK, Intent().putExtra("rebuilt", true))
        finish()
    }

    // ---------------- controls ----------------

    private fun title(text: String, parent: LinearLayout) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (isDarkUi()) Color.WHITE else 0xFF151515.toInt())
        }
        parent.addView(tv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(16)
        })
    }

    private fun section(name: String, parent: LinearLayout) {
        val tv = TextView(this).apply {
            text = name.uppercase()
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Design.resolveAccent(prefs, null))
            setPadding(dp(4), dp(16), 0, dp(6))
        }
        parent.addView(tv)
    }

    private fun text(parent: LinearLayout, text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(if (isDarkUi()) 0xCCFFFFFF.toInt() else 0xCC151515.toInt())
        }
        parent.addView(tv)
    }

    private fun seek(parent: LinearLayout, label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
        val header = TextView(this).apply {
            text = "$label: $value"
            textSize = 15f
            setTextColor(if (isDarkUi()) Color.WHITE else 0xFF222222.toInt())
        }
        val bar = SeekBar(this).apply {
            setMax(max - min)
            setProgress(value - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    header.text = "$label: ${progress + min}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    onChange((sb?.progress ?: 0) + min)
                }
            })
        }
        parent.addView(header)
        parent.addView(bar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun toggle(parent: LinearLayout, label: String, value: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        val tv = TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(if (isDarkUi()) Color.WHITE else 0xFF222222.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sw = Switch(this).apply {
            isChecked = value
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
        row.addView(tv)
        row.addView(sw)
        parent.addView(row)
    }

    private fun motion(parent: LinearLayout, label: String, value: Int) {
        seek(parent, label, value, 10, 150) { v -> prefs.motionIntensity = v }
    }

    private fun darkMode(parent: LinearLayout) {
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val options = arrayOf(str("dark_follow"), str("dark_light"), str("dark_dark"))
        for (i in options.indices) {
            val rb = RadioButton(this).apply {
                text = options[i]
                isChecked = prefs.darkMode == i
                setTextColor(if (isDarkUi()) Color.WHITE else 0xFF222222.toInt())
                setOnClickListener {
                    prefs.darkMode = i
                    for (j in 0 until group.childCount) {
                        (group.getChildAt(j) as RadioButton).isChecked = j == i
                    }
                }
            }
            group.addView(rb)
        }
        parent.addView(group)
    }

    private fun accentPicker(parent: LinearLayout) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val auto = TextView(this).apply {
            text = str("label_accent_auto")
            textSize = 13f
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setTextColor(if (isDarkUi()) Color.WHITE else 0xFF222222.toInt())
            setOnClickListener { prefs.accentColor = 0 }
        }
        row.addView(auto)
        for (c in Design.ACCENT_CHOICES) {
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                }
                setOnClickListener {
                    prefs.accentColor = c
                    Toast.makeText(this@SettingsActivity, "Accent " + Integer.toHexString(c), Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(swatch, LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                setMargins(dp(6), 0, dp(6), 0)
            })
        }
        parent.addView(row)
    }

    private fun gesturePicker(parent: LinearLayout, label: String, current: Int, onChange: (Int) -> Unit) {
        val names = arrayOf(
            str("gesture_none"), str("gesture_drawer"), str("gesture_notifications"),
            str("gesture_settings"), str("gesture_search"), str("gesture_lock"))
        val actions = arrayOf(
            LauncherPrefs.GESTURE_NONE, LauncherPrefs.GESTURE_DRAWER,
            LauncherPrefs.GESTURE_NOTIFICATIONS, LauncherPrefs.GESTURE_SETTINGS,
            LauncherPrefs.GESTURE_SEARCH, LauncherPrefs.GESTURE_LOCK)
        val currentName = names[actions.indexOf(current).coerceIn(0, names.size - 1)]
        val tv = TextView(this).apply {
            text = "$label: $currentName"
            textSize = 15f
            setTextColor(if (isDarkUi()) Color.WHITE else 0xFF222222.toInt())
            setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener {
                android.app.AlertDialog.Builder(this@SettingsActivity,
                    android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(label)
                    .setItems(names) { _, which -> onChange(actions[which]) }
                    .show()
            }
        }
        parent.addView(tv)
    }

    private fun iconShapePicker(parent: LinearLayout) {
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val names = arrayOf("Default", "Circle", "Squircle")
        for (i in names.indices) {
            val rb = RadioButton(this).apply {
                text = names[i]
                isChecked = prefs.iconShape == i
                setTextColor(if (isDarkUi()) Color.WHITE else 0xFF222222.toInt())
                setOnClickListener {
                    prefs.iconShape = i
                    for (j in 0 until group.childCount) {
                        (group.getChildAt(j) as RadioButton).isChecked = j == i
                    }
                }
            }
            group.addView(rb)
        }
        parent.addView(group)
    }

    private fun button(label: String, parent: LinearLayout, onClick: () -> Unit) {
        val btn = Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }
        parent.addView(btn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
    }

    // ---------------- backup / restore via system document picker ----------

    private fun createBackup() {
        try {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "kimia-backup.json")
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CREATE_BACKUP)
        } catch (t: Throwable) {
            // no document provider: write to files dir as fallback
            val text = prefs.exportBackup()
            filesDir.resolve("kimia-backup.json").writeText(text)
            Toast.makeText(this, filesDir.resolve("kimia-backup.json").path, Toast.LENGTH_LONG).show()
        }
    }

    private fun openBackup() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_OPEN_BACKUP)
        } catch (t: Throwable) {
            restoreFromText(filesDir.resolve("kimia-backup.json").takeIf { it.exists() }?.readText())
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri: Uri = data.data ?: return
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                val text = input.readBytes().decodeToString()
                if (requestCode == REQ_CREATE_BACKUP) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(prefs.exportBackup().toByteArray())
                    }
                    Toast.makeText(this, str("backup_done"), Toast.LENGTH_SHORT).show()
                } else if (requestCode == REQ_OPEN_BACKUP) {
                    restoreFromText(text)
                }
            }
        } catch (t: Throwable) {
            Toast.makeText(this, str("restore_failed"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun restoreFromText(text: String?) {
        if (text == null) {
            Toast.makeText(this, str("restore_failed"), Toast.LENGTH_SHORT).show()
            return
        }
        if (prefs.importBackup(text)) {
            Toast.makeText(this, str("apply"), Toast.LENGTH_SHORT).show()
            setResultOkAndFinish()
        } else {
            Toast.makeText(this, str("restore_failed"), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------- utils ----------------

    private fun isDarkUi(): Boolean {
        val mode = prefs.darkMode
        if (mode == 1) return false
        if (mode == 2) return true
        return (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun str(name: String): String {
        val id = resources.getIdentifier(name, "string", packageName)
        return if (id != 0) resources.getString(id) else name
    }
}
