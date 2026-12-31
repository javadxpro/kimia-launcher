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
 * LazyGridView implementation notes (stability-critical):
 *  - Rows are attached/detached ONLY from updateWindow(), which must be called
 *    from event contexts (scroll, data change, post-layout), NEVER from
 *    onMeasure/onLayout — attaching children during a layout pass triggers an
 *    infinite requestLayout loop (the "rows flicker / items appear and vanish"
 *    bug this view previously had).
 *  - Row views live in a detached pool ([rowViews]); scrolling only changes
 *    translationY and swaps which pool entries are attached.
 *  - Icons bind from the memory cache synchronously; only true misses go async,
 *    so rebinds never flash.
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

    private class Row(val key: String, val heightPx: Int, val kind: Int) {
        companion object {
            const val SECTION = 0
            const val APPS = 1
        }
    }

    /**
     * Sliding-window lazy grid. See class notes above for the threading rules.
     *
     * Attachment truth is the VIEW ITSELF (view.parent === this): there is NO
     * parallel attached-map, because a diverging map caused
     * "child already has a parent" crashes. rowViews is a detached-capable
     * pool keyed by row key; every mutation re-checks the real parent.
     */
    private inner class LazyGridView(context: Context) : ViewGroup(context) {

        private var downY = 0f
        private var lastY = 0f
        private var dragging = false
        private val touchSlop = (resources.displayMetrics.density * 8).toInt()
        private var velocityTracker: android.view.VelocityTracker? = null
        private var pendingWindowUpdate = false

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(w, h)
            emptyView.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            )
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child === emptyView) continue
                val lp = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                child.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                )
            }
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            emptyView.layout(0, 0, w, b - t)
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child === emptyView) continue
                child.layout(0, 0, w, child.measuredHeight.coerceAtLeast(1))
            }
            if (pendingWindowUpdate) {
                pendingWindowUpdate = false
                // outside the layout pass: next frame
                post { updateWindow() }
            }
        }

        /**
         * Attaches rows intersecting the viewport, detaches the rest.
         * NEVER call from onMeasure/onLayout (see class notes).
         * Idempotent under any call pattern: attachment is decided from
         * view.parent, never from bookkeeping that can diverge.
         */
        fun updateWindow() {
            if (measuredWidth == 0 || measuredHeight == 0) {
                pendingWindowUpdate = true
                return
            }
            val w = measuredWidth
            val top = scrollOffset
            val bottom = scrollOffset + measuredHeight

            var y = 0
            val visibleKeys = HashSet<String>()
            for (row in rows) {
                val rowTop = y
                val rowBottom = y + row.heightPx
                y = rowBottom
                if (rowBottom < top) continue
                if (rowTop > bottom) break
                visibleKeys.add(row.key)
                val view = obtainRowView(row)
                val parent = view.parent
                if (parent !== this) {
                    // defensively detach from any (stale) parent before adding
                    (parent as? ViewGroup)?.removeView(view)
                    addView(view, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, row.heightPx, Gravity.TOP))
                    view.measure(
                        MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(row.heightPx, MeasureSpec.EXACTLY)
                    )
                }
                // position immediately so no frame is lost
                view.translationY = rowTop.toFloat()
                view.layout(0, 0, w, row.heightPx)
            }

            // detach rows whose key left the window (truth = child.tag key)
            var i = childCount - 1
            while (i >= 0) {
                val child = getChildAt(i)
                if (child !== emptyView) {
                    val key = child.tag as? String
                    if (key == null || key !in visibleKeys) {
                        removeViewAt(i)
                    }
                }
                i--
            }
            emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
            trimPool()
        }

        /** Drops detached pool entries beyond a sane bound (memory safety). */
        private fun trimPool() {
            if (rowViews.size <= 96) return
            val it = rowViews.entries.iterator()
            while (it.hasNext() && rowViews.size > 48) {
                val entry = it.next()
                if (entry.value.parent == null) it.remove()
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    lastY = ev.y
                    dragging = false
                    velocityTracker?.recycle()
                    velocityTracker = android.view.VelocityTracker.obtain()
                    velocityTracker?.addMovement(ev)
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(ev)
                    val dy = Math.abs(ev.y - downY)
                    if (!dragging && dy > touchSlop) dragging = true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.recycle()
                    velocityTracker = null
                    dragging = false
                }
            }
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            velocityTracker?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastY = ev.y
                    velocityTracker?.recycle()
                    velocityTracker = android.view.VelocityTracker.obtain()
                    velocityTracker?.addMovement(ev)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(ev)
                    val dy = (lastY - ev.y).toInt()
                    lastY = ev.y
                    if (dy != 0) {
                        scrollOffset = (scrollOffset + dy).coerceIn(0, maxScroll())
                        updateWindow()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.computeCurrentVelocity(1000, 6000f)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null
                    dragging = false
                    val fling = (-vy / 3).toInt().coerceIn(-measuredHeight, measuredHeight)
                    if (fling != 0) {
                        animateScroll((scrollOffset + fling).coerceIn(0, maxScroll()))
                    }
                }
            }
            return true
        }

        private fun animateScroll(target: Int) {
            val from = scrollOffset
            val delta = target - from
            if (delta == 0) return
            val start = System.currentTimeMillis()
            val duration = (260 * prefs.motionIntensity / 100.0).toInt().coerceIn(120, 480)
            val interp = SpringInterpolator(0.85)
            val runner = object : Runnable {
                override fun run() {
                    val t = ((System.currentTimeMillis() - start).toFloat() / duration).coerceIn(0f, 1f)
                    scrollOffset = (from + delta * interp.getInterpolation(t)).toInt()
                    updateWindow()
                    if (t < 1f) postOnAnimation(this)
                }
            }
            postOnAnimation(runner)
        }
    }

    private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val chipsRow: android.widget.HorizontalScrollView = android.widget.HorizontalScrollView(context)
    private var categoryFilter: Int = -2  // -2 = all categories
    private val searchBox: EditText = EditText(context)
    private val recentsRow: LinearLayout = LinearLayout(context)
    private val listContainer: LazyGridView = LazyGridView(context)
    private val emptyView: TextView = TextView(context)

    private var apps: List<AppInfo> = emptyList()
    private var rows: List<Row> = emptyList()
    private var scrollOffset = 0

    /** Detached row pool (both attached and detached views live here). */
    private val rowViews = HashMap<String, LinearLayout>()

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
        listContainer.addView(emptyView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        panel.addView(listContainer, LinearLayout.LayoutParams(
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
        val visible = filtered()
        val out = ArrayList<Row>()
        val cols = prefs.drawerColumns
        if (prefs.drawerAlphabetical) {
            val grouped = TreeMap<String, MutableList<AppInfo>>()
            for (app in visible) {
                grouped.getOrPut(sectionKey(app.label)) { mutableListOf() }.add(app)
            }
            for ((letter, group) in grouped) {
                out.add(Row("sec:$letter", sectionHeightPx, Row.SECTION))
                val chunks = group.chunked(cols)
                for (i in chunks.indices) out.add(Row("apps:$letter:$i", rowHeightPx, Row.APPS))
            }
        } else {
            val chunks = visible.chunked(cols)
            for (i in chunks.indices) out.add(Row("plain:$i", rowHeightPx, Row.APPS))
        }
        rows = out
        scrollOffset = scrollOffset.coerceIn(0, maxScroll())
        // reset the pool: data changed, all cached row views are stale
        rowViews.clear()
        var i = listContainer.childCount - 1
        while (i >= 0) {
            val child = listContainer.getChildAt(i)
            if (child !== emptyView) listContainer.removeViewAt(i)
            i--
        }
        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        // schedule window update after the new size is known
        listContainer.post { listContainer.updateWindow() }
    }

    private fun sectionKey(label: String): String {
        return com.kimia.launcher.data.DrawerSections.sectionKey(label)
    }

    private fun totalHeight(): Int = rows.sumOf { it.heightPx }

    private fun maxScroll(): Int = (totalHeight() - listContainer.height).coerceAtLeast(0)

    private fun appsForRow(row: Row): List<AppInfo> {
        val cols = prefs.drawerColumns
        return when {
            prefs.drawerAlphabetical && row.key.startsWith("apps:") -> {
                val parts = row.key.removePrefix("apps:").split(":")
                val letter = parts.getOrNull(0) ?: return emptyList()
                val index = parts.getOrNull(1)?.toIntOrNull() ?: 0
                apps.filter { sectionKey(it.label) == letter }.chunked(cols).getOrNull(index) ?: emptyList()
            }
            !prefs.drawerAlphabetical && row.key.startsWith("plain:") -> {
                val index = row.key.removePrefix("plain:").toIntOrNull() ?: 0
                apps.chunked(cols).getOrNull(index) ?: emptyList()
            }
            else -> emptyList()
        }
    }

    /** Returns a view for [row] from the pool, or builds + binds a new one. */
    private fun obtainRowView(row: Row): LinearLayout {
        rowViews[row.key]?.let { return it }
        return if (row.kind == Row.SECTION) {
            val tv = TextView(context).apply {
                text = row.key.removePrefix("sec:")
                setTextColor(0xDDFFFFFF.toInt())
                setShadowLayer(3f, 0f, 1.5f, 0x99000000.toInt())
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, dp(4), 0)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val container = LinearLayout(context).apply {
                addView(tv)
                tag = row.key  // window-detach key (truth for updateWindow)
            }
            rowViews[row.key] = container
            container
        } else {
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (i in 0 until prefs.drawerColumns) {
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
            container.tag = row.key  // window-detach key (truth for updateWindow)
            bindAppsRow(container, row)
            rowViews[row.key] = container
            container
        }
    }

    private fun bindAppsRow(container: LinearLayout, row: Row) {
        val appsForRow = appsForRow(row)
        for (i in 0 until prefs.drawerColumns) {
            val cell = container.getChildAt(i) as? LinearLayout ?: continue
            val icon = cell.getChildAt(0) as ImageView
            val label = cell.getChildAt(1) as TextView
            val app = appsForRow.getOrNull(i)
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
        // height may still be 0 (view just became visible): update next frame
        listContainer.post { listContainer.updateWindow() }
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
