package com.example.vrboxing

enum class GraphicsQuality(
    val label: String,
    val fovDeg: Float,
    val ipdMeters: Float,
    val detailLevel: Int
) {
    LOW("Low", fovDeg = 70f, ipdMeters = 0.056f, detailLevel = 1),
    MEDIUM("Medium", fovDeg = 75f, ipdMeters = 0.064f, detailLevel = 2),
    HIGH("High", fovDeg = 80f, ipdMeters = 0.068f, detailLevel = 3)
}

data class GameSettings(
    val stereoEnabled: Boolean = true,
    val handTrackingEnabled: Boolean = false,
    val resolutionScale: Float = 1.0f,
    val graphicsQuality: GraphicsQuality = GraphicsQuality.MEDIUM
)
