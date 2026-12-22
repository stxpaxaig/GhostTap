package com.ghosttap.core

import android.app.Application
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Local screen targeting. Text is recognized on-device with ML Kit; no
 * screenshot, prompt, credential, or screen content leaves the phone.
 * Coordinates are returned on the same 0–1000 scale used by the caller.
 */
sealed class TapPointResult {
    data class Found(val x: Int, val y: Int) : TapPointResult()
    object NotFound : TapPointResult()
    object NotConfigured : TapPointResult()
    data class Failed(val words: String) : TapPointResult()
}

object SeeAndTapBrain {
    @Suppress("UNUSED_PARAMETER")
    suspend fun askWhereToTap(app: Application, goal: String, screenshot: Bitmap): TapPointResult {
        val tokens = goal.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }.distinct()
        if (tokens.isEmpty()) return TapPointResult.NotFound
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.Builder().build())
        return try {
            val recognized: Text = suspendCancellableCoroutine { continuation ->
                recognizer.process(InputImage.fromBitmap(screenshot, 0))
                    .addOnSuccessListener { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
            }
            val best = recognized.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val bounds = line.boundingBox ?: return@mapNotNull null
                val hits = tokens.count { line.text.contains(it, ignoreCase = true) }
                val score = hits.toDouble() / tokens.size.toDouble()
                if (hits == 0 || score < 0.5) null else bounds to score
            }.maxByOrNull { it.second } ?: return TapPointResult.NotFound
            val bounds = best.first
            val x = ((bounds.centerX().toDouble() / screenshot.width.toDouble()) * 1000.0)
                .toInt().coerceIn(0, 1000)
            val y = ((bounds.centerY().toDouble() / screenshot.height.toDouble()) * 1000.0)
                .toInt().coerceIn(0, 1000)
            TapPointResult.Found(x, y)
        } catch (error: Exception) {
            TapPointResult.Failed("On-device screen text recognition failed: ${error.message ?: error.javaClass.simpleName}")
        } finally {
            runCatching { recognizer.close() }
        }
    }
}
