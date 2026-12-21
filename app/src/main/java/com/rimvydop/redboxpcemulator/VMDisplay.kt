package com.rimvydop.redboxpcemulator

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.libsdl.app.SDLActivity

/**
 * Custom SurfaceView for RGE that properly observes Android's asynchronous
 * `onPointerCaptureChange` and `onWindowFocusChanged` callbacks so fullscreen
 * game cursor locking never drops immediately after `requestPointerCapture()`.
 */
private class RedBoxRgeSurfaceView(
    context: Context,
    private val onCaptureChanged: (Boolean) -> Unit
) : SurfaceView(context) {
    var desiredPointerCapture: Boolean = false

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        onCaptureChanged(hasCapture)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && desiredPointerCapture && !hasPointerCapture()) {
            try {
                requestFocus()
                requestPointerCapture()
            } catch (t: Throwable) {
                Log.w("RedBoxDisplay", "Deferred pointer capture skipped: ${t.message}")
            }
        }
    }
}

@Composable
fun VMDisplay(
    modifier: Modifier = Modifier,
    refreshRequest: Int = 0,
    preferredFrameRate: Int = 0,
    isRge: Boolean = true,
    pointerCaptureEnabled: Boolean = false,
    inputSettings: RedBoxInputSettings = RedBoxInputSettings(),
    onPointerCaptureChanged: (Boolean) -> Unit = {},
    onTogglePointerCapture: () -> Unit = {},
    onSurfaceViewReady: (SurfaceView?) -> Unit = {},
    onSurfaceReady: (Surface) -> Unit = {},
    onSurfaceDestroyed: () -> Unit = {}
) {
    val currentFrameRate = rememberUpdatedState(preferredFrameRate)
    val currentOnSurfaceViewReady = rememberUpdatedState(onSurfaceViewReady)
    val currentOnPointerCaptureChanged = rememberUpdatedState(onPointerCaptureChanged)
    val currentOnTogglePointerCapture = rememberUpdatedState(onTogglePointerCapture)
    val currentInputSettings = rememberUpdatedState(inputSettings)
    var lastAppliedRefresh by remember { mutableIntStateOf(0) }

    AndroidView(
        modifier = modifier,

        factory = { context ->
            val activity = context as? MainActivity
            val capturedDeltaAccumulator = SubPixelDeltaAccumulator()
            val capturedButtonTracker = MouseButtonBitmaskTracker()
            val hoverDeltaAccumulator = SubPixelDeltaAccumulator()
            var hoverLastX = Float.NaN
            var hoverLastY = Float.NaN

            fun dispatchMappedButton(rawQemuButton: Int, down: Boolean) {
                val settings = currentInputSettings.value
                val actions = MouseButtonBitmaskTracker.mapRawButtonAction(
                    rawQemuButton = rawQemuButton,
                    down = down,
                    rightMapping = settings.rightClickMapping,
                    middleMapping = settings.middleClickMapping
                )
                actions.forEach { action ->
                    when (action) {
                        is MappedMouseAction.Button ->
                            activity?.sendRedBoxMouseButton(action.qemuButton, action.down)
                        MappedMouseAction.DoubleLeftClick ->
                            activity?.doubleClickRedBoxMouse()
                        MappedMouseAction.ToggleCursorLock ->
                            currentOnTogglePointerCapture.value()
                    }
                }
            }

            fun releaseCapturedButtons() {
                capturedDeltaAccumulator.reset()
                capturedButtonTracker.releaseAll().forEach { (btn, down) ->
                    dispatchMappedButton(btn, down)
                }
            }

            val surfaceView: SurfaceView = if (isRge) {
                RedBoxRgeSurfaceView(
                    context = context,
                    onCaptureChanged = { hasCapture ->
                        if (!hasCapture) {
                            releaseCapturedButtons()
                        } else {
                            capturedDeltaAccumulator.reset()
                        }
                        currentOnPointerCaptureChanged.value(hasCapture)
                    }
                ).apply {
                    setZOrderMediaOverlay(true)
                    holder.setFormat(android.graphics.PixelFormat.RGBA_8888)
                    Log.d("RedBoxDisplay", "RGE (v3.0) Pure Native SurfaceView attached (PointerCapture aware)")
                }
            } else {
                SDLActivity.ExSDLSurface(context).apply {
                    SDLActivity.setRedBoxSurface(this)
                    Log.d("RedBoxDisplay", "SDL Legacy ExSDLSurface attached to SDLActivity")
                }
            }

            currentOnSurfaceViewReady.value(surfaceView)

            surfaceView.apply {
                isFocusable = true
                isFocusableInTouchMode = true

                // RedBox v2.0: True 1:1 Captured Relative Mouse Listener for Fullscreen Games
                // Uses sub-pixel fractional accumulation + separate physical mouse DPI scaling +
                // simultaneous multi-button bitmask tracking (Left, Middle, Right, Side Back/Forward, Scroll).
                setOnCapturedPointerListener { _, event ->
                    val settings = currentInputSettings.value
                    when (event.actionMasked) {
                        MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                            // Sync any simultaneous button state changes reported during motion
                            capturedButtonTracker.update(
                                buttonState = event.buttonState,
                                actionMasked = event.actionMasked,
                                actionButton = event.actionButton
                            ).forEach { (btn, down) ->
                                dispatchMappedButton(btn, down)
                            }

                            val (dx, dy) = capturedDeltaAccumulator.accumulate(
                                rawDx = event.x,
                                rawDy = event.y,
                                scale = settings.effectivePhysicalMouseScale
                            )
                            if (dx != 0 || dy != 0) {
                                activity?.moveRedBoxMouseRaw(dx, dy)
                            }
                            true
                        }
                        MotionEvent.ACTION_BUTTON_PRESS,
                        MotionEvent.ACTION_BUTTON_RELEASE,
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_CANCEL -> {
                            capturedButtonTracker.update(
                                buttonState = event.buttonState,
                                actionMasked = event.actionMasked,
                                actionButton = event.actionButton
                            ).forEach { (btn, down) ->
                                dispatchMappedButton(btn, down)
                            }
                            true
                        }
                        MotionEvent.ACTION_SCROLL -> {
                            val vTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                axisValue = event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                                inverted = settings.invertScrollWheel
                            )
                            val hTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                axisValue = event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                                inverted = settings.invertScrollWheel
                            )
                            if (vTicks != 0 || hTicks != 0) {
                                activity?.sendRedBoxMouseScroll(vTicks, hTicks)
                            }
                            true
                        }
                        else -> false
                    }
                }

                // Uncaptured physical OTG/Bluetooth mouse hover & scroll wheel support
                setOnGenericMotionListener { viewRef, event ->
                    if (!PhysicalInputHelper.isPhysicalMouseEvent(event)) return@setOnGenericMotionListener false
                    val settings = currentInputSettings.value
                    when (event.actionMasked) {
                        MotionEvent.ACTION_SCROLL -> {
                            val vTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                axisValue = event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                                inverted = settings.invertScrollWheel
                            )
                            val hTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                axisValue = event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                                inverted = settings.invertScrollWheel
                            )
                            if (vTicks != 0 || hTicks != 0) {
                                activity?.sendRedBoxMouseScroll(vTicks, hTicks)
                                return@setOnGenericMotionListener true
                            }
                            false
                        }
                        MotionEvent.ACTION_HOVER_ENTER -> {
                            hoverLastX = event.x
                            hoverLastY = event.y
                            hoverDeltaAccumulator.reset()
                            true
                        }
                        MotionEvent.ACTION_HOVER_EXIT -> {
                            hoverLastX = Float.NaN
                            hoverLastY = Float.NaN
                            hoverDeltaAccumulator.reset()
                            true
                        }
                        MotionEvent.ACTION_HOVER_MOVE -> {
                            if (settings.relativeMouseMode) {
                                if (!hoverLastX.isNaN() && !hoverLastY.isNaN()) {
                                    val (dx, dy) = hoverDeltaAccumulator.accumulate(
                                        rawDx = event.x - hoverLastX,
                                        rawDy = event.y - hoverLastY,
                                        scale = settings.effectivePhysicalMouseScale
                                    )
                                    if (dx != 0 || dy != 0) {
                                        activity?.moveRedBoxMouseRaw(dx, dy)
                                    }
                                }
                                hoverLastX = event.x
                                hoverLastY = event.y
                            } else {
                                val w = viewRef.width.coerceAtLeast(1).toFloat()
                                val h = viewRef.height.coerceAtLeast(1).toFloat()
                                val normX = ((event.x / w) * 32767f).toInt().coerceIn(0, 32767)
                                val normY = ((event.y / h) * 32767f).toInt().coerceIn(0, 32767)
                                activity?.moveRedBoxMouseAbsolute(normX, normY)
                            }
                            true
                        }
                        else -> false
                    }
                }

                holder.addCallback(
                    object : SurfaceHolder.Callback {
                        private var lastSentWidth = -1
                        private var lastSentHeight = -1

                        override fun surfaceCreated(holder: SurfaceHolder) {
                            currentOnSurfaceViewReady.value(surfaceView)
                            Log.d("RedBoxDisplay", "RedBox display surface created (RGE=$isRge)")

                            val frame = holder.surfaceFrame
                            if (holder.surface.isValid && frame.width() > 0 && frame.height() > 0) {
                                applyRedBoxFrameRate(holder.surface, currentFrameRate.value)
                                lastSentWidth = frame.width()
                                lastSentHeight = frame.height()
                                activity?.setQemuDisplaySurface(
                                    surface = holder.surface,
                                    width = frame.width(),
                                    height = frame.height(),
                                    pixelFormat = 0,
                                    refreshRate = display?.refreshRate ?: 60f
                                )
                                onSurfaceReady(holder.surface)
                            }
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int
                        ) {
                            Log.d("RedBoxDisplay", "RedBox display surface changed: ${width}x${height} (RGE=$isRge)")

                            if (holder.surface.isValid && width > 0 && height > 0) {
                                if (isRge && width == lastSentWidth && height == lastSentHeight) {
                                    onSurfaceReady(holder.surface)
                                    return
                                }
                                applyRedBoxFrameRate(holder.surface, currentFrameRate.value)
                                lastSentWidth = width
                                lastSentHeight = height
                                activity?.setQemuDisplaySurface(
                                    surface = holder.surface,
                                    width = width,
                                    height = height,
                                    pixelFormat = format,
                                    refreshRate = display?.refreshRate ?: 60f
                                )
                                onSurfaceReady(holder.surface)
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            Log.d("RedBoxDisplay", "RedBox display surface destroyed (RGE=$isRge)")
                            lastSentWidth = -1
                            lastSentHeight = -1
                            releaseCapturedButtons()

                            activity?.setQemuDisplaySurface(null)
                            Log.d("RedBoxDisplay", "Native display Surface cleared")

                            currentOnSurfaceViewReady.value(null)
                            onSurfaceDestroyed()
                        }
                    }
                )
            }
        },
        update = { surfaceView ->
            currentOnSurfaceViewReady.value(surfaceView)
            // v2.0.0: Sync Android hardware mouse cursor lock cleanly without polling synchronously
            try {
                if (surfaceView is RedBoxRgeSurfaceView) {
                    surfaceView.desiredPointerCapture = pointerCaptureEnabled
                }
                if (pointerCaptureEnabled && !surfaceView.hasPointerCapture()) {
                    surfaceView.requestFocus()
                    surfaceView.requestPointerCapture()
                } else if (!pointerCaptureEnabled && surfaceView.hasPointerCapture()) {
                    surfaceView.releasePointerCapture()
                }
            } catch (t: Throwable) {
                Log.w("RedBoxDisplay", "Pointer capture toggle skipped: ${t.message}")
            }

            val currentSurface = surfaceView.holder.surface
            if (currentSurface.isValid) {
                applyRedBoxFrameRate(currentSurface, preferredFrameRate)
            }

            if (refreshRequest > lastAppliedRefresh) {
                lastAppliedRefresh = refreshRequest
                val holder = surfaceView.holder
                val surface = holder.surface

                if (surface.isValid) {
                    applyRedBoxFrameRate(surface, preferredFrameRate)
                    val frame = holder.surfaceFrame
                    val activity = surfaceView.context as? MainActivity

                    activity?.setQemuDisplaySurface(
                        surface = surface,
                        width = frame.width(),
                        height = frame.height(),
                        pixelFormat = 0,
                        refreshRate = surfaceView.display?.refreshRate ?: 60f
                    )

                    Log.d(
                        "RedBoxDisplay",
                        "Manual display refresh sent to QEMU: ${frame.width()}x${frame.height()}"
                    )
                }
            }
        }
    )
}

/** Android 11+ display frame-rate hint. Does not cap QEMU's guest FPS. */
private fun applyRedBoxFrameRate(surface: Surface, fps: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && surface.isValid) {
        try {
            surface.setFrameRate(
                fps.toFloat(),
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
            )
        } catch (e: Exception) {
            Log.w("RedBoxDisplay", "Frame-rate hint not supported", e)
        }
    }
}
