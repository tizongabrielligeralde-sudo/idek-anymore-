package com.example.vrboxing

import android.os.SystemClock

enum class MenuAction {
    NONE,
    RESUME,
    TOGGLE_STEREO,
    TOGGLE_HAND_TRACKING,
    CYCLE_GRAPHICS,
    CYCLE_RESOLUTION,
    RESET_MATCH
}

data class MenuButtonSpec(
    val id: Int,
    val label: String,
    val centerX: Float, // Normalized [-0.65..+0.65] in menu local space
    val centerY: Float, // Normalized [-0.55..+0.55] in menu local space
    val width: Float,
    val height: Float,
    val action: MenuAction
)

class MenuController {
    var isMenuOpen = false
        private set

    // Normalized pointer coordinates [-1..1] for X and Y across the menu plane
    var pointerX = 0f
        private set
    var pointerY = 0f
        private set
    var isHandClosed = false
        private set
    var hoveredButtonIndex = -1
        private set
    var pressedButtonIndex = -1
        private set

    // Gesture state for "close hand and open quick" click
    private var handWasClosed = false
    private var closedTimestampMs = 0L
    private val maxClenchToOpenWindowMs = 450L
    private val clickCooldownMs = 300L
    private var lastClickTimeMs = 0L

    val buttons: List<MenuButtonSpec> = listOf(
        MenuButtonSpec(0, "RESUME", 0f, 0.42f, 0.72f, 0.14f, MenuAction.RESUME),
        MenuButtonSpec(1, "STEREO VR", 0f, 0.21f, 0.72f, 0.14f, MenuAction.TOGGLE_STEREO),
        MenuButtonSpec(2, "HAND TRACK", 0f, 0.00f, 0.72f, 0.14f, MenuAction.TOGGLE_HAND_TRACKING),
        MenuButtonSpec(3, "GRAPHICS", 0f, -0.21f, 0.72f, 0.14f, MenuAction.CYCLE_GRAPHICS),
        MenuButtonSpec(4, "RESOLUTION", 0f, -0.42f, 0.72f, 0.14f, MenuAction.CYCLE_RESOLUTION),
        MenuButtonSpec(5, "RESET MATCH", 0f, -0.63f, 0.72f, 0.14f, MenuAction.RESET_MATCH)
    )

    fun toggleMenu() {
        isMenuOpen = !isMenuOpen
        pressedButtonIndex = -1
        handWasClosed = false
    }

    fun setMenuOpen(open: Boolean) {
        isMenuOpen = open
        pressedButtonIndex = -1
        handWasClosed = false
    }

    /**
     * Updates pointer position in normalized menu coordinates [-1..1] and checks
     * close-then-quick-open hand state to click the hovered button.
     */
    fun updateHandInput(
        normX: Float,
        normY: Float,
        closed: Boolean,
        nowMs: Long = SystemClock.uptimeMillis()
    ): MenuAction {
        pointerX = normX.coerceIn(-1f, 1f)
        pointerY = normY.coerceIn(-1f, 1f)
        isHandClosed = closed

        hoveredButtonIndex = findButtonAt(pointerX, pointerY)

        if (!isMenuOpen) {
            handWasClosed = closed
            pressedButtonIndex = -1
            return MenuAction.NONE
        }

        // Visual press feedback while hand is closed over a button
        pressedButtonIndex = if (closed && hoveredButtonIndex != -1) hoveredButtonIndex else -1

        if (closed && !handWasClosed) {
            handWasClosed = true
            closedTimestampMs = nowMs
        } else if (!closed && handWasClosed) {
            val openDuration = nowMs - closedTimestampMs
            handWasClosed = false
            pressedButtonIndex = -1

            if (openDuration <= maxClenchToOpenWindowMs &&
                (nowMs - lastClickTimeMs) > clickCooldownMs &&
                hoveredButtonIndex != -1
            ) {
                lastClickTimeMs = nowMs
                return buttons[hoveredButtonIndex].action
            }
        }

        return MenuAction.NONE
    }

    /**
     * Allows direct 2D touch/tap on screen when menu is open.
     */
    fun handleScreenTap(normX: Float, normY: Float): MenuAction {
        if (!isMenuOpen) return MenuAction.NONE
        pointerX = normX.coerceIn(-1f, 1f)
        pointerY = normY.coerceIn(-1f, 1f)
        val idx = findButtonAt(pointerX, pointerY)
        hoveredButtonIndex = idx
        return if (idx != -1) buttons[idx].action else MenuAction.NONE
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
}
