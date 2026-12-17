package com.example.vrboxing

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

class StereoVRRenderer(
    private val engine: BoxingEngine,
    private val menuController: Any? = null,
    private val headMatrixProvider: (() -> FloatArray)? = null,
    private val rollDegreesProvider: (() -> Float)? = null,
    private val settingsProvider: (() -> GameSettings)? = null
) : GLSurfaceView.Renderer {

    var ipdMeters: Float = 0.064f
    var fovDeg: Float = 75f
    var detailLevel: Int = 1
    var headYawDeg: Float = 0f
    var headPitchDeg: Float = 0f

    private var surfaceWidth: Int = 1
    private var surfaceHeight: Int = 1
    private var lastFrameNanos: Long = 0L

    private var programId: Int = 0
    private var positionHandle: Int = -1
    private var mvpMatrixHandle: Int = -1
    private var colorHandle: Int = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private val cubeVertices = floatArrayOf(
        // Front face
        -0.5f, -0.5f,  0.5f,
         0.5f, -0.5f,  0.5f,
         0.5f,  0.5f,  0.5f,
        -0.5f, -0.5f,  0.5f,
         0.5f,  0.5f,  0.5f,
        -0.5f,  0.5f,  0.5f,
        // Back face
        -0.5f, -0.5f, -0.5f,
        -0.5f,  0.5f, -0.5f,
         0.5f,  0.5f, -0.5f,
        -0.5f, -0.5f, -0.5f,
         0.5f,  0.5f, -0.5f,
         0.5f, -0.5f, -0.5f,
        // Left face
        -0.5f, -0.5f, -0.5f,
        -0.5f, -0.5f,  0.5f,
        -0.5f,  0.5f,  0.5f,
        -0.5f, -0.5f, -0.5f,
        -0.5f,  0.5f,  0.5f,
        -0.5f,  0.5f, -0.5f,
        // Right face
         0.5f, -0.5f, -0.5f,
         0.5f,  0.5f, -0.5f,
         0.5f,  0.5f,  0.5f,
         0.5f, -0.5f, -0.5f,
         0.5f,  0.5f,  0.5f,
         0.5f, -0.5f,  0.5f,
        // Top face
        -0.5f,  0.5f, -0.5f,
        -0.5f,  0.5f,  0.5f,
         0.5f,  0.5f,  0.5f,
        -0.5f,  0.5f, -0.5f,
         0.5f,  0.5f,  0.5f,
         0.5f,  0.5f, -0.5f,
        // Bottom face
        -0.5f, -0.5f, -0.5f,
         0.5f, -0.5f, -0.5f,
         0.5f, -0.5f,  0.5f,
        -0.5f, -0.5f, -0.5f,
         0.5f, -0.5f,  0.5f,
        -0.5f, -0.5f,  0.5f
    )

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(cubeVertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(cubeVertices)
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

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        programId = 0
        positionHandle = -1
        mvpMatrixHandle = -1
        colorHandle = -1

        val activeSettings = settingsProvider?.invoke() ?: engine.settings
        val clearColor = mapClearColor(activeSettings.selectedMap)
        GLES20.glClearColor(clearColor[0], clearColor[1], clearColor[2], 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexShaderCode)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentShaderCode)
        if (vertexShader == 0 || fragmentShader == 0) {
            if (vertexShader != 0) GLES20.glDeleteShader(vertexShader)
            if (fragmentShader != 0) GLES20.glDeleteShader(fragmentShader)
            return
        }

        val prog = GLES20.glCreateProgram()
        if (prog == 0) {
            GLES20.glDeleteShader(vertexShader)
            GLES20.glDeleteShader(fragmentShader)
            return
        }

        GLES20.glAttachShader(prog, vertexShader)
        GLES20.glAttachShader(prog, fragmentShader)
        GLES20.glLinkProgram(prog)

        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return
        }

        programId = prog
        positionHandle = GLES20.glGetAttribLocation(programId, "vPosition")
        mvpMatrixHandle = GLES20.glGetUniformLocation(programId, "uMVPMatrix")
        colorHandle = GLES20.glGetUniformLocation(programId, "vColor")

        lastFrameNanos = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (programId == 0 || surfaceWidth <= 0 || surfaceHeight <= 0) return
        if (positionHandle < 0 || mvpMatrixHandle < 0 || colorHandle < 0) return

        val now = System.nanoTime()
        val deltaTime = if (lastFrameNanos == 0L) {
            0.016f
        } else {
            ((now - lastFrameNanos) / 1_000_000_000.0f).coerceIn(0.001f, 0.1f)
        }
        lastFrameNanos = now

        val activeSettings = syncSettingsFromEngine()
        headMatrixProvider?.invoke()
        rollDegreesProvider?.invoke()
        engine.update(deltaTime, headYawDeg)

        val clearColor = mapClearColor(activeSettings.selectedMap)
        GLES20.glClearColor(clearColor[0], clearColor[1], clearColor[2], 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        GLES20.glUseProgram(programId)

        if (activeSettings.stereoEnabled) {
            val halfWidth = (surfaceWidth / 2).coerceAtLeast(1)
            val aspect = halfWidth.toFloat() / surfaceHeight.toFloat()
            val halfIpd = ipdMeters * 0.5f

            GLES20.glViewport(0, 0, halfWidth, surfaceHeight)
            renderEyeScene(-halfIpd, aspect, activeSettings.selectedMap)

            GLES20.glViewport(halfWidth, 0, (surfaceWidth - halfWidth).coerceAtLeast(1), surfaceHeight)
            renderEyeScene(halfIpd, aspect, activeSettings.selectedMap)
        } else {
            val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            renderEyeScene(0f, aspect, activeSettings.selectedMap)
        }
    }

    private fun syncSettingsFromEngine(): GameSettings {
        val settings = settingsProvider?.invoke() ?: engine.settings
        ipdMeters = settings.ipdMeters
        fovDeg = settings.fovDeg.coerceIn(30f, 120f)
        detailLevel = when (settings.graphicsQuality) {
            GraphicsQuality.LOW -> 0
            GraphicsQuality.MEDIUM -> 1
            GraphicsQuality.HIGH -> 2
        }
        return settings
    }

    private fun renderEyeScene(eyeOffsetX: Float, aspectRatio: Float, selectedMap: GameMap) {
        val near = 0.1f
        val far = 60.0f
        val top = near * tan(Math.toRadians((fovDeg * 0.5f).toDouble())).toFloat()
        val bottom = -top
        val right = top * aspectRatio
        val left = -right
        Matrix.frustumM(projMatrix, 0, left, right, bottom, top, near, far)

        val yawRad = Math.toRadians(headYawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(headPitchDeg.toDouble()).toFloat()
        val lookX = eyeOffsetX + sin(yawRad) * cos(pitchRad)
        val lookY = 1.6f + sin(pitchRad)
        val lookZ = -cos(yawRad) * cos(pitchRad)

        Matrix.setLookAtM(
            viewMatrix, 0,
            eyeOffsetX, 1.6f, 0.0f,
            lookX, lookY, lookZ,
            0.0f, 1.0f, 0.0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        drawEnvironment(selectedMap)
        drawOpponent()
        drawPlayerGloves(eyeOffsetX)
        drawOpponentHealthBar()
    }

    private fun drawEnvironment(map: GameMap) {
        val floorColor = when (map) {
            GameMap.RING -> floatArrayOf(0.18f, 0.22f, 0.35f, 1.0f)
            GameMap.STREET_ALLEY -> floatArrayOf(0.16f, 0.16f, 0.18f, 1.0f)
            GameMap.BAR -> floatArrayOf(0.26f, 0.14f, 0.10f, 1.0f)
        }
        drawBox(
            x = 0.0f, y = -0.15f, z = -3.0f,
            sx = 12.0f, sy = 0.2f, sz = 14.0f,
            color = floorColor
        )

        if (detailLevel >= 1) {
            val trimColor = when (map) {
                GameMap.RING -> floatArrayOf(0.85f, 0.15f, 0.20f, 1.0f)
                GameMap.STREET_ALLEY -> floatArrayOf(0.35f, 0.45f, 0.30f, 1.0f)
                GameMap.BAR -> floatArrayOf(0.90f, 0.55f, 0.15f, 1.0f)
            }
            drawBox(x = -3.2f, y = 1.0f, z = -2.2f, sx = 0.12f, sy = 2.2f, sz = 0.12f, color = trimColor)
            drawBox(x =  3.2f, y = 1.0f, z = -2.2f, sx = 0.12f, sy = 2.2f, sz = 0.12f, color = trimColor)
        }
    }

    private fun drawOpponent() {
        val oppX = engine.opponentX
        val oppZ = engine.opponentZ
        val state = engine.opponentState

        val bodyColor = when (state) {
            OpponentState.IDLE, OpponentState.GUARD -> floatArrayOf(0.25f, 0.55f, 0.85f, 1.0f)
            OpponentState.TELEGRAPH, OpponentState.WINDUP -> floatArrayOf(0.95f, 0.70f, 0.10f, 1.0f)
            OpponentState.ATTACK, OpponentState.STRIKE -> floatArrayOf(0.95f, 0.18f, 0.18f, 1.0f)
            OpponentState.STUNNED -> floatArrayOf(0.75f, 0.35f, 0.85f, 1.0f)
            OpponentState.KNOCKED_OUT -> floatArrayOf(0.35f, 0.35f, 0.38f, 1.0f)
        }

        val yOffset = if (state == OpponentState.KNOCKED_OUT) 0.35f else 1.25f
        val bodyHeight = if (state == OpponentState.KNOCKED_OUT) 0.45f else 1.35f

        drawBox(
            x = oppX, y = yOffset, z = oppZ,
            sx = 0.65f, sy = bodyHeight, sz = 0.35f,
            color = bodyColor
        )

        drawBox(
            x = oppX, y = yOffset + bodyHeight * 0.5f + 0.22f, z = oppZ,
            sx = 0.34f, sy = 0.34f, sz = 0.34f,
            color = bodyColor
        )

        val leftReach = if (state == OpponentState.TELEGRAPH || state == OpponentState.WINDUP) {
            if (engine.telegraphGlove == PunchSide.LEFT) 0.45f else 0.15f
        } else if (state == OpponentState.ATTACK || state == OpponentState.STRIKE) {
            if (engine.telegraphGlove == PunchSide.LEFT) 0.95f else 0.15f
        } else {
            0.15f
        }

        val rightReach = if (state == OpponentState.TELEGRAPH || state == OpponentState.WINDUP) {
            if (engine.telegraphGlove == PunchSide.RIGHT) 0.45f else 0.15f
        } else if (state == OpponentState.ATTACK || state == OpponentState.STRIKE) {
            if (engine.telegraphGlove == PunchSide.RIGHT) 0.95f else 0.15f
        } else {
            0.15f
        }

        val gloveColor = floatArrayOf(0.85f, 0.15f, 0.15f, 1.0f)
        drawBox(
            x = oppX - 0.42f, y = yOffset + 0.15f, z = oppZ + leftReach,
            sx = 0.24f, sy = 0.24f, sz = 0.24f,
            color = gloveColor
        )
        drawBox(
            x = oppX + 0.42f, y = yOffset + 0.15f, z = oppZ + rightReach,
            sx = 0.24f, sy = 0.24f, sz = 0.24f,
            color = gloveColor
        )
    }

    private fun drawPlayerGloves(eyeOffsetX: Float) {
        val leftZ = -0.65f - (engine.leftGloveExtend * 1.15f)
        val rightZ = -0.65f - (engine.rightGloveExtend * 1.15f)
        val gloveColor = floatArrayOf(0.15f, 0.45f, 0.90f, 1.0f)

        drawBox(
            x = eyeOffsetX - 0.32f, y = 1.25f, z = leftZ,
            sx = 0.22f, sy = 0.22f, sz = 0.22f,
            color = gloveColor
        )
        drawBox(
            x = eyeOffsetX + 0.32f, y = 1.25f, z = rightZ,
            sx = 0.22f, sy = 0.22f, sz = 0.22f,
            color = gloveColor
        )
    }

    private fun drawOpponentHealthBar() {
        val hpRatio = (engine.opponentHp / 100.0f).coerceIn(0.0f, 1.0f)
        val barWidth = (1.20f * hpRatio).coerceAtLeast(0.02f)

        drawBox(
            x = engine.opponentX, y = 2.35f, z = engine.opponentZ - 0.05f,
            sx = 1.24f, sy = 0.12f, sz = 0.04f,
            color = floatArrayOf(0.15f, 0.15f, 0.18f, 1.0f)
        )

        val hpColor = if (hpRatio > 0.35f) {
            floatArrayOf(0.20f, 0.85f, 0.35f, 1.0f)
        } else {
            floatArrayOf(0.90f, 0.25f, 0.20f, 1.0f)
        }
        drawBox(
            x = engine.opponentX - ((1.20f - barWidth) * 0.5f),
            y = 2.35f,
            z = engine.opponentZ,
            sx = barWidth,
            sy = 0.09f,
            sz = 0.05f,
            color = hpColor
        )
    }

    private fun drawBox(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        color: FloatArray
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(
            positionHandle, 3, GLES20.GL_FLOAT, false, 3 * 4, vertexBuffer
        )
        GLES20.glUniform4fv(colorHandle, 1, color, 0)
        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertices.size / 3)
        GLES20.glDisableVertexAttribArray(positionHandle)
    }

    private fun mapClearColor(map: GameMap): FloatArray {
        return when (map) {
            GameMap.RING -> floatArrayOf(0.07f, 0.09f, 0.15f, 1.0f)
            GameMap.STREET_ALLEY -> floatArrayOf(0.06f, 0.06f, 0.08f, 1.0f)
            GameMap.BAR -> floatArrayOf(0.11f, 0.06f, 0.04f, 1.0f)
        }
    }

    private fun compileShader(type: Int, shaderCode: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, shaderCode)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
