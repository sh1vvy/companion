package com.sh1vvy.companion.muse

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.view.Surface

/** A single activation's encoder input. Close must synchronously revoke delivery, including pending frames. */
internal interface CallVideoInput : AutoCloseable {
    val surface: Surface
}

/** Feed only the call's in-memory input. Never fall back to another lens or a file. */
internal class FrontCamera(private val context: Context, private val input: CallVideoInput) : CameraTrack {
    private val main = Handler(Looper.getMainLooper())
    private var device: CameraDevice? = null
    @Volatile private var closed = false

    @Suppress("DEPRECATION") // Camera2's handler overload also supports API 26 and 27.
    override fun start(live: () -> Unit, failed: () -> Unit) {
        val manager = context.getSystemService(CameraManager::class.java) ?: return failed()
        val front = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_FRONT
        } ?: return failed()
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return failed()
        val surface = input.surface
        val session = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (closed) return session.close()
                try {
                    val request = session.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                    request.addTarget(surface)
                    session.setRepeatingRequest(request.build(), null, main)
                    live()
                } catch (_: Exception) {
                    failed()
                }
            }
            override fun onConfigureFailed(session: CameraCaptureSession) = failed()
            override fun onClosed(session: CameraCaptureSession) {
                if (!closed) failed()
            }
        }
        manager.openCamera(front, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                if (closed) return camera.close()
                device = camera
                try {
                    camera.createCaptureSession(listOf(surface), session, main)
                } catch (_: Exception) {
                    failed()
                }
            }
            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                failed()
            }
            override fun onError(camera: CameraDevice, error: Int) = onDisconnected(camera)
        }, main)
    }

    override fun close() {
        closed = true
        try {
            input.close()
        } finally {
            // Camera callbacks run on main. Remote hang-up may arrive on the call worker.
            if (Looper.myLooper() == main.looper) device?.close()
            else main.post { device?.close() }
        }
    }
}
