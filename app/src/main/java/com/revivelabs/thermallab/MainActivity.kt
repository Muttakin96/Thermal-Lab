package com.revivelabs.thermallab

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val shizukuReader = ShizukuThermalReader()
    private val localReader = LocalThermalReader()
    private val reportBuilder = ThermalReportBuilder(shizukuReader, localReader)
    private lateinit var permissionStatus: TextView
    private lateinit var reportView: TextView
    private lateinit var refreshButton: Button
    private lateinit var captureButton: Button
    private var pendingExport: String? = null
    private var pendingCaptureStart = false

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE) {
            updatePermissionStatus()
            if (grantResult == PackageManager.PERMISSION_GRANTED) refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        permissionStatus = findViewById(R.id.permissionStatus)
        reportView = findViewById(R.id.report)
        refreshButton = findViewById(R.id.refreshButton)
        captureButton = findViewById(R.id.captureButton)
        findViewById<Button>(R.id.shizukuButton).setOnClickListener { requestShizukuPermission() }
        refreshButton.setOnClickListener { refresh() }
        captureButton.setOnClickListener {
            if (ThermalCaptureService.isActive(this)) stopCapture() else requestCaptureStart()
        }
        findViewById<Button>(R.id.copyButton).setOnClickListener { copyReport() }
        findViewById<Button>(R.id.exportButton).setOnClickListener { exportReport() }
        Shizuku.addRequestPermissionResultListener(permissionListener)
        updatePermissionStatus()
        updateCaptureUi()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        updateCaptureUi(loadReport = true)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != NOTIFICATION_PERMISSION_REQUEST) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && pendingCaptureStart) {
            pendingCaptureStart = false
            startCapture()
        } else {
            pendingCaptureStart = false
            Toast.makeText(this, "Notification permission is required for visible background capture.", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                permissionStatus.text = "Shizuku is not running. Start Shizuku, then try again."
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refresh()
            } else {
                Shizuku.requestPermission(REQUEST_CODE)
            }
        } catch (e: Exception) {
            permissionStatus.text = "Shizuku request failed: ${e.javaClass.simpleName}"
        }
    }

    private fun updatePermissionStatus() {
        permissionStatus.text = try {
            when {
                !Shizuku.pingBinder() -> "Shizuku: not connected"
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ->
                    "Shizuku: connected · permission granted"
                else -> "Shizuku: connected · permission not granted"
            }
        } catch (_: Exception) {
            "Shizuku: unavailable"
        }
    }

    private fun refresh() {
        if (ThermalCaptureService.isActive(this)) return
        refreshButton.isEnabled = false
        reportView.text = "Reading available sources..."
        executor.execute {
            val sample = reportBuilder.readSample(1)
            runOnUiThread {
                if (!isFinishing && !isDestroyed && !ThermalCaptureService.isActive(this)) {
                    reportView.text = reportBuilder.reportHeader() + sample
                    refreshButton.isEnabled = true
                    updatePermissionStatus()
                }
            }
        }
    }

    private fun requestCaptureStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingCaptureStart = true
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_PERMISSION_REQUEST
            )
            return
        }
        startCapture()
    }

    private fun startCapture() {
        try {
            ThermalCaptureService.start(this)
            captureButton.text = "Stop Capture"
            refreshButton.isEnabled = false
            reportView.text = "Starting background thermal capture...\n\nA persistent notification will show capture status and provide a Stop action."
        } catch (e: Exception) {
            captureButton.text = "Start Capture"
            Toast.makeText(this, "Could not start capture: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopCapture() {
        ThermalCaptureService.stop(this)
        captureButton.text = "Start Capture"
        refreshButton.isEnabled = true
        reportView.text = buildCapturedReport()
    }

    private fun updateCaptureUi(loadReport: Boolean = false) {
        val active = ThermalCaptureService.isActive(this)
        captureButton.text = if (active) "Stop Capture" else "Start Capture"
        refreshButton.isEnabled = !active
        if (loadReport) {
            val report = ThermalCaptureService.report(this)
            if (active) {
                val count = getSharedPreferences(ThermalCaptureService.PREFERENCES, MODE_PRIVATE)
                    .getInt(ThermalCaptureService.KEY_COUNT, 0)
                reportView.text = "Background capture running: $count samples collected.\n" +
                    "Use the notification Stop action or return here to stop capture."
            } else if (!report.isNullOrBlank()) {
                reportView.text = report
            }
        }
    }

    private fun buildCapturedReport(): String =
        ThermalCaptureService.report(this) ?: reportBuilder.reportHeader() + "No capture samples recorded."

    private fun exportReport() {
        pendingExport = if (ThermalCaptureService.isActive(this) || ThermalCaptureService.report(this) != null) {
            buildCapturedReport()
        } else {
            reportView.text.toString()
        }
        val filename = "ThermalLab-${OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US))}.txt"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, filename)
        }
        startActivityForResult(intent, EXPORT_REQUEST_CODE)
    }

    @Deprecated("Deprecated in Android API; retained for minSdk-compatible document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != EXPORT_REQUEST_CODE) return
        val content = pendingExport
        val uri = data?.data
        pendingExport = null
        if (resultCode != RESULT_OK || uri == null || content == null) return
        try {
            val output = contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open the selected document")
            output.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            Toast.makeText(this, "Diagnostic report exported", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Export failed: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun copyReport() {
        val content = if (ThermalCaptureService.isActive(this) || ThermalCaptureService.report(this) != null) {
            buildCapturedReport()
        } else {
            reportView.text.toString()
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Thermal Lab report", content))
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQUEST_CODE = 1001
        private const val EXPORT_REQUEST_CODE = 1002
        private const val NOTIFICATION_PERMISSION_REQUEST = 1003
    }
}
