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
import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lunaris.optimizer.DiagnosticsUiState
import com.lunaris.optimizer.DiagnosticsViewModel
import com.lunaris.optimizer.ExportStatus
import com.lunaris.optimizer.R
import com.lunaris.optimizer.model.HeapBitmap
import com.lunaris.optimizer.model.HeapSnapshot
import com.lunaris.optimizer.model.HeapState
import com.lunaris.optimizer.model.HeapTarget
import com.lunaris.optimizer.model.busy
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class HeapView { CLASSES, GROWTH, BITMAPS }

private const val MaxClassRows = 40

@Composable
internal fun HeapScreen(state: DiagnosticsUiState, viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    var includeImages by rememberSaveable { mutableStateOf(false) }
    var view by rememberSaveable { mutableStateOf(HeapView.CLASSES) }
    var target by rememberSaveable { mutableStateOf(HeapTarget.SYSTEM_UI) }
    val current = state.heap(target)
    val heap = current.heap
    val snapshot = current.snapshot
    val growth = snapshot?.deltas.orEmpty().filter { it.bytesDelta > 0 }.take(MaxClassRows)
    val classes = snapshot?.analysis?.classes.orEmpty().take(MaxClassRows)
    val bitmaps = snapshot?.analysis?.bitmaps.orEmpty()
    val stroke = with(LocalDensity.current) { Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round) }
    ToolScaffold(
        stringResource(R.string.heap_title),
        onBack,
        {
            PrimaryActionButton(
                state = heap.busy,
                label = stringResource(when {
                    heap.busy -> R.string.heap_working
                    snapshot != null -> R.string.heap_capture_again
                    else -> R.string.heap_capture
                }),
                onClick = hapticConfirm { viewModel.captureHeap(target, includeImages) },
                enabled = !state.heapBusy,
            ) { active ->
                if (active) CircularWavyProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = LocalContentColor.current,
                    trackColor = LocalContentColor.current.copy(alpha = 0.24f),
                    stroke = stroke,
                    trackStroke = stroke,
                ) else Icon(Icons.Default.PlayArrow, null, Modifier.fillMaxSize())
            }
        },
        verticalArrangement = Arrangement.Top,
    ) {
        item(key = "intro") {
            Text(
                stringResource(R.string.heap_intro),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
        item(key = "targets") {
            FlowRow(
                Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeapTarget.entries.forEach { option ->
                    FilterChip(
                        selected = option == target,
                        onClick = hapticClick { target = option },
                        label = { Text(stringResource(targetLabel(option))) },
                    )
                }
            }
        }
        item(key = "images") {
            Card(
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                shape = MaterialTheme.shapes.large,
                colors = maintenanceCardColors(),
            ) {
                Box(Modifier.padding(16.dp)) {
                    ToggleRow(
                        stringResource(R.string.heap_images),
                        stringResource(R.string.heap_images_detail),
                        includeImages,
                        !state.heapBusy,
                        icon = { Icon(painterResource(R.drawable.ic_grid_view), null) },
                    ) { includeImages = it }
                }
            }
        }
        if (heap.busy || heap is HeapState.Failed) item(key = "progress") { HeapProgress(target, heap) }
        if (snapshot != null) {
            item(key = "summary") {
                HeapSummary(target, snapshot, current.export, !state.heapBusy, viewModel)
                Spacer(Modifier.height(20.dp))
            }
            item(key = "views") {
                FlowRow(
                    Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HeapView.entries.forEach { option ->
                        FilterChip(
                            selected = option == view,
                            onClick = hapticClick { view = option },
                            label = {
                                Text(stringResource(when (option) {
                                    HeapView.CLASSES -> R.string.heap_classes
                                    HeapView.GROWTH -> R.string.heap_growth
                                    HeapView.BITMAPS -> R.string.heap_bitmaps
                                }))
                            },
                        )
                    }
                }
            }
            when (view) {
                HeapView.CLASSES -> itemsIndexed(classes, key = { _, item -> "class:${item.name}" }) { index, item ->
                    HeapRow(
                        ReadingItem(
                            item.name.substringAfterLast('.'),
                            fileSize(item.bytes),
                            stringResource(R.string.heap_class_detail, formatCount(item.count.toLong()), item.name),
                            if (classes.first().bytes > 0) item.bytes.toFloat() / classes.first().bytes else null,
                        ),
                        index == 0,
                        index == classes.lastIndex,
                    )
                }
                HeapView.GROWTH -> if (growth.isEmpty()) item(key = "growth:empty") {
                    ScreenNote(stringResource(
                        if (snapshot.previousCapturedAt == null) R.string.heap_no_previous else R.string.heap_no_growth
                    ))
                } else itemsIndexed(growth, key = { _, item -> "growth:${item.name}" }) { index, item ->
                    HeapRow(
                        ReadingItem(
                            item.name.substringAfterLast('.'),
                            "+" + fileSize(item.bytesDelta),
                            stringResource(R.string.heap_growth_detail, formatCount(item.countDelta.toLong()), item.name),
                            item.bytesDelta.toFloat() / growth.first().bytesDelta,
                        ),
                        index == 0,
                        index == growth.lastIndex,
                    )
                }
                HeapView.BITMAPS -> if (bitmaps.isEmpty()) item(key = "bitmap:empty") {
                    ScreenNote(stringResource(R.string.heap_no_bitmaps))
                } else itemsIndexed(bitmaps, key = { index, _ -> "bitmap:${snapshot.capturedAt}:$index" }) { index, item ->
                    BitmapCard(item, index == 0, index == bitmaps.lastIndex)
                }
            }
        }
        item(key = "note") {
            Text(
                stringResource(R.string.heap_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp),
            )
        }
    }
}

private fun targetLabel(target: HeapTarget): Int = when (target) {
    HeapTarget.SYSTEM_UI -> R.string.heap_target_system_ui
    HeapTarget.LAUNCHER -> R.string.heap_target_launcher
}

private fun formatCount(value: Long): String = NumberFormat.getIntegerInstance().format(value)

@Composable
private fun HeapProgress(target: HeapTarget, heap: HeapState) {
    if (heap is HeapState.Failed) {
        Surface(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Column(
                Modifier.padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.heap_failed), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(heap.message, style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    val analyzing = heap as? HeapState.Analyzing
    DiagnosticsPanel(Modifier.padding(bottom = 16.dp)) {
        Text(
            if (analyzing == null) stringResource(R.string.heap_capturing, stringResource(targetLabel(target)))
            else stringResource(R.string.heap_analyzing),
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        if (analyzing == null) LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = track)
        else LinearWavyProgressIndicator(
            progress = { analyzing.progress },
            modifier = Modifier.fillMaxWidth(),
            trackColor = track,
        )
    }
}

@Composable
private fun HeapSummary(
    target: HeapTarget,
    snapshot: HeapSnapshot,
    export: ExportStatus,
    enabled: Boolean,
    viewModel: DiagnosticsViewModel,
) {
    val context = LocalContext.current
    val analysis = snapshot.analysis
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) viewModel.exportHeap(target, uri) }
    DiagnosticsPanel {
        Text(stringResource(R.string.heap_java), style = MaterialTheme.typography.titleMediumEmphasized)
        Text(
            fileSize(analysis.totalBytes),
            style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum"),
        )
        Text(
            stringResource(
                R.string.heap_summary,
                formatCount(analysis.totalObjects),
                formatCount(analysis.bitmapCount.toLong()),
                fileSize(analysis.bitmapBytes),
                DateFormat.getTimeFormat(context).format(Date(snapshot.capturedAt)),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = hapticClick {
                    try {
                        launcher.launch(exportName(target.key, "hprof"))
                    } catch (_: ActivityNotFoundException) {
                        viewModel.heapExportUnavailable(target)
                    }
                },
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.heap_export, fileSize(snapshot.fileBytes)),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
            OutlinedButton(
                onClick = hapticReject { viewModel.clearHeap(target) },
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(Icons.Default.Delete, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.heap_delete), style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
        ExportStatusText(export)
    }
}

@Composable
private fun HeapRow(item: ReadingItem, first: Boolean, last: Boolean) {
    Column {
        ReadingRow(item, first, last)
        if (!last) Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun BitmapCard(bitmap: HeapBitmap, first: Boolean, last: Boolean) {
    val preview by produceState<ImageBitmap?>(null, bitmap) {
        value = bitmap.image?.let { bytes -> withContext(Dispatchers.Default) { decodePreview(bytes) } }
    }
    Column {
        Card(Modifier.fillMaxWidth(), shape = groupedCardShape(first, last), colors = maintenanceCardColors()) {
            Row(
                Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                preview?.let {
                    Image(
                        bitmap = it,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.medium),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.heap_bitmap_size, bitmap.width, bitmap.height, fileSize(bitmap.bytes)),
                        style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        bitmap.holders.joinToString(" ← ").ifEmpty { stringResource(R.string.heap_no_holder) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!bitmap.exactSize) Text(
                        stringResource(R.string.heap_estimated),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (!last) Spacer(Modifier.height(4.dp))
    }
}

private fun decodePreview(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    var sample = 1
    while (options.outWidth / (sample * 2) >= 160 && options.outHeight / (sample * 2) >= 160) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}
