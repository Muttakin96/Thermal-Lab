package com.revivelabs.thermallab

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val shizukuReader = ShizukuThermalReader()
    private val localReader = LocalThermalReader()
    private lateinit var permissionStatus: TextView
    private lateinit var reportView: TextView
    private lateinit var refreshButton: Button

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
        findViewById<Button>(R.id.shizukuButton).setOnClickListener { requestShizukuPermission() }
        refreshButton.setOnClickListener { refresh() }
        findViewById<Button>(R.id.copyButton).setOnClickListener { copyReport() }
        Shizuku.addRequestPermissionResultListener(permissionListener)
        updatePermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        executor.shutdownNow()
        super.onDestroy()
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
        refreshButton.isEnabled = false
        reportView.text = "Reading available sources..."
        executor.execute {
            val shizuku = try {
                shizukuReader.read()
            } catch (e: Exception) {
                null
            }
            val local = localReader.read()
            val report = buildString {
                appendLine("DEVICE")
                appendLine("${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine()
                appendLine("SHIZUKU")
                appendLine(shizuku?.identity ?: "Read failed unexpectedly.")
                appendLine("Thermal service CPU: ${format(shizuku?.cpuThermal)}")
                appendLine("Thermal service GPU: ${format(shizuku?.gpuThermal)}")
                appendLine("HardwareProperties CPU: ${format(shizuku?.hardwareCpu)}")
                appendLine("HardwareProperties GPU: ${format(shizuku?.hardwareGpu)}")
                appendLine("HardwareProperties CPU array: ${formatValues(shizuku?.hardwareCpuReadings)}")
                appendLine("HardwareProperties GPU array: ${formatValues(shizuku?.hardwareGpuReadings)}")
                appendLine("CPU source delta (Thermal - HardwareProperties): ${difference(shizuku?.cpuThermal, shizuku?.hardwareCpu)}")
                appendLine("GPU source delta (Thermal - HardwareProperties): ${difference(shizuku?.gpuThermal, shizuku?.hardwareGpu)}")
                appendLine("HardwareProperties skin: ${format(shizuku?.skinThermal)}")
                appendLine("CPU usage: ${shizuku?.cpuUsage?.let { "$it%" } ?: "Unavailable"}")
                appendLine(shizuku?.cpuStatus ?: "Shizuku read failed.")
                appendLine()
                appendLine("NAMED THERMAL SENSORS")
                if (shizuku?.namedSensors.isNullOrEmpty()) appendLine("No named records returned.")
                else shizuku?.namedSensors?.forEach(::appendLine)
                appendLine()
                appendLine("UNPRIVILEGED SOURCES")
                appendLine(local.accessSummary)
                local.sensors.forEach(::appendLine)
                appendLine("CPU usage: ${local.cpuUsage?.let { "$it%" } ?: "Unavailable"}")
                appendLine(local.cpuStatus)
                appendLine()
                appendLine("ERRORS")
                val errors = shizuku?.errors.orEmpty()
                if (errors.isEmpty()) appendLine("None reported.")
                else errors.forEach(::appendLine)
                appendLine()
                appendLine("Refresh again to collect the next CPU counter sample.")
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    reportView.text = report
                    refreshButton.isEnabled = true
                    updatePermissionStatus()
                }
            }
        }
    }

    private fun copyReport() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Thermal Lab report", reportView.text))
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show()
    }

    private fun formatValues(values: List<Float>?): String =
        values?.takeIf { it.isNotEmpty() }?.joinToString(", ") { format(it) } ?: "Unavailable"

    private fun difference(first: Float?, second: Float?): String =
        if (first == null || second == null) "Unavailable"
        else "${"%.1f".format(Locale.US, first - second)} °C"

    private fun format(value: Float?): String =
        value?.let { "${"%.1f".format(Locale.US, it)} °C" } ?: "Unavailable"

    companion object {
        private const val REQUEST_CODE = 1001
    }
}
