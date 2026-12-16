/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.data

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.lunaris.optimizer.model.HeapClassDelta
import com.lunaris.optimizer.model.HeapClassStat
import com.lunaris.optimizer.model.HeapSnapshot
import com.lunaris.optimizer.model.HeapState
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class HeapCapture(private val context: Context) {
    private val directory get() = File(context.filesDir, "heap").apply { mkdirs() }

    suspend fun removeOldDumps() = withContext(Dispatchers.IO) { deleteDumps() }

    suspend fun clear() = withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach { it.delete() }
        Unit
    }

    suspend fun capture(includeImages: Boolean, onState: (HeapState) -> Unit): HeapSnapshot =
        withContext(Dispatchers.IO) {
            val job = coroutineContext[Job]
            onState(HeapState.Capturing)
            deleteDumps()
            val capturedAt = System.currentTimeMillis()
            val target = File(directory, "$DUMP_PREFIX$capturedAt$DUMP_SUFFIX")
            try {
                val descriptor = context.contentResolver.openFileDescriptor(heapUri(includeImages), "r")
                    ?: error("SystemUI returned no heap dump")
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    FileOutputStream(target).use { output -> copy(input, output, job) }
                }
                onState(HeapState.Analyzing(0f))
                val analysis = HprofParser(target) { progress ->
                    job?.ensureActive()
                    onState(HeapState.Analyzing(progress.coerceIn(0f, 1f)))
                }.parse()
                val previous = latestSummary()
                saveSummary(capturedAt, analysis.classes)
                HeapSnapshot(
                    capturedAt = capturedAt,
                    file = target,
                    fileBytes = target.length(),
                    analysis = analysis,
                    previousCapturedAt = previous?.first,
                    deltas = previous?.let { heapDeltas(it.second, analysis.classes) }.orEmpty(),
                )
            } catch (e: OutOfMemoryError) {
                target.delete()
                throw IllegalStateException("Not enough memory to analyze this heap dump", e)
            } catch (e: Exception) {
                target.delete()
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

    private fun heapUri(includeImages: Boolean): Uri = Uri.Builder()
        .scheme("content")
        .authority(AUTHORITY)
        .path("heap")
        .apply { if (includeImages) appendQueryParameter("bitmaps", "png") }
        .build()

    private fun deleteDumps() {
        directory.listFiles { file -> file.name.endsWith(DUMP_SUFFIX) }?.forEach { it.delete() }
    }

    private fun summaries(): List<Pair<Long, File>> = directory.listFiles().orEmpty().mapNotNull { file ->
        if (!file.name.startsWith(SUMMARY_PREFIX) || !file.name.endsWith(SUMMARY_SUFFIX)) return@mapNotNull null
        file.name.removePrefix(SUMMARY_PREFIX).removeSuffix(SUMMARY_SUFFIX).toLongOrNull()?.let { it to file }
    }.sortedByDescending { it.first }

    private fun latestSummary(): Pair<Long, List<HeapClassStat>>? = summaries().firstOrNull()?.let { (time, file) ->
        time to file.readLines().mapNotNull { line ->
            val fields = line.split('\t')
            val count = fields.getOrNull(1)?.toIntOrNull()
            val bytes = fields.getOrNull(2)?.toLongOrNull()
            if (count == null || bytes == null) null else HeapClassStat(fields[0], count, bytes)
        }
    }

    private fun saveSummary(capturedAt: Long, classes: List<HeapClassStat>) {
        File(directory, "$SUMMARY_PREFIX$capturedAt$SUMMARY_SUFFIX").bufferedWriter().use { writer ->
            classes.forEach { writer.write("${it.name}\t${it.count}\t${it.bytes}\n") }
        }
        summaries().drop(KEPT_SUMMARIES).forEach { it.second.delete() }
    }

    private companion object {
        const val AUTHORITY = "com.android.systemui.heapdump"
        const val DUMP_PREFIX = "systemui-"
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
