package com.kimia.launcher.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Central persistence: workspace layout, settings, hidden apps, launch history.
 * Everything lives in one SharedPreferences + JSON documents. All parsing is
 * defensive: corrupted data never crashes the launcher (falls back to defaults).
 */
class LauncherPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("kimia_launcher", Context.MODE_PRIVATE)

    // ---------------- workspace layout ----------------

    @Synchronized
    fun loadWorkspace(): MutableList<MutableList<WorkspaceItem>> {
        val text = prefs.getString(KEY_WORKSPACE, null)
        if (text != null) {
            val pages = WorkspaceCodec.deserialize(text)
            if (pages != null) {
                return pages.map { it.toMutableList() }.toMutableList()
            }
            // corrupted: wipe and fall through to defaults
            prefs.edit().remove(KEY_WORKSPACE).apply()
        }
        return mutableListOf(mutableListOf())
    }

    @Synchronized
    fun saveWorkspace(pages: List<List<WorkspaceItem>>) {
        prefs.edit().putString(KEY_WORKSPACE, WorkspaceCodec.serialize(pages).toString()).apply()
    }

    fun nextItemId(): Long {
        val next = prefs.getLong(KEY_NEXT_ID, 1L)
        prefs.edit().putLong(KEY_NEXT_ID, next + 1L).apply()
        return next
    }

    // ---------------- settings ----------------

    var gridColumns: Int
        get() = prefs.getInt(KEY_GRID_COLS, 5).coerceIn(3, 8)
        set(v) = prefs.edit().putInt(KEY_GRID_COLS, v.coerceIn(3, 8)).apply()

    var gridRows: Int
        get() = prefs.getInt(KEY_GRID_ROWS, 5).coerceIn(3, 9)
        set(v) = prefs.edit().putInt(KEY_GRID_ROWS, v.coerceIn(3, 9)).apply()

    var iconSizeDp: Int
        get() = prefs.getInt(KEY_ICON_SIZE, 56).coerceIn(36, 84)
        set(v) = prefs.edit().putInt(KEY_ICON_SIZE, v.coerceIn(36, 84)).apply()

    var showLabels: Boolean
        get() = prefs.getBoolean(KEY_LABELS, true)
        set(v) = prefs.edit().putBoolean(KEY_LABELS, v).apply()

    var blurEnabled: Boolean
        get() = prefs.getBoolean(KEY_BLUR, true)
        set(v) = prefs.edit().putBoolean(KEY_BLUR, v).apply()

    var blurIntensity: Int
        get() = prefs.getInt(KEY_BLUR_RADIUS, 18).coerceIn(2, 60)
        set(v) = prefs.edit().putInt(KEY_BLUR_RADIUS, v.coerceIn(2, 60)).apply()

    var panelOpacity: Int
        get() = prefs.getInt(KEY_PANEL_OPACITY, 78).coerceIn(10, 100)
        set(v) = prefs.edit().putInt(KEY_PANEL_OPACITY, v.coerceIn(10, 100)).apply()

    /** 0 = auto from wallpaper, else an explicit 0xAARRGGBB. */
    var accentColor: Int
        get() = prefs.getInt(KEY_ACCENT, 0)
        set(v) = prefs.edit().putInt(KEY_ACCENT, v).apply()

    /** 0 = follow system, 1 = light, 2 = dark. */
    var darkMode: Int
        get() = prefs.getInt(KEY_DARK_MODE, 0).coerceIn(0, 2)
        set(v) = prefs.edit().putInt(KEY_DARK_MODE, v.coerceIn(0, 2)).apply()

    /** 0..100 animation intensity (50 = default spring feel). */
    var motionIntensity: Int
        get() = prefs.getInt(KEY_MOTION, 50).coerceIn(10, 150)
        set(v) = prefs.edit().putInt(KEY_MOTION, v.coerceIn(10, 150)).apply()

    var gestureSwipeUp: Int
        get() = prefs.getInt(KEY_GESTURE_UP, GESTURE_DRAWER)
        set(v) = prefs.edit().putInt(KEY_GESTURE_UP, v).apply()

    var gestureSwipeDown: Int
        get() = prefs.getInt(KEY_GESTURE_DOWN, GESTURE_SEARCH)
        set(v) = prefs.edit().putInt(KEY_GESTURE_DOWN, v.coerceIn(0, 5)).apply()

    /** iOS App Library auto-category page appended after the last home page. */
    var iosLibrary: Boolean
        get() = prefs.getBoolean(KEY_IOS_LIBRARY, true)
        set(v) = prefs.edit().putBoolean(KEY_IOS_LIBRARY, v).apply()

    var gestureDoubleTap: Int
        get() = prefs.getInt(KEY_GESTURE_DOUBLE, GESTURE_NOTIFICATIONS)
        set(v) = prefs.edit().putInt(KEY_GESTURE_DOUBLE, v).apply()

    var drawerColumns: Int
        get() = prefs.getInt(KEY_DRAWER_COLS, 5).coerceIn(3, 8)
        set(v) = prefs.edit().putInt(KEY_DRAWER_COLS, v.coerceIn(3, 8)).apply()

    var drawerAlphabetical: Boolean
        get() = prefs.getBoolean(KEY_DRAWER_ALPHA, true)
        set(v) = prefs.edit().putBoolean(KEY_DRAWER_ALPHA, v).apply()

    var folderGlassStyle: Boolean
        get() = prefs.getBoolean(KEY_FOLDER_GLASS, true)
        set(v) = prefs.edit().putBoolean(KEY_FOLDER_GLASS, v).apply()

    /** 0 = none, 1 = circle, 2 = squircle (rounded 30%). */
    var iconShape: Int
        get() = prefs.getInt(KEY_ICON_SHAPE, 0).coerceIn(0, 2)
        set(v) = prefs.edit().putInt(KEY_ICON_SHAPE, v.coerceIn(0, 2)).apply()

    /** Label text size in sp (10..16). */
    var labelTextSize: Int
        get() = prefs.getInt(KEY_LABEL_SIZE, 12).coerceIn(10, 16)
        set(v) = prefs.edit().putInt(KEY_LABEL_SIZE, v.coerceIn(10, 16)).apply()

    /** True after the first-run home auto-population has run once. */
    var didInitialPopulate: Boolean
        get() = prefs.getBoolean(KEY_DID_POPULATE, false)
        set(v) = prefs.edit().putBoolean(KEY_DID_POPULATE, v).apply()

    /** Pixel-style UI: dock, search pill, page dots, At-a-Glance clock. */
    var pixelUi: Boolean
        get() = prefs.getBoolean(KEY_PIXEL_UI, true)
        set(v) = prefs.edit().putBoolean(KEY_PIXEL_UI, v).apply()

    /** Material You themed icons (Android 13+, monochrome layer tinted). */
    var themedIcons: Boolean
        get() = prefs.getBoolean(KEY_THEMED_ICONS, true)
        set(v) = prefs.edit().putBoolean(KEY_THEMED_ICONS, v).apply()

    var showClock: Boolean
        get() = prefs.getBoolean(KEY_CLOCK, true)
        set(v) = prefs.edit().putBoolean(KEY_CLOCK, v).apply()

    // ---------------- hidden apps ----------------

    @Synchronized
    fun hiddenApps(): MutableSet<String> {
        val text = prefs.getString(KEY_HIDDEN, null) ?: return mutableSetOf()
        return try {
            val arr = JSONArray(text)
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) set.add(arr.optString(i))
            set
        } catch (t: Throwable) {
            mutableSetOf()
        }
    }

    @Synchronized
    fun setHidden(pkg: String, hidden: Boolean) {
        val set = hiddenApps()
        if (hidden) set.add(pkg) else set.remove(pkg)
        val arr = JSONArray()
        for (p in set) arr.put(p)
        prefs.edit().putString(KEY_HIDDEN, arr.toString()).apply()
    }

    // ---------------- launch history (recents, no special permissions) --------

    fun recordLaunch(pkg: String) {
        prefs.edit().putLong(KEY_LAUNCH_PREFIX + pkg, System.currentTimeMillis()).apply()
    }

    fun lastLaunch(pkg: String): Long = prefs.getLong(KEY_LAUNCH_PREFIX + pkg, 0L)

    // ---------------- backup / restore ----------------

    fun exportBackup(): String {
        val root = JSONObject()
        root.put("version", WorkspaceCodec.VERSION)
        root.put("workspace", prefs.getString(KEY_WORKSPACE, "{}") ?: "{}")
        root.put("hidden", JSONArray(hiddenApps().toTypedArray()))
        val s = JSONObject()
        for (k in SETTINGS_KEYS) {
            when (val v = prefs.all[k]) {
                is Int -> s.put(k, v)
                is Boolean -> s.put(k, v)
                is String -> s.put(k, v)
            }
        }
        root.put("settings", s)
        return root.toString()
    }

    /** @return true when restore succeeded; false on corrupt input (no partial state). */
    fun importBackup(text: String): Boolean {
        return try {
            val root = JSONObject(text)
            val version = root.optInt("version", -1)
            if (version < 1 || version > WorkspaceCodec.VERSION) return false
            // validate both documents BEFORE writing anything (atomic restore)
            val workspace = BackupCodec.validWorkspaceOf(text) ?: return false
            val settings = root.optJSONObject("settings") ?: return false
            val hidden = root.optJSONArray("hidden") ?: return false

            val e = prefs.edit()
            e.putString(KEY_WORKSPACE, workspace)
            for (k in SETTINGS_KEYS) {
                when (settings.opt(k)) {
                    is Int -> e.putInt(k, settings.optInt(k))
                    is Boolean -> e.putBoolean(k, settings.optBoolean(k))
                    is String -> e.putString(k, settings.optString(k))
                }
            }
            val hset = mutableSetOf<String>()
            for (i in 0 until hidden.length()) hset.add(hidden.optString(i))
            val harr = JSONArray()
            for (h in hset) harr.put(h)
            e.putString(KEY_HIDDEN, harr.toString())
            e.commit()
            true
        } catch (t: Throwable) {
            false
        }
    }

    companion object {
        private const val KEY_WORKSPACE = "workspace_json"
        private const val KEY_NEXT_ID = "next_item_id"
        private const val KEY_HIDDEN = "hidden_apps"
        private const val KEY_LAUNCH_PREFIX = "launch_"

        const val KEY_GRID_COLS = "grid_columns"
        const val KEY_GRID_ROWS = "grid_rows"
        const val KEY_ICON_SIZE = "icon_size_dp"
        const val KEY_LABELS = "show_labels"
        const val KEY_BLUR = "blur_enabled"
        const val KEY_BLUR_RADIUS = "blur_radius"
        const val KEY_PANEL_OPACITY = "panel_opacity"
        const val KEY_ACCENT = "accent_color"
        const val KEY_DARK_MODE = "dark_mode"
        const val KEY_MOTION = "motion_intensity"
        const val KEY_GESTURE_UP = "gesture_swipe_up"
        const val KEY_GESTURE_DOUBLE = "gesture_double_tap"
        const val KEY_DRAWER_COLS = "drawer_columns"
        const val KEY_DRAWER_ALPHA = "drawer_alphabetical"
        const val KEY_FOLDER_GLASS = "folder_glass"
        const val KEY_ICON_SHAPE = "icon_shape"
        const val KEY_DID_POPULATE = "did_initial_populate"
        const val KEY_PIXEL_UI = "pixel_ui"
        const val KEY_THEMED_ICONS = "themed_icons"
        const val KEY_GESTURE_DOWN = "gesture_swipe_down"
        const val KEY_IOS_LIBRARY = "ios_app_library"
        const val KEY_LABEL_SIZE = "label_text_size"
        const val KEY_CLOCK = "show_clock"

        private val SETTINGS_KEYS = arrayOf(
            KEY_GRID_COLS, KEY_GRID_ROWS, KEY_ICON_SIZE, KEY_LABELS, KEY_BLUR,
            KEY_BLUR_RADIUS, KEY_PANEL_OPACITY, KEY_ACCENT, KEY_DARK_MODE,
            KEY_MOTION, KEY_GESTURE_UP, KEY_GESTURE_DOUBLE, KEY_DRAWER_COLS,
            KEY_DRAWER_ALPHA, KEY_FOLDER_GLASS, KEY_CLOCK, KEY_ICON_SHAPE, KEY_LABEL_SIZE
        )

        const val GESTURE_NONE = 0
        const val GESTURE_DRAWER = 1
        const val GESTURE_NOTIFICATIONS = 2
        const val GESTURE_SETTINGS = 3
        const val GESTURE_SEARCH = 4
        const val GESTURE_LOCK = 5
    }
}
