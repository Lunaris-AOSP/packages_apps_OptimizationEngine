/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.lunaris.optimizer.model

import java.io.File

enum class HeapTarget(val key: String) {
    SYSTEM_UI("systemui"),
    LAUNCHER("launcher"),
}

data class HeapClassStat(val name: String, val count: Int, val bytes: Long)

class HeapBitmap(
    val width: Int,
    val height: Int,
    val bytes: Long,
    val exactSize: Boolean,
    val holders: List<String>,
    val image: ByteArray?,
)

data class HeapAnalysis(
    val totalObjects: Long,
    val totalBytes: Long,
    val classes: List<HeapClassStat>,
    val bitmapCount: Int,
    val bitmapBytes: Long,
    val bitmaps: List<HeapBitmap>,
)

data class HeapClassDelta(val name: String, val countDelta: Int, val bytesDelta: Long)

data class HeapSnapshot(
    val capturedAt: Long,
    val file: File,
    val fileBytes: Long,
    val analysis: HeapAnalysis,
    val previousCapturedAt: Long?,
    val deltas: List<HeapClassDelta>,
)

sealed interface HeapState {
    data object Idle : HeapState
    data object Capturing : HeapState
    data class Analyzing(val progress: Float) : HeapState
    data class Done(val snapshot: HeapSnapshot) : HeapState
    data class Failed(val message: String) : HeapState
}

val HeapState.busy: Boolean get() = this is HeapState.Capturing || this is HeapState.Analyzing
