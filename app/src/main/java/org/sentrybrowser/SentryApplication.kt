package org.sentrybrowser

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Process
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

        // GeckoRuntime belongs only to the browser's main process. The crash
        // handler runs in :gecko_crash_handler and must not create another runtime.
        if (currentProcessName() != packageName) return

        val crashFile = File(filesDir, "last_crash.txt")
        val activeMarker = File(filesDir, "session_active.flag")
        if (activeMarker.exists()) {
            val previousStartMillis = activeMarker.readText().trim().toLongOrNull()
            val exitDetails = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                readPreviousProcessExit(previousStartMillis)
            } else {
                "Android process-exit history is unavailable below Android 11."
            }
            recordDiagnostic(exitDetails)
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
        runCatching {
            File(filesDir, "session_active.flag").writeText(System.currentTimeMillis().toString())
        }
    }

    @Synchronized
    fun markActivityStopped() {
        runCatching { File(filesDir, "session_active.flag").delete() }
    }

    private fun currentProcessName(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName()
        }
        val manager = getSystemService(ActivityManager::class.java)
        return manager.runningAppProcesses
            ?.firstOrNull { it.pid == Process.myPid() }
            ?.processName
            ?: packageName
    }

    private fun readPreviousProcessExit(previousStartMillis: Long?): String {
        return runCatching {
            val manager = getSystemService(ActivityManager::class.java)
            val exits = manager.getHistoricalProcessExitReasons(packageName, 0, 20)
                .filter { it.processName == packageName }
            val exitInfo = if (previousStartMillis != null) {
                exits.firstOrNull { it.timestamp >= previousStartMillis }
            } else {
                null
            } ?: exits.firstOrNull()

            if (exitInfo == null) {
                return@runCatching "Android process-exit history returned no record for the browser main process. " +
                    "Active-session marker: ${previousStartMillis ?: "unreadable"}; records returned: ${exits.size}."
            }

            val reason = when (exitInfo.reason) {
                ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
                ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                ApplicationExitInfo.REASON_CRASH -> "CRASH"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
                ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
                ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
                else -> "OTHER(${exitInfo.reason})"
            }

            val traceResult = runCatching {
                val input = exitInfo.traceInputStream ?: return@runCatching "No system trace stream was provided."
                val traceFile = File(filesDir, "android-exit-trace-${exitInfo.timestamp}.bin")
                input.use { source ->
                    FileOutputStream(traceFile).use { output ->
                        source.copyTo(output)
                        output.fd.sync()
                    }
                }
                "System trace saved locally as ${traceFile.name} (${traceFile.length()} bytes)."
            }.getOrElse { error ->
                "System trace read failed: ${error.javaClass.simpleName}: ${error.message}"
            }

            "Android process exit report\n" +
                "Process: ${exitInfo.processName}\n" +
                "Exit time: ${Date(exitInfo.timestamp)}\n" +
                "Reason: $reason\n" +
                "Matched active session: ${previousStartMillis != null && exitInfo.timestamp >= previousStartMillis}\n" +
                "Session marker: ${previousStartMillis ?: "unreadable"}\n" +
                "Description: ${exitInfo.description ?: "not provided"}\n" +
                "Importance before exit: ${exitInfo.importance}\n" +
                traceResult
        }.getOrElse { error ->
            "Could not read Android process-exit history: ${error.javaClass.simpleName}: ${error.message}"
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
}
