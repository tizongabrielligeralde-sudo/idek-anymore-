package com.example.vrboxing

import kotlin.math.sin

class BoxingEngine(
    var settings: GameSettings = GameSettings()
) {
    var playerHp: Float = 100f
        private set
    var opponentHp: Float = 100f
        private set

    var opponentX: Float = 0f
        private set
    var opponentZ: Float = -2.2f
        private set
    var opponentState: OpponentState = OpponentState.IDLE
        private set
    var telegraphGlove: PunchSide = PunchSide.LEFT
        private set

    var leftGloveExtend: Float = 0f
        private set
    var rightGloveExtend: Float = 0f
        private set

    var isPaused: Boolean = false
    var isMenuOpen: Boolean = true

    private var elapsed: Float = 0f
    private var stateTimer: Float = 0f

    fun update(deltaTime: Float, headYaw: Float = 0f) {
        if (isPaused || isMenuOpen) return
        elapsed += deltaTime
        stateTimer += deltaTime

        // Decay glove extensions back to guard position
        leftGloveExtend = (leftGloveExtend - deltaTime * 4f).coerceAtLeast(0f)
        rightGloveExtend = (rightGloveExtend - deltaTime * 4f).coerceAtLeast(0f)

        // Subtle lateral weave
        opponentX = sin(elapsed * 1.4f) * 0.45f

        when (opponentState) {
            OpponentState.IDLE -> {
                if (stateTimer > 2.2f) {
                    telegraphGlove = if (Math.random() < 0.5) PunchSide.LEFT else PunchSide.RIGHT
                    opponentState = OpponentState.TELEGRAPH
                    stateTimer = 0f
                }
            }
            OpponentState.TELEGRAPH -> {
                if (stateTimer > 0.7f) {
                    opponentState = OpponentState.ATTACK
                    stateTimer = 0f
                    applyBotDamage(8f)
                }
            }
            OpponentState.ATTACK -> {
                if (stateTimer > 0.35f) {
                    opponentState = OpponentState.IDLE
                    stateTimer = 0f
                }
            }
            OpponentState.STUNNED -> {
                if (stateTimer > 0.6f) {
                    opponentState = OpponentState.IDLE
                    stateTimer = 0f
                }
            }
            OpponentState.GUARD -> {
                if (stateTimer > 1.0f) {
                    opponentState = OpponentState.IDLE
                    stateTimer = 0f
                }
            }
        }
    }

    fun throwPunch(side: PunchSide, power: Float = 1.0f) {
        if (side == PunchSide.LEFT) {
            leftGloveExtend = 1.0f
        } else {
            rightGloveExtend = 1.0f
        }
        if (isPaused || isMenuOpen) return

        val damage = (power * 10f).coerceIn(2f, 25f)
        opponentHp = (opponentHp - damage).coerceAtLeast(0f)
        opponentState = OpponentState.STUNNED
        stateTimer = 0f
    }

    fun onPunch(side: PunchSide, velocity: Float) {
        throwPunch(side, velocity)
    }

    fun onMenuGesture(gesture: MenuClickGesture) {
        if (gesture == settings.menuClickGesture) {
            isMenuOpen = !isMenuOpen
        }
    }

    fun applyBotDamage(amount: Float) {
        if (isPaused || isMenuOpen) return
        playerHp = (playerHp - amount).coerceAtLeast(0f)
    }

    fun resetMatch() {
        playerHp = 100f
        opponentHp = 100f
        opponentX = 0f
        opponentZ = -2.2f
        opponentState = OpponentState.IDLE
        leftGloveExtend = 0f
        rightGloveExtend = 0f
        stateTimer = 0f
        isPaused = false
    }
}
