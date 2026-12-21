package com.rimvydop.redboxpcemulator

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout

/**
 * RedBox v2.0.0 External Monitor Desktop Mode (HDMI / USB-C / Wireless Presentation).
 *
 * Projects the active VM display Surface directly onto an attached external monitor while
 * turning the Android phone/tablet screen into a dedicated touch/trackpad controller!
 */
class RedBoxExternalDisplayPresentation(
    outerContext: Context,
    display: Display,
    private val onSurfaceReady: (Surface, Int, Int, Float) -> Unit,
    private val onSurfaceCleared: () -> Unit
) : Presentation(outerContext, display) {

    private var surfaceView: SurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
        }
        val sv = SurfaceView(context).apply {
            holder.setFormat(PixelFormat.RGBA_8888)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    if (holder.surface.isValid) {
                        val rect = holder.surfaceFrame
                        val hz = display?.refreshRate ?: 60f
                        onSurfaceReady(holder.surface, rect.width(), rect.height(), hz)
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    if (holder.surface.isValid) {
                        val hz = display?.refreshRate ?: 60f
                        onSurfaceReady(holder.surface, width, height, hz)
                    }
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    onSurfaceCleared()
                }
            })
        }
        surfaceView = sv
        root.addView(
            sv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)
    }

    fun activeSurfaceView(): SurfaceView? = surfaceView
}

object RedBoxExternalDisplayHelper {
    private const val TAG = "RedBoxExtDisplay"

    fun findExternalPresentationDisplay(context: Context): Display? {
        return try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null
            val presentationDisplays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            presentationDisplays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
                ?: dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
        } catch (t: Throwable) {
            Log.w(TAG, "External display query failed: ${t.message}")
            null
        }
    }
}
