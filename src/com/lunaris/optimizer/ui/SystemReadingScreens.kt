/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.lunaris.optimizer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lunaris.optimizer.DiagnosticsUiState
import com.lunaris.optimizer.DiagnosticsViewModel
import com.lunaris.optimizer.R

private val SectionSpacing = Arrangement.spacedBy(20.dp)

@Composable
internal fun ProcessorScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val latest = state.sampled.lastOrNull()
    ToolScaffold(stringResource(R.string.processor_title), onBack, verticalArrangement = SectionSpacing) {
        if (state.error != null) item(key = "error") { DiagnosticsError(state, viewModel) }
        if (latest == null) {
            if (state.error == null) item(key = "collecting") { CollectingPanel() }
            return@ToolScaffold
        }
        item(key = "usage") {
            ReadingHero(
                stringResource(R.string.processor_usage),
                percent(latest.cpuUsage),
                stringResource(R.string.processor_tasks, latest.tasksRunning, latest.tasksBlocked, latest.processCount),
                state.sampled.map { it.cpuUsage },
            )
        }
        item(key = "time") {
            ReadingGroup(stringResource(R.string.processor_time), listOf(
                ReadingItem(stringResource(R.string.cpu_user), percent(latest.cpuUser), fraction = latest.cpuUser / 100f),
                ReadingItem(stringResource(R.string.cpu_system), percent(latest.cpuSystem), fraction = latest.cpuSystem / 100f),
                ReadingItem(
                    stringResource(R.string.cpu_io_wait), percent(latest.cpuIoWait),
                    fraction = latest.cpuIoWait / 100f, alert = latest.cpuIoWait >= 20f,
                ),
                ReadingItem(
                    stringResource(R.string.cpu_interrupts), percent(latest.cpuInterrupts),
                    fraction = latest.cpuInterrupts / 100f,
                ),
            ))
        }
        latest.gpu?.let { gpu ->
            item(key = "gpu") {
                ReadingGroup(stringResource(R.string.graphics_title), listOf(ReadingItem(
                    stringResource(R.string.graphics_usage),
                    gpu.busy?.let { percent(it) } ?: stringResource(R.string.frequency_value, gpu.frequencyMhz),
                    if (gpu.maxMhz > 0) stringResource(R.string.frequency_detail, gpu.frequencyMhz, gpu.maxMhz, gpu.governor)
                    else gpu.governor.ifEmpty { null },
                    gpu.busy?.let { it / 100f } ?: if (gpu.maxMhz > 0) gpu.frequencyMhz.toFloat() / gpu.maxMhz else null,
                )))
            }
        }
        item(key = "cores") {
            ReadingGroup(stringResource(R.string.processor_cores), latest.cores.map { core ->
                ReadingItem(
                    title = stringResource(R.string.core_name, core.index),
                    value = when {
                        !core.online -> stringResource(R.string.core_offline)
                        core.usage != null -> percent(core.usage)
                        else -> "—"
                    },
                    detail = if (core.online && core.maxMhz > 0) {
                        stringResource(R.string.frequency_detail, core.frequencyMhz, core.maxMhz, core.governor)
                    } else null,
                    fraction = if (core.online) (core.usage ?: 0f) / 100f else null,
                )
            })
        }
        if (latest.processes.isNotEmpty()) item(key = "processes") {
            ReadingGroup(stringResource(R.string.busiest_processes), latest.processes.map {
                ReadingItem(it.name, percent(it.cpu), stringResource(R.string.process_id, it.pid), alert = it.cpu >= 90f)
            })
        }
        item(key = "waiting") {
            ReadingGroup(stringResource(R.string.waiting_title), listOfNotNull(
                latest.cpuPressure?.let { pressureItem(stringResource(R.string.cpu_pressure), it, 50f) },
                if (latest.load.size >= 3) ReadingItem(
                    stringResource(R.string.load_average),
                    stringResource(R.string.load_value, latest.load[0]),
                    stringResource(R.string.load_detail, latest.load[1], latest.load[2]),
                ) else null,
            ))
        }
        item(key = "note") { ScreenNote(stringResource(R.string.processor_note)) }
    }
}

@Composable
internal fun MemoryScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val latest = state.latest
    ToolScaffold(stringResource(R.string.memory_title), onBack, verticalArrangement = SectionSpacing) {
        if (state.error != null) item(key = "error") { DiagnosticsError(state, viewModel) }
        if (latest == null) {
            if (state.error == null) item(key = "collecting") { CollectingPanel() }
            return@ToolScaffold
        }
        val memory = latest.memory
        item(key = "usage") {
            ReadingHero(
                stringResource(R.string.memory_usage),
                percent(memory.usedPercent),
                stringResource(R.string.memory_summary, memorySize(memory.availableKb), memorySize(memory.totalKb)),
                state.readings.map { it.memory.usedPercent },
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        item(key = "composition") {
            val colors = MaterialTheme.colorScheme
            val known = memory.appsKb + memory.cachedKb + memory.kernelKb + memory.freeKb
            val parts = listOf(
                Triple(stringResource(R.string.memory_apps), memory.appsKb, colors.primary),
                Triple(stringResource(R.string.memory_cached), memory.cachedKb, colors.tertiary),
                Triple(stringResource(R.string.memory_kernel), memory.kernelKb, colors.secondary),
                Triple(stringResource(R.string.memory_other), (memory.totalKb - known).coerceAtLeast(0L), colors.outline),
                Triple(stringResource(R.string.memory_free), memory.freeKb, colors.surfaceContainerHighest),
            )
            CompositionPanel(stringResource(R.string.memory_composition), parts.map { (label, size, color) ->
                BarSegment(label, memorySize(size), size.toFloat() / memory.totalKb.coerceAtLeast(1L), color)
            })
        }
        if (memory.swapTotalKb > 0) item(key = "swap") {
            ReadingGroup(stringResource(R.string.compressed_memory), listOfNotNull(
                ReadingItem(
                    stringResource(R.string.swap_used),
                    percent(memory.swapUsedPercent),
                    stringResource(R.string.used_of_total, memorySize(memory.swapUsedKb), memorySize(memory.swapTotalKb)),
                    memory.swapUsedPercent / 100f,
                    alert = memory.swapUsedPercent >= 90f,
                ),
                memory.zramRatio?.let { ratio ->
                    ReadingItem(
                        stringResource(R.string.zram_ratio),
                        stringResource(R.string.ratio_value, ratio),
                        stringResource(R.string.zram_detail_values, memorySize(memory.zramOriginalKb), memorySize(memory.zramUsedKb)),
                    )
                },
            ))
        }
        latest.memoryPressure?.let { pressure ->
            item(key = "pressure") {
                ReadingGroup(stringResource(R.string.waiting_title),
                    listOf(pressureItem(stringResource(R.string.memory_pressure), pressure, 10f)))
            }
        }
        item(key = "note") { ScreenNote(stringResource(R.string.memory_note)) }
    }
}

@Composable
internal fun ThermalScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val latest = state.latest
    ToolScaffold(stringResource(R.string.thermal_title), onBack, verticalArrangement = SectionSpacing) {
        if (state.error != null) item(key = "error") { DiagnosticsError(state, viewModel) }
        if (latest == null) {
            if (state.error == null) item(key = "collecting") { CollectingPanel() }
            return@ToolScaffold
        }
        latest.zones.firstOrNull()?.let { hottest ->
            item(key = "hottest") {
                ReadingHero(
                    stringResource(R.string.hottest_sensor),
                    temperature(hottest.celsius),
                    hottest.name,
                    state.readings.mapNotNull { it.zones.firstOrNull()?.celsius },
                    range = 20f..100f,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        item(key = "state") {
            ReadingGroup(stringResource(R.string.thermal_state), listOfNotNull(
                ReadingItem(
                    stringResource(R.string.android_throttling),
                    stringResource(thermalStatusLabel(latest.thermalStatus)),
                    stringResource(R.string.android_throttling_detail),
                    alert = latest.thermalStatus >= 2,
                ),
                state.batteryCelsius?.let {
                    ReadingItem(stringResource(R.string.battery_temperature), temperature(it), alert = it >= 40f)
                },
            ))
        }
        if (latest.cooling.isNotEmpty()) item(key = "cooling") {
            ReadingGroup(stringResource(R.string.cooling_title), latest.cooling.map {
                ReadingItem(
                    it.name,
                    stringResource(R.string.cooling_level, it.state, it.max),
                    fraction = if (it.max > 0) it.state.toFloat() / it.max else null,
                )
            })
        }
        item(key = "zones") {
            if (latest.zones.isEmpty()) ScreenNote(stringResource(R.string.thermal_unavailable))
            else ReadingGroup(stringResource(R.string.thermal_sensors), latest.zones.map {
                ReadingItem(it.name, temperature(it.celsius), fraction = it.celsius / 100f)
            })
        }
        item(key = "note") { ScreenNote(stringResource(R.string.thermal_note)) }
    }
}

private fun thermalStatusLabel(status: Int) = when (status) {
    0 -> R.string.thermal_none
    1 -> R.string.thermal_light
    2 -> R.string.thermal_moderate
    3 -> R.string.thermal_severe
    4, 5, 6 -> R.string.thermal_critical
    else -> R.string.unavailable
}

@Composable
internal fun StorageScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val latest = state.latest
    ToolScaffold(stringResource(R.string.storage_title), onBack, verticalArrangement = SectionSpacing) {
        if (state.error != null) item(key = "error") { DiagnosticsError(state, viewModel) }
        if (latest == null) {
            if (state.error == null) item(key = "collecting") { CollectingPanel() }
            return@ToolScaffold
        }
        if (latest.dataTotal > 0) item(key = "space") {
            val colors = MaterialTheme.colorScheme
            val used = latest.dataTotal - latest.dataAvailable
            CompositionPanel(stringResource(R.string.data_partition), listOf(
                BarSegment(stringResource(R.string.space_used), fileSize(used), used.toFloat() / latest.dataTotal, colors.primary),
                BarSegment(
                    stringResource(R.string.space_available), fileSize(latest.dataAvailable),
                    latest.dataAvailable.toFloat() / latest.dataTotal, colors.surfaceContainerHighest,
                ),
            ))
        }
        val sampled = state.sampled.lastOrNull()
        item(key = "activity") {
            ReadingGroup(stringResource(R.string.storage_activity), listOfNotNull(
                ReadingItem(
                    stringResource(R.string.read_rate),
                    sampled?.readRate?.let { stringResource(R.string.rate_value, fileSize(it)) } ?: "—",
                ),
                ReadingItem(
                    stringResource(R.string.write_rate),
                    sampled?.writeRate?.let { stringResource(R.string.rate_value, fileSize(it)) } ?: "—",
                ),
                latest.ioPressure?.let { pressureItem(stringResource(R.string.io_pressure), it, 20f) },
            ))
        }
        item(key = "wear") {
            ReadingGroup(stringResource(R.string.storage_health), listOf(
                ReadingItem(
                    stringResource(R.string.storage_life),
                    when (val life = latest.storageLife) {
                        in 1..10 -> stringResource(R.string.storage_life_value, (life - 1) * 10, life * 10)
                        11 -> stringResource(R.string.storage_life_exceeded)
                        else -> stringResource(R.string.unavailable)
                    },
                    stringResource(R.string.storage_life_detail),
                    if (latest.storageLife in 1..11) (latest.storageLife / 10f).coerceAtMost(1f) else null,
                    alert = latest.storageLife >= 9,
                ),
                ReadingItem(
                    stringResource(R.string.storage_reserve),
                    stringResource(when (latest.storageEol) {
                        1 -> R.string.storage_reserve_normal
                        2 -> R.string.storage_reserve_warning
                        3 -> R.string.storage_reserve_urgent
                        else -> R.string.unavailable
                    }),
                    alert = latest.storageEol >= 2,
                ),
            ))
        }
        item(key = "note") { ScreenNote(stringResource(R.string.storage_note)) }
    }
}

@Composable
internal fun SystemServerScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val server = state.server
    ToolScaffold(stringResource(R.string.system_server_title), onBack, verticalArrangement = SectionSpacing) {
        if (state.error != null) item(key = "error") { DiagnosticsError(state, viewModel) }
        if (server == null) {
            if (state.error == null) item(key = "collecting") { CollectingPanel() }
            return@ToolScaffold
        }
        item(key = "usage") {
            ReadingHero(
                stringResource(R.string.processor_usage),
                if (server.sampled) percent(server.cpu) else "—",
                stringResource(R.string.one_core_scale),
                state.serverCpu,
                range = 0f..maxOf(100f, state.serverCpu.maxOrNull() ?: 0f),
            )
        }
        item(key = "memory") {
            ReadingGroup(stringResource(R.string.memory_title), listOf(
                ReadingItem(
                    stringResource(R.string.memory_proportional), memorySize(server.pssKb),
                    stringResource(R.string.memory_resident_detail, memorySize(server.rssKb), memorySize(server.swapKb)),
                ),
                ReadingItem(
                    stringResource(R.string.memory_java), memorySize(server.javaUsedKb),
                    stringResource(R.string.memory_java_detail, memorySize(server.javaMaxKb)),
                    if (server.javaMaxKb > 0) server.javaUsedKb.toFloat() / server.javaMaxKb else null,
                ),
                ReadingItem(stringResource(R.string.memory_native), memorySize(server.nativeKb)),
            ))
        }
        item(key = "resources") {
            ReadingGroup(stringResource(R.string.server_resources), listOf(
                ReadingItem(stringResource(R.string.server_threads), server.threadCount.toString()),
                ReadingItem(stringResource(R.string.server_files), server.openFiles.toString()),
            ))
        }
        item(key = "groups") {
            ReadingGroup(stringResource(R.string.server_groups), server.groups.map {
                ReadingItem(
                    stringResource(threadGroupLabel(it.key)),
                    if (server.sampled) percent(it.cpu) else "—",
                    stringResource(R.string.thread_count, it.count),
                    if (server.cpu > 0f) it.cpu / server.cpu else 0f,
                )
            })
        }
        if (server.threads.isNotEmpty()) item(key = "threads") {
            ReadingGroup(stringResource(R.string.server_busiest_threads), server.threads.take(15).map {
                ReadingItem(it.name, percent(it.cpu), stringResource(R.string.thread_id, it.id))
            })
        }
        item(key = "note") { ScreenNote(stringResource(R.string.system_server_note)) }
    }
}

private fun threadGroupLabel(key: String) = when (key) {
    "binder" -> R.string.group_binder
    "main" -> R.string.group_main
    "runtime" -> R.string.group_runtime
    "input" -> R.string.group_input
    "window" -> R.string.group_window
    "activity" -> R.string.group_activity
    "package" -> R.string.group_package
    "power" -> R.string.group_power
    "network" -> R.string.group_network
    "media" -> R.string.group_media
    "location" -> R.string.group_location
    "jobs" -> R.string.group_jobs
    "storage" -> R.string.group_storage
    "pool" -> R.string.group_pool
    "handler" -> R.string.group_handler
    else -> R.string.group_other
}

@Composable
internal fun ScreenNote(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
