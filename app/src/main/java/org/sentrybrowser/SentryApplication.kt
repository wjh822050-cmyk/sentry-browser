package org.sentrybrowser

import android.app.Application
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SentryApplication : Application() {
    lateinit var geckoRuntime: GeckoRuntime
        private set

    @Volatile
    var lastCrashReport: String? = null
        private set

    @Synchronized
    fun recordDiagnostic(event: String) {
        val timestamp = timestamp()
        val entry = "\n[$timestamp] $event\n"
        val crashFile = File(filesDir, "last_crash.txt")
        runCatching {
            FileOutputStream(crashFile, true).use { stream ->
                stream.write(entry.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            lastCrashReport = (lastCrashReport.orEmpty() + entry).takeLast(16000)
        }
    }

    @Synchronized
    fun consumeDiagnosticReport(): String? {
        val report = lastCrashReport ?: runCatching {
            val file = File(filesDir, "last_crash.txt")
            if (file.isFile) file.readText().takeLast(16000) else null
        }.getOrNull()
        lastCrashReport = null
        runCatching { File(filesDir, "last_crash.txt").delete() }
        return report
    }

    override fun onCreate() {
        super.onCreate()

        val crashFile = File(filesDir, "last_crash.txt")
        val activeMarker = File(filesDir, "session_active.flag")
        if (activeMarker.exists()) {
            recordDiagnostic("Previous app process ended while its Activity was visible; it may have crashed or been terminated.")
            runCatching { activeMarker.delete() }
        }
        lastCrashReport = runCatching {
            if (crashFile.isFile) crashFile.readText().takeLast(16000) else null
        }.getOrNull()

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = StringWriter().also { writer ->
                    throwable.printStackTrace(PrintWriter(writer))
                }.toString()
                val report = "Sentry Browser fatal exception\nTime: ${timestamp()}\nThread: ${thread.name}\n\n$trace"
                FileOutputStream(crashFile, false).use { stream ->
                    stream.write(report.toByteArray(Charsets.UTF_8))
                    stream.fd.sync()
                }
            }
            previousHandler?.uncaughtException(thread, throwable)
        }

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .crashHandler(GeckoCrashHandlerService::class.java)
            .build()
        geckoRuntime = GeckoRuntime.create(this, runtimeSettings)
    }

    @Synchronized
    fun markActivityStarted() {
        runCatching { File(filesDir, "session_active.flag").writeText(timestamp()) }
    }

    @Synchronized
    fun markActivityStopped() {
        runCatching { File(filesDir, "session_active.flag").delete() }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
}
