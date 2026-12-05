package com.revivelabs.thermallab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

internal class ThermalCaptureService : Service() {
    private lateinit var worker: HandlerThread
    private lateinit var handler: Handler
    private lateinit var reportFile: File
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var reportBuilder: ThermalReportBuilder
    private var sampleCount = 0
    private var stopped = false

    private val sampleTask = Runnable { captureSample() }

    override fun onCreate() {
        super.onCreate()
        worker = HandlerThread("ThermalCapture").apply { start() }
        handler = Handler(worker.looper)
        reportFile = File(filesDir, REPORT_FILE)
        reportBuilder = ThermalReportBuilder(ShizukuThermalReader(), LocalThermalReader())
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:ThermalCapture")
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        if (stopped || sampleCount > 0) return START_NOT_STICKY

        try {
            startForegroundCompat()
            running = true
            reportFile.writeText(reportBuilder.reportHeader())
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                .putBoolean(KEY_ACTIVE, true)
                .putInt(KEY_COUNT, 0)
                .apply()
            wakeLock.acquire(MAX_DURATION_MS + 30_000L)
            handler.post(sampleTask)
        } catch (e: Exception) {
            stopCapture()
        }
        return START_NOT_STICKY
    }

    private fun captureSample() {
        if (stopped) return
        try {
            val next = sampleCount + 1
            val sample = reportBuilder.readSample(next)
            FileOutputStream(reportFile, true).use { stream ->
                OutputStreamWriter(stream, Charsets.UTF_8).buffered().use { writer ->
                    writer.append(sample)
                }
            }
            sampleCount = next
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                .putInt(KEY_COUNT, sampleCount)
                .apply()
            if (sampleCount % NOTIFICATION_UPDATE_INTERVAL == 0 || sampleCount >= MAX_SAMPLES) {
                updateNotification()
            }
            if (sampleCount >= MAX_SAMPLES) {
                stopCapture()
            } else {
                handler.postDelayed(sampleTask, SAMPLE_INTERVAL_MS)
            }
        } catch (e: Exception) {
            appendFailure(e)
            stopCapture()
        }
    }

    private fun appendFailure(error: Exception) {
        try {
            reportFile.appendText(
                "\nCAPTURE ERROR\n${error.javaClass.simpleName}: ${error.message.orEmpty()}\n",
                Charsets.UTF_8
            )
        } catch (_: Exception) {
            // Preserve service shutdown even if report storage fails.
        }
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            STOP_REQUEST,
            Intent(this, ThermalCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this,
            OPEN_REQUEST,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Thermal Lab is recording")
            .setContentText("Sample $sampleCount of $MAX_SAMPLES · approximately 10 minutes")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_pause,
                    "Stop",
                    stopIntent
                ).build()
            )
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Thermal diagnostics",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when Thermal Lab is collecting diagnostic readings."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopCapture() {
        if (stopped) return
        stopped = true
        running = false
        handler.removeCallbacks(sampleTask)
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putBoolean(KEY_ACTIVE, false)
            .putInt(KEY_COUNT, sampleCount)
            .apply()
        if (::wakeLock.isInitialized && wakeLock.isHeld) wakeLock.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (!stopped) {
            stopped = true
            running = false
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putBoolean(KEY_ACTIVE, false).apply()
            if (::wakeLock.isInitialized && wakeLock.isHeld) wakeLock.release()
        }
        if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
        if (::worker.isInitialized) worker.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile
        private var running = false

        const val ACTION_START = "com.revivelabs.thermallab.action.START_CAPTURE"
        const val ACTION_STOP = "com.revivelabs.thermallab.action.STOP_CAPTURE"
        const val PREFERENCES = "thermal_capture"
        const val KEY_ACTIVE = "active"
        const val KEY_COUNT = "sample_count"
        const val REPORT_FILE = "thermal-capture.txt"
        private const val CHANNEL_ID = "thermal_diagnostics"
        private const val NOTIFICATION_ID = 4102
        private const val STOP_REQUEST = 4103
        private const val OPEN_REQUEST = 4104
        private const val SAMPLE_INTERVAL_MS = 2_000L
        private const val MAX_SAMPLES = 300
        private const val NOTIFICATION_UPDATE_INTERVAL = 10
        private const val MAX_DURATION_MS = 10 * 60 * 1000L

        fun isActive(context: Context): Boolean = running

        fun start(context: Context) {
            val intent = Intent(context, ThermalCaptureService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ThermalCaptureService::class.java).setAction(ACTION_STOP))
        }

        fun report(context: Context): String? {
            val file = File(context.filesDir, REPORT_FILE)
            return file.takeIf { it.isFile }?.readText(Charsets.UTF_8)
        }
    }
}
