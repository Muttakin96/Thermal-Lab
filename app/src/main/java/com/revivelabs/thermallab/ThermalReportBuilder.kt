package com.revivelabs.thermallab

import android.os.Build
import android.os.SystemClock
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class ThermalReportBuilder(
    private val shizukuReader: ShizukuThermalReader,
    private val localReader: LocalThermalReader
) {
    fun readSample(number: Int): String {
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
            appendLine()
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

    fun reportHeader(): String = buildString {
        appendLine("THERMAL LAB DIAGNOSTIC REPORT")
        appendLine("Capture mode: user-started foreground service")
        appendLine("Sampling interval: approximately 2 seconds after each completed sample")
        appendLine("Maximum duration: 10 minutes (300 samples)")
        appendLine("Manufacturer: ${Build.MANUFACTURER}")
        appendLine("Model: ${Build.MODEL}")
        appendLine("Device: ${Build.DEVICE}")
        appendLine("Product: ${Build.PRODUCT}")
        appendLine("Hardware: ${Build.HARDWARE}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine()
    }

    private fun selectedTemperature(thermal: Float?, sensorName: String?, hardware: Float?, readings: List<Float>?): String =
        when {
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
}
