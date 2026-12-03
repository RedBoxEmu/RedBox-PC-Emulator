package com.rimvydop.redboxpcemulator

import android.util.Log
import android.os.Build
import androidx.compose.runtime.rememberUpdatedState
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.libsdl.app.SDLActivity

@Composable
fun VMDisplay(
    modifier: Modifier = Modifier,
    refreshRequest: Int = 0,
    preferredFrameRate: Int = 0,
    isRge: Boolean = true,
    onSurfaceViewReady: (SurfaceView?) -> Unit = {},
    onSurfaceReady: (Surface) -> Unit = {},
    onSurfaceDestroyed: () -> Unit = {}
) {
    val currentFrameRate = rememberUpdatedState(preferredFrameRate)
    val currentOnSurfaceViewReady = rememberUpdatedState(onSurfaceViewReady)
    AndroidView(
        modifier = modifier,

        factory = { context ->

            val activity =
                context as? MainActivity

            val surfaceView = if (isRge) {
                android.view.SurfaceView(context).apply {
                    setZOrderMediaOverlay(true)
                    holder.setFormat(android.graphics.PixelFormat.RGBA_8888)
                    Log.d("RedBoxDisplay", "RGE (Experimental/Beta) Pure Native SurfaceView attached (Zero SDL Overhead)")
                }
            } else {
                SDLActivity.ExSDLSurface(context).apply {
                    SDLActivity.setRedBoxSurface(this)
                    Log.d("RedBoxDisplay", "SDL Legacy ExSDLSurface attached to SDLActivity")
                }
            }

            currentOnSurfaceViewReady.value(surfaceView)

            surfaceView.apply {
                holder.addCallback(
                    object : SurfaceHolder.Callback {

                        override fun surfaceCreated(
                            holder: SurfaceHolder
                        ) {
                            currentOnSurfaceViewReady.value(surfaceView)
                            Log.d(
                                "RedBoxDisplay",
                                "RedBox display surface created (RGE=$isRge)"
                            )

                            if (holder.surface.isValid) {
                                applyRedBoxFrameRate(holder.surface, currentFrameRate.value)
                                val frame = holder.surfaceFrame
                                activity?.setQemuDisplaySurface(
                                    surface = holder.surface,
                                    width = frame.width(),
                                    height = frame.height(),
                                    pixelFormat = 0,
                                    refreshRate = display?.refreshRate ?: 60f
                                )

                                Log.d(
                                    "RedBoxDisplay",
                                    "Android Surface sent to native C++ (RGE=$isRge)"
                                )

                                onSurfaceReady(
                                    holder.surface
                                )
                            }
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int
                        ) {
                            Log.d(
                                "RedBoxDisplay",
                                "RedBox display surface changed: ${width}x${height} (RGE=$isRge)"
                            )

                            if (holder.surface.isValid) {
                                activity?.setQemuDisplaySurface(
                                    surface = holder.surface,
                                    width = width,
                                    height = height,
                                    pixelFormat = format,
                                    refreshRate = display?.refreshRate ?: 60f
                                )

                                onSurfaceReady(
                                    holder.surface
                                )
                            }
                        }

                        override fun surfaceDestroyed(
                            holder: SurfaceHolder
                        ) {
                            Log.d(
                                "RedBoxDisplay",
                                "RedBox display surface destroyed (RGE=$isRge)"
                            )

                            activity?.setQemuDisplaySurface(
                                null
                            )

                            Log.d(
                                "RedBoxDisplay",
                                "Native display Surface cleared"
                            )

                            currentOnSurfaceViewReady.value(null)
                            onSurfaceDestroyed()
                        }
                    }
                )
            }
        },
        update = { surfaceView ->
            currentOnSurfaceViewReady.value(surfaceView)
            // Apply preference without recreating the SDL Surface.
            val currentSurface = surfaceView.holder.surface
            if (currentSurface.isValid) {
                applyRedBoxFrameRate(currentSurface, preferredFrameRate)
            }
            // RedBox v0.2.1 - manual display refresh.
            // Reading refreshRequest makes AndroidView's update block run when
            // the toolbar Refresh button increments it. The existing SDL
            // Surface is preserved; we simply resend its current metadata to
            // QEMU so the display bridge can redraw without restarting the VM.
            if (refreshRequest > 0) {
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
