package com.example.vrboxing

enum class PunchSide {
    LEFT,
    RIGHT
}

enum class GameMap(val displayName: String) {
    RING("Championship Ring"),
    STREET_ALLEY("Street Alley"),
    BAR("Underground Bar")
}

enum class CameraResolution(val width: Int, val height: Int, val label: String) {
    LOW(640, 480, "480p"),
    MEDIUM(1280, 720, "720p"),
    HIGH(1920, 1080, "1080p")
}

enum class MenuClickGesture(val label: String) {
    CLOSE_AND_OPEN_QUICK("Close & Open"),
    PINCH_SNAP("Pinch Snap"),
    HOLD_STILL("Hold Still")
}

enum class GraphicsQuality(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

enum class OpponentState {
    IDLE,
    TELEGRAPH,
    WINDUP,
    ATTACK,
    STRIKE,
    STUNNED,
    GUARD,
    KNOCKED_OUT
}

data class GameSettings(
    var selectedMap: GameMap = GameMap.RING,
    var stereoEnabled: Boolean = true,
    var handTrackingEnabled: Boolean = true,
    var cameraResolution: CameraResolution = CameraResolution.MEDIUM,
    var menuClickGesture: MenuClickGesture = MenuClickGesture.CLOSE_AND_OPEN_QUICK,
    var graphicsQuality: GraphicsQuality = GraphicsQuality.MEDIUM,
    var resolutionScale: Float = 1.0f,
    var ipdMeters: Float = 0.064f,
    var fovDeg: Float = 75f,
    var detailLevel: Int = 1
) {
    fun resetToDefaults() {
        selectedMap = GameMap.RING
        stereoEnabled = true
        handTrackingEnabled = true
        cameraResolution = CameraResolution.MEDIUM
        menuClickGesture = MenuClickGesture.CLOSE_AND_OPEN_QUICK
        graphicsQuality = GraphicsQuality.MEDIUM
        resolutionScale = 1.0f
        ipdMeters = 0.064f
        fovDeg = 75f
        detailLevel = 1
    }
}
