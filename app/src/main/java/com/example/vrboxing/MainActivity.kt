package com.example.vrboxing

import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity(), SensorEventListener {

    private var glSurfaceView: GLSurfaceView? = null
    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null

    private var engine: BoxingEngine? = null
    private var menuController: MenuController? = null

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
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            val trace = Log.getStackTraceString(throwable)
            Log.e("VRBoxingCrash", trace)
            runOnUiThread { showCrashScreen(trace) }
        }

        super.onCreate(savedInstanceState)

        try {
            val eng = BoxingEngine()
            val menu = MenuController()
            engine = eng
            menuController = menu
            eng.isMenuOpen = menu.isMenuOpen

            val sm = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            sensorManager = sm
            rotationSensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

            val surface = createGLSurfaceView(eng, menu)
            glSurfaceView = surface
            setContentView(surface)

            surface.post { hideSystemBars() }
        } catch (t: Throwable) {
            showCrashScreen(Log.getStackTraceString(t))
        }
    }

    private fun showCrashScreen(details: String) {
        try {
            val scroll = ScrollView(this).apply {
                setBackgroundColor(Color.parseColor("#121212"))
                setPadding(24, 24, 24, 24)
            }
            val tv = TextView(this).apply {
                setTextColor(Color.parseColor("#FF6B6B"))
                textSize = 12f
                text = "VRBoxing Crash Report:\n\n$details"
            }
            scroll.addView(tv)
            setContentView(scroll)
        } catch (_: Throwable) {
            // Last-resort fallback if window isn't ready
        }
    }

    private fun setMenuState(open: Boolean) {
        menuController?.setMenuOpen(open)
        engine?.isMenuOpen = menuController?.isMenuOpen ?: open
    }

    private fun toggleMenuState() {
        val menu = menuController ?: return
        menu.toggleMenu()
        engine?.isMenuOpen = menu.isMenuOpen
    }

    private fun executeMenuAction(action: MenuAction) {
        val menu = menuController ?: return
        val eng = engine ?: return
        val surface = glSurfaceView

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
                surface?.holder?.let { applyResolutionScale(it) }
            }
            MenuAction.RESET_MATCH -> {
                eng.resetMatch()
                setMenuState(false)
            }
        }
    }

    private fun createGLSurfaceView(eng: BoxingEngine, menu: MenuController): GLSurfaceView {
        return GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(
                StereoVRRenderer(
                    engine = eng,
                    menuController = menu,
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
        glSurfaceView?.holder?.let { applyResolutionScale(it) }
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        val surface = glSurfaceView
        val menu = menuController
        val eng = engine
        if (event != null && surface != null && menu != null && eng != null) {
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount >= 3) {
                toggleMenuState()
                return true
            }

            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount == 2) {
                cycleGraphicsAndResolution()
                return true
            }

            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                val w = maxOf(1f, surface.width.toFloat())
                val h = maxOf(1f, surface.height.toFloat())
                val touchX = event.getX(0)
                val touchY = event.getY(0)
                val normX = ((touchX / w) * 2f) - 1f
                val normY = 1f - ((touchY / h) * 2f)

                if (menu.isMenuOpen) {
                    menu.updatePointerOnly(normX, normY)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        val action = menu.handleScreenTap(normX, normY)
                        executeMenuAction(action)
                        eng.isMenuOpen = menu.isMenuOpen
                    }
                    return true
                }

                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    if (eng.opponentState == OpponentState.KNOCKED_OUT || eng.playerHp <= 0f) {
                        eng.resetMatch()
                        return true
                    }

                    if (touchX < w / 2f) {
                        eng.throwPunch(PunchSide.LEFT)
                    } else {
                        eng.throwPunch(PunchSide.RIGHT)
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onResume() {
        super.onResume()
        rotationSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        glSurfaceView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        glSurfaceView?.onPause()
    }

    private fun hideSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window?.decorView?.windowInsetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window?.decorView?.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
        } catch (_: Throwable) {
            // Avoid crashing if decorView is not yet attached
        }
    }
}
