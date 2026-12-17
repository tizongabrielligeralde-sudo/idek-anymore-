package com.example.vrboxing

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null

    private val engine = BoxingEngine()
    private val menuController = MenuController()

    @Volatile
    private var settings = GameSettings()

    private val resolutionSteps = floatArrayOf(1.0f, 0.75f, 0.5f)
    private var resolutionIndex = 0

    private val rawRotationMatrix = FloatArray(9)
    private val headViewMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val orientationAngles = FloatArray(3)

    @Volatile
    private var currentRollDeg = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        hideSystemBars()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        engine.isMenuOpen = menuController.isMenuOpen
        glSurfaceView = createGLSurfaceView()
        setContentView(glSurfaceView)
    }

    private fun setMenuState(open: Boolean) {
        menuController.setMenuOpen(open)
        engine.isMenuOpen = menuController.isMenuOpen
    }

    private fun toggleMenuState() {
        menuController.toggleMenu()
        engine.isMenuOpen = menuController.isMenuOpen
    }

    private fun executeMenuAction(action: MenuAction) {
        when (action) {
            MenuAction.NONE -> Unit
            MenuAction.RESUME -> setMenuState(false)
            MenuAction.CYCLE_MAP -> {
                val nextMap = when (settings.selectedMap) {
                    GameMap.RING -> GameMap.STREET_ALLEY
                    GameMap.STREET_ALLEY -> GameMap.BAR
                    GameMap.BAR -> GameMap.RING
                }
                settings = settings.copy(selectedMap = nextMap)
            }
            MenuAction.TOGGLE_STEREO -> {
                settings = settings.copy(stereoEnabled = !settings.stereoEnabled)
            }
            MenuAction.TOGGLE_HAND_TRACKING -> {
                settings = settings.copy(handTrackingEnabled = !settings.handTrackingEnabled)
            }
            MenuAction.CYCLE_CAMERA_RESOLUTION -> {
                val nextCamRes = when (settings.cameraResolution) {
                    CameraResolution.LOW -> CameraResolution.MEDIUM
                    CameraResolution.MEDIUM -> CameraResolution.HIGH
                    CameraResolution.HIGH -> CameraResolution.LOW
                }
                settings = settings.copy(cameraResolution = nextCamRes)
            }
            MenuAction.CYCLE_CLICK_GESTURE -> {
                val nextGesture = when (settings.menuClickGesture) {
                    MenuClickGesture.CLOSE_AND_OPEN_QUICK -> MenuClickGesture.PINCH_SNAP
                    MenuClickGesture.PINCH_SNAP -> MenuClickGesture.HOLD_STILL
                    MenuClickGesture.HOLD_STILL -> MenuClickGesture.CLOSE_AND_OPEN_QUICK
                }
                settings = settings.copy(menuClickGesture = nextGesture)
            }
            MenuAction.CYCLE_GRAPHICS -> {
                val nextQuality = when (settings.graphicsQuality) {
                    GraphicsQuality.MEDIUM -> GraphicsQuality.HIGH
                    GraphicsQuality.HIGH -> GraphicsQuality.LOW
                    GraphicsQuality.LOW -> GraphicsQuality.MEDIUM
                }
                settings = settings.copy(graphicsQuality = nextQuality)
            }
            MenuAction.CYCLE_RESOLUTION -> {
                resolutionIndex = (resolutionIndex + 1) % resolutionSteps.size
                settings = settings.copy(resolutionScale = resolutionSteps[resolutionIndex])
                applyResolutionScale(glSurfaceView.holder)
            }
            MenuAction.RESET_MATCH -> {
                engine.resetMatch()
                setMenuState(false)
            }
        }
    }

    private fun createGLSurfaceView(): GLSurfaceView {
        return GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(
                StereoVRRenderer(
                    engine = engine,
                    menuController = menuController,
                    headMatrixProvider = { synchronized(headViewMatrix) { headViewMatrix.clone() } },
                    rollDegreesProvider = { currentRollDeg },
                    settingsProvider = { settings }
                )
            )
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    applyResolutionScale(holder)
                }

                override fun surfaceChanged(
                    holder: SurfaceHolder,
                    format: Int,
                    width: Int,
                    height: Int
                ) = Unit

                override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
            })
        }
    }

    private fun applyResolutionScale(holder: SurfaceHolder) {
        val scale = settings.resolutionScale.coerceIn(0.25f, 1.0f)
        val metrics = resources.displayMetrics
        val targetW = maxOf(1, (metrics.widthPixels * scale).toInt())
        val targetH = maxOf(1, (metrics.heightPixels * scale).toInt())
        holder.setFixedSize(targetW, targetH)
    }

    private fun cycleGraphicsAndResolution() {
        val nextQuality = when (settings.graphicsQuality) {
            GraphicsQuality.MEDIUM -> GraphicsQuality.HIGH
            GraphicsQuality.HIGH -> GraphicsQuality.LOW
            GraphicsQuality.LOW -> GraphicsQuality.MEDIUM
        }
        resolutionIndex = (resolutionIndex + 1) % resolutionSteps.size
        settings = settings.copy(
            graphicsQuality = nextQuality,
            resolutionScale = resolutionSteps[resolutionIndex]
        )
        applyResolutionScale(glSurfaceView.holder)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event != null) {
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount >= 3) {
                toggleMenuState()
                return true
            }

            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount == 2) {
                cycleGraphicsAndResolution()
                return true
            }

            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                val w = maxOf(1f, glSurfaceView.width.toFloat())
                val h = maxOf(1f, glSurfaceView.height.toFloat())
                val touchX = event.getX(0)
                val touchY = event.getY(0)
                val normX = ((touchX / w) * 2f) - 1f
                val normY = 1f - ((touchY / h) * 2f)

                if (menuController.isMenuOpen) {
                    menuController.updatePointerOnly(normX, normY)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        val action = menuController.handleScreenTap(normX, normY)
                        executeMenuAction(action)
                        engine.isMenuOpen = menuController.isMenuOpen
                    }
                    return true
                }

                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    if (engine.opponentState == OpponentState.KNOCKED_OUT || engine.playerHp <= 0f) {
                        engine.resetMatch()
                        return true
                    }

                    if (touchX < w / 2f) {
                        engine.throwPunch(PunchSide.LEFT)
                    } else {
                        engine.throwPunch(PunchSide.RIGHT)
                    }
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ROTATION_VECTOR) return

        SensorManager.getRotationMatrixFromVector(rawRotationMatrix, event.values)
        SensorManager.getOrientation(rawRotationMatrix, orientationAngles)
        currentRollDeg = Math.toDegrees(orientationAngles[2].toDouble()).toFloat()

        val rot4 = FloatArray(16)
        rot4[0] = rawRotationMatrix[0]; rot4[1] = rawRotationMatrix[1]; rot4[2] = rawRotationMatrix[2]; rot4[3] = 0f
        rot4[4] = rawRotationMatrix[3]; rot4[5] = rawRotationMatrix[4]; rot4[6] = rawRotationMatrix[5]; rot4[7] = 0f
        rot4[8] = rawRotationMatrix[6]; rot4[9] = rawRotationMatrix[7]; rot4[10] = rawRotationMatrix[8]; rot4[11] = 0f
        rot4[12] = 0f; rot4[13] = 0f; rot4[14] = 0f; rot4[15] = 1f

        synchronized(headViewMatrix) {
            Matrix.transposeM(headViewMatrix, 0, rot4, 0)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        glSurfaceView.onResume()
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        glSurfaceView.onPause()
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }
}
