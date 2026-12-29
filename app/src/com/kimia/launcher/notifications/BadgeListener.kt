package com.kimia.launcher.notifications

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

/**
 * Real notification badges: counts per package via NotificationListenerService.
 * The user grants access in system settings; until then no dots are shown and
 * nothing else is affected.
 */
class BadgeListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg in setOf("com.android.systemui")) return
        counts.compute(pkg) { _, v -> (v ?: 0) + 1 }
        notifyLive()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        counts.compute(pkg) { _, v ->
            val next = (v ?: 1) - 1
            if (next <= 0) null else next
        }
        notifyLive()
    }

    override fun onListenerConnected() {
        live?.let { cb -> cb() }
    }

    private fun notifyLive() {
        val cb = live ?: return
        val main = android.os.Handler(applicationContext.mainLooper)
        main.post { cb() }
    }

    companion object {
        private val counts = ConcurrentHashMap<String, Int>()

        /** Set by MainActivity to refresh badge dots. */
        @Volatile
        var live: (() -> Unit)? = null

        fun badgeCount(pkg: String): Int = counts[pkg] ?: 0
    }
}
