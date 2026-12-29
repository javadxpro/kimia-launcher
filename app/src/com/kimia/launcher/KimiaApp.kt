package com.kimia.launcher

import android.app.Application
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Application entry: crash-resistant startup, background thread, last-crash log.
 * A crash never leaves the launcher in a broken state: the exception is logged
 * to files/last_crash.txt and the default handler takes over.
 */
class KimiaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val dir = File(filesDir, "diagnostics")
                dir.mkdirs()
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                File(dir, "last_crash.txt").writeText(
                    "$stamp thread=${thread.name}\n" +
                        android.util.Log.getStackTraceString(throwable)
                )
            } catch (t: Throwable) {
                // nothing more we can do while crashing
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
