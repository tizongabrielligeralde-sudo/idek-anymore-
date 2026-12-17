package com.example.vrboxing

import android.os.SystemClock
import kotlin.math.hypot

enum class MenuAction {
    NONE,
    RESUME,
    TOGGLE_STEREO,
    TOGGLE_HAND_TRACKING,
    CYCLE_GRAPHICS,
    CYCLE_RESOLUTION,
    CYCLE_CAMERA_RESOLUTION,
    CYCLE_CLICK_GESTURE,
    CYCLE_MAP,
    RESET_MATCH
}

data class MenuButtonSpec(
    val id: Int,
    val label: String,
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val action: MenuAction
)

class MenuController {
    var isMenuOpen = false
        private set

    var pointerX = 0f
        private set
    var pointerY = 0f
        private set
    var isGestureActive = false
        private set
    var hoveredButtonIndex = -1
        private set
    var pressedButtonIndex = -1
        private set

    // State for CLOSE_AND_OPEN_QUICK
    private var handWasClosed = false
    private var closedTimestampMs = 0L
    private val maxClenchToOpenWindowMs = 450L

    // State for PINCH_SNAP
    private var wasPinching = false

    // State for HOLD_STILL
    private var holdStartMs = 0L
    private var lastHoveredIdx = -1
    private var holdTriggeredForCurrentHover = false
    private val holdDurationMs = 650L

    private val clickCooldownMs = 300L
    private var lastClickTimeMs = 0L

    val buttons: List<MenuButtonSpec> = listOf(
        MenuButtonSpec(0, "RESUME", 0f, 0.56f, 0.78f, 0.11f, MenuAction.RESUME),
        MenuButtonSpec(1, "MAP", 0f, 0.40f, 0.78f, 0.11f, MenuAction.CYCLE_MAP),
        MenuButtonSpec(2, "STEREO VR", 0f, 0.24f, 0.78f, 0.11f, MenuAction.TOGGLE_STEREO),
        MenuButtonSpec(3, "HAND TRACK", 0f, 0.08f, 0.78f, 0.11f, MenuAction.TOGGLE_HAND_TRACKING),
        MenuButtonSpec(4, "CAM RES", 0f, -0.08f, 0.78f, 0.11f, MenuAction.CYCLE_CAMERA_RESOLUTION),
        MenuButtonSpec(5, "GESTURE", 0f, -0.24f, 0.78f, 0.11f, MenuAction.CYCLE_CLICK_GESTURE),
        MenuButtonSpec(6, "GRAPHICS", 0f, -0.40f, 0.78f, 0.11f, MenuAction.CYCLE_GRAPHICS),
        MenuButtonSpec(7, "RENDER RES", 0f, -0.56f, 0.78f, 0.11f, MenuAction.CYCLE_RESOLUTION),
        MenuButtonSpec(8, "RESET MATCH", 0f, -0.72f, 0.78f, 0.11f, MenuAction.RESET_MATCH)
    )

    fun toggleMenu() {
        isMenuOpen = !isMenuOpen
        resetGestureTracking()
    }

    fun setMenuOpen(open: Boolean) {
        isMenuOpen = open
        resetGestureTracking()
    }

    private fun resetGestureTracking() {
        pressedButtonIndex = -1
        handWasClosed = false
        wasPinching = false
        holdStartMs = 0L
        lastHoveredIdx = -1
        holdTriggeredForCurrentHover = false
    }

    fun updateHandGesture(
        normX: Float,
        normY: Float,
        handClosed: Boolean,
        pinchDistance: Float,
        gestureMode: MenuClickGesture,
        nowMs: Long = SystemClock.uptimeMillis()
    ): MenuAction {
        pointerX = normX.coerceIn(-1f, 1f)
        pointerY = normY.coerceIn(-1f, 1f)
        hoveredButtonIndex = findButtonAt(pointerX, pointerY)

        if (!isMenuOpen) {
            resetGestureTracking()
            isGestureActive = false
            return MenuAction.NONE
        }

        if (hoveredButtonIndex != lastHoveredIdx) {
            lastHoveredIdx = hoveredButtonIndex
            holdStartMs = nowMs
            holdTriggeredForCurrentHover = false
        }

        when (gestureMode) {
            MenuClickGesture.CLOSE_AND_OPEN_QUICK -> {
                isGestureActive = handClosed
                pressedButtonIndex = if (handClosed && hoveredButtonIndex != -1) hoveredButtonIndex else -1

                if (handClosed && !handWasClosed) {
                    handWasClosed = true
                    closedTimestampMs = nowMs
                } else if (!handClosed && handWasClosed) {
                    val elapsed = nowMs - closedTimestampMs
                    handWasClosed = false
                    pressedButtonIndex = -1
                    if (elapsed <= maxClenchToOpenWindowMs && canTriggerClick(nowMs) && hoveredButtonIndex != -1) {
                        lastClickTimeMs = nowMs
                        return buttons[hoveredButtonIndex].action
                    }
                }
            }

            MenuClickGesture.PINCH_SNAP -> {
                val isPinching = pinchDistance < 0.065f
                isGestureActive = isPinching
                pressedButtonIndex = if (isPinching && hoveredButtonIndex != -1) hoveredButtonIndex else -1

                if (wasPinching && !isPinching && canTriggerClick(nowMs) && hoveredButtonIndex != -1) {
                    wasPinching = false
                    pressedButtonIndex = -1
                    lastClickTimeMs = nowMs
                    return buttons[hoveredButtonIndex].action
                }
                wasPinching = isPinching
            }

            MenuClickGesture.HOLD_STILL -> {
                val hovering = hoveredButtonIndex != -1
                isGestureActive = hovering
                pressedButtonIndex = if (hovering) hoveredButtonIndex else -1
                if (hovering && !holdTriggeredForCurrentHover && (nowMs - holdStartMs) >= holdDurationMs && canTriggerClick(nowMs)) {
                    holdTriggeredForCurrentHover = true
                    lastClickTimeMs = nowMs
                    return buttons[hoveredButtonIndex].action
                }
            }
        }

        return MenuAction.NONE
    }

    fun updatePointerOnly(normX: Float, normY: Float) {
        pointerX = normX.coerceIn(-1f, 1f)
        pointerY = normY.coerceIn(-1f, 1f)
        hoveredButtonIndex = findButtonAt(pointerX, pointerY)
    }

    fun handleScreenTap(normX: Float, normY: Float): MenuAction {
        if (!isMenuOpen) return MenuAction.NONE
        updatePointerOnly(normX, normY)
        return if (hoveredButtonIndex != -1) buttons[hoveredButtonIndex].action else MenuAction.NONE
    }

    private fun canTriggerClick(nowMs: Long): Boolean {
        return (nowMs - lastClickTimeMs) > clickCooldownMs
    }

    private fun findButtonAt(x: Float, y: Float): Int {
        for (i in buttons.indices) {
            val b = buttons[i]
            val halfW = b.width * 0.5f
            val halfH = b.height * 0.5f
            if (x >= b.centerX - halfW && x <= b.centerX + halfW &&
                y >= b.centerY - halfH && y <= b.centerY + halfH
            ) {
                return i
            }
        }
        return -1
    }

    fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        return hypot((x1 - x2).toDouble(), (y1 - y2).toDouble()).toFloat()
    }
}
