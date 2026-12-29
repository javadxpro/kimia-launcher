package com.kimia.launcher.data

/** Pure, JVM-testable helpers shared by the UI. */
object DrawerFilter {
    fun filter(
        apps: List<AppInfo>,
        query: String,
        categoryFilter: Int,
    ): List<AppInfo> {
        var base = if (query.isBlank()) apps else {
            apps.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.pkg.contains(query, ignoreCase = true)
            }
        }
        if (categoryFilter != -2) {
            base = base.filter { it.category == categoryFilter }
        }
        return base
    }
}

object DrawerSections {
    fun sectionKey(label: String): String {
        val c = label.trim().firstOrNull()?.uppercaseChar() ?: '#'
        return if (c.isLetter()) c.toString() else "#"
    }
}

object BackupCodec {
    /**
     * Validates a backup document without touching Android storage.
     * @return the workspace JSON string when valid, or null.
     */
    fun validWorkspaceOf(text: String): String? {
        return try {
            val root = org.json.JSONObject(text)
            val version = root.optInt("version", -1)
            if (version < 1 || version > WorkspaceCodec.VERSION) return null
            val workspace = root.optString("workspace", "")
            if (WorkspaceCodec.deserialize(workspace) == null) return null
            if (!root.has("settings") || !root.has("hidden")) return null
            workspace
        } catch (t: Throwable) {
            null
        }
    }
}
