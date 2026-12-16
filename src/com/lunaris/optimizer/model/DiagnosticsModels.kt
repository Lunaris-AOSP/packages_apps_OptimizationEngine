/*
 * SPDX-FileCopyrightText: 2025-2026 AxionOS
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.model

import android.os.Bundle

enum class DiagnosticsSection(val key: String) {
    OVERVIEW("overview"),
    PROCESSOR("processor"),
    MEMORY("memory"),
    THERMAL("thermal"),
    STORAGE("storage"),
    TRACKING("tracking"),
    SYSTEM_SERVER("system_server"),
    HEAP("heap"),
}

data class Pressure(val some10: Float, val some60: Float, val full10: Float)

data class CoreReading(
    val index: Int,
    val online: Boolean,
    val usage: Float?,
    val frequencyMhz: Int,
    val maxMhz: Int,
    val governor: String,
)

data class ProcessReading(val pid: Int, val name: String, val cpu: Float)

data class ThermalZone(val name: String, val celsius: Float)

data class CoolingDevice(val name: String, val state: Int, val max: Int)

data class GpuReading(val frequencyMhz: Int, val maxMhz: Int, val busy: Float?, val governor: String)

data class MemoryReading(
    val totalKb: Long,
    val availableKb: Long,
    val freeKb: Long,
    val cachedKb: Long,
    val appsKb: Long,
    val kernelKb: Long,
    val swapTotalKb: Long,
    val swapFreeKb: Long,
    val zramOriginalKb: Long,
    val zramUsedKb: Long,
) {
    val usedKb get() = (totalKb - availableKb).coerceAtLeast(0L)
    val usedPercent get() = if (totalKb > 0) usedKb * 100f / totalKb else 0f
    val swapUsedKb get() = (swapTotalKb - swapFreeKb).coerceAtLeast(0L)
    val swapUsedPercent get() = if (swapTotalKb > 0) swapUsedKb * 100f / swapTotalKb else 0f
    val zramRatio get() = if (zramUsedKb > 0) zramOriginalKb.toFloat() / zramUsedKb else null
}

data class SystemReading(
    val timestamp: Long,
    val sampled: Boolean,
    val cpuUsage: Float,
    val cpuUser: Float,
    val cpuSystem: Float,
    val cpuIoWait: Float,
    val cpuInterrupts: Float,
    val load: List<Float>,
    val tasksRunning: Int,
    val tasksBlocked: Int,
    val processCount: Int,
    val cores: List<CoreReading>,
    val processes: List<ProcessReading>,
    val cpuPressure: Pressure?,
    val memoryPressure: Pressure?,
    val ioPressure: Pressure?,
    val memory: MemoryReading,
    val thermalStatus: Int,
    val zones: List<ThermalZone>,
    val cooling: List<CoolingDevice>,
    val gpu: GpuReading?,
    val dataTotal: Long,
    val dataAvailable: Long,
    val readRate: Long?,
    val writeRate: Long?,
    val storageLife: Int,
    val storageEol: Int,
) {
    companion object {
        fun fromBundle(b: Bundle) = SystemReading(
            timestamp = b.getLong("timestamp"),
            sampled = b.getBoolean("sampled"),
            cpuUsage = b.getFloat("cpu_usage"),
            cpuUser = b.getFloat("cpu_user"),
            cpuSystem = b.getFloat("cpu_system"),
            cpuIoWait = b.getFloat("cpu_iowait"),
            cpuInterrupts = b.getFloat("cpu_irq"),
            load = b.getFloatArray("load")?.toList().orEmpty(),
            tasksRunning = b.getInt("tasks_running"),
            tasksBlocked = b.getInt("tasks_blocked"),
            processCount = b.getInt("process_count"),
            cores = b.rows("cores").map { core ->
                CoreReading(
                    index = core.getInt("index"),
                    online = core.getBoolean("online"),
                    usage = if (core.containsKey("usage")) core.getFloat("usage") else null,
                    frequencyMhz = core.getInt("frequency_mhz"),
                    maxMhz = core.getInt("max_mhz"),
                    governor = core.getString("governor", ""),
                )
            },
            processes = b.rows("processes").map {
                ProcessReading(it.getInt("pid"), it.getString("name", ""), it.getFloat("cpu"))
            },
            cpuPressure = b.pressure("pressure_cpu"),
            memoryPressure = b.pressure("pressure_memory"),
            ioPressure = b.pressure("pressure_io"),
            memory = MemoryReading(
                totalKb = b.getLong("memory_total_kb"),
                availableKb = b.getLong("memory_available_kb"),
                freeKb = b.getLong("memory_free_kb"),
                cachedKb = b.getLong("memory_cached_kb"),
                appsKb = b.getLong("memory_apps_kb"),
                kernelKb = b.getLong("memory_kernel_kb"),
                swapTotalKb = b.getLong("swap_total_kb"),
                swapFreeKb = b.getLong("swap_free_kb"),
                zramOriginalKb = b.getLong("zram_original_kb"),
                zramUsedKb = b.getLong("zram_used_kb"),
            ),
            thermalStatus = b.getInt("thermal_status", -1),
            zones = b.rows("zones").map { ThermalZone(it.getString("name", ""), it.getFloat("celsius")) },
            cooling = b.rows("cooling").map {
                CoolingDevice(it.getString("name", ""), it.getInt("state"), it.getInt("max"))
            },
            gpu = if (b.containsKey("gpu_mhz")) GpuReading(
                frequencyMhz = b.getInt("gpu_mhz"),
                maxMhz = b.getInt("gpu_max_mhz"),
                busy = if (b.containsKey("gpu_busy")) b.getFloat("gpu_busy") else null,
                governor = b.getString("gpu_governor", ""),
            ) else null,
            dataTotal = b.getLong("data_total"),
            dataAvailable = b.getLong("data_available"),
            readRate = if (b.containsKey("read_rate")) b.getLong("read_rate") else null,
            writeRate = if (b.containsKey("write_rate")) b.getLong("write_rate") else null,
            storageLife = b.getInt("storage_life", -1),
            storageEol = b.getInt("storage_eol", -1),
        )
    }
}

data class ThreadGroupReading(val key: String, val count: Int, val cpu: Float)

data class ThreadReading(val id: Int, val name: String, val cpu: Float)

data class SystemServerReading(
    val sampled: Boolean,
    val cpu: Float,
    val rssKb: Long,
    val pssKb: Long,
    val swapKb: Long,
    val javaUsedKb: Long,
    val javaMaxKb: Long,
    val nativeKb: Long,
    val openFiles: Int,
    val threadCount: Int,
    val groups: List<ThreadGroupReading>,
    val threads: List<ThreadReading>,
) {
    companion object {
        fun fromBundle(b: Bundle) = SystemServerReading(
            sampled = b.getBoolean("sampled"),
            cpu = b.getFloat("cpu"),
            rssKb = b.getLong("rss_kb"),
            pssKb = b.getLong("pss_kb"),
            swapKb = b.getLong("swap_kb"),
            javaUsedKb = b.getLong("java_used_kb"),
            javaMaxKb = b.getLong("java_max_kb"),
            nativeKb = b.getLong("native_kb"),
            openFiles = b.getInt("fd_count"),
            threadCount = b.getInt("thread_count"),
            groups = b.rows("groups").map {
                ThreadGroupReading(it.getString("key", "other"), it.getInt("count"), it.getFloat("cpu"))
            },
            threads = b.rows("threads").map {
                ThreadReading(it.getInt("id"), it.getString("name", ""), it.getFloat("cpu"))
            },
        )
    }
}

enum class ProcessFlag(val key: String) {
    MEMORY_GROWTH("memory_growth"),
    MEMORY_SPIKE("memory_spike"),
    CPU_SUSTAINED("cpu_sustained"),
    THREAD_GROWTH("thread_growth"),
}

data class TrackedProcess(
    val pid: Int,
    val name: String,
    val flags: List<ProcessFlag>,
    val baselineKb: Int,
    val currentKb: Int,
    val peakKb: Int,
    val growthKb: Int,
    val kbPerMinute: Float,
    val confidence: Int,
    val cpu: Float,
    val cpuAverage: Float,
    val threads: Int,
    val threadsAtStart: Int,
    val trend: List<Float>,
)

data class TrackingReading(
    val active: Boolean = false,
    val samples: Int = 0,
    val minSamples: Int = 0,
    val maxSamples: Int = 0,
    val elapsedMs: Long = 0,
    val processCount: Int = 0,
    val processes: List<TrackedProcess> = emptyList(),
) {
    val flagged get() = processes.filter { it.flags.isNotEmpty() }
    val ready get() = minSamples > 0 && samples >= minSamples

    companion object {
        fun fromBundle(b: Bundle) = TrackingReading(
            active = b.getBoolean("active"),
            samples = b.getInt("samples"),
            minSamples = b.getInt("min_samples"),
            maxSamples = b.getInt("max_samples"),
            elapsedMs = b.getLong("elapsed_ms"),
            processCount = b.getInt("process_count"),
            processes = b.rows("rows").map { row ->
                TrackedProcess(
                    pid = row.getInt("pid"),
                    name = row.getString("name", ""),
                    flags = row.getStringArray("flags").orEmpty().mapNotNull { key ->
                        ProcessFlag.entries.find { it.key == key }
                    },
                    baselineKb = row.getInt("baseline_kb"),
                    currentKb = row.getInt("current_kb"),
                    peakKb = row.getInt("peak_kb"),
                    growthKb = row.getInt("growth_kb"),
                    kbPerMinute = row.getFloat("kb_per_minute"),
                    confidence = row.getInt("confidence"),
                    cpu = row.getFloat("cpu"),
                    cpuAverage = row.getFloat("cpu_average"),
                    threads = row.getInt("threads"),
                    threadsAtStart = row.getInt("threads_start"),
                    trend = row.getIntArray("trend")?.map { it.toFloat() }.orEmpty(),
                )
            },
        )
    }
}

private fun Bundle.rows(key: String): List<Bundle> =
    getParcelableArrayList(key, Bundle::class.java) ?: emptyList()

private fun Bundle.pressure(key: String): Pressure? =
    getFloatArray(key)?.takeIf { it.size >= 4 }?.let { Pressure(it[0], it[1], it[3]) }
