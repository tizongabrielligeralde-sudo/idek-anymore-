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

enum class CameraResolution(
    val label: String,
    val width: Int,
    val height: Int
) {
    LOW("Low", width = 320, height = 240),
    MEDIUM("Medium", width = 640, height = 480),
    HIGH("High", width = 1280, height = 720)
}

enum class MenuClickGesture(val label: String) {
    CLOSE_AND_OPEN_QUICK("Close & Open Quick"),
    PINCH_SNAP("Thumb-Index Pinch"),
    HOLD_STILL("Hold Still")
}

enum class GameMap(val label: String) {
    RING("Ring"),
    STREET_ALLEY("Street Alley"),
    BAR("Bar")
}

data class GameSettings(
    val stereoEnabled: Boolean = true,
    val handTrackingEnabled: Boolean = false,
    val resolutionScale: Float = 1.0f,
    val graphicsQuality: GraphicsQuality = GraphicsQuality.MEDIUM,
    val cameraResolution: CameraResolution = CameraResolution.MEDIUM,
    val menuClickGesture: MenuClickGesture = MenuClickGesture.CLOSE_AND_OPEN_QUICK,
    val selectedMap: GameMap = GameMap.RING
)
