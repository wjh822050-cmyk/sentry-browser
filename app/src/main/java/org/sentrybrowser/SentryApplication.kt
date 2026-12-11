package org.sentrybrowser

import android.app.Application
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Build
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
            val previousStartMillis = activeMarker.readText().trim().toLongOrNull()
            val exitDetails = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                readPreviousProcessExit(previousStartMillis)
            } else {
                null
            }
            recordDiagnostic(
                exitDetails ?: "Previous app process ended while its Activity was visible; Android did not provide a detailed exit reason."
            )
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
        runCatching { File(filesDir, "session_active.flag").writeText(System.currentTimeMillis().toString()) }
    }

    @Synchronized
    fun markActivityStopped() {
        runCatching { File(filesDir, "session_active.flag").delete() }
    }

    private fun readPreviousProcessExit(previousStartMillis: Long?): String? {
        if (previousStartMillis == null) return null
        return runCatching {
            val manager = getSystemService(ActivityManager::class.java)
            val exitInfo = manager.getHistoricalProcessExitReasons(packageName, 0, 10)
                .firstOrNull {
                    it.processName == packageName && it.timestamp >= previousStartMillis
                } ?: return@runCatching null
            val reason = when (exitInfo.reason) {
                ApplicationExitInfo.REASON_CRASH -> "CRASH"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
                ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
                ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
                ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
                else -> "OTHER(" + exitInfo.reason + ")"
            }
            "Android process exit report\n" +
                "Process: " + exitInfo.processName + "\n" +
                "Exit time: " + Date(exitInfo.timestamp) + "\n" +
                "Reason: " + reason + "\n" +
                "Description: " + (exitInfo.description ?: "not provided") + "\n" +
                "Importance before exit: " + exitInfo.importance
        }.getOrNull()
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
}
