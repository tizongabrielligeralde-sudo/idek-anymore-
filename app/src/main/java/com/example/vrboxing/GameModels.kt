package com.example.vrboxing

enum class PunchSide {
    LEFT,
    RIGHT
}

enum class GameMap(val displayName: String) {
    ARENA("Championship Arena"),
    GYM("Sparring Gym"),
    NIGHT_RING("Neon Night Ring")
}

enum class CameraResolution(val width: Int, val height: Int, val label: String) {
    LOW(640, 480, "480p"),
    MEDIUM(1280, 720, "720p"),
    HIGH(1920, 1080, "1080p")
}

enum class MenuClickGesture(val label: String) {
    PINCH("Pinch"),
    FIST("Fist"),
    POINT("Point")
}

enum class GraphicsQuality(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

data class GameSettings(
    var map: GameMap = GameMap.ARENA,
    var cameraResolution: CameraResolution = CameraResolution.MEDIUM,
    var menuClickGesture: MenuClickGesture = MenuClickGesture.PINCH,
    var graphicsQuality: GraphicsQuality = GraphicsQuality.MEDIUM
)
