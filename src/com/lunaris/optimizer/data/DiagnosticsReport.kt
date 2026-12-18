/*
 * SPDX-FileCopyrightText: 2025-2026 AxionOS
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.data

import android.os.Build
import com.lunaris.optimizer.model.HealthReport
import com.lunaris.optimizer.model.HeapSnapshot
import com.lunaris.optimizer.model.HeapTarget
import com.lunaris.optimizer.model.SystemReading
import com.lunaris.optimizer.model.SystemServerReading
import com.lunaris.optimizer.model.TrackingReading
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal fun diagnosticsReport(
    reading: SystemReading?,
    health: HealthReport?,
    server: SystemServerReading?,
    tracking: TrackingReading,
    heaps: List<Pair<HeapTarget, HeapSnapshot>>,
): String = buildString {
    fun section(title: String) { appendLine(); appendLine("== $title ==") }
    appendLine("System Engine diagnostics")
    appendLine(DateFormat.getDateTimeInstance().format(Date()))
    appendLine("${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
    appendLine(Build.DISPLAY)
    health?.let { report ->
        section("CONDITION")
        appendLine("Score: ${report.score}/100")
        report.insights.forEach { insight ->
            appendLine("[${insight.severity}] ${insight.kind} ${insight.subject} ${insight.amount.format()}".trim())
        }
    }
    reading?.let { system ->
        section("PROCESSOR")
        appendLine("Usage: ${system.cpuUsage.format()}% (user ${system.cpuUser.format()}%, " +
            "system ${system.cpuSystem.format()}%, I/O wait ${system.cpuIoWait.format()}%)")
        appendLine("Load: ${system.load.joinToString(" ") { String.format(Locale.US, "%.2f", it) }}")
        system.cores.forEach { core ->
            appendLine("CPU ${core.index}: " + if (core.online)
                "${core.usage?.format() ?: "-"}% at ${core.frequencyMhz}/${core.maxMhz} MHz ${core.governor}" else "offline")
        }
        system.gpu?.let {
            appendLine("GPU: ${it.busy?.format() ?: "-"}% at ${it.frequencyMhz}/${it.maxMhz} MHz ${it.governor}")
        }
        system.processes.forEach { appendLine("  ${it.cpu.format()}%  ${it.name} (${it.pid})") }
        section("MEMORY")
        val memory = system.memory
        appendLine("Used: ${memory.usedKb / 1024} / ${memory.totalKb / 1024} MB (${memory.usedPercent.format()}%)")
        appendLine("Apps ${memory.appsKb / 1024} MB, cached ${memory.cachedKb / 1024} MB, kernel ${memory.kernelKb / 1024} MB")
        appendLine("Swap: ${memory.swapUsedKb / 1024} / ${memory.swapTotalKb / 1024} MB, " +
            "zRAM ${memory.zramOriginalKb / 1024} MB stored in ${memory.zramUsedKb / 1024} MB")
        section("PRESSURE (some 10s, some 60s, full 10s)")
        listOf("CPU" to system.cpuPressure, "Memory" to system.memoryPressure, "I/O" to system.ioPressure)
            .forEach { (name, value) ->
                appendLine(name + ": " + (value?.let { "${it.some10}% ${it.some60}% ${it.full10}%" } ?: "unavailable"))
            }
        section("THERMAL")
        appendLine("Android thermal status: ${system.thermalStatus}")
        system.zones.forEach { appendLine("  ${it.celsius.format()} C  ${it.name}") }
        section("STORAGE")
        appendLine("Data: ${system.dataAvailable / MIB} MB available of ${system.dataTotal / MIB} MB")
        appendLine("Lifetime estimate code: ${system.storageLife}, pre-EOL code: ${system.storageEol}")
    }
    server?.let { process ->
        section("SYSTEM SERVER")
        appendLine("CPU ${process.cpu.format()}%, RSS ${process.rssKb / 1024} MB, PSS ${process.pssKb / 1024} MB, " +
            "swap ${process.swapKb / 1024} MB")
        appendLine("Java ${process.javaUsedKb / 1024}/${process.javaMaxKb / 1024} MB, native ${process.nativeKb / 1024} MB")
        appendLine("Threads ${process.threadCount}, open files ${process.openFiles}")
        process.groups.forEach { appendLine("  ${it.cpu.format()}%  ${it.key} (${it.count})") }
        process.threads.forEach { appendLine("  ${it.cpu.format()}%  ${it.name} [${it.id}]") }
    }
    if (tracking.processes.isNotEmpty()) {
        section("PROCESS TRACKING")
        appendLine("Samples: ${tracking.samples} over ${tracking.elapsedMs / 1000} seconds")
        tracking.processes.forEach { process ->
            appendLine("${process.name} (${process.pid}): ${process.baselineKb / 1024} -> ${process.currentKb / 1024} MB, " +
                "${process.kbPerMinute.toInt()} KB/min, CPU ${process.cpuAverage.format()}% average, " +
                "threads ${process.threadsAtStart} -> ${process.threads} ${process.flags.joinToString { it.key }}")
        }
    }
    heaps.forEach { (target, snapshot) ->
        section("${target.key.uppercase(Locale.US)} HEAP")
        val analysis = snapshot.analysis
        appendLine("Captured: " + DateFormat.getDateTimeInstance().format(Date(snapshot.capturedAt)))
        appendLine("Java: ${analysis.totalBytes / 1024} KB in ${analysis.totalObjects} objects")
        appendLine("Bitmaps: ${analysis.bitmapBytes / 1024} KB in ${analysis.bitmapCount}")
        analysis.classes.take(40).forEach { appendLine("  ${it.bytes / 1024} KB  ${it.count}  ${it.name}") }
        if (snapshot.deltas.isNotEmpty()) appendLine("Changes since the previous capture:")
        snapshot.deltas.filter { it.bytesDelta > 0 }.take(40).forEach {
            appendLine("  +${it.bytesDelta / 1024} KB  ${it.countDelta}  ${it.name}")
        }
        analysis.bitmaps.forEach {
            appendLine("  ${it.width}x${it.height}  ${it.bytes / 1024} KB  ${it.holders.joinToString(" <- ")}")
        }
    }
}

private const val MIB = 1024L * 1024L

private fun Float.format(): String = String.format(Locale.US, "%.1f", this)
