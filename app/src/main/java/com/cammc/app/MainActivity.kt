package com.cammc.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.KeyEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat

class GridView(context: Context) : View(context) {
    private val paint = Paint().apply {
        color = Color.argb(150, 255, 255, 255)
        strokeWidth = 2f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..2) {
            canvas.drawLine(w * i / 3, 0f, w * i / 3, h, paint)
            canvas.drawLine(0f, h * i / 3, w, h * i / 3, paint)
        }
    }
}

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var bar: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var panelLabel: TextView
    private lateinit var seek: SeekBar
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null

    private val buttons = mutableMapOf<String, Button>()
    private var active: String? = null

    private var hasManual = false
    private var isoMin = 100
    private var isoMax = 100
    private var ssMin = 1000000L
    private var ssMax = 1000000L
    private var hasFocus = false
    private var focusMin = 0f
    private var evSupported = false
    private var evMin = 0
    private var evMax = 0
    private var evStep = 1f
    private var hasAeLock = false

    private var manualIso: Int? = null
    private var manualShutter: Long? = null
    private var manualFocus: Float? = null
    private var aeLock = false
    private var evIndex = 0

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else Toast.makeText(this, "Camera permission is needed", Toast.LENGTH_LONG).show()
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        previewView = PreviewView(this)
        root.addView(previewView)
        root.addView(GridView(this))

        val shutter = Button(this).apply {
            text = "CLICK"
            setOnClickListener { takePhoto() }
        }
        val shutterParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = 120
        }
        root.addView(shutter, shutterParams)

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = HorizontalScrollView(this).apply {
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            isHorizontalScrollBarEnabled = false
            addView(bar)
        }
        root.addView(
            scroll,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(56)).apply {
                gravity = Gravity.TOP
            }
        )

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setPadding(dp(16), dp(8), dp(16), dp(8))
            visibility = View.GONE
        }
        panelLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        seek = SeekBar(this)
        panel.addView(panelLabel)
        panel.addView(seek)
        root.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(56)
            }
        )
        setContentView(root)

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val name = active ?: return
                panelLabel.text = labelFor(name, p)
                if (!fromUser) return
                when (name) {
                    "ISO" -> {
                        manualIso = isoAt(p)
                        if (manualShutter == null) manualShutter = defShutter()
                        applyOptions()
                    }
                    "SHUTTER" -> {
                        manualShutter = ssAt(p)
                        if (manualIso == null) manualIso = defIso()
                        applyOptions()
                    }
                    "EV" -> {
                        evIndex = evMin + p
                        try {
                            camera?.cameraControl?.setExposureCompensationIndex(evIndex)
                        } catch (e: Exception) {
                        }
                    }
                    "FOCUS" -> {
                        manualFocus = focusMin * p / 100f
                        applyOptions()
                    }
                }
                refreshButtons()
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return true
                    val zoom = cam.cameraInfo.zoomState.value ?: return true
                    val maxZoom = minOf(zoom.maxZoomRatio, 10f)
                    val newRatio = (zoom.zoomRatio * detector.scaleFactor)
                        .coerceIn(zoom.minZoomRatio, maxZoom)
                    cam.cameraControl.setZoomRatio(newRatio)
                    return true
                }
            })
        previewView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            true
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera()
        else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }
            imageCapture = ImageCapture.Builder().build()
            provider.unbindAll()
            camera = provider.bindToLifecycle(
                this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture
            )
            setupControls()
        }, ContextCompat.getMainExecutor(this))
    }

    // ---------- manual controls ----------

    private fun setupControls() {
        val cam = camera ?: return
        bar.removeAllViews()
        buttons.clear()

        try {
            val info = Camera2CameraInfo.from(cam.cameraInfo)
            val caps = info.getCameraCharacteristic(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
            )
            val manual = caps?.contains(
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
            ) == true
            val isoR = info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
            )
            val ssR = info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
            )
            if (manual && isoR != null && ssR != null) {
                isoMin = isoR.lower
                isoMax = isoR.upper
                ssMin = ssR.lower
                ssMax = minOf(ssR.upper, 1_000_000_000L)
                hasManual = true
            }
            val minFocus = info.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
            ) ?: 0f
            focusMin = minFocus
            hasFocus = minFocus > 0f
            hasAeLock = info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE
            ) == true
        } catch (e: Exception) {
        }

        val ev = cam.cameraInfo.exposureState
        if (ev.isExposureCompensationSupported) {
            evSupported = true
            evMin = ev.exposureCompensationRange.lower
            evMax = ev.exposureCompensationRange.upper
            evStep = ev.exposureCompensationStep.toFloat()
        }

        if (hasManual) {
            addButton("ISO") { select("ISO") }
            addButton("SHUTTER") { select("SHUTTER") }
        }
        if (hasFocus) addButton("FOCUS") { select("FOCUS") }
        if (evSupported) addButton("EV") { select("EV") }
        if (hasAeLock) addButton("AE-L") {
            aeLock = !aeLock
            applyOptions()
            refreshButtons()
        }
        addButton("AUTO") { resetAuto() }
        refreshButtons()
    }

    private fun addButton(name: String, onClick: () -> Unit) {
        val b = Button(this).apply {
            text = name
            textSize = 12f
            setTextColor(Color.WHITE)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { onClick() }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
        ).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
        bar.addView(b, lp)
        buttons[name] = b
    }

    private fun refreshButtons() {
        for ((name, b) in buttons) {
            val on = when (name) {
                "ISO", "SHUTTER" -> manualIso != null
                "EV" -> evIndex != 0
                "FOCUS" -> manualFocus != null
                "AE-L" -> aeLock
                else -> false
            }
            val color = when {
                name == active -> "#EF6C00"
                on -> "#2E7D32"
                else -> "#444444"
            }
            b.setBackgroundColor(Color.parseColor(color))
        }
    }

    private fun select(name: String) {
        if (active == name) {
            active = null
            panel.visibility = View.GONE
            refreshButtons()
            return
        }
        active = name
        panel.visibility = View.VISIBLE
        when (name) {
            "ISO" -> {
                seek.max = 100
                seek.progress = expInv(
                    (manualIso ?: defIso()).toDouble(), isoMin.toDouble(), isoMax.toDouble()
                )
            }
            "SHUTTER" -> {
                seek.max = 100
                seek.progress = expInv(
                    (manualShutter ?: defShutter()).toDouble(), ssMin.toDouble(), ssMax.toDouble()
                )
            }
            "EV" -> {
                seek.max = evMax - evMin
                seek.progress = evIndex - evMin
            }
            "FOCUS" -> {
                seek.max = 100
                seek.progress = (((manualFocus ?: 0f) / focusMin) * 100).toInt().coerceIn(0, 100)
            }
        }
        panelLabel.text = labelFor(name, seek.progress)
        refreshButtons()
    }

    private fun resetAuto() {
        manualIso = null
        manualShutter = null
        manualFocus = null
        aeLock = false
        evIndex = 0
        active = null
        panel.visibility = View.GONE
        applyOptions()
        try {
            camera?.cameraControl?.setExposureCompensationIndex(0)
        } catch (e: Exception) {
        }
        refreshButtons()
    }

    private fun applyOptions() {
        val cam = camera ?: return
        try {
            val b = CaptureRequestOptions.Builder()
            val iso = manualIso
            val ss = manualShutter
            val focus = manualFocus
            if (iso != null && ss != null) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, ss)
            }
            if (focus != null) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
            }
            if (aeLock) {
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
            }
            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(b.build())
        } catch (e: Exception) {
            Toast.makeText(this, "Control error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- value helpers ----------

    private fun expMap(p: Int, min: Double, max: Double): Double =
        min * Math.pow(max / min, p / 100.0)

    private fun expInv(v: Double, min: Double, max: Double): Int =
        (Math.log(v / min) / Math.log(max / min) * 100).toInt().coerceIn(0, 100)

    private fun defIso(): Int = 200.coerceIn(isoMin, isoMax)

    private fun defShutter(): Long = 16_666_666L.coerceIn(ssMin, ssMax)

    private fun isoAt(p: Int): Int =
        Math.round(expMap(p, isoMin.toDouble(), isoMax.toDouble())).toInt().coerceIn(isoMin, isoMax)

    private fun ssAt(p: Int): Long =
        Math.round(expMap(p, ssMin.toDouble(), ssMax.toDouble())).coerceIn(ssMin, ssMax)

    private fun fmtShutter(ns: Long): String {
        val s = ns / 1_000_000_000.0
        return if (s >= 0.5) String.format("%.1fs", s) else "1/" + Math.round(1.0 / s)
    }

    private fun labelFor(name: String, p: Int): String = when (name) {
        "ISO" -> "ISO ${isoAt(p)}"
        "SHUTTER" -> "SHUTTER ${fmtShutter(ssAt(p))}"
        "EV" -> String.format("EV %+.1f", (evMin + p) * evStep)
        else -> {
            val d = focusMin * p / 100f
            if (d < 0.01f) "FOCUS ∞" else String.format("FOCUS %.2f m", 1f / d)
        }
    }

    // ---------- photo ----------

    private fun takePhoto() {
        val capture = imageCapture ?: return
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "CamMC_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CamMC")
            }
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()

        capture.takePicture(options, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    Toast.makeText(this@MainActivity, "Photo saved", Toast.LENGTH_SHORT).show()
                }

                override fun onError(e: ImageCaptureException) {
                    Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            })
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            takePhoto()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
