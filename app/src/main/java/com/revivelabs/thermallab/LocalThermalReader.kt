package com.revivelabs.thermallab

import java.io.File
import java.util.Locale

internal class LocalThermalReader {
    data class Result(
        val sensors: List<String>,
        val cpuUsage: Int?,
        val cpuStatus: String,
        val accessSummary: String
    )

    private var previousCpu: Pair<Long, Long>? = null

    @Synchronized
    fun read(): Result {
        val sensors = ArrayList<String>()
        var scanned = 0
        var readable = 0
        var denied = 0

        fun scan(directory: File, hwmon: Boolean) {
            val entries = directory.listFiles() ?: return
            entries.forEach { file ->
                if (hwmon) {
                    if (!file.name.matches(Regex("temp[0-9]+_input"))) return@forEach
                } else if (!file.name.startsWith("thermal_zone")) return@forEach

                scanned++
                try {
                    val label = if (hwmon) {
                        val prefix = file.name.removeSuffix("_input")
                        File(directory, "${prefix}_label").takeIf { it.canRead() }
                            ?.readText()?.trim().orEmpty().ifBlank { prefix }
                    } else {
                        File(file, "type").takeIf { it.canRead() }
                            ?.readText()?.trim().orEmpty().ifBlank { file.name }
                    }
                    val valueFile = if (hwmon) file else File(file, "temp")
                    val raw = valueFile.readText().trim().toLongOrNull() ?: return@forEach
                    val celsius = if (raw > 1000L || raw < -1000L) raw / 1000f else raw.toFloat()
                    if (celsius !in -20f..150f) return@forEach
                    readable++
                    sensors += "$label: ${"%.1f".format(Locale.US, celsius)} °C  [${valueFile.path}]"
                } catch (_: SecurityException) {
                    denied++
                } catch (_: Exception) {
                    denied++
                }
            }
        }

        scan(File("/sys/class/thermal"), false)
        scan(File("/sys/class/hwmon"), true)
        val (usage, status) = readCpuUsage()
        return Result(
            sensors = sensors,
            cpuUsage = usage,
            cpuStatus = status,
            accessSummary = "Local sensor files: $readable readable / $scanned found; $denied denied or unreadable."
        )
    }

    private fun readCpuUsage(): Pair<Int?, String> = try {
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
