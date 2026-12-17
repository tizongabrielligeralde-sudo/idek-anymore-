package com.example.vrboxing

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class PunchSide { NONE, LEFT, RIGHT }
enum class OpponentState { IDLE, WINDUP, STRIKE, STAGGERED, KNOCKED_OUT }

class BoxingEngine {
    // Player state
    var playerHp = 100f
        private set
    var playerStamina = 100f
        private set
    var headRollDeg = 0f
        private set
    var score = 0
        private set

    // Player glove punch animations (0.0 = guard, 1.0 = full extension)
    var leftGloveExtend = 0f
        private set
    var rightGloveExtend = 0f
        private set
    private var activePunch = PunchSide.NONE
    private var punchTimer = 0f
    private val punchDuration = 0.24f
    private var punchHitRegistered = false

    // Opponent state
    var opponentHp = 100f
        private set
    var opponentX = 0f
        private set
    var opponentZ = -2.6f
        private set
    var opponentState = OpponentState.IDLE
        private set
    var telegraphGlove = PunchSide.NONE
        private set

    private var stateTimer = 1.2f
    private var hitstopTimer = 0f
    private var strikeHitChecked = false

    fun throwPunch(side: PunchSide) {
        if (opponentState == OpponentState.KNOCKED_OUT) return
        if (activePunch != PunchSide.NONE) return
        if (playerStamina < 12f) return

        playerStamina = max(0f, playerStamina - 12f)
        activePunch = side
        punchTimer = 0f
        punchHitRegistered = false
    }

    fun resetMatch() {
        playerHp = 100f
        playerStamina = 100f
        opponentHp = 100f
        opponentX = 0f
        opponentZ = -2.6f
        opponentState = OpponentState.IDLE
        telegraphGlove = PunchSide.NONE
        activePunch = PunchSide.NONE
        punchTimer = 0f
        hitstopTimer = 0f
        stateTimer = 1.0f
        score = 0
    }

    fun update(rawDt: Float, rollDegrees: Float) {
        headRollDeg = rollDegrees

        // Brief hitstop freeze for crunchy punch impact
        if (hitstopTimer > 0f) {
            hitstopTimer = max(0f, hitstopTimer - rawDt)
            return
        }

        val dt = min(rawDt, 0.05f)
        playerStamina = min(100f, playerStamina + dt * 18f)

        // Smoothly pull opponent back toward center of the ring
        opponentX += (0f - opponentX) * min(1f, dt * 4.5f)
        opponentZ += (-2.6f - opponentZ) * min(1f, dt * 4.0f)

        updatePlayerPunch(dt)
        updateOpponentAI(dt)
    }

    private fun updatePlayerPunch(dt: Float) {
        if (activePunch == PunchSide.NONE) {
            leftGloveExtend = max(0f, leftGloveExtend - dt * 6f)
            rightGloveExtend = max(0f, rightGloveExtend - dt * 6f)
            return
        }

        punchTimer += dt
        val progress = min(1f, punchTimer / punchDuration)
        // Out-and-back triangle curve
        val extension = if (progress < 0.5f) progress * 2f else (1f - progress) * 2f

        if (activePunch == PunchSide.LEFT) {
            leftGloveExtend = extension
            rightGloveExtend = max(0f, rightGloveExtend - dt * 6f)
        } else {
            rightGloveExtend = extension
            leftGloveExtend = max(0f, leftGloveExtend - dt * 6f)
        }

        // Check hit near full reach
        if (!punchHitRegistered && progress >= 0.42f && progress <= 0.65f) {
            punchHitRegistered = true
            val gloveLateralOffset = if (activePunch == PunchSide.LEFT) -0.28f else 0.28f
            val canLand = opponentState != OpponentState.KNOCKED_OUT &&
                abs(gloveLateralOffset - opponentX) < 0.78f

            if (canLand) {
                val counterBonus = if (opponentState == OpponentState.WINDUP || opponentState == OpponentState.STAGGERED) 1.5f else 1.0f
                val damage = 12f * counterBonus
                opponentHp = max(0f, opponentHp - damage)
                score += if (counterBonus > 1f) 250 else 100

                // Knockback & hitstop
                opponentX += if (activePunch == PunchSide.LEFT) -0.22f else 0.22f
                opponentZ = min(-2.1f, opponentZ - 0.22f)
                hitstopTimer = 0.045f

                if (opponentHp <= 0f) {
                    opponentState = OpponentState.KNOCKED_OUT
                    telegraphGlove = PunchSide.NONE
                    score += 1000
                } else {
                    opponentState = OpponentState.STAGGERED
                    telegraphGlove = PunchSide.NONE
                    stateTimer = 0.45f
                }
            }
        }

        if (progress >= 1f) {
            activePunch = PunchSide.NONE
            leftGloveExtend = 0f
            rightGloveExtend = 0f
        }
    }

    private fun updateOpponentAI(dt: Float) {
        if (opponentState == OpponentState.KNOCKED_OUT) return

        stateTimer -= dt
        when (opponentState) {
            OpponentState.IDLE -> {
                opponentX += kotlin.math.sin(score.toDouble() + stateTimer * 3.0).toFloat() * dt * 0.25f
                if (stateTimer <= 0f) {
                    opponentState = OpponentState.WINDUP
                    telegraphGlove = if (score % 2 == 0) PunchSide.RIGHT else PunchSide.LEFT
                    strikeHitChecked = false
                    stateTimer = 0.65f // Telegraph window so player can slip
                }
            }

            OpponentState.WINDUP -> {
                if (stateTimer <= 0f) {
                    opponentState = OpponentState.STRIKE
                    stateTimer = 0.22f
                }
            }

            OpponentState.STRIKE -> {
                if (!strikeHitChecked) {
                    strikeHitChecked = true
                    // Slipping head left/right dodges telegraphed strikes
                    val dodgedLeft = telegraphGlove == PunchSide.RIGHT && headRollDeg > 14f
                    val dodgedRight = telegraphGlove == PunchSide.LEFT && headRollDeg < -14f
                    if (!dodgedLeft && !dodgedRight) {
                        playerHp = max(0f, playerHp - 15f)
                        hitstopTimer = 0.05f
                    }
                }
                if (stateTimer <= 0f) {
                    opponentState = OpponentState.IDLE
                    telegraphGlove = PunchSide.NONE
                    stateTimer = 1.0f
                }
            }

            OpponentState.STAGGERED -> {
                if (stateTimer <= 0f) {
                    opponentState = OpponentState.IDLE
                    stateTimer = 0.85f
                }
            }

            OpponentState.KNOCKED_OUT -> Unit
        }
    }
}
