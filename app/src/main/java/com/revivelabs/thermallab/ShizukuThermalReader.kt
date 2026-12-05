package com.revivelabs.thermallab

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.util.Locale

internal class ShizukuThermalReader {
    data class Result(
        val available: Boolean,
        val identity: String,
        val namedSensors: List<String>,
        val cpuThermal: Float?,
        val cpuSensorName: String?,
        val gpuThermal: Float?,
        val gpuSensorName: String?,
        val hardwareCpu: Float?,
        val hardwareGpu: Float?,
        val hardwareCpuReadings: List<Float>,
        val hardwareGpuReadings: List<Float>,
        val skinThermal: Float?,
        val skinReadings: List<Float>,
        val cpuUsage: Int?,
        val cpuStatus: String,
        val errors: List<String>
    )

    private var previousCpuCounters: List<Pair<Long, Long>>? = null

    @Synchronized
    fun read(): Result {
        if (!Shizuku.pingBinder() ||
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
        ) {
            previousCpuCounters = null
            return unavailable("Shizuku is not connected or permission is not granted.")
        }

        val uid = Shizuku.getUid()
        val callingPackage = when (uid) {
            2000 -> "com.android.shell"
            0 -> "android"
            else -> {
                previousCpuCounters = null
                return unavailable("Unsupported Shizuku execution identity: $uid.")
            }
        }

        val sensors = ArrayList<String>()
        val errors = ArrayList<String>()
        var cpu: Float? = null
        var cpuName: String? = null
        var gpu: Float? = null
        var gpuName: String? = null

        try {
            val service = ShizukuBinderAccess.asInterface("thermalservice", "android.os.IThermalService")
            val records = ShizukuBinderAccess.invoke(service, "getCurrentTemperatures") as? Array<*>
                ?: emptyArray<Any>()
            records.forEach { record ->
                if (record == null) return@forEach
                try {
                    val type = (ShizukuBinderAccess.invoke(record, "getType") as? Number)?.toInt()
                        ?: return@forEach
                    val value = (ShizukuBinderAccess.invoke(record, "getValue") as? Number)?.toFloat()
                        ?.takeIf { it.isFinite() && it in -20f..150f } ?: return@forEach
                    val name = try {
                        (ShizukuBinderAccess.invoke(record, "getName") as? String)
                            ?.takeIf(String::isNotBlank) ?: "unnamed"
                    } catch (_: Exception) {
                        "unnamed"
                    }
                    val status = try {
                        (ShizukuBinderAccess.invoke(record, "getStatus") as? Number)?.toInt()
                    } catch (_: Exception) {
                        null
                    }
                    val kind = when (type) {
                        0 -> "CPU"
                        1 -> "GPU"
                        2 -> "Battery"
                        3 -> "Skin"
                        else -> "Type $type"
                    }
                    sensors += "$kind | $name | ${"%.1f".format(Locale.US, value)} °C | status=${status ?: "n/a"}"
                    when (type) {
                        0 -> if (cpu == null || value > cpu!!) { cpu = value; cpuName = name }
                        1 -> if (gpu == null || value > gpu!!) { gpu = value; gpuName = name }
                    }
                } catch (e: Exception) {
                    errors += "Thermal record read failed: ${e.javaClass.simpleName}"
                }
            }
        } catch (e: Exception) {
            errors += "thermalservice: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        }

        val hardware = try {
            ShizukuBinderAccess.asInterface(
                "hardware_properties",
                "android.os.IHardwarePropertiesManager"
            )
        } catch (e: Exception) {
            errors += "hardware_properties: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            null
        }

        fun temperatures(type: Int): List<Float> = try {
            val values = hardware?.let {
                ShizukuBinderAccess.invoke(it, "getDeviceTemperatures", callingPackage, type, 0)
            } as? FloatArray
            values?.filter { it.isFinite() && it in -20f..150f }.orEmpty()
        } catch (e: Exception) {
            errors += "HardwareProperties type $type: ${e.javaClass.simpleName}"
            emptyList()
        }

        val cpuReadings = temperatures(0)
        val gpuReadings = temperatures(1)
        val skinReadings = temperatures(3)
        var cpuUsage: Int? = null
        var cpuStatus = "CPU usage was not returned."

        try {
            val records = hardware?.let {
                ShizukuBinderAccess.invoke(it, "getCpuUsages", callingPackage)
            } as? Array<*>
            val current = records?.mapNotNull { record ->
                if (record == null) return@mapNotNull null
                val active = (ShizukuBinderAccess.invoke(record, "getActive") as? Number)?.toLong()
                val total = (ShizukuBinderAccess.invoke(record, "getTotal") as? Number)?.toLong()
                if (active == null || total == null) null else active to total
            }.orEmpty()
            val previous = previousCpuCounters
            previousCpuCounters = current.takeIf { it.isNotEmpty() }
            if (current.isEmpty()) {
                cpuStatus = "Shizuku returned no per-core CPU counters."
            } else if (previous == null || previous.size != current.size) {
                cpuStatus = "Shizuku CPU usage: collecting the first sample; refresh again."
            } else {
                val activeDelta = current.indices.sumOf { current[it].first - previous[it].first }
                val totalDelta = current.indices.sumOf { current[it].second - previous[it].second }
                if (totalDelta > 0L && activeDelta in 0L..totalDelta) {
                    cpuUsage = ((activeDelta.toDouble() / totalDelta) * 100.0)
                        .toInt().coerceIn(0, 100)
                    cpuStatus = "Measured from Shizuku per-core CPU time deltas."
                } else {
                    cpuStatus = "CPU counters changed or reset; refresh again."
                }
            }
        } catch (e: Exception) {
            previousCpuCounters = null
            cpuStatus = "Shizuku CPU counters unavailable: ${e.javaClass.simpleName}."
            errors += "Shizuku CPU counters: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        }

        return Result(
            available = true,
            identity = "Shizuku UID $uid ($callingPackage)",
            namedSensors = sensors,
            cpuThermal = cpu,
            cpuSensorName = cpuName,
            gpuThermal = gpu,
            gpuSensorName = gpuName,
            hardwareCpu = cpuReadings.maxOrNull(),
            hardwareGpu = gpuReadings.maxOrNull(),
            hardwareCpuReadings = cpuReadings,
            hardwareGpuReadings = gpuReadings,
            skinThermal = skinReadings.maxOrNull(),
            skinReadings = skinReadings,
            cpuUsage = cpuUsage,
            cpuStatus = cpuStatus,
            errors = errors
        )
    }

    private fun unavailable(reason: String) = Result(
        available = false,
        identity = reason,
        namedSensors = emptyList(),
        cpuThermal = null,
        cpuSensorName = null,
        gpuThermal = null,
        gpuSensorName = null,
        hardwareCpu = null,
        hardwareGpu = null,
        hardwareCpuReadings = emptyList(),
        hardwareGpuReadings = emptyList(),
        skinThermal = null,
        skinReadings = emptyList(),
        cpuUsage = null,
        cpuStatus = reason,
        errors = emptyList()
    )
}
