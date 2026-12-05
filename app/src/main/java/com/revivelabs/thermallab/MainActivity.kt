package com.revivelabs.thermallab

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    private val captureHandler = Handler(Looper.getMainLooper())
    private val captureRunnable = Runnable { captureNextSample() }
    private val captureSamples = ArrayList<String>()
    private val shizukuReader = ShizukuThermalReader()
    private val localReader = LocalThermalReader()
    private lateinit var permissionStatus: TextView
    private lateinit var reportView: TextView
    private lateinit var refreshButton: Button
    private lateinit var captureButton: Button
    private var capturing = false
    private var captureGeneration = 0
    private var pendingExport: String? = null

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
            if (capturing) stopCapture() else startCapture()
        }
        findViewById<Button>(R.id.copyButton).setOnClickListener { copyReport() }
        findViewById<Button>(R.id.exportButton).setOnClickListener { exportReport() }
        Shizuku.addRequestPermissionResultListener(permissionListener)
        updatePermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    override fun onPause() {
        stopCapture()
        super.onPause()
    }

    override fun onDestroy() {
        captureHandler.removeCallbacks(captureRunnable)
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
        if (capturing) return
        refreshButton.isEnabled = false
        reportView.text = "Reading available sources..."
        executor.execute {
            val sample = readSample(1)
            runOnUiThread {
                if (!isFinishing && !isDestroyed && !capturing) {
                    reportView.text = buildReportHeader() + sample
                    refreshButton.isEnabled = true
                    updatePermissionStatus()
                }
            }
        }
    }

    private fun startCapture() {
        if (capturing || isFinishing || isDestroyed) return
        capturing = true
        captureGeneration++
        captureSamples.clear()
        refreshButton.isEnabled = false
        captureButton.text = "Stop Capture"
        reportView.text = "Capturing diagnostic samples every 2 seconds. Keep Thermal Lab in the foreground.\n\n0 / $MAX_CAPTURE_SAMPLES samples"
        captureNextSample()
    }

    private fun captureNextSample() {
        if (!capturing || isFinishing || isDestroyed) return
        val generation = captureGeneration
        val sampleNumber = captureSamples.size + 1
        executor.execute {
            val sample = readSample(sampleNumber)
            runOnUiThread {
                if (!capturing || generation != captureGeneration || isFinishing || isDestroyed) return@runOnUiThread
                captureSamples += sample
                reportView.text = "Capturing: ${captureSamples.size} / $MAX_CAPTURE_SAMPLES samples\n" +
                    "Approx. 2-second delay · Foreground only\nLatest: ${sample.substringBefore('\n')}"
                if (captureSamples.size >= MAX_CAPTURE_SAMPLES) {
                    stopCapture()
                } else {
                    captureHandler.postDelayed(captureRunnable, CAPTURE_INTERVAL_MS)
                }
            }
        }
    }

    private fun stopCapture() {
        if (!capturing) return
        capturing = false
        captureGeneration++
        captureHandler.removeCallbacks(captureRunnable)
        captureButton.text = "Start Capture"
        refreshButton.isEnabled = true
        reportView.text = if (captureSamples.isEmpty()) {
            "Capture stopped before a sample completed."
        } else {
            buildCapturedReport()
        }
    }

    private fun readSample(number: Int): String {
        val startedAt = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val elapsed = SystemClock.elapsedRealtime()
        var shizukuFailure: String? = null
        val shizuku = try {
            shizukuReader.read()
        } catch (e: Exception) {
            shizukuFailure = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            null
        }
        var localFailure: String? = null
        val local = try {
            localReader.read()
        } catch (e: Exception) {
            localFailure = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            null
        }
        val readDuration = SystemClock.elapsedRealtime() - elapsed
        return buildString {
            appendLine("SAMPLE $number")
            appendLine("Timestamp: $startedAt")
            appendLine("Elapsed realtime at sample start: $elapsed ms")
            appendLine("Read duration: $readDuration ms")

            appendLine("SHIZUKU")
            appendLine(shizuku?.identity ?: "Read failed unexpectedly.")
            appendLine("Thermal Service CPU: ${format(shizuku?.cpuThermal)}")
            appendLine("Thermal Service CPU sensor: ${shizuku?.cpuSensorName ?: "Unavailable"}")
            appendLine("Thermal Service GPU: ${format(shizuku?.gpuThermal)}")
            appendLine("Thermal Service GPU sensor: ${shizuku?.gpuSensorName ?: "Unavailable"}")
            appendLine("HardwareProperties CPU readings: ${formatIndexedValues(shizuku?.hardwareCpuReadings)}")
            appendLine("HardwareProperties GPU readings: ${formatIndexedValues(shizuku?.hardwareGpuReadings)}")
            appendLine("HardwareProperties CPU selected: ${format(shizuku?.hardwareCpu)}")
            appendLine("HardwareProperties GPU selected: ${format(shizuku?.hardwareGpu)}")
            appendLine("CPU interface delta (Thermal - HardwareProperties): ${difference(shizuku?.cpuThermal, shizuku?.hardwareCpu)}")
            appendLine("GPU interface delta (Thermal - HardwareProperties): ${difference(shizuku?.gpuThermal, shizuku?.hardwareGpu)}")
            appendLine("HardwareProperties skin readings: ${formatIndexedValues(shizuku?.skinReadings)}")
            appendLine("CPU usage: ${shizuku?.cpuUsage?.let { "$it%" } ?: "Unavailable"}")
            appendLine(shizuku?.cpuStatus ?: "Shizuku read failed.")
            appendLine("Selected CPU temperature: ${selectedTemperature(shizuku?.cpuThermal, shizuku?.cpuSensorName, shizuku?.hardwareCpu, shizuku?.hardwareCpuReadings)}")
            appendLine("Selected GPU temperature: ${selectedTemperature(shizuku?.gpuThermal, shizuku?.gpuSensorName, shizuku?.hardwareGpu, shizuku?.hardwareGpuReadings)}")
            appendLine()
            appendLine("ALL THERMAL SERVICE RECORDS")
            if (shizuku?.namedSensors.isNullOrEmpty()) appendLine("No named records returned.")
            else shizuku?.namedSensors?.forEach(::appendLine)
            appendLine()
            appendLine("UNPRIVILEGED SOURCES")
            appendLine("Local normalization: raw values in -20..150 are treated as °C; other values are divided by 1000.")
            appendLine(local?.accessSummary ?: "Local sensor scan failed.")
            appendLine("Local selected CPU sensor: ${local?.selectedCpuSensor ?: "Unavailable"}")
            appendLine("Local selected GPU sensor: ${local?.selectedGpuSensor ?: "Unavailable"}")
            local?.sensors?.forEach(::appendLine)
            appendLine("CPU usage: ${local?.cpuUsage?.let { "$it%" } ?: "Unavailable"}")
            appendLine(local?.cpuStatus ?: "Local CPU read failed.")
            appendLine()
            appendLine("ERRORS")
            val errors = shizuku?.errors.orEmpty() + local?.errors.orEmpty() +
                listOfNotNull(shizukuFailure?.let { "Shizuku reader: $it" }, localFailure?.let { "Local reader: $it" })
            if (errors.isEmpty()) appendLine("None reported.")
            else errors.forEach(::appendLine)
            appendLine()
        }
    }

    private fun buildReportHeader(): String = buildString {
        appendLine("THERMAL LAB DIAGNOSTIC REPORT")
        appendLine("Capture format: timestamped text samples")
        appendLine("Manufacturer: ${Build.MANUFACTURER}")
        appendLine("Model: ${Build.MODEL}")
        appendLine("Device: ${Build.DEVICE}")
        appendLine("Product: ${Build.PRODUCT}")
        appendLine("Hardware: ${Build.HARDWARE}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine()
    }

    private fun buildCapturedReport(): String = buildReportHeader() +
        "Capture mode: foreground-only\nSampling delay: approximately 2 seconds after each sample\nMaximum samples: $MAX_CAPTURE_SAMPLES\nCapture samples: ${captureSamples.size}\n\n" +
        captureSamples.joinToString("\n")

    private fun exportReport() {
        pendingExport = if (captureSamples.isNotEmpty()) buildCapturedReport() else reportView.text.toString()
        val filename = "ThermalLab-${OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US))}.txt"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, filename)
        }
        startActivityForResult(intent, EXPORT_REQUEST_CODE)
    }

    @Deprecated("Deprecated in Android API; retained for minSdk-compatible document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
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
        val content = if (captureSamples.isNotEmpty()) buildCapturedReport() else reportView.text.toString()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Thermal Lab report", content))
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show()
    }

    private fun selectedTemperature(
        thermal: Float?,
        sensorName: String?,
        hardware: Float?,
        readings: List<Float>?
    ): String = when {
        thermal != null -> "${format(thermal)} from Thermal Service ($sensorName)"
        hardware != null -> "${format(hardware)} from HardwareProperties index ${readings?.indexOf(hardware) ?: -1}"
        else -> "Unavailable"
    }

    private fun formatIndexedValues(values: List<Float>?): String =
        values?.takeIf { it.isNotEmpty() }?.mapIndexed { index, value ->
            "[$index] ${format(value)}"
        }?.joinToString(", ") ?: "Unavailable"

    private fun difference(first: Float?, second: Float?): String =
        if (first == null || second == null) "Unavailable"
        else "${"%.1f".format(Locale.US, first - second)} °C"

    private fun format(value: Float?): String =
        value?.let { "${"%.2f".format(Locale.US, it)} °C" } ?: "Unavailable"

    companion object {
        private const val REQUEST_CODE = 1001
        private const val EXPORT_REQUEST_CODE = 1002
        private const val CAPTURE_INTERVAL_MS = 2_000L
        private const val MAX_CAPTURE_SAMPLES = 90
    }
}
