/**
 * KIMIA Launcher — JVM logic tests (run on the host JDK, no Android runtime).
 *
 * Executed by tools/run-tests.sh:
 *   1. kotlinc compiles the pure app sources + these tests (no android.* deps)
 *   2. the TestMain runner executes every @Test-like function and reports
 *      PASS/FAIL with exact output — tests are only reported as passed when
 *      they have actually been executed here.
 */
package com.kimia.launcher.test

import com.kimia.launcher.data.AppInfo
import com.kimia.launcher.data.BackupCodec
import com.kimia.launcher.data.DrawerFilter
import com.kimia.launcher.data.DrawerSections
import com.kimia.launcher.data.GridModel
import com.kimia.launcher.data.ItemType
import com.kimia.launcher.data.WorkspaceCodec
import com.kimia.launcher.data.WorkspaceItem

import android.content.ComponentName

class GridModelTests {
    fun occupancyBlocks() {
        val g = GridModel(4, 4)
        check(g.isFree(0, 0, 1, 1)) { "empty grid must be free" }
        g.occupy(0, 0, 1, 1)
        check(!g.isFree(0, 0, 1, 1)) { "occupied cell must not be free" }
        check(!g.isFree(1, 0, 1, 1).not()) { "neighbor must stay free" }
    }

    fun spanOccupancy() {
        val g = GridModel(4, 4)
        g.occupy(1, 1, 2, 1)
        for (x in 1..2) {
            check(!g.isFree(x, 1, 1, 1)) { "span cell ($x,1) must be occupied" }
        }
        check(g.isFree(1, 2, 1, 1)) { "row below span stays free" }
        g.release(1, 1, 2, 1)
        check(g.isFree(1, 1, 1, 1)) { "release frees the span" }
    }

    fun outOfBounds() {
        val g = GridModel(4, 4)
        check(!g.isFree(3, 3, 2, 1)) { "span must not overflow columns" }
        check(!g.isFree(-1, 0, 1, 1)) { "negative x is invalid" }
        check(!g.isFree(0, -1, 1, 1)) { "negative y is invalid" }
        check(g.findFirstFree(5, 1) == null) { "span wider than grid has no slot" }
    }

    fun firstFreeAndNearest() {
        val g = GridModel(3, 3)
        g.occupy(0, 0, 1, 1)
        g.occupy(1, 0, 1, 1)
        val first = g.findFirstFree(1, 1)
        check(first == Pair(2, 0)) { "first free must be (2,0), got $first" }
        val nearest = g.findNearestFree(0, 0, 1, 1)
        check(nearest == Pair(0, 1)) { "nearest from (0,0) must be (0,1) (dist 1), got $nearest" }
    }

    fun fullGrid() {
        val g = GridModel(2, 2)
        g.occupy(0, 0, 2, 2)
        check(g.findFirstFree(1, 1) == null) { "full grid has no free slot" }
        g.clear()
        check(g.findFirstFree(1, 1) == Pair(0, 0)) { "clear resets everything" }
    }
}

class WorkspaceCodecTests {
    private fun sampleItem(): WorkspaceItem {
        val item = WorkspaceItem(42L, ItemType.FOLDER)
        item.screen = 1
        item.cellX = 2
        item.cellY = 3
        item.spanX = 2
        item.spanY = 1
        item.pkg = "com.example"
        item.component = "com.example/.MainActivity"
        item.title = "My folder"
        item.widgetId = -1
        item.folderItems.add(ComponentName("com.example", ".MainActivity"))
        item.folderItems.add(ComponentName("org.other", "MainActivity"))
        return item
    }

    fun roundTrip() {
        val original = listOf(listOf(sampleItem()))
        val json = WorkspaceCodec.serialize(original).toString()
        val restored = WorkspaceCodec.deserialize(json)
        check(restored != null) { "valid document must parse" }
        check(restored!!.size == 1) { "one page" }
        val item = restored[0].single()
        check(item.id == 42L) { "id" }
        check(item.type == ItemType.FOLDER) { "type" }
        check(item.screen == 1 && item.cellX == 2 && item.cellY == 3) { "position" }
        check(item.spanX == 2 && item.spanY == 1) { "span" }
        check(item.pkg == "com.example") { "package" }
        check(item.component == "com.example/.MainActivity") { "component" }
        check(item.title == "My folder") { "title" }
        check(item.folderItems.size == 2) { "folder contents" }
        check(item.folderItems[0] == ComponentName.unflattenFromString("com.example/.MainActivity")) { "component value" }
    }

    fun corruptedIsRejected() {
        check(WorkspaceCodec.deserialize("not json at all") == null) { "garbage" }
        check(WorkspaceCodec.deserialize("{\"version\":99,\"pages\":[]}") == null) { "future version" }
        check(WorkspaceCodec.deserialize("{\"version\":0,\"pages\":[]}") == null) { "version 0" }
        check(WorkspaceCodec.deserialize("{\"version\":2}") == null) { "missing pages" }
        check(WorkspaceCodec.deserialize("{\"version\":2,\"pages\":\"oops\"}") == null) { "pages wrong type" }
    }

    fun appItemRoundTrip() {
        val app = WorkspaceItem(7L, ItemType.APP).apply {
            screen = 0
            cellX = 4
            cellY = 2
            pkg = "org.kimia"
            component = "org.kimia/.Main"
            title = "Kimia"
        }
        val json = WorkspaceCodec.serialize(listOf(listOf(app))).toString()
        val back = WorkspaceCodec.deserialize(json)!![0].single()
        check(back.type == ItemType.APP && back.id == 7L && back.cellX == 4) { "app fields" }
        check(back.folderItems.isEmpty()) { "no folder" }
    }
}

class BackupCodecTests {
    fun validDocument() {
        val workspace = WorkspaceCodec.serialize(listOf(emptyList())).toString()
        val doc = "{\"version\":2,\"workspace\":${
            org.json.JSONObject.quote(workspace)
        },\"hidden\":[\"a\"],\"settings\":{\"grid_columns\":5}}"
        check(BackupCodec.validWorkspaceOf(doc) == workspace) { "valid doc passes" }
    }

    fun invalidDocuments() {
        check(BackupCodec.validWorkspaceOf("junk") == null) { "garbage" }
        check(BackupCodec.validWorkspaceOf(
            "{\"version\":2,\"workspace\":\"[]\",\"hidden\":[],\"settings\":{}}") == null) { "bad workspace json" }
        check(BackupCodec.validWorkspaceOf(
            "{\"version\":1,\"workspace\":\"{\\\"version\\\":1,\\\"pages\\\":[]}\",\"hidden\":[]}") == null) { "missing settings" }
        check(BackupCodec.validWorkspaceOf(
            "{\"version\":3,\"workspace\":\"{\\\"version\\\":2,\\\"pages\\\":[]}\",\"hidden\":[],\"settings\":{}}") == null) { "future version" }
    }
}

class DrawerFilterTests {
    private fun app(label: String, pkg: String = label, category: Int = -1): AppInfo {
        return AppInfo(ComponentName(pkg, ".Main"), label, pkg, category)
    }

    fun queryMatchesLabelAndPackage() {
        val apps = listOf(app("Calculator", "com.calc"), app("Terminal", "com.term"), app("Dialer", "com.dial"))
        val r1 = DrawerFilter.filter(apps, "calc", -2)
        check(r1.size == 1 && r1[0].label == "Calculator") { "label match" }
        val r2 = DrawerFilter.filter(apps, "com.term", -2)
        check(r2.size == 1 && r2[0].label == "Terminal") { "package match" }
        check(DrawerFilter.filter(apps, "", -2).size == 3) { "empty query = all" }
        check(DrawerFilter.filter(apps, "zzz", -2).isEmpty()) { "no match" }
    }

    fun caseInsensitive() {
        val apps = listOf(app("Gallery"))
        check(DrawerFilter.filter(apps, "GAL", -2).size == 1) { "case-insensitive" }
    }

    fun categoryFilter() {
        val apps = listOf(
            app("Game", category = 0),
            app("Music", category = 1),
            app("Maps", category = 6),
        )
        check(DrawerFilter.filter(apps, "", -2).size == 3) { "no filter" }
        val games = DrawerFilter.filter(apps, "", 0)
        check(games.size == 1 && games[0].label == "Game") { "game filter" }
        val audio = DrawerFilter.filter(apps, "", 1)
        check(audio.size == 1 && audio[0].label == "Music") { "audio filter" }
    }
}

class DrawerSectionsTests {
    fun lettersAndFallbacks() {
        check(DrawerSections.sectionKey("Calculator") == "C") { "letter" }
        check(DrawerSections.sectionKey("  dialer ") == "D") { "trim + letter" }
        check(DrawerSections.sectionKey("123app") == "#") { "digit -> #" }
        check(DrawerSections.sectionKey("") == "#") { "empty -> #" }
    }
}

object TestMain {
    fun run(): Int {
        val suites = listOf(
            "GridModelTests" to GridModelTests(),
            "WorkspaceCodecTests" to WorkspaceCodecTests(),
            "BackupCodecTests" to BackupCodecTests(),
            "DrawerFilterTests" to DrawerFilterTests(),
            "DrawerSectionsTests" to DrawerSectionsTests(),
        )
        var passed = 0
        var failed = 0
        for ((name, suite) in suites) {
            val methods = suite::class.java.declaredMethods.filter {
                it.parameterCount == 0 && java.lang.reflect.Modifier.isPublic(it.modifiers) &&
                    !it.isSynthetic && it.declaringClass == suite::class.java
            }
            for (m in methods) {
                try {
                    m.invoke(suite)
                    println("PASS ${name}.${m.name}")
                    passed++
                } catch (t: Throwable) {
                    val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
                    println("FAIL ${name}.${m.name}: ${cause.message ?: cause.toString()}")
                    failed++
                }
            }
        }
        println("--")
        println("passed=$passed failed=$failed")
        return if (failed == 0) 0 else 1
    }
}

fun main() {
    kotlin.system.exitProcess(TestMain.run())
}
