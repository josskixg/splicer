package dev.splicer.josjis.overlay

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.nativebridge.JniNativeCoreGateway
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Interactive 2-Mode Floating Window (`TYPE_APPLICATION_OVERLAY`) backed by Material-readable
 * Android Views: draggable collapsed Pill <-> elevated Workstation Card (`Logs | HUD | Scripts`).
 */
class SplicerOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var controller: OverlayWindowController? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var expanded = true
    private var panelW = 0
    private var panelH = 0

    private val handler = Handler(Looper.getMainLooper())
    private val refreshTick = object : Runnable {
        override fun run() {
            val ctrl = controller ?: return
            val frame = sandboxFrameOverride ?: JniNativeCoreGateway.getOverlayFrame()
            ctrl.refreshContent(frame, activeScopeSummaries)
            handler.postDelayed(this, 650L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!canDrawOverlays(this)) {
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (controller == null) {
            attachOverlayWindow()
        } else {
            val frame = sandboxFrameOverride ?: JniNativeCoreGateway.getOverlayFrame()
            controller?.refreshContent(frame, activeScopeSummaries)
        }
        _isRunning.value = true
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlayWindow() {
        val wm = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        val dm = resources.displayMetrics
        val density = dm.density
        panelW = (dm.widthPixels * 0.88f).toInt().coerceIn((292f * density).toInt(), (376f * density).toInt())
        panelH = (dm.heightPixels * 0.42f).toInt().coerceIn((280f * density).toInt(), (380f * density).toInt())

        val ctrl = OverlayWindowController(
            context = this,
            onToggleMinimize = { toggleMinimize() },
            onClose = {
                _isRunning.value = false
                stopSelf()
            }
        )

        val params = WindowManager.LayoutParams(
            panelW,
            panelH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((dm.widthPixels - panelW) / 2).coerceAtLeast(0)
            y = (76f * density).toInt()
        }

        val slopPx = 8f * density
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        val dragListener = android.view.View.OnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > slopPx || abs(dy) > slopPx) moved = true
                    val maxX = (dm.widthPixels - ctrl.rootFrame.width.coerceAtLeast(100)).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - ctrl.rootFrame.height.coerceAtLeast(60)).coerceAtLeast(0)
                    params.x = (startX + dx.toInt()).coerceIn(0, maxX)
                    params.y = (startY + dy.toInt()).coerceIn((24f * density).toInt(), maxY)
                    runCatching { wm.updateViewLayout(ctrl.rootFrame, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }

        ctrl.dragHandle.setOnTouchListener(dragListener)
        ctrl.rootFrame.setOnTouchListener(dragListener)

        runCatching {
            wm.addView(ctrl.rootFrame, params)
            windowManager = wm
            controller = ctrl
            layoutParams = params
            val frame = sandboxFrameOverride ?: JniNativeCoreGateway.getOverlayFrame()
            ctrl.refreshContent(frame, activeScopeSummaries)
            handler.postDelayed(refreshTick, 650L)
        }.onFailure {
            _isRunning.value = false
            stopSelf()
        }
    }

    private fun toggleMinimize() {
        val wm = windowManager ?: return
        val ctrl = controller ?: return
        val params = layoutParams ?: return
        expanded = !expanded
        ctrl.setExpanded(expanded)
        if (expanded) {
            params.width = panelW
            params.height = panelH
        } else {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
        }
        val maxX = (resources.displayMetrics.widthPixels - 140).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        runCatching { wm.updateViewLayout(ctrl.rootFrame, params) }
    }

    override fun onDestroy() {
        _isRunning.value = false
        handler.removeCallbacks(refreshTick)
        val root = controller?.rootFrame
        val wm = windowManager
        controller = null
        windowManager = null
        layoutParams = null
        if (root != null && wm != null) {
            runCatching { wm.removeView(root) }
        }
        super.onDestroy()
    }

    companion object {
        private val _isRunning = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunning.asStateFlow()
        val isRunning: Boolean
            get() = _isRunning.value

        @Volatile
        var sandboxFrameOverride: OverlayFrameState? = null

        @Volatile
        var activeScopeSummaries: List<Pair<String, String>> = emptyList()

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun openOverlaySettings(context: Context) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }

        fun startOrUpdate(context: Context) {
            if (!canDrawOverlays(context)) return
            context.startService(Intent(context, SplicerOverlayService::class.java))
        }

        fun stop(context: Context) {
            _isRunning.value = false
            context.stopService(Intent(context, SplicerOverlayService::class.java))
        }
    }
}
