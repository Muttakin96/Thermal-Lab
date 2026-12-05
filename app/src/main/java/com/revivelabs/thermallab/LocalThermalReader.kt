package com.revivelabs.thermallab

import java.io.File
import java.util.Locale

internal class LocalThermalReader {
    data class Result(
        val sensors: List<String>,
        val cpuUsage: Int?,
        val cpuStatus: String,
        val accessSummary: String,
        val selectedCpuSensor: String?,
        val selectedGpuSensor: String?,
        val errors: List<String>
    )

    private var previousCpu: Pair<Long, Long>? = null

    @Synchronized
    fun read(): Result {
        val sensors = ArrayList<String>()
        var scanned = 0
        var readable = 0
        var denied = 0
        var invalid = 0
        var selectedCpu: String? = null
        var selectedGpu: String? = null
        var cpuMaximum: Float? = null
        var gpuMaximum: Float? = null
        val errors = ArrayList<String>()

        fun readSensor(file: File, parent: File, hwmon: Boolean) {
            scanned++
            try {
                val label = if (hwmon) {
                    val prefix = file.name.removeSuffix("_input")
                    File(parent, "${prefix}_label").takeIf { it.canRead() }
                        ?.readText()?.trim().orEmpty().ifBlank { prefix }
                } else {
                    File(parent, "type").takeIf { it.canRead() }
                        ?.readText()?.trim().orEmpty().ifBlank { parent.name }
                }
                val rawText = file.readText().trim()
                val raw = rawText.toLongOrNull()
                if (raw == null) { invalid++; return }
                readable++
                val celsius = if (raw !in -20L..150L) raw / 1000f else raw.toFloat()
                if (celsius !in -20f..150f) { invalid++; return }
                val normalized = label.lowercase(Locale.ROOT)
                val category = when {
                    "gpu" in normalized -> "GPU"
                    "cpu" in normalized || "apc" in normalized || "cluster" in normalized -> "CPU"
                    "battery" in normalized || "batt" in normalized -> "BATTERY"
                    "skin" in normalized -> "SKIN"
                    else -> "OTHER"
                }
                val entry = "$category | $label: ${"%.2f".format(Locale.US, celsius)} °C | raw=$raw | [${file.path}]"
                sensors += entry
                if (category == "CPU" && (cpuMaximum == null || celsius > cpuMaximum!!)) {
                    cpuMaximum = celsius
                    selectedCpu = entry
                } else if (category == "GPU" && (gpuMaximum == null || celsius > gpuMaximum!!)) {
                    gpuMaximum = celsius
                    selectedGpu = entry
                }
            } catch (e: SecurityException) {
                denied++
                if (errors.size < 20) errors += "Sensor access denied (${file.path}): ${e.javaClass.simpleName}"
            } catch (e: Exception) {
                denied++
                if (errors.size < 20) errors += "Sensor read failed (${file.path}): ${e.javaClass.simpleName}"
            }
        }

        try {
            File("/sys/class/thermal").listFiles().orEmpty().forEach { zone ->
                if (zone.name.startsWith("thermal_zone")) {
                    readSensor(File(zone, "temp"), zone, false)
                }
            }
        } catch (e: SecurityException) {
            denied++
            errors += "Thermal-zone directory access: ${e.javaClass.simpleName}"
        }

        try {
            File("/sys/class/hwmon").listFiles().orEmpty().forEach { device ->
                device.listFiles().orEmpty().forEach { input ->
                    if (input.name.matches(Regex("temp[0-9]+_input"))) {
                        readSensor(input, device, true)
                    }
                }
            }
        } catch (e: SecurityException) {
            denied++
            errors += "hwmon directory access: ${e.javaClass.simpleName}"
        }

        val (usage, status) = readCpuUsage()
        return Result(
            sensors = sensors,
            cpuUsage = usage,
            cpuStatus = status,
            accessSummary = "Local sensor files: $readable readable / $scanned found; $denied denied; $invalid invalid.",
            selectedCpuSensor = selectedCpu,
            selectedGpuSensor = selectedGpu,
            errors = errors
        )
    }

    private fun readCpuUsage(): Pair<Int?, String> {
        return try {
            val line = File("/proc/stat").useLines { lines -> lines.firstOrNull { it.startsWith("cpu ") } }
                ?: return null to "No aggregate CPU counters found in /proc/stat."
            val values = line.trim().split(Regex("\\s+")).drop(1).mapNotNull(String::toLongOrNull)
            if (values.size < 4) return null to "Aggregate CPU counters were incomplete."
            val total = values.sum()
            val idle = values[3] + values.getOrElse(4) { 0L }
            val current = (total - idle) to total
            val previous = previousCpu
            previousCpu = current
            if (previous == null) return null to "Local CPU usage: collecting the first /proc/stat sample."
            val totalDelta = current.second - previous.second
            val activeDelta = current.first - previous.first
            if (totalDelta <= 0L || activeDelta < 0L) {
                return null to "Local CPU counters reset; collecting a fresh sample."
            }
            ((activeDelta.toDouble() / totalDelta) * 100.0).toInt().coerceIn(0, 100) to
                "Measured from unprivileged /proc/stat deltas."
        } catch (_: SecurityException) {
            previousCpu = null
            null to "Access to /proc/stat was denied."
        } catch (_: Exception) {
            previousCpu = null
            null to "Could not read /proc/stat."
        }
    }
}
