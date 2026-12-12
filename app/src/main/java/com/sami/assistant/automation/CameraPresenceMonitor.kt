package com.sami.assistant.automation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import kotlin.math.abs

enum class CameraPresenceState {
    OFF,
    STARTING,
    PRESENT,
    AWAY,
    ERROR
}

class CameraPresenceMonitor(
    private val context: Context,
    private val onStateChange: (CameraPresenceState, String?) -> Unit,
    private val onPresenceTrigger: (event: String) -> Unit
) {
    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null

    private var prevLumaSample: ByteArray? = null
    private var lastSampleAtMs: Long = 0L
    private var lastPresentAtMs: Long = 0L
    private var wasAway: Boolean = false

    fun start(): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            onStateChange(CameraPresenceState.ERROR, "ক্যামেরা প্রহরার জন্য ক্যামেরার অনুমতি প্রয়োজন।")
            return false
        }

        stop()
        onStateChange(CameraPresenceState.STARTING, null)

        val cm = context.getSystemService(CameraManager::class.java)
        val frontCameraId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            } ?: cm.cameraIdList.firstOrNull()
        }.getOrNull()

        if (frontCameraId == null) {
            onStateChange(CameraPresenceState.ERROR, "ফোনে ফ্রন্ট ক্যামেরা খুঁজে পাওয়া যায়নি।")
            return false
        }

        val thread = HandlerThread("SamiCameraPresence").apply { start() }
        handlerThread = thread
        val handler = Handler(thread.looper)
        bgHandler = handler

        val reader = ImageReader.newInstance(160, 120, ImageFormat.YUV_420_888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ imgReader ->
            val img = imgReader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastSampleAtMs < 1500L) return@setOnImageAvailableListener
                lastSampleAtMs = now

                val yPlane = img.planes.firstOrNull() ?: return@setOnImageAvailableListener
                val buf = yPlane.buffer
                val size = buf.remaining().coerceAtMost(19200)
                val curr = ByteArray(size)
                buf.get(curr)

                val prev = prevLumaSample
                val motion = if (prev == null) {
                    12.0
                } else {
                    val len = minOf(prev.size, curr.size)
                    var diff = 0L
                    var idx = 0
                    while (idx < len) {
                        val a = prev[idx].toInt() and 0xFF
                        val b = curr[idx].toInt() and 0xFF
                        diff += abs(a - b)
                        idx += 8 // Fast subsampled check
                    }
                    val count = (len + 7) / 8
                    if (count > 0) diff.toDouble() / count else 0.0
                }
                prevLumaSample = curr

                if (motion >= 3.8) {
                    lastPresentAtMs = now
                    if (wasAway) {
                        wasAway = false
                        onStateChange(CameraPresenceState.PRESENT, null)
                        onPresenceTrigger("returned_camera")
                    } else {
                        onStateChange(CameraPresenceState.PRESENT, null)
                    }
                } else if (!wasAway && lastPresentAtMs > 0L && now - lastPresentAtMs >= 15_000L) {
                    wasAway = true
                    onStateChange(CameraPresenceState.AWAY, null)
                    onPresenceTrigger("away_camera")
                }
            } finally {
                img.close()
            }
        }, handler)

        return try {
            cm.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    lastPresentAtMs = System.currentTimeMillis()
                    wasAway = false
                    createSession(camera, reader, handler)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    onStateChange(CameraPresenceState.OFF, null)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    onStateChange(CameraPresenceState.ERROR, "ক্যামেরা অন্য অ্যাপে ব্যস্ত আছে।")
                }
            }, handler)
            true
        } catch (_: SecurityException) {
            onStateChange(CameraPresenceState.ERROR, "ক্যামেরার অনুমতি মেলেনি।")
            false
        } catch (_: Exception) {
            onStateChange(CameraPresenceState.ERROR, "ক্যামেরা প্রহরা চালু করা যায়নি।")
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun createSession(camera: CameraDevice, reader: ImageReader, handler: Handler) {
        try {
            val surface = reader.surface
            val reqBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    runCatching {
                        session.setRepeatingRequest(reqBuilder.build(), null, handler)
                        onStateChange(CameraPresenceState.PRESENT, null)
                    }.onFailure {
                        onStateChange(CameraPresenceState.ERROR, "ক্যামেরা প্রহরা শুরু করা যায়নি।")
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onStateChange(CameraPresenceState.ERROR, "ক্যামেরা কনফিগারেশন ব্যর্থ হয়েছে।")
                }
            }, handler)
        } catch (_: Exception) {
            onStateChange(CameraPresenceState.ERROR, "ক্যামেরা সেশন তৈরি করা যায়নি।")
        }
    }

    fun stop() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        bgHandler = null
        prevLumaSample = null
        lastSampleAtMs = 0L
        lastPresentAtMs = 0L
        wasAway = false
        onStateChange(CameraPresenceState.OFF, null)
    }
}
