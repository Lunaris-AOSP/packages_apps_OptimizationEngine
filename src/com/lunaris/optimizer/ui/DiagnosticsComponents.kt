/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.lunaris.optimizer.ui

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lunaris.optimizer.DiagnosticsUiState
import com.lunaris.optimizer.DiagnosticsViewModel
import com.lunaris.optimizer.ExportStatus
import com.lunaris.optimizer.R
import com.lunaris.optimizer.model.Pressure

internal const val HistoryPoints = 60

internal data class ReadingItem(
    val title: String,
    val value: String,
    val detail: String? = null,
    val fraction: Float? = null,
    val alert: Boolean = false,
)

internal data class BarSegment(val label: String, val value: String, val weight: Float, val color: Color)

@Composable
internal fun fileSize(bytes: Long): String =
    Formatter.formatShortFileSize(LocalContext.current, bytes.coerceAtLeast(0L))

@Composable
internal fun memorySize(kilobytes: Long): String = fileSize(kilobytes * 1024L)

@Composable
internal fun percent(value: Float): String = stringResource(R.string.percent_value, value)

@Composable
internal fun temperature(celsius: Float): String = stringResource(R.string.temperature_value, celsius)

@Composable
internal fun DiagnosticsPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun ReadingHero(
    label: String,
    value: String,
    detail: String,
    history: List<Float>,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float>? = 0f..100f,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    DiagnosticsPanel(modifier) {
        Column(
            Modifier.semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                value,
                style = MaterialTheme.typography.displayMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                color = color,
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (history.size > 1) {
            Sparkline(history, Modifier.fillMaxWidth().height(80.dp), color, range, HistoryPoints)
        }
    }
}

@Composable
internal fun Sparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    range: ClosedFloatingPointRange<Float>? = null,
    capacity: Int = values.size,
) {
    val baseline = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.clearAndSetSemantics {}) {
        val stroke = 2.5.dp.toPx()
        val bottom = size.height - stroke / 2
        drawLine(
            baseline,
            Offset(0f, bottom),
            Offset(size.width, bottom),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
        if (values.size < 2) return@Canvas
        val lowest = range?.start ?: values.minOrNull() ?: 0f
        val highest = range?.endInclusive ?: values.maxOrNull() ?: 0f
        val span = (highest - lowest).takeIf { it > 0f } ?: 1f
        val step = size.width / (maxOf(capacity, values.size) - 1)
        val start = size.width - step * (values.size - 1)
        val line = Path()
        values.forEachIndexed { index, value ->
            val x = start + step * index
            val level = ((value - lowest) / span).coerceIn(0f, 1f)
            val y = bottom - level * (size.height - stroke)
            if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, bottom)
            lineTo(start, bottom)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0.02f))))
        drawPath(line, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun LevelBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val level by animateFloatAsState(
        fraction.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "readingLevel",
    )
    LinearProgressIndicator(
        progress = { level },
        modifier = modifier.fillMaxWidth().clearAndSetSemantics {},
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
}

@Composable
internal fun ReadingRow(item: ReadingItem, first: Boolean, last: Boolean) {
    val accent = if (item.alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth(), shape = groupedCardShape(first, last), colors = maintenanceCardColors()) {
        Column(
            Modifier.semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(
                    item.value,
                    modifier = Modifier.widthIn(max = 200.dp),
                    style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = accent,
                )
            }
            item.detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item.fraction?.let { LevelBar(it, color = accent) }
        }
    }
}

@Composable
internal fun ReadingGroup(title: String, items: List<ReadingItem>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(title)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEachIndexed { index, item -> ReadingRow(item, index == 0, index == items.lastIndex) }
        }
    }
}

@Composable
internal fun pressureItem(title: String, pressure: Pressure, alertAt: Float) = ReadingItem(
    title = title,
    value = percent(pressure.some10),
    detail = stringResource(R.string.pressure_detail, pressure.some60, pressure.full10),
    fraction = pressure.some10 / 100f,
    alert = pressure.some60 >= alertAt,
)

@Composable
internal fun CompositionPanel(title: String, segments: List<BarSegment>) {
    DiagnosticsPanel {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        Row(
            Modifier.fillMaxWidth().height(20.dp).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            segments.filter { it.weight > 0f }.forEach { segment ->
                Box(
                    Modifier.weight(segment.weight.coerceAtLeast(0.01f)).fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp)).background(segment.color),
                )
            }
        }
        segments.forEach { segment ->
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(segment.color))
                Text(segment.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(
                    segment.value,
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
internal fun CollectingPanel(text: String = stringResource(R.string.collecting_readings)) {
    DiagnosticsPanel {
        Text(
            text,
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        LinearWavyProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        )
    }
}

@Composable
internal fun DiagnosticsError(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel) {
    state.error?.let { message -> ErrorCard(message, viewModel::refresh) }
}

@Composable
internal fun ShapedIcon(icon: Int, shape: Shape, container: Color, content: Color) {
    Surface(Modifier.size(44.dp), shape = shape, color = container, contentColor = content) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun MetricTile(
    label: String,
    value: String,
    history: List<Float>,
    range: ClosedFloatingPointRange<Float>?,
    color: Color,
    icon: @Composable () -> Unit,
    modifier: Modifier,
    open: () -> Unit,
) {
    Card(
        onClick = hapticClick(open),
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = maintenanceCardColors(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                icon()
                Spacer(Modifier.weight(1f))
                NavigationChevron()
            }
            Text(
                value,
                style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Sparkline(history, Modifier.fillMaxWidth().height(36.dp), color, range, HistoryPoints)
        }
    }
}

@Composable
internal fun useStackedLayout(available: androidx.compose.ui.unit.Dp): Boolean =
    available < 340.dp || LocalDensity.current.fontScale > 1.3f

@Composable
internal fun ExportStatusText(status: ExportStatus) {
    if (status == ExportStatus.NONE) return
    Text(
        stringResource(when (status) {
            ExportStatus.SAVING -> R.string.export_saving
            ExportStatus.SAVED -> R.string.export_saved
            else -> R.string.export_failed
        }),
        style = MaterialTheme.typography.bodyMedium,
        color = if (status == ExportStatus.FAILED) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
