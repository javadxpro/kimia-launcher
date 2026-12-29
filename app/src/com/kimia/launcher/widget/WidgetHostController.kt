package com.kimia.launcher.widget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Bundle

/**
 * Real AppWidgetHost integration: allocates ids, binds providers, creates host
 * views. Launcher appWidgetId = 10100 so we never collide with other hosts.
 */
class WidgetHostController(private val context: Context) {

    private val host = AppWidgetHost(context, 10100)
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)

    fun startListening() {
        try {
            host.startListening()
        } catch (t: Throwable) {
            // widget service not available — degrade gracefully
        }
    }

    fun stopListening() {
        try {
            host.stopListening()
        } catch (t: Throwable) {
        }
    }

    fun providers(): List<AppWidgetProviderInfo> {
        return try {
            manager.installedProviders
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun allocateAndBind(provider: ComponentName): Int? {
        val id = host.allocateAppWidgetId()
        val ok = try {
            manager.bindAppWidgetIdIfAllowed(id, provider)
        } catch (t: Throwable) {
            false
        }
        if (!ok) {
            host.deleteAppWidgetId(id)
            return null
        }
        return id
    }

    fun createView(id: Int, minWidthPx: Int, minHeightPx: Int): AppWidgetHostView? {
        val info = manager.getAppWidgetInfo(id) ?: return null
        val view = host.createView(context, id, info)
        val opts = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, minWidthPx / (resourcesDensity()))
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidthPx / (resourcesDensity()))
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minHeightPx / (resourcesDensity()))
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHeightPx / (resourcesDensity()))
        }
        manager.updateAppWidgetOptions(id, opts)
        return view
    }

    fun delete(id: Int) {
        try {
            host.deleteAppWidgetId(id)
        } catch (t: Throwable) {
        }
    }

    private fun resourcesDensity(): Int =
        context.resources.displayMetrics.density.toInt().coerceAtLeast(1)
}
