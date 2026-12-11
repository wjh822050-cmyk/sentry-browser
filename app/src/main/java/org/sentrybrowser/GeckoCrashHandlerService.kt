package org.sentrybrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import org.mozilla.geckoview.GeckoRuntime
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GeckoCrashHandlerService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != GeckoRuntime.ACTION_CRASHED) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        runCatching { saveCrashDetails(intent) }
            .onFailure { error ->
                appendReport("Crash handler could not save all details: ${error.javaClass.simpleName}: ${error.message}")
            }
        stopForeground(true)
        stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "崩溃诊断",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("哨兵浏览器崩溃诊断")
            .setContentText("正在本机保存浏览引擎崩溃信息")
            .setOngoing(true)
            .build()
    }

    private fun saveCrashDetails(intent: Intent) {
        val timestamp = SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss z",
            Locale.US
        ).format(Date())
        val visibility = intent.getStringExtra(GeckoRuntime.EXTRA_CRASH_PROCESS_VISIBILITY) ?: "unknown"
        val processType = intent.getStringExtra(GeckoRuntime.EXTRA_CRASH_PROCESS_TYPE) ?: "unknown"
        val remoteType = intent.getStringExtra(GeckoRuntime.EXTRA_CRASH_REMOTE_TYPE) ?: "unknown"
        val dumpPath = intent.getStringExtra(GeckoRuntime.EXTRA_MINIDUMP_PATH)
        val dumpFile = dumpPath?.let(::File)

        val dumpSummary = if (dumpFile != null && dumpFile.isFile) {
            val destination = File(filesDir, "gecko-crash-${System.currentTimeMillis()}.dmp")
            runCatching {
                dumpFile.copyTo(destination, overwrite = true)
                "Local minidump: ${destination.name} (${destination.length()} bytes)"
            }.getOrElse {
                "Minidump copy failed: ${it.javaClass.simpleName}: ${it.message}; original path: $dumpPath"
            }
        } else {
            "Minidump unavailable; supplied path: ${dumpPath ?: "none"}"
        }

        appendReport(
            "GeckoView native crash captured\n" +
                "Time: $timestamp\n" +
                "Process visibility: $visibility\n" +
                "Process type: $processType\n" +
                "Remote type: $remoteType\n" +
                "$dumpSummary\n" +
                "Privacy: crash data is stored locally only; no upload was performed."
        )
    }

    private fun appendReport(message: String) {
        val reportFile = File(filesDir, "last_crash.txt")
        FileOutputStream(reportFile, true).use { stream ->
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
            val entry = "\n[$timestamp] $message\n"
            stream.write(entry.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "sentry_crash_diagnostics"
        private const val NOTIFICATION_ID = 7301
    }
}
