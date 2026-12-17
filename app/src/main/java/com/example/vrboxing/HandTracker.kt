package com.example.vrboxing

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlin.math.hypot

class HandTracker(
    context: Context,
    private val engine: BoxingEngine,
    private val punchScaleDeltaThreshold: Float = 0.045f,
    private val punchCooldownMs: Long = 320L
) {
    private var handLandmarker: HandLandmarker? = null

    private var prevLeftSpan: Float? = null
    private var prevRightSpan: Float? = null
    private var lastLeftPunchMs = 0L
    private var lastRightPunchMs = 0L

    init {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .build()

        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { result, _ -> onLandmarkResult(result) }
            .setErrorListener { error -> error.printStackTrace() }
            .build()

        handLandmarker = HandLandmarker.createFromOptions(context, options)
    }

    fun detectFrameAsync(bitmap: Bitmap, timestampMs: Long = SystemClock.uptimeMillis()) {
        val mpImage = BitmapImageBuilder(bitmap).build()
        handLandmarker?.detectAsync(mpImage, timestampMs)
    }

    private fun onLandmarkResult(result: HandLandmarkerResult) {
        val now = SystemClock.uptimeMillis()
        val landmarksList = result.landmarks()
        val handednessList = result.handednesses()

        for (i in landmarksList.indices) {
            val landmarks = landmarksList[i]
            if (landmarks.size <= 9) continue

            val wrist = landmarks[0]
            val middleMcp = landmarks[9]
            val span = hypot((middleMcp.x() - wrist.x()).toDouble(), (middleMcp.y() - wrist.y()).toDouble()).toFloat()

            val label = handednessList.getOrNull(i)?.firstOrNull()?.categoryName()
            val side = when (label) {
                "Left" -> PunchSide.LEFT
                "Right" -> PunchSide.RIGHT
                else -> if (wrist.x() < 0.5f) PunchSide.LEFT else PunchSide.RIGHT
            }

            if (side == PunchSide.LEFT) {
                val prev = prevLeftSpan
                prevLeftSpan = span
                if (prev != null && (span - prev) >= punchScaleDeltaThreshold && (now - lastLeftPunchMs) > punchCooldownMs) {
                    lastLeftPunchMs = now
                    engine.throwPunch(PunchSide.LEFT)
                }
            } else {
                val prev = prevRightSpan
                prevRightSpan = span
                if (prev != null && (span - prev) >= punchScaleDeltaThreshold && (now - lastRightPunchMs) > punchCooldownMs) {
                    lastRightPunchMs = now
                    engine.throwPunch(PunchSide.RIGHT)
                }
            }
        }
    }

    fun close() {
        handLandmarker?.close()
        handLandmarker = null
    }
}
