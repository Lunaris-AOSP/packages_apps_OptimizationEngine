/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.OptimizationManager
import com.lunaris.optimizer.model.DiagnosticsSection
import com.lunaris.optimizer.model.SystemReading
import com.lunaris.optimizer.model.SystemServerReading
import com.lunaris.optimizer.model.TrackingReading
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DiagnosticsRepository(private val context: Context) {
    private fun manager() = context.getSystemService(Context.OPTIMIZATION_SERVICE) as? OptimizationManager
        ?: error("Optimization service unavailable. Check the ROM integration.")

    suspend fun system(section: DiagnosticsSection) = withContext(Dispatchers.IO) {
        SystemReading.fromBundle(manager().getDiagnostics(section.key))
    }

    suspend fun systemServer() = withContext(Dispatchers.IO) {
        SystemServerReading.fromBundle(manager().getDiagnostics(DiagnosticsSection.SYSTEM_SERVER.key))
    }

    suspend fun tracking() = withContext(Dispatchers.IO) {
        TrackingReading.fromBundle(manager().getDiagnostics(DiagnosticsSection.TRACKING.key))
    }

    suspend fun setTracking(enabled: Boolean) = withContext(Dispatchers.IO) {
        manager().setProcessTracking(enabled)
    }

    suspend fun batteryCelsius(): Float? = withContext(Dispatchers.IO) {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            ?.takeIf { it > 0 }
            ?.let { it / 10f }
    }

    suspend fun writeText(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Unable to open the selected file")
        stream.bufferedWriter().use { it.write(text) }
    }

    suspend fun copyFile(uri: Uri, source: File) = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Unable to open the selected file")
        stream.use { output -> source.inputStream().use { it.copyTo(output) } }
        Unit
    }
}
