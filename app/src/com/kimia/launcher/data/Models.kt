package com.kimia.launcher.data

import android.content.ComponentName
import org.json.JSONArray
import org.json.JSONObject

/** Grid geometry of the workspace or drawer. */
data class GridSpec(val columns: Int, val rows: Int)

enum class ItemType { APP, FOLDER, WIDGET, CLOCK }

/** A placed item on the workspace (app, folder, widget or clock). */
class WorkspaceItem(
    val id: Long,
    val type: ItemType,
) {
    var screen: Int = 0
    var cellX: Int = 0
    var cellY: Int = 0
    var spanX: Int = 1
    var spanY: Int = 1

    var pkg: String = ""
    var component: String = ""

    var title: String = ""

    var widgetId: Int = -1

    /** For folders: the apps contained inside. */
    val folderItems: MutableList<ComponentName> = mutableListOf()

    fun componentName(): ComponentName? {
        if (pkg.isEmpty() || component.isEmpty()) return null
        return ComponentName.unflattenFromString(component)
    }
}

/** Pure grid occupancy logic, unit-testable on the JVM. */
class GridModel(val columns: Int, val rows: Int) {

    private val cells = BooleanArray(columns * rows)

    fun isFree(x: Int, y: Int, spanX: Int, spanY: Int): Boolean {
        if (x < 0 || y < 0 || x + spanX > columns || y + spanY > rows) return false
        for (cy in y until y + spanY) {
            for (cx in x until x + spanX) {
                if (cells[cy * columns + cx]) return false
            }
        }
        return true
    }

    fun occupy(x: Int, y: Int, spanX: Int, spanY: Int) {
        for (cy in y until y + spanY) {
            for (cx in x until x + spanX) {
                if (cx < columns && cy < rows) cells[cy * columns + cx] = true
            }
        }
    }

    fun release(x: Int, y: Int, spanX: Int, spanY: Int) {
        for (cy in y until y + spanY) {
            for (cx in x until x + spanX) {
                if (cx < columns && cy < rows) cells[cy * columns + cx] = false
            }
        }
    }

    fun clear() {
        ArraysCompat.fill(cells, false)
    }

    /** First free slot scanning row by row, or null when full. */
    fun findFirstFree(spanX: Int, spanY: Int): Pair<Int, Int>? {
        for (y in 0..rows - spanY) {
            for (x in 0..columns - spanX) {
                if (isFree(x, y, spanX, spanY)) return Pair(x, y)
            }
        }
        return null
    }

    /** Nearest free slot (spiral search by Manhattan distance), or null. */
    fun findNearestFree(fromX: Int, fromY: Int, spanX: Int, spanY: Int): Pair<Int, Int>? {
        if (isFree(fromX, fromY, spanX, spanY)) return Pair(fromX, fromY)
        var best: Pair<Int, Int>? = null
        var bestDist = Int.MAX_VALUE
        for (y in 0..rows - spanY) {
            for (x in 0..columns - spanX) {
                if (!isFree(x, y, spanX, spanY)) continue
                val d = Math.abs(x - fromX) + Math.abs(y - fromY)
                if (d < bestDist) {
                    bestDist = d
                    best = Pair(x, y)
                }
            }
        }
        return best
    }
}

private object ArraysCompat {
    fun fill(a: BooleanArray, v: Boolean) {
        for (i in a.indices) a[i] = v
    }
}

/**
 * Workspace persistence as JSON in SharedPreferences.
 * - versioned schema with safe migration
 * - corrupted payloads are caught and reset to defaults (never crashes startup)
 */
object WorkspaceCodec {

    const val VERSION = 2

    fun serialize(pages: List<List<WorkspaceItem>>): JSONObject {
        val root = JSONObject()
        root.put("version", VERSION)
        val pagesArr = JSONArray()
        for (page in pages) {
            val pageArr = JSONArray()
            for (item in page) {
                pageArr.put(serializeItem(item))
            }
            pagesArr.put(pageArr)
        }
        root.put("pages", pagesArr)
        return root
    }

    fun serializeItem(item: WorkspaceItem): JSONObject {
        val o = JSONObject()
        o.put("id", item.id)
        o.put("type", item.type.name)
        o.put("screen", item.screen)
        o.put("x", item.cellX)
        o.put("y", item.cellY)
        o.put("sx", item.spanX)
        o.put("sy", item.spanY)
        o.put("pkg", item.pkg)
        o.put("cmp", item.component)
        o.put("title", item.title)
        o.put("widgetId", item.widgetId)
        if (item.folderItems.isNotEmpty()) {
            val arr = JSONArray()
            for (cmp in item.folderItems) arr.put(cmp.flattenToString())
            o.put("folder", arr)
        }
        return o
    }

    /** Returns pages on success; null on any structural problem (caller resets). */
    fun deserialize(text: String): List<List<WorkspaceItem>>? {
        return try {
            val root = JSONObject(text)
            val version = root.optInt("version", -1)
            if (version < 1 || version > VERSION) return null
            val pagesArr = root.optJSONArray("pages") ?: return null
            val pages = ArrayList<List<WorkspaceItem>>()
            for (p in 0 until pagesArr.length()) {
                val pageArr = pagesArr.optJSONArray(p) ?: return null
                val items = ArrayList<WorkspaceItem>()
                for (i in 0 until pageArr.length()) {
                    val item = deserializeItem(pageArr.optJSONObject(i) ?: return null)
                    items.add(item)
                }
                pages.add(items)
            }
            pages
        } catch (t: Throwable) {
            null
        }
    }

    fun deserializeItem(o: JSONObject): WorkspaceItem {
        val type = try {
            ItemType.valueOf(o.optString("type", "APP"))
        } catch (t: Throwable) {
            ItemType.APP
        }
        val item = WorkspaceItem(o.optLong("id", 0L), type)
        item.screen = o.optInt("screen", 0)
        item.cellX = o.optInt("x", 0)
        item.cellY = o.optInt("y", 0)
        item.spanX = o.optInt("sx", 1)
        item.spanY = o.optInt("sy", 1)
        item.pkg = o.optString("pkg", "")
        item.component = o.optString("cmp", "")
        item.title = o.optString("title", "")
        item.widgetId = o.optInt("widgetId", -1)
        val arr = o.optJSONArray("folder")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val cmp = ComponentName.unflattenFromString(arr.optString(i, ""))
                if (cmp != null) item.folderItems.add(cmp)
            }
        }
        return item
    }
}

/** A launchable application as presented in the UI. */
class AppInfo(
    val component: ComponentName,
    val label: String,
    val pkg: String,
    val category: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is AppInfo && other.component == component

    override fun hashCode(): Int = component.hashCode()
}

