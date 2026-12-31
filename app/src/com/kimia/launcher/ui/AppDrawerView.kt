package com.kimia.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.graphics.Outline
import java.util.TreeMap
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.kimia.launcher.data.AppInfo
import com.kimia.launcher.data.AppRepository
import com.kimia.launcher.data.LauncherPrefs

/**
 * App drawer: search + alphabetical sections + recents row over a custom
 * lazy-recycling vertical grid. Pure framework Views (no androidx).
 *
 * The list itself is a plain framework ScrollView + vertical LinearLayout:
 * all rows are real children and scrolling/clipping/flinging is native and
 * battle-tested. (A hand-rolled sliding-window ViewGroup had touch-state bugs:
 * stale lastY after interception, window detach churn — rows "vanished" and
 * the list refused to move. Framework ScrollView eliminates that class.)
 */
class AppDrawerView(
    context: Context,
    private val prefs: LauncherPrefs,
    private val repository: AppRepository,
    private val host: Host,
) : FrameLayout(context) {

    interface Host {
        fun onAppClicked(app: AppInfo)
        fun onAppLongClicked(app: AppInfo): Boolean
    }

    /**
     * Sliding-window lazy grid. See class notes above for the threading rules.
     *
     */

    private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val chipsRow: android.widget.HorizontalScrollView = android.widget.HorizontalScrollView(context)
    private var categoryFilter: Int = -2  // -2 = all categories
    private val searchBox: EditText = EditText(context)
    private val recentsRow: LinearLayout = LinearLayout(context)
    private val scroll: android.widget.ScrollView = android.widget.ScrollView(context)
    private val rowsContainer: LinearLayout = LinearLayout(context)
    private val emptyView: TextView = TextView(context)

    private var apps: List<AppInfo> = emptyList()

    private val rowHeightPx: Int = dp(76)
    private val sectionHeightPx: Int = dp(30)

    init {
        val pad = dp(16)
        panel.setPadding(pad, pad, pad, dp(24))

        searchBox.hint = str("search_hint")
        searchBox.setSingleLine(true)
        searchBox.setTextColor(Color.WHITE)
        searchBox.setHintTextColor(0x88FFFFFF.toInt())
        searchBox.setBackgroundColor(Color.TRANSPARENT)
        searchBox.textSize = 16f
        searchBox.setPadding(dp(12), dp(8), dp(12), dp(8))
        val searchWrap = FrameLayout(context)
        searchWrap.addView(searchBox)
        searchWrap.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0x33FFFFFF)
        }
        panel.addView(searchWrap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        // category chips (games, social, productivity, ...)
        chipsRow.isHorizontalScrollBarEnabled = false
        panel.addView(chipsRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        panel.addView(TextView(context).apply {
            text = str("drawer_recents")
            setTextColor(0xAAFFFFFF.toInt())
            textSize = 12f
            setPadding(dp(4), dp(10), dp(4), dp(4))
        })

        recentsRow.orientation = LinearLayout.HORIZONTAL
        recentsRow.gravity = Gravity.CENTER_VERTICAL
        panel.addView(recentsRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        panel.addView(TextView(context).apply {
            text = "A–Z"
            setTextColor(0xAAFFFFFF.toInt())
            textSize = 12f
            setPadding(dp(4), dp(12), dp(4), dp(4))
        })

        emptyView.text = str("drawer_empty")
        emptyView.setTextColor(0x88FFFFFF.toInt())
        emptyView.gravity = Gravity.CENTER
        emptyView.visibility = View.GONE
        rowsContainer.orientation = LinearLayout.VERTICAL
        scroll.addView(rowsContainer, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(panel, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                rebuildRows()
            }
        })

        // glass backdrop from the very first open(), without waiting for
        // an external refreshAccents()/applyGlassStyle() call
        applyGlassStyle(prefs.panelOpacity)
    }

    fun applyGlassStyle(opacity: Int) {
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        // Backdrop = blurred wallpaper snapshot + tint. RenderEffect is NOT used
        // here: it blurs the panel's own content (labels turned to unreadable
        // soup) and cannot blur the wallpaper behind a view.
        val backdrop = GlassBackdropDrawable(dark, opacity)
        panel.background = backdrop
        panel.clipToOutline = true
        panel.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(24).toFloat())
            }
        }
        // root consumes clicks so home icons behind the open drawer are safe
        isClickable = true
        isFocusable = true
    }

    fun setApps(list: List<AppInfo>) {
        apps = list
        buildCategoryChips()
        rebuildRows()
    }

    private fun buildCategoryChips() {
        val host = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val present = apps.map { it.category }.distinct().sorted()
        val chipList = mutableListOf<Int>(-2)
        for (c in present) if (c != 0) chipList.add(c)  // 0 (GAME) shown via name below
        if (0 in present) chipList.add(0)
        for (cat in chipList) {
            val chip = TextView(context).apply {
                text = if (cat == -2) "✳" else categoryName(cat)
                textSize = 12f
                setTextColor(if (categoryFilter == cat) 0xFFFFFFFF.toInt() else 0xBBFFFFFF.toInt())
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (categoryFilter == cat) 0xFF5FA8DC.toInt() else 0x22FFFFFF)
                }
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    categoryFilter = cat
                    buildCategoryChips()
                    rebuildRows()
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(4), dp(6), dp(4), dp(2))
            host.addView(chip, lp)
        }
        chipsRow.removeAllViews()
        chipsRow.addView(host)
    }

    private fun categoryName(category: Int): String = when (category) {
        android.content.pm.ApplicationInfo.CATEGORY_GAME -> str("category_gaming")
        android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> str("category_audio")
        android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> str("category_video")
        android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> str("category_image")
        android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> str("category_social")
        android.content.pm.ApplicationInfo.CATEGORY_NEWS -> str("category_news")
        android.content.pm.ApplicationInfo.CATEGORY_MAPS -> str("category_maps")
        android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> str("category_productivity")
        android.content.pm.ApplicationInfo.CATEGORY_ACCESSIBILITY -> str("category_accessibility")
        else -> str("category_other")
    }

    private fun filtered(): List<AppInfo> {
        return com.kimia.launcher.data.DrawerFilter.filter(apps, searchBox.text.toString().trim(), categoryFilter)
    }

    private fun rebuildRows() {
        rowsContainer.removeAllViews()
        val visible = filtered()
        if (visible.isEmpty()) {
            rowsContainer.addView(emptyView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(160)))
            emptyView.visibility = View.VISIBLE
            return
        }
        val cols = prefs.drawerColumns
        if (prefs.drawerAlphabetical) {
            val grouped = TreeMap<String, MutableList<AppInfo>>()
            for (app in visible) {
                grouped.getOrPut(sectionKey(app.label)) { mutableListOf() }.add(app)
            }
            for ((letter, group) in grouped) {
                rowsContainer.addView(makeSectionHeader(letter))
                for (chunk in group.chunked(cols)) rowsContainer.addView(makeAppsRow(chunk))
            }
        } else {
            for (chunk in visible.chunked(cols)) rowsContainer.addView(makeAppsRow(chunk))
        }
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun sectionKey(label: String): String {
        return com.kimia.launcher.data.DrawerSections.sectionKey(label)
    }

    private fun makeSectionHeader(letter: String): TextView {
        return TextView(context).apply {
            text = letter
            setTextColor(0xDDFFFFFF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            setShadowLayer(3f, 0f, 1.5f, 0x99000000.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, sectionHeightPx)
        }
    }

    /** One grid row: exactly [apps] cells (up to drawerColumns). */
    private fun makeAppsRow(apps: List<AppInfo>): LinearLayout {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, rowHeightPx)
        }
        val cols = prefs.drawerColumns
        for (i in 0 until cols) {
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val icon = ImageView(context)
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            cell.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
            val label = TextView(context).apply {
                maxLines = 1
                textSize = 11f
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
                setShadowLayer(3f, 0f, 1.5f, 0x99000000.toInt())
            }
            cell.addView(label, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            container.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        bindAppsRow(container, apps)
        return container
    }

    private fun bindAppsRow(container: LinearLayout, apps: List<AppInfo>) {
        for (i in 0 until prefs.drawerColumns) {
            val cell = container.getChildAt(i) as? LinearLayout ?: continue
            val icon = cell.getChildAt(0) as ImageView
            val label = cell.getChildAt(1) as TextView
            val app = apps.getOrNull(i)
            if (app == null) {
                cell.visibility = View.INVISIBLE
                icon.setImageDrawable(null)
                label.text = ""
                cell.setOnClickListener(null)
                cell.isClickable = false
            } else {
                cell.visibility = View.VISIBLE
                label.text = app.label
                cell.tag = app.component
                // memory cache hit binds synchronously — no flash on rebinds
                val cached = repository.iconFromMemory(app, dp(48))
                if (cached != null) {
                    icon.setImageBitmap(cached)
                } else {
                    icon.setImageDrawable(null)
                    repository.loadIcon(app, dp(48)) { bmp ->
                        if (bmp != null && cell.tag == app.component) icon.setImageBitmap(bmp)
                    }
                }
                cell.setOnClickListener { host.onAppClicked(app) }
                cell.setOnLongClickListener { host.onAppLongClicked(app) }
            }
        }
    }

    fun showRecents(list: List<AppInfo>) {
        recentsRow.removeAllViews()
        if (list.isEmpty()) return
        for (app in list.take(6)) {
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), 0, dp(6), 0)
            }
            val icon = ImageView(context)
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            val cached = repository.iconFromMemory(app, dp(40))
            if (cached != null) icon.setImageBitmap(cached)
            else repository.loadIcon(app, dp(40)) { bmp ->
                if (bmp != null) icon.setImageBitmap(bmp)
            }
            cell.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
            val label = TextView(context).apply {
                text = app.label
                maxLines = 1
                textSize = 9f
                setTextColor(0xCCFFFFFF.toInt())
                gravity = Gravity.CENTER
            }
            cell.addView(label, LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))
            cell.setOnClickListener { host.onAppClicked(app) }
            recentsRow.addView(cell)
        }
    }

    fun open() {
        visibility = View.VISIBLE
        translationY = height.toFloat().coerceAtLeast(1f)
        animate().translationY(0f)
            .setDuration(((320 * prefs.motionIntensity / 100.0).toInt().coerceIn(140, 600)).toLong())
            .setInterpolator(SpringInterpolator())
            .start()
        searchBox.requestFocus()
        scroll.scrollTo(0, 0)
    }

    fun close() {
        searchBox.setText("")
        animate().translationY(height.toFloat())
            .setDuration(((260 * prefs.motionIntensity / 100.0).toInt().coerceIn(120, 500)).toLong())
            .setInterpolator(SpringInterpolator(0.85))
            .withEndAction { visibility = View.GONE }
            .start()
    }

    fun isOpen(): Boolean = visibility == View.VISIBLE

    fun toggle() {
        if (isOpen()) close() else open()
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun str(name: String): String {
        val id = resources.getIdentifier(name, "string", context.packageName)
        return if (id != 0) resources.getString(id) else name
    }
}
