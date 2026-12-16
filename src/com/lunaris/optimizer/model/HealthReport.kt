/*
 * SPDX-FileCopyrightText: 2025-2026 AxionOS
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.model

enum class Severity { WARNING, CRITICAL }

enum class InsightKind {
    CPU_LOAD, CPU_IO_WAIT, CPU_PROCESS, MEMORY_LOW, MEMORY_PRESSURE, SWAP_FULL,
    IO_PRESSURE, THERMAL, BATTERY_HOT, STORAGE_LOW, STORAGE_WORN, PROCESS_TRACKING,
}

data class Insight(
    val kind: InsightKind,
    val severity: Severity,
    val amount: Float = 0f,
    val subject: String = "",
)

enum class HealthLevel { GOOD, FAIR, ATTENTION, CRITICAL }

data class HealthReport(val score: Int, val insights: List<Insight>) {
    val level get() = when {
        insights.any { it.severity == Severity.CRITICAL } && score < 60 -> HealthLevel.CRITICAL
        insights.any { it.severity == Severity.CRITICAL } -> HealthLevel.ATTENTION
        insights.isNotEmpty() -> HealthLevel.FAIR
        else -> HealthLevel.GOOD
    }

    companion object {
        const val WINDOW = 5
        private const val GIB = 1024f * 1024f * 1024f

        fun analyze(
            readings: List<SystemReading>,
            batteryCelsius: Float?,
            flaggedProcesses: Int,
            ownPackage: String,
        ): HealthReport? {
            val window = readings.filter { it.sampled }.takeLast(WINDOW)
            val latest = window.lastOrNull() ?: return null
            val insights = mutableListOf<Insight>()
            fun add(kind: InsightKind, value: Float, warning: Float, critical: Float, subject: String = "") {
                if (value >= critical) insights += Insight(kind, Severity.CRITICAL, value, subject)
                else if (value >= warning) insights += Insight(kind, Severity.WARNING, value, subject)
            }
            fun average(value: (SystemReading) -> Float) = window.map(value).average().toFloat()

            if (window.size >= 3) {
                add(InsightKind.CPU_LOAD, average { it.cpuUsage }, 75f, 92f)
                add(InsightKind.CPU_IO_WAIT, average { it.cpuIoWait }, 20f, 50f)
                val recent = window.takeLast(3)
                latest.processes.filter { process ->
                    process.name != ownPackage && recent.all { reading ->
                        reading.processes.any { it.pid == process.pid && it.cpu >= 90f }
                    }
                }.take(2).forEach { add(InsightKind.CPU_PROCESS, it.cpu, 90f, 250f, it.name) }
            }
            if (latest.memory.totalKb > 0) {
                val available = 100f - latest.memory.usedPercent
                if (available < 5f) insights += Insight(InsightKind.MEMORY_LOW, Severity.CRITICAL, available)
                else if (available < 10f) insights += Insight(InsightKind.MEMORY_LOW, Severity.WARNING, available)
            }
            latest.memoryPressure?.let { add(InsightKind.MEMORY_PRESSURE, it.some60, 10f, 30f) }
            add(InsightKind.SWAP_FULL, latest.memory.swapUsedPercent, 90f, 101f)
            latest.ioPressure?.let { add(InsightKind.IO_PRESSURE, it.some60, 20f, 50f) }
            add(InsightKind.THERMAL, latest.thermalStatus.toFloat(), 2f, 3f)
            batteryCelsius?.let { add(InsightKind.BATTERY_HOT, it, 40f, 45f) }
            if (latest.dataTotal > 0) {
                val percent = latest.dataAvailable * 100f / latest.dataTotal
                val gib = latest.dataAvailable / GIB
                if (percent < 3f || gib < 0.5f) {
                    insights += Insight(InsightKind.STORAGE_LOW, Severity.CRITICAL, percent)
                } else if (percent < 10f || gib < 2f) {
                    insights += Insight(InsightKind.STORAGE_LOW, Severity.WARNING, percent)
                }
            }
            if (latest.storageLife >= 11 || latest.storageEol == 3) {
                insights += Insight(InsightKind.STORAGE_WORN, Severity.CRITICAL)
            } else if (latest.storageLife >= 9 || latest.storageEol == 2) {
                insights += Insight(InsightKind.STORAGE_WORN, Severity.WARNING)
            }
            if (flaggedProcesses > 0) {
                insights += Insight(InsightKind.PROCESS_TRACKING, Severity.WARNING, flaggedProcesses.toFloat())
            }
            val penalty = insights.sumOf { if (it.severity == Severity.CRITICAL) 25L else 10L }.toInt()
            return HealthReport(
                score = (100 - penalty).coerceIn(0, 100),
                insights = insights.sortedByDescending { it.severity },
            )
        }
    }
}
