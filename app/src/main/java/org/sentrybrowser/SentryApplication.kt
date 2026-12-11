package org.sentrybrowser

import android.app.Application
import org.mozilla.geckoview.GeckoRuntime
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
        val timestamp = SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss z",
            Locale.US
        ).format(Date())
        val entry = "\\n[$timestamp] $event\\n"
        val crashFile = File(filesDir, "last_crash.txt")
        runCatching {
            FileOutputStream(crashFile, true).use { stream ->
                stream.write(entry.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            lastCrashReport = (lastCrashReport.orEmpty() + entry).takeLast(12000)
        }
    }

    override fun onCreate() {
        super.onCreate()

        val crashFile = File(filesDir, "last_crash.txt")
        lastCrashReport = runCatching {
            if (crashFile.isFile) crashFile.readText() else null
        }.getOrNull()

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = StringWriter().also { writer ->
                    throwable.printStackTrace(PrintWriter(writer))
                }.toString()
                val timestamp = SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss z",
                    Locale.US
                ).format(Date())
                val report = "Sentry Browser fatal exception\nTime: $timestamp\nThread: ${thread.name}\n\n$trace"
                FileOutputStream(crashFile, false).use { stream ->
                    stream.write(report.toByteArray(Charsets.UTF_8))
                    stream.fd.sync()
                }
            }
            previousHandler?.uncaughtException(thread, throwable)
        }

        geckoRuntime = GeckoRuntime.create(this)
    }
}
