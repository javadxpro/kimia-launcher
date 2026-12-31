package com.kimia.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import java.io.File
import java.text.Collator
import java.util.Locale

/**
 * App discovery + icon loading, entirely off the main thread.
 * The UI registers a [Listener] and receives immutable snapshots.
 */
class AppRepository(private val context: Context, private val prefs: LauncherPrefs) {

    interface Listener {
        fun onAppsChanged(apps: List<AppInfo>)
    }

    private val bgThread = HandlerThread("kimia-apps").also { it.start() }
    private val bgHandler = Handler(bgThread.looper)
    private val mainHandler = Handler(context.mainLooper)

    private val iconCache = IconCache(context)

    @Volatile
    private var apps: List<AppInfo> = emptyList()

    private val listeners = mutableListOf<Listener>()

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            refresh()
        }
    }

    fun addListener(listener: Listener) {
        synchronized(listeners) { listeners.add(listener) }
        // deliver the current snapshot immediately on the caller's thread state
        val snapshot = apps
        if (snapshot.isNotEmpty()) {
            mainHandler.post { listener.onAppsChanged(snapshot) }
        }
    }

    fun removeListener(listener: Listener) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun start() {
        val filter = IntentFilter()
        filter.addAction(Intent.ACTION_PACKAGE_ADDED)
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED)
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED)
        filter.addDataScheme("package")
        context.registerReceiver(packageReceiver, filter)
        refresh()
    }

    fun stop() {
        try {
            context.unregisterReceiver(packageReceiver)
        } catch (t: Throwable) {
            // receiver was not registered
        }
        bgThread.quitSafely()
    }

    fun refresh() {
        bgHandler.post { loadApps() }
    }

    private fun loadApps() {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolves: List<ResolveInfo> = try {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        } catch (t: Throwable) {
            emptyList()
        }
        val hidden = prefs.hiddenApps()
        val self = context.packageName
        val list = ArrayList<AppInfo>(resolves.size)
        for (ri in resolves) {
            val ai: ApplicationInfo = ri.activityInfo.applicationInfo
            if (ai.packageName == self) continue
            val label = try {
                ri.loadLabel(pm)?.toString() ?: ai.packageName
            } catch (t: Throwable) {
                ai.packageName
            }
            list.add(
                AppInfo(
                    ComponentName(ai.packageName, ri.activityInfo.name),
                    label,
                    ai.packageName,
                    ai.category
                )
            )
        }
        // alphabetical order using a locale-aware collator (works for Persian too)
        val collator = Collator.getInstance(Locale.getDefault())
        list.sortWith(Comparator { a, b -> collator.compare(a.label, b.label) })
        apps = list
        val snapshot = list
        mainHandler.post {
            synchronized(listeners) {
                for (l in listeners) l.onAppsChanged(snapshot)
            }
        }
    }

    fun visibleApps(): List<AppInfo> {
        val hidden = prefs.hiddenApps()
        return apps.filter { it.pkg !in hidden }
    }

    fun allApps(): List<AppInfo> = apps

    /** Alphabetical ordering helper exposed for tests / drawer sections. */
    fun sortAlphabetically(list: MutableList<AppInfo>) {
        val collator = Collator.getInstance(Locale.getDefault())
        list.sortWith(Comparator { a, b -> collator.compare(a.label, b.label) })
    }

    // ---------------- icons ----------------

    fun loadIcon(app: AppInfo, sizePx: Int, onReady: (Bitmap?) -> Unit) {
        val cached = iconCache.getMem(app.component, sizePx)
        if (cached != null) {
            onReady(cached)
            return
        }
        bgHandler.post {
            val bitmap = iconCache.get(app.component, app.pkg, sizePx)
            mainHandler.post { onReady(bitmap) }
        }
    }

    fun loadIconBlocking(app: AppInfo, sizePx: Int): Bitmap? =
        iconCache.get(app.component, app.pkg, sizePx)

    /** Memory-cache-only fast path for synchronous UI binding (no I/O). */
    fun iconFromMemory(app: AppInfo, sizePx: Int): Bitmap? =
        iconCache.getMem(app.component, sizePx)

    // ---------------- themed icons (Material You, Android 13+) ----------------

    /** Components probed to have a monochrome adaptive-icon layer. */
    private val themedProbed = HashSet<String>()

    /**
     * True when the app ships an adaptive icon with a monochrome layer
     * (the Pixel themed-icon prerequisite). Probed once, cached forever.
     */
    fun supportsThemed(app: AppInfo): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 33) return false
        val k = app.component.flattenToString()
        if (themedProbed.contains(k)) return true
        val pm = context.packageManager
        val drawable: Drawable? = try {
            pm.getActivityIcon(app.component)
        } catch (t: Throwable) {
            try {
                pm.getApplicationIcon(app.pkg)
            } catch (t2: Throwable) {
                null
            }
        } ?: return false
        val mono = if (drawable is android.graphics.drawable.AdaptiveIconDrawable)
            drawable.monochrome else null
        if (mono != null) {
            themedProbed.add(k)
            return true
        }
        return false
    }

    private val glyphMem = object : android.util.LruCache<String, Bitmap>(6 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** Synchronous themed glyph lookup (white monochrome bitmap). */
    fun themedGlyphMem(app: AppInfo, sizePx: Int): Bitmap? =
        glyphMem.get(app.component.flattenToString() + "#" + sizePx)

    /**
     * Renders the app's monochrome layer as a WHITE glyph bitmap (transparent
     * background). The UI tints it and draws its own tonal background circle —
     * decoupling the cache from the wallpaper palette.
     */
    fun loadThemedGlyph(app: AppInfo, sizePx: Int, onReady: (Bitmap?) -> Unit) {
        val cached = themedGlyphMem(app, sizePx)
        if (cached != null) {
            onReady(cached)
            return
        }
        bgHandler.post {
            val bmp = renderThemedGlyph(app, sizePx)
            mainHandler.post { onReady(bmp) }
        }
    }

    private fun renderThemedGlyph(app: AppInfo, sizePx: Int): Bitmap? {
        val k = app.component.flattenToString() + "#" + sizePx
        glyphMem.get(k)?.let { return it }
        val pm = context.packageManager
        val drawable: Drawable? = try {
            pm.getActivityIcon(app.component)
        } catch (t: Throwable) {
            try {
                pm.getApplicationIcon(app.pkg)
            } catch (t2: Throwable) {
                null
            }
        } ?: return null
        val mono = if (drawable is android.graphics.drawable.AdaptiveIconDrawable)
            drawable.monochrome ?: return null else return null
        val inset = (sizePx * 0.06f).toInt()
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val tinted = mono.constantState?.newDrawable()?.mutate() ?: mono.mutate()
        tinted.setTint(0xFFFFFFFF.toInt())
        tinted.setBounds(inset, inset, sizePx - inset, sizePx - inset)
        tinted.draw(canvas)
        glyphMem.put(k, bitmap)
        return bitmap
    }

    fun clearIconDiskCache() = iconCache.clearDisk()

    /** Icon rendering pipeline (memory LRU + disk cache + lazy drawable rasterization). */
    private class IconCache(private val context: Context) {

        private val mem = object : android.util.LruCache<String, Bitmap>(24 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
        private val diskDir: File =
            File(context.cacheDir, "icons").apply { mkdirs() }

        fun getMem(component: ComponentName, sizePx: Int): Bitmap? {
            return mem.get(key(component, sizePx))
        }

        fun get(component: ComponentName, pkg: String, sizePx: Int): Bitmap? {
            val k = key(component, sizePx)
            mem.get(k)?.let { return it }

            val disk = File(diskDir, pkg.replace("/", "_") + "_" + sizePx + ".png")
            if (disk.isFile) {
                val bmp = BitmapFactory.decodeFile(disk.absolutePath)
                if (bmp != null) {
                    mem.put(k, bmp)
                    return bmp
                }
            }

            // rasterize the live drawable on a square canvas
            val pm = context.packageManager
            val drawable: Drawable? = try {
                pm.getActivityIcon(component)
            } catch (t: Throwable) {
                try {
                    pm.getApplicationIcon(pkg)
                } catch (t2: Throwable) {
                    null
                }
            }
            if (drawable == null) return null

            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)

            mem.put(k, bitmap)
            try {
                disk.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                }
            } catch (t: Throwable) {
                // disk cache is best-effort
            }
            return bitmap
        }

        fun clearDisk() {
            val files = diskDir.listFiles()
            if (files != null) for (f in files) f.delete()
            mem.evictAll()
        }

        private fun key(component: ComponentName, sizePx: Int): String =
            component.flattenToString() + "#" + sizePx
    }

    companion object {
        fun myUserSafe(): Boolean = Process.myUid() != 0
    }
}
