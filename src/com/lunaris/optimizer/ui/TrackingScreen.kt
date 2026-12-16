/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.lunaris.optimizer.ui

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lunaris.optimizer.DiagnosticsUiState
import com.lunaris.optimizer.DiagnosticsViewModel
import com.lunaris.optimizer.R
import com.lunaris.optimizer.model.ProcessFlag
import com.lunaris.optimizer.model.TrackedProcess
import com.lunaris.optimizer.model.TrackingReading

@Composable
internal fun TrackingScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val tracking = state.tracking
    val motion = MaterialTheme.motionScheme
    val container by animateColorAsState(
        if (tracking.active) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary,
        animationSpec = motion.fastEffectsSpec(),
        label = "trackingActionContainer",
    )
    val content by animateColorAsState(
        if (tracking.active) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary,
        animationSpec = motion.fastEffectsSpec(),
        label = "trackingActionContent",
    )
    val start = hapticConfirm { viewModel.setTracking(true) }
    val stop = hapticReject { viewModel.setTracking(false) }
    val flagged = tracking.flagged
    val others = tracking.processes.filter { it.flags.isEmpty() }
    ToolScaffold(
        stringResource(R.string.tracking_title),
        onBack,
        {
            PrimaryActionButton(
                state = tracking.active,
                label = stringResource(if (tracking.active) R.string.tracking_stop else R.string.tracking_start),
                onClick = if (tracking.active) stop else start,
                enabled = !state.trackingBusy,
                colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
            ) { active ->
                Icon(if (active) Icons.Default.Close else Icons.Default.PlayArrow, null, Modifier.fillMaxSize())
            }
        },
        verticalArrangement = Arrangement.Top,
    ) {
        if (state.error != null) item(key = "error") {
            DiagnosticsError(state, viewModel)
            Spacer(Modifier.height(16.dp))
        }
        item(key = "summary") {
            TrackingSummary(tracking)
            Spacer(Modifier.height(20.dp))
        }
        if (flagged.isNotEmpty()) {
            item(key = "flagged") { ListHeading(stringResource(R.string.tracking_flagged)) }
            itemsIndexed(flagged, key = { _, process -> process.pid }) { index, process ->
                TrackedProcessCard(process, index == 0, index == flagged.lastIndex)
            }
            item(key = "flagged:space") { Spacer(Modifier.height(20.dp)) }
        }
        if (others.isNotEmpty()) {
            item(key = "others") { ListHeading(stringResource(R.string.tracking_others)) }
            itemsIndexed(others, key = { _, process -> process.pid }) { index, process ->
                TrackedProcessCard(process, index == 0, index == others.lastIndex)
            }
            item(key = "others:space") { Spacer(Modifier.height(20.dp)) }
        }
        item(key = "note") { ScreenNote(stringResource(R.string.tracking_note)) }
    }
}

@Composable
private fun ListHeading(title: String) {
    SectionHeading(title)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun TrackingSummary(tracking: TrackingReading) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        tracking.active -> colors.primaryContainer to colors.onPrimaryContainer
        tracking.samples > 0 -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    DiagnosticsPanel {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.tracking_session),
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.padding(end = 12.dp, top = 4.dp),
            )
            StatusPill(
                stringResource(when {
                    tracking.active -> R.string.running
                    tracking.samples > 0 -> R.string.completed
                    else -> R.string.ready
                }),
                container,
                content,
            )
        }
        if (tracking.samples > 0 || tracking.active) {
            Text(
                DateUtils.formatElapsedTime(tracking.elapsedMs / 1000),
                style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"),
            )
            if (tracking.active && tracking.maxSamples > 0) LinearWavyProgressIndicator(
                progress = { (tracking.samples.toFloat() / tracking.maxSamples).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                trackColor = colors.onSurface.copy(alpha = 0.12f),
            )
        }
        Text(
            when {
                tracking.active && !tracking.ready -> stringResource(R.string.tracking_learning)
                tracking.samples == 0 -> stringResource(R.string.tracking_idle)
                !tracking.ready -> stringResource(R.string.tracking_too_short)
                tracking.flagged.isEmpty() -> stringResource(R.string.tracking_clear, tracking.processCount)
                else -> stringResource(R.string.tracking_found, tracking.flagged.size, tracking.processCount)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun TrackedProcessCard(process: TrackedProcess, first: Boolean, last: Boolean) {
    val colors = MaterialTheme.colorScheme
    val alert = process.flags.isNotEmpty()
    Column {
        Card(Modifier.fillMaxWidth(), shape = groupedCardShape(first, last), colors = maintenanceCardColors()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppCacheIcon(if (process.name == "system") "android" else process.name.substringBefore(':'))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            process.name,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stringResource(R.string.tracking_memory, memorySize(process.currentKb.toLong()),
                                memorySize(process.peakKb.toLong())),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (alert) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    process.flags.forEach { flag ->
                        val severe = flag == ProcessFlag.MEMORY_GROWTH && process.confidence >= 3
                        StatusPill(
                            stringResource(flagLabel(flag)),
                            if (severe) colors.errorContainer else colors.secondaryContainer,
                            if (severe) colors.onErrorContainer else colors.onSecondaryContainer,
                        )
                    }
                }
                Sparkline(
                    process.trend,
                    Modifier.fillMaxWidth().height(40.dp),
                    if (alert) colors.error else colors.primary,
                    trendRange(process.trend),
                )
                Text(
                    stringResource(
                        R.string.tracking_values,
                        (if (process.growthKb < 0) "−" else "+") + memorySize(kotlin.math.abs(process.growthKb.toLong())),
                        process.cpuAverage,
                        process.threads,
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                )
                if (ProcessFlag.MEMORY_GROWTH in process.flags) Text(
                    stringResource(R.string.tracking_rate, memorySize(process.kbPerMinute.toLong())),
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = colors.error,
                )
            }
        }
        if (!last) Spacer(Modifier.height(4.dp))
    }
}

private fun trendRange(trend: List<Float>): ClosedFloatingPointRange<Float>? {
    val lowest = trend.minOrNull() ?: return null
    val highest = trend.maxOrNull() ?: return null
    return lowest..maxOf(highest, lowest * 1.1f)
}

private fun flagLabel(flag: ProcessFlag) = when (flag) {
    ProcessFlag.MEMORY_GROWTH -> R.string.flag_memory_growth
    ProcessFlag.MEMORY_SPIKE -> R.string.flag_memory_spike
    ProcessFlag.CPU_SUSTAINED -> R.string.flag_cpu_sustained
    ProcessFlag.THREAD_GROWTH -> R.string.flag_thread_growth
}
