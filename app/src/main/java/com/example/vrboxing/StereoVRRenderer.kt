package com.example.vrboxing

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class StereoVRRenderer(
    private val engine: BoxingEngine,
    private val menuController: MenuController,
    private val headMatrixProvider: () -> FloatArray,
    private val rollDegreesProvider: () -> Float,
    private val settingsProvider: () -> GameSettings
) : GLSurfaceView.Renderer {

    private var program = 0
    private var positionHandle = 0
    private var mvpMatrixHandle = 0
    private var colorHandle = 0
    private var halftoneHandle = 0

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var lastFrameNs = System.nanoTime()

    private val viewMatrix = FloatArray(16)
    private val eyeProjMatrix = FloatArray(16)
    private val eyeViewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val tempMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private val cubeCoords = floatArrayOf(
        // Front (+Z)
        -0.5f, -0.5f,  0.5f,   0.5f, -0.5f,  0.5f,   0.5f,  0.5f,  0.5f,
        -0.5f, -0.5f,  0.5f,   0.5f,  0.5f,  0.5f,  -0.5f,  0.5f,  0.5f,
        // Back (-Z)
         0.5f, -0.5f, -0.5f,  -0.5f, -0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,
         0.5f, -0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,   0.5f,  0.5f, -0.5f,
        // Left (-X)
        -0.5f, -0.5f, -0.5f,  -0.5f, -0.5f,  0.5f,  -0.5f,  0.5f,  0.5f,
        -0.5f, -0.5f, -0.5f,  -0.5f,  0.5f,  0.5f,  -0.5f,  0.5f, -0.5f,
        // Right (+X)
         0.5f, -0.5f,  0.5f,   0.5f, -0.5f, -0.5f,   0.5f,  0.5f, -0.5f,
         0.5f, -0.5f,  0.5f,   0.5f,  0.5f, -0.5f,   0.5f,  0.5f,  0.5f,
        // Top (+Y)
        -0.5f,  0.5f,  0.5f,   0.5f,  0.5f,  0.5f,   0.5f,  0.5f, -0.5f,
        -0.5f,  0.5f,  0.5f,   0.5f,  0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,
        // Bottom (-Y)
        -0.5f, -0.5f, -0.5f,   0.5f, -0.5f, -0.5f,   0.5f, -0.5f,  0.5f,
        -0.5f, -0.5f, -0.5f,   0.5f, -0.5f,  0.5f,  -0.5f, -0.5f,  0.5f
    )

    private val cubeBuffer: FloatBuffer = ByteBuffer.allocateDirect(cubeCoords.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(cubeCoords)
            position(0)
        }

    private val vertexShaderCode = """
        uniform mat4 uMVPMatrix;
        attribute vec4 vPosition;
        varying vec2 vScreenCoord;
        void main() {
            vec4 clipPos = uMVPMatrix * vPosition;
            vScreenCoord = clipPos.xy / max(clipPos.w, 0.0001);
            gl_Position = clipPos;
        }
    """.trimIndent()

    private val fragmentShaderCode = """
        precision mediump float;
        uniform vec4 vColor;
        uniform float uHalftoneStrength;
        varying vec2 vScreenCoord;
        void main() {
            vec3 baseRgb = vColor.rgb;
            if (uHalftoneStrength > 0.01) {
                vec2 grid = fract(vScreenCoord * 28.0) - 0.5;
                float dist = length(grid);
                float dotMask = smoothstep(0.34, 0.16, dist);
                vec3 darkDot = baseRgb * 0.42;
                baseRgb = mix(baseRgb, darkDot, dotMask * uHalftoneStrength);
            }
            gl_FragColor = vec4(baseRgb, vColor.a);
        }
    """.trimIndent()

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.04f, 0.05f, 0.09f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexShaderCode)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentShaderCode)

        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vShader)
            GLES20.glAttachShader(it, fShader)
            GLES20.glLinkProgram(it)
        }

        positionHandle = GLES20.glGetAttribLocation(program, "vPosition")
        mvpMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        colorHandle = GLES20.glGetUniformLocation(program, "vColor")
        halftoneHandle = GLES20.glGetUniformLocation(program, "uHalftoneStrength")
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        surfaceWidth = maxOf(1, width)
        surfaceHeight = maxOf(1, height)
    }

    override fun onDrawFrame(unused: GL10?) {
        val now = System.nanoTime()
        val dt = (now - lastFrameNs) / 1_000_000_000f
        lastFrameNs = now

        val settings = settingsProvider()
        if (!menuController.isMenuOpen) {
            engine.update(dt, rollDegreesProvider())
        }

        val quality = settings.graphicsQuality
        if (menuController.isMenuOpen) {
            GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)
        } else {
            when (settings.selectedMap) {
                GameMap.RING -> GLES20.glClearColor(0.04f, 0.05f, 0.09f, 1.0f)
                GameMap.STREET_ALLEY -> GLES20.glClearColor(0.07f, 0.08f, 0.12f, 1.0f)
                GameMap.BAR -> GLES20.glClearColor(0.11f, 0.05f, 0.04f, 1.0f)
            }
        }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(program)

        val headRot = headMatrixProvider()
        val ipdHalf = quality.ipdMeters * 0.5f

        if (settings.stereoEnabled) {
            val eyeWidth = surfaceWidth / 2
            val aspect = eyeWidth.toFloat() / surfaceHeight.toFloat()
            Matrix.perspectiveM(eyeProjMatrix, 0, quality.fovDeg, aspect, 0.1f, 40f)

            GLES20.glViewport(0, 0, eyeWidth, surfaceHeight)
            renderEye(-ipdHalf, headRot, quality.detailLevel, settings)

            GLES20.glViewport(eyeWidth, 0, eyeWidth, surfaceHeight)
            renderEye(+ipdHalf, headRot, quality.detailLevel, settings)
        } else {
            val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
            Matrix.perspectiveM(eyeProjMatrix, 0, quality.fovDeg, aspect, 0.1f, 40f)
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            renderEye(0f, headRot, quality.detailLevel, settings)
        }
    }

    private fun renderEye(eyeOffsetX: Float, headRot: FloatArray, detailLevel: Int, settings: GameSettings) {
        Matrix.setIdentityM(viewMatrix, 0)
        Matrix.translateM(viewMatrix, 0, -eyeOffsetX, -1.52f, 0f)
        Matrix.multiplyMM(eyeViewMatrix, 0, headRot, 0, viewMatrix, 0)
        Matrix.multiplyMM(vpMatrix, 0, eyeProjMatrix, 0, eyeViewMatrix, 0)

        if (menuController.isMenuOpen) {
            draw3DMenu(settings)
            drawTouchPointer()
            return
        }

        drawMapEnvironment(settings.selectedMap, detailLevel)
        drawOpponent()
        drawPlayerGloves()
        drawTouchPointer()
    }

    private fun drawMapEnvironment(map: GameMap, detailLevel: Int) {
        when (map) {
            GameMap.RING -> drawRingMap(detailLevel)
            GameMap.STREET_ALLEY -> drawStreetAlleyMap(detailLevel)
            GameMap.BAR -> drawBarMap(detailLevel)
        }
    }

    private fun drawRingMap(detailLevel: Int) {
        if (detailLevel >= 2) {
            drawBox(0f, 6.0f, -4.0f, 6.0f, 4.0f, 0.1f, floatArrayOf(0.12f, 0.16f, 0.24f, 0.18f), 0f)
        }

        val canvasColor = floatArrayOf(0.14f, 0.19f, 0.26f, 1f)
        val apronColor = floatArrayOf(0.09f, 0.12f, 0.18f, 1f)
        drawBox(0f, -0.05f, -2.5f, 5.8f, 0.15f, 5.8f, apronColor, 0f)
        drawBox(0f, 0.04f, -2.5f, 5.2f, 0.08f, 5.2f, canvasColor, 0f)

        val rx = 2.45f
        val rz = 0.05f
        val postHeight = 1.35f

        val redCorner = floatArrayOf(0.85f, 0.20f, 0.20f, 1f)
        val whiteCorner = floatArrayOf(0.88f, 0.88f, 0.90f, 1f)
        val blueCorner = floatArrayOf(0.20f, 0.45f, 0.82f, 1f)

        drawBox(-rx, postHeight * 0.5f, -5.0f + rz, 0.16f, postHeight, 0.16f, redCorner, 0f)
        drawBox( rx, postHeight * 0.5f, -5.0f + rz, 0.16f, postHeight, 0.16f, whiteCorner, 0f)
        drawBox(-rx, postHeight * 0.5f,  0.0f - rz, 0.16f, postHeight, 0.16f, blueCorner, 0f)
        drawBox( rx, postHeight * 0.5f,  0.0f - rz, 0.16f, postHeight, 0.16f, blueCorner, 0f)

        val ropeHeights = floatArrayOf(0.38f, 0.68f, 0.98f, 1.28f)
        val ropeRed = floatArrayOf(0.82f, 0.18f, 0.18f, 1f)
        val ropeWhite = floatArrayOf(0.92f, 0.92f, 0.95f, 1f)
        val ropeBlue = floatArrayOf(0.18f, 0.42f, 0.82f, 1f)

        for ((idx, h) in ropeHeights.withIndex()) {
            val rColor = when (idx % 3) {
                0 -> ropeRed
                1 -> ropeWhite
                else -> ropeBlue
            }
            drawBox(0f, h, -5.0f + rz, 4.8f, 0.035f, 0.035f, rColor, 0f)
            drawBox(0f, h, 0.0f - rz, 4.8f, 0.035f, 0.035f, rColor, 0f)
            drawBox(-rx, h, -2.5f, 0.035f, 0.035f, 5.0f, rColor, 0f)
            drawBox(rx, h, -2.5f, 0.035f, 0.035f, 5.0f, rColor, 0f)
        }

        if (detailLevel >= 2) {
            drawBox(-rx, postHeight * 0.52f, -5.0f + rz + 0.08f, 0.18f, 1.15f, 0.18f, redCorner, 0f)
            drawBox( rx, postHeight * 0.52f, -5.0f + rz + 0.08f, 0.18f, 1.15f, 0.18f, whiteCorner, 0f)
            drawBox(-rx, postHeight * 0.52f,  0.0f - rz - 0.08f, 0.18f, 1.15f, 0.18f, blueCorner, 0f)
            drawBox( rx, postHeight * 0.52f,  0.0f - rz - 0.08f, 0.18f, 1.15f, 0.18f, blueCorner, 0f)
        }
    }

    private fun drawStreetAlleyMap(detailLevel: Int) {
        // Asphalt street & alley walls
        drawBox(0f, 0f, -3.5f, 6.2f, 0.12f, 8.0f, floatArrayOf(0.15f, 0.16f, 0.20f, 1f), 0f)
        drawBox(-2.6f, 1.6f, -3.5f, 0.25f, 3.2f, 8.0f, floatArrayOf(0.28f, 0.24f, 0.22f, 1f), 0f)
        drawBox( 2.6f, 1.6f, -3.5f, 0.25f, 3.2f, 8.0f, floatArrayOf(0.25f, 0.23f, 0.25f, 1f), 0f)
        drawBox(0f, 1.6f, -7.2f, 5.4f, 3.2f, 0.25f, floatArrayOf(0.22f, 0.20f, 0.23f, 1f), 0f)

        // Alleyway dumpsters / crates
        drawBox(-1.9f, 0.45f, -4.6f, 0.95f, 0.9f, 1.2f, floatArrayOf(0.18f, 0.44f, 0.28f, 1f), 0f)
        if (detailLevel >= 2) {
            drawBox(1.9f, 0.35f, -4.2f, 0.7f, 0.7f, 0.7f, floatArrayOf(0.55f, 0.38f, 0.20f, 1f), 0f)
            // Neon sign bar on alley wall
            drawBox(1.8f, 2.1f, -5.8f, 0.12f, 0.25f, 1.4f, floatArrayOf(0.95f, 0.22f, 0.58f, 1f), 0f)
        }
    }

    private fun drawBarMap(detailLevel: Int) {
        // Hardwood bar floor & walls
        drawBox(0f, 0f, -3.5f, 6.4f, 0.12f, 8.0f, floatArrayOf(0.24f, 0.14f, 0.09f, 1f), 0f)
        drawBox(0f, 1.7f, -7.0f, 6.4f, 3.4f, 0.25f, floatArrayOf(0.20f, 0.11f, 0.08f, 1f), 0f)
        drawBox(-3.0f, 1.7f, -3.5f, 0.25f, 3.4f, 8.0f, floatArrayOf(0.18f, 0.10f, 0.07f, 1f), 0f)
        drawBox( 3.0f, 1.7f, -3.5f, 0.25f, 3.4f, 8.0f, floatArrayOf(0.18f, 0.10f, 0.07f, 1f), 0f)

        // Back bar counter & stools
        drawBox(0f, 0.55f, -5.8f, 4.6f, 1.1f, 0.65f, floatArrayOf(0.42f, 0.22f, 0.12f, 1f), 0f)
        drawBox(-1.4f, 0.45f, -4.4f, 0.42f, 0.9f, 0.42f, floatArrayOf(0.65f, 0.16f, 0.16f, 1f), 0f)
        drawBox( 1.4f, 0.45f, -4.4f, 0.42f, 0.9f, 0.42f, floatArrayOf(0.65f, 0.16f, 0.16f, 1f), 0f)

        if (detailLevel >= 2) {
            // Bottles / warm amber accent strips
            drawBox(-0.6f, 1.35f, -6.7f, 0.18f, 0.45f, 0.18f, floatArrayOf(0.22f, 0.65f, 0.35f, 1f), 0f)
            drawBox( 0.6f, 1.35f, -6.7f, 0.18f, 0.45f, 0.18f, floatArrayOf(0.85f, 0.48f, 0.16f, 1f), 0f)
        }
    }

    private fun draw3DMenu(settings: GameSettings) {
        val menuZ = -1.65f
        val menuY = 1.52f
        drawBox(0f, menuY, menuZ, 2.4f, 1.78f, 0.04f, floatArrayOf(0.0f, 0.0f, 0.0f, 1.0f), 0f)
        drawBox(0f, menuY + 0.90f, menuZ + 0.02f, 2.44f, 0.03f, 0.04f, floatArrayOf(0.85f, 0.2f, 0.25f, 1.0f), 0f)
        drawBox(0f, menuY - 0.90f, menuZ + 0.02f, 2.44f, 0.03f, 0.04f, floatArrayOf(0.85f, 0.2f, 0.25f, 1.0f), 0f)

        for (i in menuController.buttons.indices) {
            val b = menuController.buttons[i]
            val isHovered = i == menuController.hoveredButtonIndex
            val isPressed = i == menuController.pressedButtonIndex

            val bx = b.centerX * 0.9f
            val by = menuY + (b.centerY * 0.78f)
            val pressDepth = if (isPressed) -0.05f else if (isHovered) 0.025f else 0f
            val bz = menuZ + 0.08f + pressDepth

            val btnColor = when (b.action) {
                MenuAction.RESUME -> floatArrayOf(0.20f, 0.72f, 0.36f, 1.0f)
                MenuAction.CYCLE_MAP -> when (settings.selectedMap) {
                    GameMap.RING -> floatArrayOf(0.22f, 0.52f, 0.92f, 1.0f)
                    GameMap.STREET_ALLEY -> floatArrayOf(0.86f, 0.28f, 0.56f, 1.0f)
                    GameMap.BAR -> floatArrayOf(0.85f, 0.48f, 0.16f, 1.0f)
                }
                MenuAction.TOGGLE_STEREO -> if (settings.stereoEnabled) floatArrayOf(0.22f, 0.52f, 0.92f, 1.0f) else floatArrayOf(0.35f, 0.38f, 0.45f, 1.0f)
                MenuAction.TOGGLE_HAND_TRACKING -> if (settings.handTrackingEnabled) floatArrayOf(0.88f, 0.52f, 0.16f, 1.0f) else floatArrayOf(0.35f, 0.38f, 0.45f, 1.0f)
                MenuAction.CYCLE_CAMERA_RESOLUTION -> floatArrayOf(0.25f, 0.65f, 0.52f, 1.0f)
                MenuAction.CYCLE_CLICK_GESTURE -> floatArrayOf(0.75f, 0.62f, 0.18f, 1.0f)
                MenuAction.CYCLE_GRAPHICS -> floatArrayOf(0.58f, 0.28f, 0.86f, 1.0f)
                MenuAction.CYCLE_RESOLUTION -> floatArrayOf(0.16f, 0.68f, 0.78f, 1.0f)
                MenuAction.RESET_MATCH -> floatArrayOf(0.88f, 0.20f, 0.24f, 1.0f)
                MenuAction.NONE -> floatArrayOf(0.4f, 0.4f, 0.4f, 1.0f)
            }

            val halftoneStrength = if (isPressed) 0.85f else if (isHovered) 0.65f else 0.48f
            drawBox(bx, by, bz, b.width * 0.95f, b.height * 0.76f, 0.07f, btnColor, halftoneStrength)
        }
    }

    private fun drawTouchPointer() {
        val px = menuController.pointerX * 0.9f
        val py = 1.52f + (menuController.pointerY * 0.78f)
        val pz = -1.48f
        val pointerSize = if (menuController.isGestureActive) 0.055f else 0.08f
        val pointerColor = if (menuController.isGestureActive) {
            floatArrayOf(1.0f, 0.85f, 0.15f, 1.0f)
        } else {
            floatArrayOf(1.0f, 1.0f, 1.0f, 1.0f)
        }
        drawBox(px, py, pz, pointerSize, pointerSize, pointerSize * 0.6f, pointerColor, 0f)
    }

    private fun drawOpponent() {
        val ox = engine.opponentX
        val oz = engine.opponentZ
        val koDrop = if (engine.opponentState == OpponentState.KNOCKED_OUT) -0.75f else 0f
        val bodyColor = when (engine.opponentState) {
            OpponentState.STAGGERED -> floatArrayOf(0.95f, 0.75f, 0.2f, 1f)
            OpponentState.KNOCKED_OUT -> floatArrayOf(0.45f, 0.45f, 0.5f, 1f)
            else -> floatArrayOf(0.32f, 0.48f, 0.78f, 1f)
        }

        drawBox(ox, 1.25f + koDrop, oz, 0.68f, 0.75f, 0.36f, bodyColor, 0f)
        drawBox(ox, 1.82f + koDrop, oz, 0.38f, 0.38f, 0.38f, floatArrayOf(0.88f, 0.67f, 0.52f, 1f), 0f)
        drawBox(ox, 0.82f + koDrop, oz, 0.65f, 0.30f, 0.35f, floatArrayOf(0.18f, 0.38f, 0.72f, 1f), 0f)

        val leftAlert = engine.opponentState == OpponentState.WINDUP && engine.telegraphGlove == PunchSide.LEFT
        val rightAlert = engine.opponentState == OpponentState.WINDUP && engine.telegraphGlove == PunchSide.RIGHT
        val leftReach = if (engine.opponentState == OpponentState.STRIKE && engine.telegraphGlove == PunchSide.LEFT) 0.7f else 0f
        val rightReach = if (engine.opponentState == OpponentState.STRIKE && engine.telegraphGlove == PunchSide.RIGHT) 0.7f else 0f

        drawPlayerFist(
            x = ox - 0.46f,
            y = 1.42f + koDrop,
            z = oz + 0.35f + leftReach,
            scale = 0.26f,
            color = if (leftAlert) floatArrayOf(1f, 0.15f, 0.15f, 1f) else floatArrayOf(0.85f, 0.2f, 0.2f, 1f),
            isRight = false
        )
        drawPlayerFist(
            x = ox + 0.46f,
            y = 1.42f + koDrop,
            z = oz + 0.35f + rightReach,
            scale = 0.26f,
            color = if (rightAlert) floatArrayOf(1f, 0.15f, 0.15f, 1f) else floatArrayOf(0.85f, 0.2f, 0.2f, 1f),
            isRight = true
        )

        val hpRatio = (engine.opponentHp / 100f).coerceIn(0f, 1f)
        drawBox(ox, 2.25f + koDrop, oz, 0.9f, 0.09f, 0.05f, floatArrayOf(0.2f, 0.2f, 0.25f, 1f), 0f)
        if (hpRatio > 0f) {
            drawBox(
                ox - (0.9f * (1f - hpRatio)) * 0.5f,
                2.25f + koDrop,
                oz + 0.02f,
                0.9f * hpRatio,
                0.09f,
                0.05f,
                floatArrayOf(0.2f, 0.88f, 0.38f, 1f),
                0f
            )
        }
    }

    private fun drawPlayerGloves() {
        val baseColorLeft = floatArrayOf(0.92f, 0.16f, 0.20f, 1f)
        val baseColorRight = floatArrayOf(0.98f, 0.22f, 0.24f, 1f)

        val lx = -0.32f
        val ly = 1.28f
        val lz = -0.52f - (engine.leftGloveExtend * 1.45f)
        drawPlayerFist(lx, ly, lz, scale = 0.23f, color = baseColorLeft, isRight = false)

        val rx = 0.32f
        val ry = 1.28f
        val rz = -0.52f - (engine.rightGloveExtend * 1.45f)
        drawPlayerFist(rx, ry, rz, scale = 0.23f, color = baseColorRight, isRight = true)
    }

    private fun drawPlayerFist(x: Float, y: Float, z: Float, scale: Float, color: FloatArray, isRight: Boolean) {
        val fistMatrix = FloatArray(16)
        Matrix.setIdentityM(fistMatrix, 0)
        Matrix.translateM(fistMatrix, 0, x, y, z)

        val rotAngle = if (isRight) -14f else 14f
        Matrix.rotateM(fistMatrix, 0, rotAngle, 0f, 1f, 0f)
        Matrix.rotateM(fistMatrix, 0, 10f, 1f, 0f, 0f)

        drawSubBox(fistMatrix, 0f, -scale * 0.7f, scale * 0.9f, scale * 0.65f, scale * 0.7f, scale * 1.1f, floatArrayOf(0.18f, 0.18f, 0.22f, 1f))
        drawSubBox(fistMatrix, 0f, -scale * 0.32f, scale * 0.45f, scale * 0.88f, scale * 0.42f, scale * 0.75f, floatArrayOf(0.14f, 0.15f, 0.18f, 1f))
        drawSubBox(fistMatrix, 0f, -scale * 0.15f, scale * 0.45f, scale * 0.92f, scale * 0.08f, scale * 0.78f, color)
        drawSubBox(fistMatrix, 0f, scale * 0.05f, -scale * 0.12f, scale * 1.05f, scale * 0.85f, scale * 1.25f, color)
        drawSubBox(fistMatrix, 0f, scale * 0.12f, -scale * 0.65f, scale * 0.96f, scale * 0.75f, scale * 0.45f, color)

        val thumbOffset = if (isRight) -scale * 0.52f else scale * 0.52f
        drawSubBox(fistMatrix, thumbOffset, -scale * 0.05f, -scale * 0.25f, scale * 0.38f, scale * 0.42f, scale * 0.65f, color)
        drawSubBox(fistMatrix, 0f, -scale * 0.22f, -scale * 0.15f, scale * 0.75f, scale * 0.22f, scale * 0.82f, floatArrayOf(0.12f, 0.12f, 0.15f, 1f))
    }

    private fun drawSubBox(
        parentMatrix: FloatArray,
        tx: Float,
        ty: Float,
        tz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        color: FloatArray
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, tx, ty, tz)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(tempMatrix, 0, parentMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, tempMatrix, 0)

        GLES20.glUniform1f(halftoneHandle, 0f)
        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniform4fv(colorHandle, 1, color, 0)

        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36)
        GLES20.glDisableVertexAttribArray(positionHandle)
    }

    private fun drawBox(
        x: Float,
        y: Float,
        z: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        color: FloatArray,
        halftoneStrength: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        GLES20.glUniform1f(halftoneHandle, halftoneStrength)
        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniform4fv(colorHandle, 1, color, 0)

        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36)
        GLES20.glDisableVertexAttribArray(positionHandle)
    }

    private fun compileShader(type: Int, shaderCode: String): Int {
        return GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, shaderCode)
            GLES20.glCompileShader(shader)
        }
    }
}
