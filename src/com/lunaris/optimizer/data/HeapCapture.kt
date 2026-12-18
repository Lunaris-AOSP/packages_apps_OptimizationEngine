/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.lunaris.optimizer.model.HeapClassDelta
import com.lunaris.optimizer.model.HeapClassStat
import com.lunaris.optimizer.model.HeapSnapshot
import com.lunaris.optimizer.model.HeapState
import com.lunaris.optimizer.model.HeapTarget
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class HeapCapture(private val context: Context) {
    private val root get() = File(context.filesDir, "heap")

    private fun directory(target: HeapTarget) = File(root, target.key).apply { mkdirs() }

    suspend fun removeOldDumps() = withContext(Dispatchers.IO) {
        root.listFiles { file -> file.isFile }?.forEach { it.delete() }
        HeapTarget.entries.forEach { deleteDumps(directory(it)) }
    }

    suspend fun clear(target: HeapTarget) = withContext(Dispatchers.IO) {
        directory(target).listFiles()?.forEach { it.delete() }
        Unit
    }

    suspend fun capture(target: HeapTarget, includeImages: Boolean, onState: (HeapState) -> Unit): HeapSnapshot =
        withContext(Dispatchers.IO) {
            val job = coroutineContext[Job]
            onState(HeapState.Capturing)
            val directory = directory(target)
            deleteDumps(directory)
            val capturedAt = System.currentTimeMillis()
            val dump = File(directory, "$DUMP_PREFIX$capturedAt$DUMP_SUFFIX")
            try {
                val packageName = targetPackage(target)
                val authority = "$packageName.heapdump"
                checkNotNull(context.packageManager.resolveContentProvider(authority, 0)) {
                    "$packageName does not support heap capture"
                }
                val descriptor = context.contentResolver.openFileDescriptor(heapUri(authority, includeImages), "r")
                    ?: error("$packageName returned no heap dump")
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    FileOutputStream(dump).use { output -> copy(input, output, job) }
                }
                onState(HeapState.Analyzing(0f))
                val analysis = HprofParser(dump) { progress ->
                    job?.ensureActive()
                    onState(HeapState.Analyzing(progress.coerceIn(0f, 1f)))
                }.parse()
                val previous = latestSummary(directory)
                saveSummary(directory, capturedAt, analysis.classes)
                HeapSnapshot(
                    capturedAt = capturedAt,
                    file = dump,
                    fileBytes = dump.length(),
                    analysis = analysis,
                    previousCapturedAt = previous?.first,
                    deltas = previous?.let { heapDeltas(it.second, analysis.classes) }.orEmpty(),
                )
            } catch (e: OutOfMemoryError) {
                dump.delete()
                throw IllegalStateException("Not enough memory to analyze this heap dump", e)
            } catch (e: Exception) {
                dump.delete()
                throw e
            }
        }

    private fun copy(input: InputStream, output: FileOutputStream, job: Job?) {
        val buffer = ByteArray(1 shl 20)
        while (true) {
            job?.ensureActive()
            val read = input.read(buffer)
            if (read < 0) return
            output.write(buffer, 0, read)
        }
    }

    private fun targetPackage(target: HeapTarget): String = when (target) {
        HeapTarget.SYSTEM_UI -> SYSTEM_UI_PACKAGE
        HeapTarget.LAUNCHER -> context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName ?: error("No default launcher found")
    }

    private fun heapUri(authority: String, includeImages: Boolean): Uri = Uri.Builder()
        .scheme("content")
        .authority(authority)
        .path("heap")
        .apply { if (includeImages) appendQueryParameter("bitmaps", "png") }
        .build()

    private fun deleteDumps(directory: File) {
        directory.listFiles { file -> file.name.endsWith(DUMP_SUFFIX) }?.forEach { it.delete() }
    }

    private fun summaries(directory: File): List<Pair<Long, File>> =
        directory.listFiles().orEmpty().mapNotNull { file ->
            if (!file.name.startsWith(SUMMARY_PREFIX) || !file.name.endsWith(SUMMARY_SUFFIX)) return@mapNotNull null
            file.name.removePrefix(SUMMARY_PREFIX).removeSuffix(SUMMARY_SUFFIX).toLongOrNull()?.let { it to file }
        }.sortedByDescending { it.first }

    private fun latestSummary(directory: File): Pair<Long, List<HeapClassStat>>? =
        summaries(directory).firstOrNull()?.let { (time, file) ->
            time to file.readLines().mapNotNull { line ->
                val fields = line.split('\t')
                val count = fields.getOrNull(1)?.toIntOrNull()
                val bytes = fields.getOrNull(2)?.toLongOrNull()
                if (count == null || bytes == null) null else HeapClassStat(fields[0], count, bytes)
            }
        }

    private fun saveSummary(directory: File, capturedAt: Long, classes: List<HeapClassStat>) {
        File(directory, "$SUMMARY_PREFIX$capturedAt$SUMMARY_SUFFIX").bufferedWriter().use { writer ->
            classes.forEach { writer.write("${it.name}\t${it.count}\t${it.bytes}\n") }
        }
        summaries(directory).drop(KEPT_SUMMARIES).forEach { it.second.delete() }
    }

    private companion object {
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        const val DUMP_PREFIX = "heap-"
        const val DUMP_SUFFIX = ".hprof"
        const val SUMMARY_PREFIX = "summary-"
        const val SUMMARY_SUFFIX = ".tsv"
        const val KEPT_SUMMARIES = 2
    }
}

internal fun heapDeltas(previous: List<HeapClassStat>, current: List<HeapClassStat>): List<HeapClassDelta> {
    val before = previous.associateBy { it.name }
    val now = current.associateBy { it.name }
    return (before.keys + now.keys).mapNotNull { name ->
        val count = (now[name]?.count ?: 0) - (before[name]?.count ?: 0)
        val bytes = (now[name]?.bytes ?: 0L) - (before[name]?.bytes ?: 0L)
        if (count == 0 && bytes == 0L) null else HeapClassDelta(name, count, bytes)
    }.sortedByDescending { it.bytesDelta }
}
