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
    private val headMatrixProvider: () -> FloatArray,
    private val rollDegreesProvider: () -> Float,
    private val settingsProvider: () -> GameSettings
) : GLSurfaceView.Renderer {

    private var program = 0
    private var positionHandle = 0
    private var mvpMatrixHandle = 0
    private var colorHandle = 0

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var lastFrameNs = System.nanoTime()

    private val viewMatrix = FloatArray(16)
    private val eyeProjMatrix = FloatArray(16)
    private val eyeViewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Unit cube centered at origin (side length = 1.0, so [-0.5, 0.5])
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
        void main() {
            gl_Position = uMVPMatrix * vPosition;
        }
    """.trimIndent()

    private val fragmentShaderCode = """
        precision mediump float;
        uniform vec4 vColor;
        void main() {
            gl_FragColor = vColor;
        }
    """.trimIndent()

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.06f, 0.07f, 0.11f, 1.0f)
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
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        surfaceWidth = maxOf(1, width)
        surfaceHeight = maxOf(1, height)
    }

    override fun onDrawFrame(unused: GL10?) {
        val now = System.nanoTime()
        val dt = (now - lastFrameNs) / 1_000_000_000f
        lastFrameNs = now

        engine.update(dt, rollDegreesProvider())
        val settings = settingsProvider()
        val quality = settings.graphicsQuality

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(program)

        val headRot = headMatrixProvider()
        val ipdHalf = quality.ipdMeters * 0.5f

        if (settings.stereoEnabled) {
            val eyeWidth = surfaceWidth / 2
            val aspect = eyeWidth.toFloat() / surfaceHeight.toFloat()
            Matrix.perspectiveM(eyeProjMatrix, 0, quality.fovDeg, aspect, 0.1f, 40f)

            GLES20.glViewport(0, 0, eyeWidth, surfaceHeight)
            renderEye(-ipdHalf, headRot, quality.detailLevel)

            GLES20.glViewport(eyeWidth, 0, eyeWidth, surfaceHeight)
            renderEye(+ipdHalf, headRot, quality.detailLevel)
        } else {
            val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
            Matrix.perspectiveM(eyeProjMatrix, 0, quality.fovDeg, aspect, 0.1f, 40f)
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            renderEye(0f, headRot, quality.detailLevel)
        }
    }

    private fun renderEye(eyeOffsetX: Float, headRot: FloatArray, detailLevel: Int) {
        Matrix.setIdentityM(viewMatrix, 0)
        Matrix.translateM(viewMatrix, 0, -eyeOffsetX, -1.55f, 0f)
        Matrix.multiplyMM(eyeViewMatrix, 0, headRot, 0, viewMatrix, 0)
        Matrix.multiplyMM(vpMatrix, 0, eyeProjMatrix, 0, eyeViewMatrix, 0)

        drawRing(detailLevel)
        drawOpponent()
        drawPlayerGloves()
    }

    private fun drawRing(detailLevel: Int) {
        // Canvas floor
        drawBox(0f, 0f, -2.5f, 5.2f, 0.1f, 5.2f, floatArrayOf(0.16f, 0.20f, 0.28f, 1f))
        if (detailLevel < 2) return

        // Corner posts
        val postColor = floatArrayOf(0.85f, 0.22f, 0.22f, 1f)
        drawBox(-2.4f, 0.6f, -5.0f, 0.14f, 1.2f, 0.14f, postColor)
        drawBox( 2.4f, 0.6f, -5.0f, 0.14f, 1.2f, 0.14f, postColor)
        drawBox(-2.4f, 0.6f,  0.0f, 0.14f, 1.2f, 0.14f, postColor)
        drawBox( 2.4f, 0.6f,  0.0f, 0.14f, 1.2f, 0.14f, postColor)

        // Ropes
        drawBox(0f, 0.95f, -5.0f, 4.8f, 0.04f, 0.04f, floatArrayOf(0.9f, 0.9f, 0.95f, 1f))
        drawBox(-2.4f, 0.95f, -2.5f, 0.04f, 0.04f, 5.0f, floatArrayOf(0.25f, 0.55f, 0.9f, 1f))
        drawBox( 2.4f, 0.95f, -2.5f, 0.04f, 0.04f, 5.0f, floatArrayOf(0.25f, 0.55f, 0.9f, 1f))

        if (detailLevel >= 3) {
            drawBox(0f, 1.25f, -5.0f, 4.8f, 0.04f, 0.04f, floatArrayOf(0.9f, 0.9f, 0.95f, 1f))
            drawBox(-2.4f, 1.25f, -2.5f, 0.04f, 0.04f, 5.0f, floatArrayOf(0.25f, 0.55f, 0.9f, 1f))
            drawBox( 2.4f, 1.25f, -2.5f, 0.04f, 0.04f, 5.0f, floatArrayOf(0.25f, 0.55f, 0.9f, 1f))
        }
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

        drawBox(ox, 1.25f + koDrop, oz, 0.68f, 0.75f, 0.36f, bodyColor)
        drawBox(ox, 1.82f + koDrop, oz, 0.38f, 0.38f, 0.38f, floatArrayOf(0.88f, 0.67f, 0.52f, 1f))

        val leftAlert = engine.opponentState == OpponentState.WINDUP && engine.telegraphGlove == PunchSide.LEFT
        val rightAlert = engine.opponentState == OpponentState.WINDUP && engine.telegraphGlove == PunchSide.RIGHT
        val leftReach = if (engine.opponentState == OpponentState.STRIKE && engine.telegraphGlove == PunchSide.LEFT) 0.7f else 0f
        val rightReach = if (engine.opponentState == OpponentState.STRIKE && engine.telegraphGlove == PunchSide.RIGHT) 0.7f else 0f

        drawGlove(
            x = ox - 0.48f,
            y = 1.42f + koDrop,
            z = oz + 0.35f + leftReach,
            size = 0.26f,
            color = if (leftAlert) floatArrayOf(1f, 0.15f, 0.15f, 1f) else floatArrayOf(0.85f, 0.2f, 0.2f, 1f)
        )
        drawGlove(
            x = ox + 0.48f,
            y = 1.42f + koDrop,
            z = oz + 0.35f + rightReach,
            size = 0.26f,
            color = if (rightAlert) floatArrayOf(1f, 0.15f, 0.15f, 1f) else floatArrayOf(0.85f, 0.2f, 0.2f, 1f)
        )

        val hpRatio = (engine.opponentHp / 100f).coerceIn(0f, 1f)
        drawBox(ox, 2.25f + koDrop, oz, 0.9f, 0.09f, 0.05f, floatArrayOf(0.2f, 0.2f, 0.25f, 1f))
        if (hpRatio > 0f) {
            drawBox(
                ox - (0.9f * (1f - hpRatio)) * 0.5f,
                2.25f + koDrop,
                oz + 0.02f,
                0.9f * hpRatio,
                0.09f,
                0.05f,
                floatArrayOf(0.2f, 0.88f, 0.38f, 1f)
            )
        }
    }

    private fun drawPlayerGloves() {
        val lx = -0.32f
        val ly = 1.32f
        val lz = -0.55f - (engine.leftGloveExtend * 1.45f)
        drawGlove(lx, ly, lz, 0.22f, floatArrayOf(0.92f, 0.18f, 0.22f, 1f))

        val rx = 0.32f
        val ry = 1.32f
        val rz = -0.55f - (engine.rightGloveExtend * 1.45f)
        drawGlove(rx, ry, rz, 0.22f, floatArrayOf(1.0f, 0.28f, 0.18f, 1f))
    }

    private fun drawGlove(x: Float, y: Float, z: Float, size: Float, color: FloatArray) {
        drawBox(x, y, z, size, size * 0.95f, size * 1.15f, color)
        drawBox(x, y - size * 0.05f, z + size * 0.65f, size * 0.78f, size * 0.72f, size * 0.45f, floatArrayOf(0.14f, 0.14f, 0.18f, 1f))
    }

    private fun drawBox(
        x: Float,
        y: Float,
        z: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        color: FloatArray
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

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
