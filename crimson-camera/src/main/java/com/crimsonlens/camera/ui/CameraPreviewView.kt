package com.crimsonlens.camera.ui

import android.graphics.Color
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.crimsonlens.camera.CameraController

/**
 * Hosts the filtered camera output. The SurfaceView is only an EGL window target: the frames are
 * drawn by [CameraController]'s GL pipeline into this window surface. Attaching/detaching goes
 * through the controller so the swap to the Tune screen preview never recreates the camera.
 */
@Composable
fun CameraPreviewView(controller: CameraController, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                setBackgroundColor(Color.BLACK)
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        // Attach happens in surfaceChanged, which always follows with real sizes.
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        controller.attachPreview(holder.surface, width, height)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        controller.detachPreview(holder.surface)
                    }
                })
            }
        }
    )
}
