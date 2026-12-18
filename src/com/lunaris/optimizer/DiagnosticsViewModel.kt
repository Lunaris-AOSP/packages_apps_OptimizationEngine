/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lunaris.optimizer.data.DiagnosticsRepository
import com.lunaris.optimizer.data.HeapCapture
import com.lunaris.optimizer.data.diagnosticsReport
import com.lunaris.optimizer.model.DiagnosticsSection
import com.lunaris.optimizer.model.HealthReport
import com.lunaris.optimizer.model.HeapState
import com.lunaris.optimizer.model.HeapTarget
import com.lunaris.optimizer.model.SystemReading
import com.lunaris.optimizer.model.SystemServerReading
import com.lunaris.optimizer.model.TrackingReading
import com.lunaris.optimizer.model.busy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ExportStatus { NONE, SAVING, SAVED, FAILED }

data class HeapUiState(val heap: HeapState = HeapState.Idle, val export: ExportStatus = ExportStatus.NONE) {
    val snapshot get() = (heap as? HeapState.Done)?.snapshot
}

data class DiagnosticsUiState(
    val readings: List<SystemReading> = emptyList(),
    val batteryCelsius: Float? = null,
    val health: HealthReport? = null,
    val server: SystemServerReading? = null,
    val serverCpu: List<Float> = emptyList(),
    val tracking: TrackingReading = TrackingReading(),
    val trackingBusy: Boolean = false,
    val heaps: Map<HeapTarget, HeapUiState> = HeapTarget.entries.associateWith { HeapUiState() },
    val reportExport: ExportStatus = ExportStatus.NONE,
    val error: String? = null,
) {
    val latest get() = readings.lastOrNull()
    val sampled get() = readings.filter { it.sampled }
    val heapBusy get() = heaps.values.any { it.heap.busy || it.export == ExportStatus.SAVING }

    fun heap(target: HeapTarget): HeapUiState = heaps.getValue(target)

    fun withHeap(target: HeapTarget, change: HeapUiState.() -> HeapUiState): DiagnosticsUiState =
        copy(heaps = heaps + (target to heap(target).change()))
}

class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DiagnosticsRepository(application)
    private val heapCapture = HeapCapture(application)
    private val state = MutableStateFlow(DiagnosticsUiState())
    private val ownPackage = application.packageName
    private var section: DiagnosticsSection? = null
    private var polling: Job? = null
    private var heapJob: Job? = null

    val uiState: StateFlow<DiagnosticsUiState> = state.asStateFlow()

    init {
        heapJob = viewModelScope.launch { heapCapture.removeOldDumps() }
    }

    fun setSection(next: DiagnosticsSection?) {
        if (section == next && polling?.isActive == true) return
        section = next
        polling?.cancel()
        polling = null
        if (next == null || next == DiagnosticsSection.HEAP) return
        polling = viewModelScope.launch {
            while (isActive) {
                poll(next)
                delay(if (awaitingRates(next)) FIRST_INTERVAL_MS else REFRESH_INTERVAL_MS)
            }
        }
    }

    private fun awaitingRates(current: DiagnosticsSection): Boolean = state.value.error == null && when (current) {
        DiagnosticsSection.TRACKING -> false
        DiagnosticsSection.SYSTEM_SERVER -> state.value.server?.sampled != true
        else -> state.value.latest?.sampled != true
    }

    fun refresh() {
        val current = section
        setSection(null)
        setSection(current)
    }

    private suspend fun poll(current: DiagnosticsSection) {
        try {
            when (current) {
                DiagnosticsSection.TRACKING -> updateTracking()
                DiagnosticsSection.SYSTEM_SERVER -> updateServer()
                DiagnosticsSection.OVERVIEW -> {
                    updateTracking()
                    updateSystem(current)
                }
                else -> updateSystem(current)
            }
            state.update { it.copy(error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
        }
    }

    private suspend fun updateSystem(section: DiagnosticsSection) {
        val reading = repository.system(section)
        val battery = repository.batteryCelsius()
        state.update { current ->
            val previous = current.readings.lastOrNull()
            val history = when {
                previous == null || reading.timestamp - previous.timestamp > HISTORY_GAP_MS -> emptyList()
                previous.timestamp == reading.timestamp -> current.readings.dropLast(1)
                else -> current.readings
            }
            val readings = (history + reading).takeLast(HISTORY_SIZE)
            val flagged = if (current.tracking.active) current.tracking.flagged.size else 0
            current.copy(
                readings = readings,
                batteryCelsius = battery,
                health = HealthReport.analyze(readings, battery, flagged, ownPackage)
                    ?: current.health,
            )
        }
    }

    private suspend fun updateServer() {
        val reading = repository.systemServer()
        state.update { current ->
            current.copy(
                server = reading,
                serverCpu = if (reading.sampled) (current.serverCpu + reading.cpu).takeLast(HISTORY_SIZE)
                    else emptyList(),
            )
        }
    }

    private suspend fun updateTracking() {
        val reading = repository.tracking()
        state.update { it.copy(tracking = reading) }
    }

    fun setTracking(enabled: Boolean) {
        if (state.value.trackingBusy) return
        state.update { it.copy(trackingBusy = true) }
        viewModelScope.launch {
            try {
                repository.setTracking(enabled)
                updateTracking()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                state.update { it.copy(trackingBusy = false) }
            }
        }
    }

    fun captureHeap(target: HeapTarget, includeImages: Boolean) {
        if (heapJob?.isActive == true || state.value.heapBusy) return
        state.update { it.withHeap(target) { HeapUiState(HeapState.Capturing) } }
        heapJob = viewModelScope.launch {
            val result = try {
                HeapState.Done(heapCapture.capture(target, includeImages) { progress ->
                    state.update { it.withHeap(target) { copy(heap = progress) } }
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HeapState.Failed(e.message ?: e.javaClass.simpleName)
            }
            state.update { it.withHeap(target) { copy(heap = result) } }
        }
    }

    fun clearHeap(target: HeapTarget) {
        if (heapJob?.isActive == true || state.value.heapBusy) return
        state.update { it.withHeap(target) { HeapUiState() } }
        heapJob = viewModelScope.launch { heapCapture.clear(target) }
    }

    fun exportHeap(target: HeapTarget, uri: Uri) {
        val snapshot = state.value.heap(target).snapshot ?: return
        export({ status -> withHeap(target) { copy(export = status) } }) { repository.copyFile(uri, snapshot.file) }
    }

    fun exportReport(uri: Uri) = export({ status -> copy(reportExport = status) }) {
        val server = runCatchingCancellable { sampledServer() }
        val current = state.value
        repository.writeText(uri, diagnosticsReport(
            reading = current.sampled.lastOrNull() ?: current.latest,
            health = current.health,
            server = server ?: current.server,
            tracking = current.tracking,
            heaps = current.heaps.mapNotNull { (target, heap) -> heap.snapshot?.let { target to it } },
        ))
    }

    private suspend fun sampledServer(): SystemServerReading {
        val reading = repository.systemServer()
        if (reading.sampled) return reading
        delay(FIRST_INTERVAL_MS)
        return repository.systemServer()
    }

    fun reportExportUnavailable() = state.update { it.copy(reportExport = ExportStatus.FAILED) }

    fun heapExportUnavailable(target: HeapTarget) =
        state.update { it.withHeap(target) { copy(export = ExportStatus.FAILED) } }

    private fun export(mark: DiagnosticsUiState.(ExportStatus) -> DiagnosticsUiState, write: suspend () -> Unit) {
        state.update { it.mark(ExportStatus.SAVING) }
        viewModelScope.launch {
            val status = if (runCatchingCancellable { write() } != null) ExportStatus.SAVED else ExportStatus.FAILED
            state.update { it.mark(status) }
        }
    }

    private suspend fun <T : Any> runCatchingCancellable(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val FIRST_INTERVAL_MS = 1_000L
        const val REFRESH_INTERVAL_MS = 2_000L
        const val HISTORY_GAP_MS = 15_000L
        const val HISTORY_SIZE = 60
    }
}
