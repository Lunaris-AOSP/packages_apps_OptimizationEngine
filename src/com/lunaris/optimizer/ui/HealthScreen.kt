/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.lunaris.optimizer.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lunaris.optimizer.DiagnosticsUiState
import com.lunaris.optimizer.DiagnosticsViewModel
import com.lunaris.optimizer.ExportStatus
import com.lunaris.optimizer.R
import com.lunaris.optimizer.model.HealthLevel
import com.lunaris.optimizer.model.HealthReport
import com.lunaris.optimizer.model.Insight
import com.lunaris.optimizer.model.InsightKind
import com.lunaris.optimizer.model.Severity
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun HealthScreen(
    state: DiagnosticsUiState,
    viewModel: DiagnosticsViewModel,
    onBack: () -> Unit,
    bottomPadding: Dp,
    navigate: (Screen) -> Unit,
) {
    ToolScaffold(
        stringResource(R.string.health_title),
        onBack,
        bottomPadding = bottomPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "health:intro") {
            Text(
                stringResource(R.string.health_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.error != null) item(key = "health:error") { DiagnosticsError(state, viewModel) }
        item(key = "health:condition") { ConditionPanel(state.health) }
        state.health?.let { report ->
            if (report.insights.isNotEmpty()) item(key = "health:insights") { InsightList(report.insights, navigate) }
        }
        item(key = "health:live") { LiveReadings(state, navigate) }
        item(key = "health:tools") { DiagnosticsTools(state, navigate) }
        item(key = "health:export") { ReportExport(state, viewModel) }
        item(key = "health:note") {
            Text(
                stringResource(R.string.health_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConditionPanel(report: HealthReport?) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (report?.level) {
        null -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        HealthLevel.GOOD -> colors.tertiaryContainer to colors.onTertiaryContainer
        HealthLevel.FAIR -> colors.secondaryContainer to colors.onSecondaryContainer
        HealthLevel.ATTENTION -> colors.errorContainer to colors.onErrorContainer
        HealthLevel.CRITICAL -> colors.error to colors.onError
    }
    val gaugeColor = when (report?.level) {
        HealthLevel.ATTENTION, HealthLevel.CRITICAL -> colors.error
        HealthLevel.FAIR -> colors.secondary
        else -> colors.primary
    }
    DiagnosticsPanel {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.current_condition),
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.padding(end = 12.dp, top = 4.dp),
            )
            StatusPill(
                text = stringResource(when (report?.level) {
                    null -> R.string.condition_measuring
                    HealthLevel.GOOD -> R.string.condition_good
                    HealthLevel.FAIR -> R.string.condition_fair
                    HealthLevel.ATTENTION -> R.string.condition_attention
                    HealthLevel.CRITICAL -> R.string.condition_critical
                }),
                containerColor = container,
                contentColor = content,
            )
        }
        HealthGauge(
            progress = report?.let { it.score / 100f },
            label = stringResource(when {
                report == null -> R.string.collecting_readings
                report.insights.isEmpty() -> R.string.condition_clear
                else -> R.string.condition_review
            }),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            icon = Icons.Rounded.Favorite,
            color = gaugeColor,
            valueText = { NumberFormat.getIntegerInstance().format((it * 100f).roundToInt()) },
        )
    }
}

@Composable
private fun InsightList(insights: List<Insight>, navigate: (Screen) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(stringResource(R.string.insights_title))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            insights.forEachIndexed { index, insight ->
                InsightCard(insight, index == 0, index == insights.lastIndex) { navigate(insightScreen(insight.kind)) }
            }
        }
    }
}

@Composable
private fun InsightCard(insight: Insight, first: Boolean, last: Boolean, open: () -> Unit) {
    val critical = insight.severity == Severity.CRITICAL
    val container = if (critical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (critical) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Card(
        onClick = hapticClick(open),
        modifier = Modifier.fillMaxWidth(),
        shape = groupedCardShape(first, last),
        colors = maintenanceCardColors(),
    ) {
        Row(
            Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(Modifier.size(44.dp), shape = MaterialTheme.shapes.medium, color = container, contentColor = content) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Warning, null, Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(insightTitle(insight), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    insightDetail(insight),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(if (critical) R.string.severity_critical else R.string.severity_warning),
                    style = MaterialTheme.typography.labelMediumEmphasized,
                    color = if (critical) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                )
            }
            NavigationChevron()
        }
    }
}

private fun insightScreen(kind: InsightKind) = when (kind) {
    InsightKind.CPU_LOAD, InsightKind.CPU_IO_WAIT, InsightKind.CPU_PROCESS -> Screen.PROCESSOR
    InsightKind.MEMORY_LOW, InsightKind.MEMORY_PRESSURE, InsightKind.SWAP_FULL -> Screen.MEMORY
    InsightKind.THERMAL, InsightKind.BATTERY_HOT -> Screen.THERMAL
    InsightKind.IO_PRESSURE, InsightKind.STORAGE_LOW, InsightKind.STORAGE_WORN -> Screen.STORAGE
    InsightKind.PROCESS_TRACKING -> Screen.TRACKING
}

@Composable
private fun insightTitle(insight: Insight) = stringResource(when (insight.kind) {
    InsightKind.CPU_LOAD -> R.string.insight_cpu_load
    InsightKind.CPU_IO_WAIT -> R.string.insight_io_wait
    InsightKind.CPU_PROCESS -> R.string.insight_cpu_process
    InsightKind.MEMORY_LOW -> R.string.insight_memory_low
    InsightKind.MEMORY_PRESSURE -> R.string.insight_memory_pressure
    InsightKind.SWAP_FULL -> R.string.insight_swap_full
    InsightKind.IO_PRESSURE -> R.string.insight_io_pressure
    InsightKind.THERMAL -> R.string.insight_thermal
    InsightKind.BATTERY_HOT -> R.string.insight_battery_hot
    InsightKind.STORAGE_LOW -> R.string.insight_storage_low
    InsightKind.STORAGE_WORN -> R.string.insight_storage_worn
    InsightKind.PROCESS_TRACKING -> R.string.insight_tracking
})

@Composable
private fun insightDetail(insight: Insight) = when (insight.kind) {
    InsightKind.CPU_LOAD -> stringResource(R.string.insight_cpu_load_detail, insight.amount)
    InsightKind.CPU_IO_WAIT -> stringResource(R.string.insight_io_wait_detail, insight.amount)
    InsightKind.CPU_PROCESS -> stringResource(R.string.insight_cpu_process_detail, insight.subject, insight.amount)
    InsightKind.MEMORY_LOW -> stringResource(R.string.insight_memory_low_detail, insight.amount)
    InsightKind.MEMORY_PRESSURE -> stringResource(R.string.insight_memory_pressure_detail, insight.amount)
    InsightKind.SWAP_FULL -> stringResource(R.string.insight_swap_full_detail, insight.amount)
    InsightKind.IO_PRESSURE -> stringResource(R.string.insight_io_pressure_detail, insight.amount)
    InsightKind.THERMAL -> stringResource(R.string.insight_thermal_detail)
    InsightKind.BATTERY_HOT -> stringResource(R.string.insight_battery_hot_detail, insight.amount)
    InsightKind.STORAGE_LOW -> stringResource(R.string.insight_storage_low_detail, insight.amount)
    InsightKind.STORAGE_WORN -> stringResource(R.string.insight_storage_worn_detail)
    InsightKind.PROCESS_TRACKING -> stringResource(R.string.insight_tracking_detail, insight.amount.roundToInt())
}

@Composable
private fun LiveReadings(state: DiagnosticsUiState, navigate: (Screen) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val latest = state.latest
    val sampled = state.sampled
    val hottest = latest?.zones?.firstOrNull()?.celsius
    val processor: @Composable (Modifier) -> Unit = { modifier ->
        MetricTile(
            stringResource(R.string.processor_usage),
            sampled.lastOrNull()?.let { percent(it.cpuUsage) } ?: "—",
            sampled.map { it.cpuUsage },
            0f..100f,
            colors.primary,
            { ShapedIcon(R.drawable.ic_speed, MaterialShapes.SoftBurst.toShape(), colors.primaryContainer, colors.onPrimaryContainer) },
            modifier,
        ) { navigate(Screen.PROCESSOR) }
    }
    val memory: @Composable (Modifier) -> Unit = { modifier ->
        MetricTile(
            stringResource(R.string.memory_usage),
            latest?.let { percent(it.memory.usedPercent) } ?: "—",
            state.readings.map { it.memory.usedPercent },
            0f..100f,
            colors.secondary,
            { ShapedIcon(R.drawable.ic_memory, MaterialShapes.Cookie4Sided.toShape(), colors.secondaryContainer, colors.onSecondaryContainer) },
            modifier,
        ) { navigate(Screen.MEMORY) }
    }
    val thermal: @Composable (Modifier) -> Unit = { modifier ->
        MetricTile(
            stringResource(if (hottest != null) R.string.hottest_sensor else R.string.battery_temperature),
            (hottest ?: state.batteryCelsius)?.let { temperature(it) } ?: "—",
            state.readings.mapNotNull { it.zones.firstOrNull()?.celsius },
            20f..100f,
            colors.tertiary,
            { ShapedIcon(R.drawable.ic_thermostat, MaterialShapes.Cookie9Sided.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer) },
            modifier,
        ) { navigate(Screen.THERMAL) }
    }
    val storage: @Composable (Modifier) -> Unit = { modifier ->
        val rates = sampled.mapNotNull { reading ->
            if (reading.readRate == null && reading.writeRate == null) null
            else ((reading.readRate ?: 0L) + (reading.writeRate ?: 0L)).toFloat()
        }
        MetricTile(
            stringResource(R.string.storage_activity),
            rates.lastOrNull()?.let { stringResource(R.string.rate_value, fileSize(it.toLong())) }
                ?: latest?.takeIf { it.dataTotal > 0 }?.let { fileSize(it.dataAvailable) } ?: "—",
            rates,
            0f..maxOf(rates.maxOrNull() ?: 0f, 1_000_000f),
            colors.primary,
            { ShapedIcon(R.drawable.ic_storage, MaterialShapes.SoftBurst.toShape(), colors.primaryContainer, colors.onPrimaryContainer) },
            modifier,
        ) { navigate(Screen.STORAGE) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(stringResource(R.string.live_readings))
        BoxWithConstraints {
            if (useStackedLayout(maxWidth)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(processor, memory, thermal, storage).forEach { it(Modifier.fillMaxWidth()) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(processor to memory, thermal to storage).forEach { (start, end) ->
                        Row(
                            Modifier.height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            start(Modifier.weight(1f).fillMaxHeight())
                            end(Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsTools(state: DiagnosticsUiState, navigate: (Screen) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(stringResource(R.string.diagnostics_tools))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolNavigationCard(
                { Icon(painterResource(R.drawable.ic_trending_up), null) },
                stringResource(R.string.tracking_title),
                when {
                    state.tracking.active -> stringResource(R.string.tracking_running)
                    state.tracking.flagged.isNotEmpty() -> stringResource(
                        R.string.tracking_found, state.tracking.flagged.size, state.tracking.processCount,
                    )
                    else -> stringResource(R.string.tracking_detail)
                },
                groupedCardShape(true, false),
            ) { navigate(Screen.TRACKING) }
            ToolNavigationCard(
                { Icon(painterResource(R.drawable.ic_dns), null) },
                stringResource(R.string.system_server_title),
                stringResource(R.string.system_server_detail),
                groupedCardShape(false, false),
            ) { navigate(Screen.SYSTEM_SERVER) }
            ToolNavigationCard(
                { Icon(painterResource(R.drawable.ic_layers), null) },
                stringResource(R.string.heap_title),
                stringResource(R.string.heap_detail),
                groupedCardShape(false, true),
            ) { navigate(Screen.HEAP) }
        }
    }
}

internal fun exportName(prefix: String, extension: String): String =
    "$prefix-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.$extension"

@Composable
private fun ReportExport(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) viewModel.exportReport(uri)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = hapticClick {
                try {
                    launcher.launch(exportName("system-engine", "txt"))
                } catch (_: ActivityNotFoundException) {
                    viewModel.reportExportUnavailable()
                }
            },
            enabled = state.latest != null && state.reportExport != ExportStatus.SAVING,
            shapes = ButtonDefaults.shapes(),
        ) {
            if (state.reportExport == ExportStatus.SAVED) Icon(Icons.Default.Check, null, Modifier.size(18.dp))
            else Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.export_report), style = MaterialTheme.typography.labelLargeEmphasized)
        }
        ExportStatusText(state.reportExport)
    }
}
