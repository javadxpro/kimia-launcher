package com.kimia.launcher

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import com.kimia.launcher.data.AppInfo
import com.kimia.launcher.data.AppRepository
import com.kimia.launcher.data.ItemType
import com.kimia.launcher.data.LauncherPrefs
import com.kimia.launcher.data.WorkspaceItem
import com.kimia.launcher.notifications.BadgeListener
import com.kimia.launcher.settings.SettingsActivity
import com.kimia.launcher.ui.AppDrawerView
import com.kimia.launcher.ui.AppIconView
import com.kimia.launcher.ui.Design
import com.kimia.launcher.ui.DragController
import com.kimia.launcher.ui.DragGestureHelper
import com.kimia.launcher.ui.Glass
import com.kimia.launcher.ui.HomePager
import com.kimia.launcher.ui.SpringInterpolator
import com.kimia.launcher.ui.WorkspaceCellLayout
import com.kimia.launcher.widget.WidgetHostController

/**
 * KIMIA Launcher home screen.
 *
 * The window background IS the live system wallpaper (theme
 * android:windowShowWallpaper): transparent areas show the real wallpaper,
 * panels blur it. Everything below is framework Views only.
 */
class MainActivity : android.app.Activity(),
    AppRepository.Listener,
    AppDrawerView.Host,
    HomePager.PageListener {

    private lateinit var prefs: LauncherPrefs
    private lateinit var repository: AppRepository
    private lateinit var widgets: WidgetHostController

    private lateinit var root: FrameLayout
    private lateinit var pager: HomePager
    private lateinit var drawer: AppDrawerView

    private lateinit var dragController: DragController
    private lateinit var dragHelper: DragGestureHelper

    private var workspacePages: MutableList<MutableList<WorkspaceItem>> = mutableListOf()
    private var cellLayouts: MutableList<WorkspaceCellLayout> = mutableListOf()

    private var wallpaperColors: WallpaperColors? = null
    private var accent: Int = Color.TRANSPARENT
    private var palette: com.kimia.launcher.ui.MaterialYouPalette =
        com.kimia.launcher.ui.materialYouPalette(null, true)
    private var lastApps: List<com.kimia.launcher.data.AppInfo> = emptyList()
    private lateinit var pixelOverlay: LinearLayout
    private lateinit var pageDots: PageDotsView
    private lateinit var dockRow: LinearLayout
    private lateinit var searchPill: TextView
    private var libraryPage: LibraryPageView? = null

    private val wallpaperListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) {
            wallpaperColors = colors
            refreshWallpaper()
            refreshAccents()
        }
    }

    // ---------------- lifecycle ----------------

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = LauncherPrefs(this)
        repository = AppRepository(this, prefs)
        widgets = WidgetHostController(this)

        applyEdgeToEdge()
        setHighRefreshRate()

        root = FrameLayout(this)
        setContentView(root)

        dragController = DragController(this, root)
        dragHelper = DragGestureHelper(root, dragController)

        pager = HomePager(this)
        pager.prefsMotion = prefs.motionIntensity
        pager.pageListener = this
        pager.swipeUpListener = {
            if (!drawer.isOpen()) {
                root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                runGesture(prefs.gestureSwipeUp)
            }
        }
        root.addView(pager, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Pixel-style bottom area: page dots + dock + search pill
        pixelOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), 0, dp(12), dp(6))
        }
        pageDots = PageDotsView(this)
        pixelOverlay.addView(pageDots, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(14)))
        dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        pixelOverlay.addView(dockRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(64)).apply { bottomMargin = dp(4) })
        searchPill = TextView(this).apply {
            text = "  " + str("search_pill")
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(10), dp(28), dp(10))
        }
        pixelOverlay.addView(searchPill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(pixelOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        pixelOverlay.visibility = if (prefs.pixelUi) View.VISIBLE else View.GONE
        searchPill.setOnClickListener {
            if (!drawer.isOpen()) drawer.open()
            drawer.focusSearchField()
        }
        restylePixelOverlay()

        drawer = AppDrawerView(this, prefs, repository, this)
        drawer.visibility = View.GONE
        root.addView(drawer, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // root-level vertical gesture: swipe up opens drawer (when not captured elsewhere)
        root.setOnTouchListener { _, ev -> handleRootGesture(ev) }

        workspacePages = prefs.loadWorkspace()
        if (workspacePages.isEmpty()) workspacePages.add(mutableListOf())
        rebuildPages()

        wallpaperColors = try {
            WallpaperManager.getInstance(this)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (t: Throwable) {
            null
        }
        refreshWallpaper()
        refreshAccents()
        hideStatusBar(window)

        repository.addListener(this)
        repository.start()
        widgets.startListening()
        BadgeListener.live = { refreshBadgeDots() }

        if (savedInstanceState == null) {
            ensureDefaultLayout()
        }
    }

    override fun onResume() {
        super.onResume()
        widgets.startListening()
        refreshBadgeDots()
    }

    override fun onPause() {
        super.onPause()
        widgets.stopListening()
        saveState()
    }

    override fun onDestroy() {
        super.onDestroy()
        repository.removeListener(this)
        repository.stop()
        BadgeListener.live = null
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent ?: Intent())
        // pressing HOME again closes overlays and returns to page 0
        if (drawer.isOpen()) drawer.close()
        pager.snapTo(0)
    }

    override fun onBackPressed() {
        when {
            drawer.isOpen() -> drawer.close()
            pager.currentPage() != 0 -> pager.snapTo(0)
            else -> super.onBackPressed()
        }
    }

    // ---------------- iOS App Library ----------------

    /**
     * iOS-style auto-categorized page: two-column cards, each showing up to
     * 6 mini icons of one category; tapping a card opens the drawer filtered
     * to that category (Poco categories handoff).
     */
    inner class LibraryPageView(context: android.content.Context) : android.widget.ScrollView(context) {

        private val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(110))
        }

        init {
            setBackgroundColor(Color.TRANSPARENT)
            addView(rows, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun refresh(apps: List<AppInfo>) {
            rows.removeAllViews()
            if (apps.isEmpty()) return
            val pm = packageManager
            val grouped = LinkedHashMap<String, Pair<Int, MutableList<AppInfo>>>()
            for (app in apps) {
                val ai = try { pm.getApplicationInfo(app.pkg, 0) } catch (t: Throwable) { null }
                val cat = ai?.category ?: 0
                val key = if (cat == 0) str("category_other") else categoryName(cat)
                val entry = grouped.getOrPut(key) { Pair(if (cat == 0) -1 else cat, mutableListOf()) }
                entry.second.add(app)
            }
            val entries = grouped.entries.toList()
            var i = 0
            while (i < entries.size) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (j in 0 until 2) {
                    val e = entries.getOrNull(i + j)
                    row.addView(if (e == null) spacerCard() else makeCard(e.key, e.value.first, e.value.second))
                }
                rows.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                i += 2
            }
        }

        private fun spacerCard(): View {
            return View(context)
        }

        private fun makeCard(label: String, cat: Int, apps: List<AppInfo>): LinearLayout {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(26).toFloat()
                    setColor(palette.surfaceContainer and 0x00FFFFFF or (0xC8 shl 24))
                }
                setPadding(dp(10), dp(12), dp(10), dp(8))
                setOnClickListener {
                    if (cat >= 0 || true) {
                        drawer.setCategory(cat)
                        drawer.open()
                        drawer.focusSearchField()
                    }
                }
            }
            val grid = android.widget.GridLayout(context).apply {
                columnCount = 3
                rowCount = 2
            }
            val size = dp(24)
            for (app in apps.take(6)) {
                val iv = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                val glyph = repository.themedGlyphMem(app, size)
                if (glyph != null) {
                    iv.setImageBitmap(glyph)
                    iv.setColorFilter(palette.accent)
                } else {
                    repository.loadIcon(app, size) { bmp ->
                        if (bmp != null) iv.setImageBitmap(bmp)
                    }
                }
                val lp = android.widget.GridLayout.LayoutParams()
                lp.width = size
                lp.height = size
                lp.setMargins(dp(3), dp(3), dp(3), dp(3))
                grid.addView(iv, lp)
            }
            card.addView(grid, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val tv = TextView(context).apply {
                text = label
                textSize = 11f
                maxLines = 1
                setTextColor(palette.onSurface)
                gravity = Gravity.CENTER
            }
            card.addView(tv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return card
        }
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

    // ---------------- Pixel-style home chrome ----------------

    private fun restylePixelOverlay() {
        val pillBg = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(palette.surfaceContainer and 0x00FFFFFF or (0xD9 shl 24))
        }
        searchPill.background = pillBg
        searchPill.setTextColor(palette.onSurface)
        // iOS frosted-glass dock panel
        dockRow.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(30).toFloat()
            setColor(palette.surfaceContainer and 0x00FFFFFF or (0xB3 shl 24))
        }
        searchPill.invalidate()
        updateDock()
        pageDots.invalidate()
    }

    /** Pixel dock: 4 most-launched apps (fallback: first 4 alphabetically). */
    private fun updateDock() {
        if (!this::dockRow.isInitialized) return
        dockRow.removeAllViews()
        if (!prefs.pixelUi || lastApps.isEmpty()) return
        val launched = lastApps.filter { prefs.lastLaunch(it.pkg) > 0 }
            .sortedByDescending { prefs.lastLaunch(it.pkg) }
        val chosen = (if (launched.size >= 4) launched else launched + lastApps).take(4)
        for (app in chosen) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(4), dp(8), dp(4))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33888888.toInt()), null,
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat(); setColor(0x01000000)
                    })
            }
            val icon = ImageView(this)
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            bindPixelIcon(icon, app, dp(52))
            cell.addView(icon)
            cell.setOnClickListener { launchAppInfo(app) }
            dockRow.addView(cell, LinearLayout.LayoutParams(dp(62), ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    /** Themed (Material You) icon binding used by home/dock. */
    private fun bindPixelIcon(view: ImageView, app: AppInfo, sizePx: Int) {
        if (prefs.themedIcons && repository.supportsThemed(app)) {
            view.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(palette.accentContainer)
            }
            val glyph = repository.themedGlyphMem(app, sizePx)
            if (glyph != null) {
                view.setImageBitmap(glyph)
                view.setColorFilter(palette.accent)
            } else {
                view.setImageDrawable(null)
                repository.loadThemedGlyph(app, sizePx) { g ->
                    if (g != null) {
                        view.setImageBitmap(g)
                        view.setColorFilter(palette.accent)
                    }
                }
            }
        } else {
            view.background = null
            view.clearColorFilter()
            repository.loadIcon(app, sizePx) { bmp ->
                if (bmp != null) view.setImageBitmap(bmp)
            }
        }
    }

    /** Simple Material-style page indicator dots. */
    inner class PageDotsView(context: android.content.Context) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private var page = 0
        private var total = 0
        fun set(page: Int, total: Int) {
            this.page = page
            this.total = total
            invalidate()
        }
        override fun onDraw(canvas: Canvas) {
            if (total < 2) return
            val r: Float = dp(2) * 0.85f
            val gap: Float = dp(8) * 1f
            val x0 = (width - (total - 1) * gap) / 2f
            for (i in 0 until total) {
                paint.color = if (i == page) 0xF2FFFFFF.toInt() else 0x55FFFFFF.toInt()
                canvas.drawCircle(x0 + i * gap, height / 2f, if (i == page) r * 1.5f else r, paint)
            }
        }
    }

    // ---------------- wallpaper + accent (the transparent core) ----------------

    private fun refreshWallpaper() {
        try {
            val wm = WallpaperManager.getInstance(this)
            val drawable: Drawable? = try {
                wm.drawable
            } catch (t: Throwable) {
                null
            }
            if (drawable != null) {
                val w = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                val h = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                drawable.setBounds(0, 0, w, h)
                drawable.draw(Canvas(bmp))
                Glass.updateWallpaperSource(bmp)
            }
        } catch (t: Throwable) {
            Glass.updateWallpaperSource(null)
        }
    }

    private fun isDarkMode(): Boolean {
        return (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun refreshAccents() {
        val wAccent = try {
            wallpaperColors?.primaryColor?.toArgb()
        } catch (t: Throwable) {
            null
        }
        accent = Design.resolveAccent(prefs, wAccent)
        palette = com.kimia.launcher.ui.materialYouPalette(
            wallpaperColors?.primaryColor?.toArgb(), isDarkMode())
        drawer.applyGlassStyle(prefs.panelOpacity)
        updateDock()
    }

    private fun applyEdgeToEdge() {
        val window = window
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        if (Build.VERSION.SDK_INT >= 29) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideStatusBar(window)
    }

    private fun hideStatusBar(window: Window) {
        val decor = window.peekDecorView() ?: return  // too early: onWindowFocusChanged re-applies
        if (Build.VERSION.SDK_INT >= 30) {
            // PhoneWindow.getInsetsController can NPE while the decor is not
            // fully attached during onCreate — guard everything.
            try {
                val controller = window.insetsController ?: return
                controller.hide(android.view.WindowInsets.Type.statusBars())
                controller.systemBarsBehavior =
                    android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } catch (t: Throwable) {
                // retry happens via onWindowFocusChanged(true)
            }
        } else {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = decor.systemUiVisibility or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun setHighRefreshRate() {
        if (Build.VERSION.SDK_INT < 23) return
        try {
            val display = display ?: return
            val modes = display.supportedModes
            if (modes.isEmpty()) return
            val best = modes.filter { it.physicalWidth == display.mode.physicalWidth && it.physicalHeight == display.mode.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            lp.preferredDisplayModeId = best.modeId
            window.attributes = lp
        } catch (t: Throwable) {
        }
    }

    // ---------------- gestures ----------------

    private var gestureDownY = 0f
    private var gestureTracking = false

    private fun handleRootGesture(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!dragController.isDragging) {
                    gestureDownY = ev.y
                    gestureTracking = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (gestureTracking) {
                    val dy = gestureDownY - ev.y
                    if (dy > resources.displayMetrics.heightPixels * 0.18f && !drawer.isOpen()) {
                        gestureTracking = false
                        root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        runGesture(prefs.gestureSwipeUp)
                        return true
                    }
                    // Poco/Pixel: swipe DOWN anywhere -> search (or configured action)
                    if (-dy > resources.displayMetrics.heightPixels * 0.18f && !drawer.isOpen()) {
                        gestureTracking = false
                        root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        runGesture(prefs.gestureSwipeDown)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                gestureTracking = false
            }
        }
        return false
    }

    private fun runGesture(action: Int) {
        when (action) {
            LauncherPrefs.GESTURE_DRAWER -> drawer.toggle()
            LauncherPrefs.GESTURE_NOTIFICATIONS -> expandNotifications()
            LauncherPrefs.GESTURE_SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            LauncherPrefs.GESTURE_SEARCH -> { drawer.open(); drawer.focusSearchField(); }
            LauncherPrefs.GESTURE_LOCK -> lockScreen()
        }
    }

    private fun expandNotifications() {
        try {
            @Suppress("DEPRECATION")
            val method = Class.forName("android.app.StatusBarManager")
                .getMethod("expandNotificationsPanel")
            val service = getSystemService("statusbar")
            method.invoke(service)
        } catch (t: Throwable) {
            Toast.makeText(this, "Shade unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    private fun lockScreen() {
        // no Device Admin here: use the accessibility/global-action path only if granted
        Toast.makeText(this, "Screen lock not configured", Toast.LENGTH_SHORT).show()
    }

    private fun onDoubleTap() {
        runGesture(prefs.gestureDoubleTap)
    }

    // ---------------- pager callbacks ----------------

    override fun onPageChanged(page: Int, total: Int) {
            pageDots.set(page, total)
        // page indicator handled visually by pager; nothing to persist here
    }

    // ---------------- repository callbacks ----------------

    override fun drawerAccent(): Int = palette.accent

    override fun drawerAccentContainer(): Int = palette.accentContainer

    override fun onAppsChanged(apps: List<AppInfo>) {
        lastApps = apps
        drawer.setApps(apps)
        libraryPage?.refresh(apps)
        val recents = apps.filter { prefs.lastLaunch(it.pkg) > 0 }
            .sortedByDescending { prefs.lastLaunch(it.pkg) }
        drawer.showRecents(recents)
        maybePopulateFirstRun(apps)
        refreshBadgeDots()
    }

    /**
     * First run only: place up to 12 apps on page 0 so the home screen is
     * never empty, then show the drawer hint once.
     */
    private fun maybePopulateFirstRun(apps: List<AppInfo>) {
        if (apps.isEmpty() || prefs.didInitialPopulate) return
        prefs.didInitialPopulate = true
        val hasItems = workspacePages.any { page ->
            page.any { it.type == ItemType.APP || it.type == ItemType.FOLDER }
        }
        if (!hasItems) {
            val layout = cellLayouts.firstOrNull { (it.tag as? DragTargetInfo)?.screen == 0 }
            val hidden = prefs.hiddenApps()
            var placed = 0
            if (layout != null) {
                for (app in apps) {
                    if (placed >= 12) break
                    if (app.pkg in hidden) continue
                    val item = WorkspaceItem(prefs.nextItemId(), ItemType.APP)
                    item.screen = 0
                    item.pkg = app.pkg
                    item.component = app.component.flattenToString()
                    item.title = app.label
                    val target = layout.nearestFreeCell(item, placed % prefs.gridColumns, placed / prefs.gridColumns)
                    if (target != null) {
                        item.cellX = target.first
                        item.cellY = target.second
                        workspacePages.getOrNull(0)?.add(item)
                        val cellView = buildItemView(item, 0)
                        if (cellView != null) {
                            layout.addView(cellView, WorkspaceCellLayout.CellLayoutParams(item))
                        }
                        placed++
                    }
                }
            }
            saveState()
        }
        if (!hasItems) {
            Toast.makeText(this, str("hint_swipe_up"), Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshBadgeDots() {
        for (layout in cellLayouts) {
            for (i in 0 until layout.childCount) {
                val child = layout.getChildAt(i)
                val badge = child.tag as? BadgeRef ?: continue
                val count = BadgeListener.badgeCount(badge.pkg)
                val tv = badge.dot as? TextView
                if (count > 0) {
                    tv?.text = if (count > 99) "99+" else count.toString()
                    badge.dot.visibility = View.VISIBLE
                } else {
                    badge.dot.visibility = View.GONE
                }
            }
        }
    }

    private class BadgeRef(val pkg: String, val dot: View)

    // ---------------- workspace construction ----------------

    private fun ensureDefaultLayout() {
        // only when brand-new: put the clock on page 0
        if (workspacePages.isEmpty() || workspacePages[0].isEmpty()) {
            val page = pageOrCreate(0)
            val clock = WorkspaceItem(prefs.nextItemId(), ItemType.CLOCK)
            clock.cellX = 1
            clock.cellY = 0
            clock.spanX = 3
            clock.spanY = 1
            page.add(clock)
            saveState()
            // CRITICAL: without a rebuild the clock exists only in the model
            // and the home screen renders completely empty on first launch.
            rebuildPages()
        }
    }

    private fun rebuildPages() {
        pager.removeAllViews()
        cellLayouts.clear()
        dragTargets.clear()
        val cols = prefs.gridColumns
        val rows = prefs.gridRows
        for ((index, items) in workspacePages.withIndex()) {
            val pageView = buildPageView(index, items, cols, rows)
            pager.addPage(pageView)
        }
        if (workspacePages.isEmpty()) pager.addPage(buildPageView(0, mutableListOf(), cols, rows))
        // iOS App Library: auto-categorized page after the last home page
        if (prefs.iosLibrary) {
            val lib = LibraryPageView(this)
            lib.refresh(lastApps)
            pager.addPage(lib)
            libraryPage = lib
        } else {
            libraryPage = null
        }
        dragController.setTargets(dragTargets)
        refreshBadgeDots()
    }

    private fun buildPageView(
        screen: Int,
        items: MutableList<WorkspaceItem>,
        cols: Int,
        rows: Int,
    ): FrameLayout {
        val pageRoot = FrameLayout(this)
        val layout = WorkspaceCellLayout(this)
        layout.gridSpec = com.kimia.launcher.data.GridSpec(cols, rows)
        cellLayouts.add(layout)
        pageRoot.addView(layout, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        for (item in items) {
            val cellView = buildItemView(item, screen) ?: continue
            layout.addView(cellView, WorkspaceCellLayout.CellLayoutParams(item))
        }

        // long-press empty space -> workspace menu
        layout.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showWorkspaceMenu(screen)
            true
        }
        // double tap on empty space
        layout.setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - lastTapTime < 280) {
                lastTapTime = 0
                onDoubleTap()
            } else {
                lastTapTime = now
            }
        }

        layout.tag = DragTargetInfo(screen, layout)
        dragTargets.add(object : DragController.DropTarget {
            private fun layoutLocInRoot(): IntArray {
                val loc = IntArray(2)
                layout.getLocationOnScreen(loc)
                val rootLoc = IntArray(2)
                root.getLocationOnScreen(rootLoc)
                return intArrayOf(loc[0] - rootLoc[0], loc[1] - rootLoc[1])
            }

            override fun onDrop(dragTag: Any, x: Float, y: Float): Boolean {
                val info = layout.tag as? DragTargetInfo ?: return false
                val data = dragTag as? DragController.WorkspaceDragData ?: return false
                return dropOnCell(info.screen, layout, data, x, y, layoutLocInRoot())
            }

            override fun onHover(dragTag: Any, x: Float, y: Float) {
                val loc = layoutLocInRoot()
                val localX = (x - loc[0]).toInt()
                val localY = (y - loc[1]).toInt()
                if (localX in 0 until layout.width && localY in 0 until layout.height) {
                    val cell = layout.cellFromPoint(localX, localY)
                    if (layout.hoverCell != cell) {
                        layout.hoverCell = cell
                        layout.invalidate()
                    }
                } else if (layout.hoverCell != null) {
                    layout.hoverCell = null
                    layout.invalidate()
                }
            }

            override fun onDragExit() {
                layout.hoverCell = null
                layout.invalidate()
            }
        })
        return pageRoot
    }

    private var lastTapTime = 0L

    private class DragTargetInfo(val screen: Int, val layout: WorkspaceCellLayout)

    private val dragTargets = mutableListOf<DragController.DropTarget>()

    private fun dropOnCell(
        screen: Int,
        layout: WorkspaceCellLayout,
        data: DragController.WorkspaceDragData,
        x: Float,
        y: Float,
        layoutLoc: IntArray,
    ): Boolean {
        if (x < layoutLoc[0] || y < layoutLoc[1]) return false
        if (x > layoutLoc[0] + layout.width || y > layoutLoc[1] + layout.height) return false
        val cell = layout.cellFromPoint(
            (x - layoutLoc[0]).toInt(), (y - layoutLoc[1]).toInt())
        val existing = layout.itemAt(cell.first, cell.second)

        when (data.kind) {
            DragController.WorkspaceDragData.Kind.WORKSPACE_APP,
            DragController.WorkspaceDragData.Kind.WORKSPACE_FOLDER -> {
                val item = data.item ?: return false
                if (item.screen != screen) {
                    // move across pages
                    val from = workspacePages.getOrNull(item.screen) ?: return false
                    val to = pageOrCreate(screen)
                    if (layout.canPlace(item, cell.first, cell.second, item)) {
                        from.remove(item)
                        item.screen = screen
                        item.cellX = cell.first
                        item.cellY = cell.second
                        to.add(item)
                        relayoutItem(item, layout)
                        saveState()
                        return true
                    }
                    return false
                }
                if (existing != null && existing !== item && existing.type == ItemType.APP &&
                    item.type == ItemType.APP && data.kind == DragController.WorkspaceDragData.Kind.WORKSPACE_APP) {
                    // combine into a folder on this cell
                    makeFolderFrom(existing, item)
                    saveState()
                    rebuildPages()
                    return true
                }
                if (layout.canPlace(item, cell.first, cell.second, item)) {
                    item.cellX = cell.first
                    item.cellY = cell.second
                    relayoutItem(item, layout)
                    saveState()
                    return true
                }
                val nearest = layout.nearestFreeCell(item, cell.first, cell.second)
                if (nearest != null) {
                    item.cellX = nearest.first
                    item.cellY = nearest.second
                    relayoutItem(item, layout)
                    saveState()
                    return true
                }
                return false
            }
            DragController.WorkspaceDragData.Kind.DRAWER_APP -> {
                if (existing != null && existing.type == ItemType.APP) {
                    val appItem = findAppItemInPage(screen, existing) ?: return false
                    addAppToFolder(appItem, data.pkg, data.componentFlat, data.label)
                    saveState()
                    rebuildPages()
                    return true
                }
                if (layout.canPlace(item = fakeProbe(), x = cell.first, y = cell.second, ignoreItem = null)) {
                    val newItem = WorkspaceItem(prefs.nextItemId(), ItemType.APP)
                    newItem.screen = screen
                    newItem.cellX = cell.first
                    newItem.cellY = cell.second
                    newItem.pkg = data.pkg
                    newItem.component = data.componentFlat
                    newItem.title = data.label
                    pageOrCreate(screen).add(newItem)
                    val cellView = buildItemView(newItem, screen)
                    if (cellView != null) {
                        layout.addView(cellView, WorkspaceCellLayout.CellLayoutParams(newItem))
                    }
                    saveState()
                    return true
                }
                return false
            }
        }
    }

    private fun pageOrCreate(screen: Int): MutableList<WorkspaceItem> {
        val existing = workspacePages.getOrNull(screen)
        if (existing != null) return existing
        val fresh = mutableListOf<WorkspaceItem>()
        workspacePages.add(fresh)
        return fresh
    }

    private fun fakeProbe(): WorkspaceItem {
        val p = WorkspaceItem(-1, ItemType.APP)
        p.spanX = 1
        p.spanY = 1
        return p
    }

    private fun findAppItemInPage(screen: Int, target: WorkspaceItem): WorkspaceItem? {
        val page = workspacePages.getOrNull(screen) ?: return null
        return page.firstOrNull { it === target }
    }

    private fun relayoutItem(item: WorkspaceItem, layout: WorkspaceCellLayout) {
        val view = layout.itemViewFor(item) ?: return
        view.layoutParams = WorkspaceCellLayout.CellLayoutParams(item)
        view.requestLayout()
        layout.invalidate()
    }

    private fun makeFolderFrom(a: WorkspaceItem, b: WorkspaceItem) {
        val folder = WorkspaceItem(prefs.nextItemId(), ItemType.FOLDER)
        folder.screen = a.screen
        folder.cellX = a.cellX
        folder.cellY = a.cellY
        folder.title = ""
        val page = workspacePages.getOrNull(a.screen) ?: return
        val cmpA = ComponentName.unflattenFromString(a.component)
        if (cmpA != null) folder.folderItems.add(cmpA)
        val cmpB = ComponentName.unflattenFromString(b.component)
        if (cmpB != null) folder.folderItems.add(cmpB)
        if (folder.title.isEmpty()) folder.title = a.title
        page.remove(a)
        page.remove(b)
        page.add(folder)
    }

    private fun addAppToFolder(folder: WorkspaceItem, pkg: String, componentFlat: String, label: String) {
        val cmp = ComponentName.unflattenFromString(componentFlat)
        if (cmp != null && folder.folderItems.none { it == cmp }) {
            folder.folderItems.add(cmp)
            if (folder.title.isEmpty()) folder.title = label
        }
    }

    // ---------------- item views ----------------

    private fun iconSizePx(): Int = dp(prefs.iconSizeDp)

    private fun buildItemView(item: WorkspaceItem, screen: Int): View? {
        return when (item.type) {
            ItemType.APP -> buildAppCell(item, screen)
            ItemType.FOLDER -> buildFolderCell(item)
            ItemType.CLOCK -> buildClockCell(item)
            ItemType.WIDGET -> buildWidgetCell(item)
        }
    }

    private fun buildAppCell(item: WorkspaceItem, screen: Int): View {
        val cell = AppIconView(this)
        cell.itemId = item.id

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val iconHolder = FrameLayout(this)
        val icon = ImageView(this)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        iconHolder.addView(icon, FrameLayout.LayoutParams(iconSizePx(), iconSizePx(), Gravity.CENTER))
        val dotView = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 9f
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            minHeight = dp(16)
            minWidth = dp(16)
            setPadding(dp(4), 0, dp(4), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(0xFFE53935.toInt())
            }
        }
        iconHolder.addView(dotView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(16), Gravity.TOP or Gravity.END))
        val iconHolderLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        iconHolderLp.gravity = Gravity.CENTER_HORIZONTAL
        inner.addView(iconHolder, iconHolderLp)
        if (prefs.showLabels) {
            val label = TextView(this).apply {
                text = item.title
                maxLines = 1
                textSize = prefs.labelTextSize.toFloat()
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setShadowLayer(2f, 0f, 1f, 0x88000000.toInt())
            }
            inner.addView(label, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val cellLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        cellLp.gravity = Gravity.CENTER
        cell.addView(inner, cellLp)
        cell.tag = BadgeRef(item.pkg, dotView)

        val app = AppInfo(
            ComponentName.unflattenFromString(item.component) ?: ComponentName(item.pkg, ""),
            item.title,
            item.pkg,
            0
        )
        bindPixelIcon(icon, app, iconSizePx())

        cell.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            launchApp(item)
            // pop animation
            cell.animate().scaleX(0.86f).scaleY(0.86f).setDuration(90)
                .setInterpolator(SpringInterpolator(0.9))
                .withEndAction {
                    cell.animate().scaleX(1f).scaleY(1f).setDuration(180)
                        .setInterpolator(SpringInterpolator()).start()
                }
                .start()
        }
        cell.setOnLongClickListener { v ->
            showItemMenu(v, item, screen)
            true
        }
        cell.setOnTouchListener { v, ev ->
            dragHelper.onTouchEvent(v, ev) {
                val bmp = repository.loadIconBlocking(app, iconSizePx()) ?: placeholderIconBitmap()
                Pair(bmp, DragController.WorkspaceDragData(
                    DragController.WorkspaceDragData.Kind.WORKSPACE_APP, item, item.pkg,
                    item.component, item.title))
            }
        }
        applyIconShape(icon)
        return cell
    }

    private fun placeholderIconBitmap(): Bitmap {
        val size = iconSizePx()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = android.graphics.Paint().apply {
            color = 0x66FFFFFF
            setShadowLayer(2f, 0f, 1f, 0x88000000)
        }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), dp(12).toFloat(), dp(12).toFloat(), paint)
        return bmp
    }

    /** Applies the configured icon shape (none / circle / squircle) via outline clipping. */
    private fun applyIconShape(icon: ImageView) {
        when (prefs.iconShape) {
            1 -> {
                icon.clipToOutline = true
                icon.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
            }
            2 -> {
                icon.clipToOutline = true
                icon.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        val r = (Math.min(view.width, view.height) * 0.30f)
                        outline.setRoundRect(0, 0, view.width, view.height, r)
                    }
                }
            }
            else -> icon.clipToOutline = false
        }
    }

    private fun circleDrawable(): android.graphics.drawable.Drawable {
        val shape = android.graphics.drawable.GradientDrawable()
        shape.shape = android.graphics.drawable.GradientDrawable.OVAL
        shape.setColor(0xFFEA4335.toInt())
        return shape
    }

    private fun buildFolderCell(item: WorkspaceItem): View {
        val cell = AppIconView(this)
        cell.itemId = item.id
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        // folder preview: up to 4 icons in a 2x2 mini grid
        val preview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassPanelDrawable()
        }
        for (rowIdx in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (colIdx in 0 until 2) {
                val idx = rowIdx * 2 + colIdx
                val iv = ImageView(this)
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                val cmp = item.folderItems.getOrNull(idx)
                if (cmp != null) {
                    val app = AppInfo(cmp, "", cmp.packageName, 0)
                    repository.loadIcon(app, dp(20)) { bmp ->
                        if (bmp != null) iv.setImageBitmap(bmp)
                    }
                }
                row.addView(iv, LinearLayout.LayoutParams(dp(20), dp(20)))
            }
            preview.addView(row)
        }
        val previewLp = LinearLayout.LayoutParams(dp(52), dp(52))
        previewLp.gravity = Gravity.CENTER
        inner.addView(preview, previewLp)
        if (prefs.showLabels) {
            val label = TextView(this).apply {
                text = if (item.title.isEmpty()) str("folder_title") else item.title
                maxLines = 1
                textSize = prefs.labelTextSize.toFloat()
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setShadowLayer(2f, 0f, 1f, 0x88000000.toInt())
            }
            inner.addView(label, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val folderLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        folderLp.gravity = Gravity.CENTER
        cell.addView(inner, folderLp)

        cell.setOnClickListener {
            openFolder(item)
        }
        cell.setOnLongClickListener { v ->
            showItemMenu(v, item, item.screen)
            true
        }
        cell.setOnTouchListener { v, ev ->
            dragHelper.onTouchEvent(v, ev) {
                Pair(folderPreviewBitmap(item), DragController.WorkspaceDragData(
                    DragController.WorkspaceDragData.Kind.WORKSPACE_FOLDER, item, "", "", item.title))
            }
        }
        return cell
    }

    private fun folderPreviewBitmap(item: WorkspaceItem): Bitmap {
        val size = iconSizePx()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = glassPanelDrawable()
        bg.setBounds(0, 0, size, size)
        bg.draw(canvas)
        return bmp
    }

    private fun glassPanelDrawable(): android.graphics.drawable.GradientDrawable {
        val gd = android.graphics.drawable.GradientDrawable()
        gd.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        gd.cornerRadius = dp(12).toFloat()
        gd.setColor(0x66334455.toInt())
        return gd
    }

    private fun buildClockCell(item: WorkspaceItem): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val leftAligned = prefs.pixelUi
        container.gravity = if (leftAligned) Gravity.START else Gravity.CENTER
        val clock = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = if (leftAligned) 46f else 34f
            setTextColor(Color.WHITE)
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            setShadowLayer(4f, 0f, 2f, 0x55000000.toInt())
        }
        container.addView(clock)
        val date = TextClock(this).apply {
            format12Hour = "EEE, MMM d"
            format24Hour = "EEE, MMM d"
            textSize = if (leftAligned) 14f else 12f
            setTextColor(0xBBFFFFFF.toInt())
            setShadowLayer(2f, 0f, 1f, 0x55000000.toInt())
        }
        container.addView(date)
        // launcher-drawn status row (status bar is now hidden):
        // battery % + charging state + wifi/cell presence
        val statusRow = StatusRowView(this)
        container.addView(statusRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(18)).apply { topMargin = dp(4) })
        if (!prefs.showClock) container.visibility = View.GONE
        return container
    }

    /** Replaces the hidden Android status bar: battery, charging, network. */
    inner class StatusRowView(context: android.content.Context) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = dp(12) * 1f
            color = 0xDDFFFFFF.toInt()
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
        }
        private val boltPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF4ADE80.toInt()
        }
        private var batteryPct = 0
        private var charging = false
        private var wifi = false
        private var cell = false
        private val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: Intent) {
                val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
                val status = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
                if (level >= 0 && scale > 0) batteryPct = level * 100 / scale
                charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == android.os.BatteryManager.BATTERY_STATUS_FULL
                invalidate()
            }
        }

        init {
            val f = android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
            context.registerReceiver(receiver, f)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            updateNetwork()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            try { context.unregisterReceiver(receiver) } catch (t: Throwable) {}
        }

        private fun updateNetwork() {
            try {
                val cm = getSystemService(android.net.ConnectivityManager::class.java)
                val net = cm?.activeNetwork
                val caps = net?.let { cm.getNetworkCapabilities(it) }
                wifi = caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
                cell = caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true
            } catch (t: Throwable) {
                wifi = false
                cell = false
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val y = height * 0.72f
            var x = 0f
            // network glyph
            fun fd(v: Int): Float = dp(v) * 1f
            if (wifi) {
                canvas.drawArc(0f, y - fd(7), fd(11), y + fd(7), 220f, 100f, false, paint)
                canvas.drawArc(fd(2), y - fd(4), fd(9), y + fd(4), 220f, 100f, false, paint)
                canvas.drawCircle(fd(5), y + fd(2), fd(1), paint)
                x = fd(15)
            } else if (cell) {
                for (i in 0 until 4) {
                    val h = fd(3 + i * 2)
                    paint.alpha = if (i == 3) 90 else 220
                    canvas.drawRect(x, y + fd(3) - h, x + fd(3), y + fd(3), paint)
                    x += fd(4)
                }
                paint.alpha = 255
                x += fd(3)
            }
            if (x > 0f) x += fd(6)
            // battery pill + cap
            val bw = fd(22)
            val bh = fd(11)
            val pillFill = bw * batteryPct / 100f
            paint.color = if (charging) 0xFF4ADE80.toInt() else 0xDDFFFFFF.toInt()
            canvas.drawRoundRect(x, y - bh, x + bw, y, bh / 2, bh / 2, paint)
            paint.color = 0x66000000
            canvas.drawRoundRect(x + pillFill, y - bh + fd(1), x + bw - fd(1), y - fd(1),
                bh / 2, bh / 2, paint)
            canvas.drawRect(x + bw, y - bh / 2 + fd(1), x + bw + fd(2), y - bh / 2 - fd(1) + bh / 2, paint)
            paint.color = 0xDDFFFFFF.toInt()
            canvas.drawText("$batteryPct%", x + bw + fd(4), y, paint)
        }
    }

    private fun buildWidgetCell(item: WorkspaceItem): View {
        if (item.widgetId < 0) return placeholderCell()
        val view = try {
            widgets.createView(item.widgetId, dp(80) * item.spanX, dp(80) * item.spanY)
        } catch (t: Throwable) {
            null
        }
        return view ?: placeholderCell()
    }

    private fun placeholderCell(): View {
        return TextView(this).apply {
            text = "…"
            setTextColor(0x88FFFFFF.toInt())
            gravity = Gravity.CENTER
        }
    }

    // ---------------- launching + menus ----------------

    private fun launchApp(item: WorkspaceItem) {
        try {
            val cmp = item.componentName()
            if (cmp != null) {
                val intent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(cmp)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                startActivity(intent)
                prefs.recordLaunch(item.pkg)
            }
        } catch (t: Throwable) {
            Toast.makeText(this, t.message ?: "Cannot launch", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchAppInfo(app: AppInfo) {
        try {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(app.component)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(intent)
            prefs.recordLaunch(app.pkg)
        } catch (t: Throwable) {
            Toast.makeText(this, t.message ?: "Cannot launch", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onAppClicked(app: AppInfo) {
        launchAppInfo(app)
    }

    override fun onAppLongClicked(app: AppInfo): Boolean {
        val items = mutableListOf(str("app_info"), str("hide_app"), str("shortcuts"))
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(app.label)
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> openAppInfo(app.pkg)
                    1 -> {
                        prefs.setHidden(app.pkg, true)
                        repository.refresh()
                    }
                    2 -> showShortcuts(app)
                }
            }
            .show()
        return true
    }

    private fun openAppInfo(pkg: String) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
        }
    }

    private fun showShortcuts(app: AppInfo) {
        // LauncherApps deep shortcuts (works when this is the default launcher)
        try {
            val la = getSystemService(android.content.Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
            val query = android.content.pm.LauncherApps.ShortcutQuery()
            query.setQueryFlags(
                android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
            query.setPackage(app.pkg)
            val shortcuts = la.getShortcuts(query, android.os.Process.myUserHandle()) ?: emptyList()
            if (shortcuts.isEmpty()) {
                Toast.makeText(this, str("shortcuts"), Toast.LENGTH_SHORT).show()
                return
            }
            val labels = shortcuts.map { it.shortLabel?.toString() ?: it.id }.toTypedArray()
            val listener = android.content.DialogInterface.OnClickListener { _, which ->
                try {
                    la.startShortcut(shortcuts[which], null, null)
                } catch (t: Throwable) {
                    Toast.makeText(this, t.message ?: "Failed", Toast.LENGTH_SHORT).show()
                }
            }
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(app.label)
                .setItems(labels, listener)
                .show()
        } catch (t: Throwable) {
            Toast.makeText(this, t.message ?: "Shortcuts unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showItemMenu(v: View, item: WorkspaceItem, screen: Int) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(palette.surfaceContainer)
            }
            setPadding(dp(6), dp(8), dp(6), dp(10))
        }
        val title = TextView(this).apply {
            text = item.title.ifEmpty { str("folder_title") }
            textSize = 13f
            setTextColor(palette.onSurfaceVariant)
            setPadding(dp(20), dp(10), dp(20), dp(6))
        }
        content.addView(title)
        fun row(label: String, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                textSize = 15f
                setTextColor(palette.onSurface)
                setPadding(dp(20), dp(14), dp(20), dp(14))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22000000), null,
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat(); setColor(0x01000000)
                    })
                setOnClickListener { onClick() }
            }
            content.addView(tv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        row(str("app_info")) { openAppInfo(item.pkg) }
        if (item.type == ItemType.APP) {
            row(str("shortcuts")) {
                val app = AppInfo(
                    item.componentName() ?: ComponentName(item.pkg, ""),
                    item.title, item.pkg, 0)
                showShortcuts(app)
            }
            row(str("hide_app")) {
                prefs.setHidden(item.pkg, true)
                repository.refresh()
                Toast.makeText(this, str("app_hidden"), Toast.LENGTH_SHORT).show()
            }
        }
        row(str("remove_item")) {
            if (item.type == ItemType.WIDGET && item.widgetId >= 0) {
                widgets.delete(item.widgetId)
            }
            workspacePages.getOrNull(screen)?.remove(item)
            saveState()
            rebuildPages()
        }
        val pw = android.widget.PopupWindow(
            content, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        pw.isOutsideTouchable = true
        content.post {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            val x = (loc[0] + v.width / 2 - dp(115)).coerceIn(dp(8),
                resources.displayMetrics.widthPixels - dp(238))
            pw.showAtLocation(root, Gravity.NO_GRAVITY, x, loc[1] + v.height + dp(6))
        }
    }

    // ---------------- folders ----------------

    private fun openFolder(item: WorkspaceItem) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val title = TextView(this).apply {
            text = item.title.ifEmpty { str("folder_title") }
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener {
                // rename in place
                val input = android.widget.EditText(this@MainActivity)
                input.setText(item.title)
                val dialog = android.app.AlertDialog.Builder(this@MainActivity,
                    android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(str("rename"))
                    .setView(input)
                    .setPositiveButton(str("apply")) { _, _ ->
                        item.title = input.text.toString()
                        saveState()
                        rebuildPages()
                    }
                    .setNegativeButton(str("cancel"), null)
                    .create()
                dialog.show()
            }
        }
        content.addView(title)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cols = 4
        val chunked = item.folderItems.chunked(cols)
        for (chunk in chunked) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (cmp in chunk) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                }
                val iv = ImageView(this)
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                val app = AppInfo(cmp, "", cmp.packageName, 0)
                repository.loadIcon(app, dp(52)) { bmp ->
                    if (bmp != null) iv.setImageBitmap(bmp)
                }
                cell.addView(iv, LinearLayout.LayoutParams(dp(52), dp(52)))
                val label = TextView(this).apply {
                    maxLines = 1
                    textSize = 10f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                }
                cell.addView(label, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                cell.setOnClickListener { _ ->
                    popup?.dismiss()
                    launchAppInfo(AppInfo(cmp, label.text.toString(), cmp.packageName, 0))
                }
                cell.setOnLongClickListener { _ ->
                    // remove from folder
                    item.folderItems.remove(cmp)
                    saveState()
                    rebuildPages()
                    popup?.dismiss()
                    true
                }
                label.text = try {
                    packageManager.getActivityInfo(cmp, 0).loadLabel(packageManager)?.toString() ?: ""
                } catch (t: Throwable) { "" }
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            grid.addView(row)
        }
        content.addView(grid)

        popup = PopupWindow(this).apply {
            contentView = content
            width = dp(320)
            height = ViewGroup.LayoutParams.WRAP_CONTENT
            isOutsideTouchable = true
            isFocusable = true
            setBackgroundDrawable(glassPanelDrawable())
            animationStyle = 0
            elevation = dp(12).toFloat()
        }
        popup?.showAtLocation(root, Gravity.CENTER, 0, 0)
    }

    private var popup: PopupWindow? = null

    // ---------------- add menu (widgets etc.) ----------------

    private fun showWorkspaceMenu(screen: Int) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(palette.surfaceContainer)
            }
            setPadding(dp(8), dp(10), dp(8), dp(14))
        }
        fun row(label: String, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                textSize = 16f
                setTextColor(palette.onSurface)
                setPadding(dp(24), dp(18), dp(24), dp(18))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22000000), null,
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat(); setColor(0x01000000)
                    })
                setOnClickListener { onClick() }
            }
            content.addView(tv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        row(str("add_widget")) { showWidgetPicker(screen) }
        row(str("wallpaper_and_style")) { openWallpaperChooser() }
        row(str("home_settings")) { startActivity(Intent(this, SettingsActivity::class.java)) }
        val pw = android.widget.PopupWindow(
            content, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        pw.isOutsideTouchable = true
        content.post { pw.showAtLocation(root, Gravity.BOTTOM, 0, dp(28)) }
    }

    private fun openWallpaperChooser() {
        try {
            val intent = Intent("android.intent.action.CHANGE_WALLPAPER")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (t: Throwable) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (t2: Throwable) {
                Toast.makeText(this, "Wallpaper chooser unavailable", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showWidgetPicker(screen: Int) {
        val providers = widgets.providers()
        val labels = providers.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(str("add_widget"))
            .setItems(if (providers.isEmpty()) arrayOf(str("no_widgets")) else labels) { _, which ->
                val info = providers.getOrNull(which) ?: return@setItems
                val id = widgets.allocateAndBind(info.provider)
                if (id == null) {
                    Toast.makeText(this, "Bind not allowed", Toast.LENGTH_SHORT).show()
                    return@setItems
                }
                val item = WorkspaceItem(prefs.nextItemId(), ItemType.WIDGET)
                item.screen = screen
                item.widgetId = id
                item.spanX = 2
                item.spanY = 2
                val layout = cellLayouts.firstOrNull { (it.tag as? DragTargetInfo)?.screen == screen }
                val target = layout?.nearestFreeCell(item, 0, 0) ?: com.kimia.launcher.data.GridModel(
                    prefs.gridColumns, prefs.gridRows).findFirstFree(2, 2)
                if (target != null) {
                    item.cellX = target.first
                    item.cellY = target.second
                    pageOrCreate(screen).add(item)
                    saveState()
                    rebuildPages()
                } else {
                    widgets.delete(id)
                    Toast.makeText(this, "No free cell", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    // ---------------- persistence ----------------

    private fun saveState() {
        prefs.saveWorkspace(workspacePages)
    }

    fun requestRebuild() {
        rebuildPages()
        drawer.applyGlassStyle(prefs.panelOpacity)
        refreshAccents()
    }

    fun requestRepositoryRefresh() {
        repository.refresh()
    }

    // ---------------- utils ----------------

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()

    private fun str(name: String): String {
        val id = resources.getIdentifier(name, "string", packageName)
        return if (id != 0) resources.getString(id) else name
    }
}
