package com.cammc.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.GestureDetector
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalCamera2Interop::class)
abstract class CamCore : AppCompatActivity() {

    // ---------- views (created by MainActivity) ----------
    internal lateinit var sfx: SoundFx
    internal lateinit var rootView: FrameLayout
    internal lateinit var previewView: PreviewView
    internal lateinit var frame: FrameLayout
    internal lateinit var grid: GridView
    internal lateinit var peakView: PeakView
    internal lateinit var histView: HistogramView
    internal lateinit var countdown: CountdownView
    internal lateinit var ring: RingScroll
    internal lateinit var bar: LinearLayout
    internal lateinit var panelBox: ValuePanel
    internal lateinit var shutterBtn: ShutterView
    internal lateinit var statusCircle: StatusCircle
    internal lateinit var bottomRow: LinearLayout
    internal lateinit var bwBtn: Button
    internal lateinit var zoomBtn: Button
    internal lateinit var resetBtn: Button
    internal lateinit var lensBox: LinearLayout
    internal val lensBtns = mutableListOf<Button>()
    internal lateinit var msgView: TextView
    internal lateinit var focusRing: View
    internal lateinit var meterMark: View
    internal lateinit var scaleDetector: ScaleGestureDetector
    internal lateinit var tapDetector: GestureDetector
    internal var uiReady = false

    internal val uiHandler = Handler(Looper.getMainLooper())
    internal var meterRestore: Runnable? = null

    // ---------- camera objects ----------
    internal var cameraProvider: ProcessCameraProvider? = null
    internal var preview: Preview? = null
    internal var imageCapture: ImageCapture? = null
    internal var analysis: ImageAnalysis? = null
    internal var analysisBound = false
    internal var camera: Camera? = null
    internal var controlsReady = false
    internal var currentSelector: CameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    internal var lensOpts: List<LensOpt> = emptyList()
    internal var lensIndex = 0
    internal var previewCompat = false
    internal var active: String? = null
    internal val analysisExec = Executors.newSingleThreadExecutor()

    // ---------- capabilities ----------
    internal var hasManual = false
    internal var isoMin = 100
    internal var isoMax = 100
    internal var ssMin = 1000000L
    internal var ssMax = 1000000L
    internal var hasFocus = false
    internal var hasAf = false
    internal var focusMin = 0f
    internal var evSupported = false
    internal var evMin = 0
    internal var evMax = 0
    internal var evStep = 1f
    internal var hasAeLock = false
    internal var hasTorch = false
    internal var hiResSupported = false
    internal var lookSupported = false
    internal var edgeModes = IntArray(0)
    internal var nrModes = IntArray(0)
    internal var toneModes = IntArray(0)
    internal val awbList = mutableListOf(CameraMetadata.CONTROL_AWB_MODE_AUTO)
    internal val speedNames = mutableListOf("QUAL", "FAST")

    // ---------- settings ----------
    internal var manualIso: Int? = null
    internal var manualShutter: Long? = null
    internal var manualFocus: Float? = null
    internal var aeLock = false
    internal var afLock = false
    internal var evIndex = 0
    internal var evHint = false
    internal val ratioNames = listOf("4:3", "3:2", "16:9", "1:1", "CUSTOM")
    internal val ratioValues = listOf(3f / 4f, 2f / 3f, 9f / 16f, 1f, 0.75f)
    internal var ratioIndex = 0
    internal var customRatio = 0.75f
    internal val gridNames = listOf(
        "OFF", "3x3", "4x4", "GOLD", "SPIRAL", "TRIANGLE",
        "DIAG", "CROSS", "PERSP", "SQUARE", "16:9"
    )
    internal var gridMode = 1
    internal var formatList = mutableListOf(ImageCapture.OUTPUT_FORMAT_JPEG)
    internal var formatIndex = 0
    internal val bracketModes = mutableListOf("OFF")
    internal var bracketIndex = 0
    internal val bracket1Modes = mutableListOf("OFF")
    internal var bracket1Index = 0
    internal val bracket2Modes = mutableListOf("OFF")
    internal var bracket2Index = 0
    internal var combineOn = false
    internal var bracketing = false
    internal var merging = false
    internal var capturing = false
    internal var soundOn = true
    internal var bwOn = false
    internal val colorNames = listOf("OFF", "SOFT", "NATURAL")
    internal var colorIndex = 0
    internal val bokehNames = mutableListOf("OFF", "RADIAL")
    internal var bokehIndex = 0
    internal var apertureP = 15
    internal var edgeP = 60
    internal var subjU = 0.5f
    internal var subjV = 0.5f
    internal val meterNames = mutableListOf("MATRIX")
    internal var meterIndex = 0
    internal var meterU = 0.5f
    internal var meterV = 0.5f
    internal var hwMeter = false
    internal var meterOffset = 0
    internal var meterLoopOn = false
    internal var tapExpLoops = 0
    internal var tapExpStable = 0
    internal var hiRes = false
    internal val lookNames = listOf("STD", "NATURAL", "NEUTRAL")
    internal var lookIndex = 0
    internal var awbIndex = 0
    internal var speedIndex = 0
    internal var lightIndex = 0
    internal var peakIndex = 0
    internal var peakLevel = 20
    internal var histIndex = 0
    internal var torchOn = false
    internal val timerSecs = intArrayOf(0, 3, 5, 10)
    internal var timerIndex = 0
    internal var timerLeft = 0
    internal var timerRunning = false

    internal val frameAnalyzer = FrameAnalyzer(
        { s -> runOnUiThread { if (uiReady) histView.update(s) } },
        { b, r -> runOnUiThread { if (uiReady) peakView.update(b, r) } }
    )

    internal val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else say("Camera permission is needed", true)
        }

    // ---------- hooks implemented by MainActivity ----------
    internal abstract fun say(text: String, slow: Boolean = false)
    internal abstract fun showBusy(label: String = "")
    internal abstract fun hideBusy()
    internal abstract fun finishOk()
    internal abstract fun finishFail(msg: String)
    internal abstract fun refreshButtons()
    internal abstract fun updateBottomRow()
    internal abstract fun closePanel()
    internal abstract fun setupControls()
    internal abstract fun syncPreviewMode()
    internal abstract fun updateMeterMark()
    internal abstract fun updateFrame()

    // ---------- helpers ----------
    internal fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    internal fun currentRatio(): Float =
        if (ratioIndex == 4) customRatio else ratioValues[ratioIndex]

    internal fun defIso(): Int = 200.coerceIn(isoMin, isoMax)

    internal fun defShutter(): Long = 16_666_666L.coerceIn(ssMin, ssMax)

    internal fun isoAt(p: Int): Int =
        Math.round(expMap(p, isoMin.toDouble(), isoMax.toDouble())).toInt().coerceIn(isoMin, isoMax)

    internal fun ssAt(p: Int): Long =
        Math.round(expMap(p, ssMin.toDouble(), ssMax.toDouble())).coerceIn(ssMin, ssMax)

    internal fun apertureStrength(): Float {
        val f = fNumber(apertureP)
        val s = (1f / f - 1f / 16f) / (1f / 1.4f - 1f / 16f)
        return s.coerceIn(0f, 1f)
    }

    // ---------- typed values ----------
    internal fun applyTyped(name: String, text: String): Boolean {
        when (name) {
            "ISO" -> {
                val v = parseNum(text) ?: return false
                manualIso = v.toInt().coerceIn(isoMin, isoMax)
                if (manualShutter == null) manualShutter = defShutter()
                applyOptions()
            }
            "SHUTTER" -> {
                val s = parseShutter(text) ?: return false
                if (s <= 0.0) return false
                manualShutter = Math.round(s * 1_000_000_000.0).coerceIn(ssMin, ssMax)
                if (manualIso == null) manualIso = defIso()
                applyOptions()
            }
            "FOCUS" -> {
                val t = text.trim().lowercase()
                if (t.startsWith("inf") || t == "∞") {
                    manualFocus = 0f
                } else {
                    val m = parseNum(t) ?: return false
                    if (m <= 0.0) return false
                    manualFocus = (1.0 / m).toFloat().coerceIn(0f, focusMin)
                }
                applyOptions()
            }
            "EV" -> {
                val st = parseNum(text) ?: return false
                evIndex = Math.round(st / evStep).toInt().coerceIn(evMin, evMax)
                if (manualIso != null) applyOptions() else applyEv()
            }
            "APERT" -> {
                val f = parseNum(text) ?: return false
                apertureP = fNumberToProgress(f.toFloat().coerceIn(1.4f, 16f))
            }
            "EDGE" -> {
                val v = parseNum(text) ?: return false
                edgeP = v.toInt().coerceIn(0, 100)
            }
            "PKLVL" -> {
                val v = parseNum(text) ?: return false
                peakLevel = v.toInt().coerceIn(0, 100)
                frameAnalyzer.level = peakLevel
            }
            "RATIO" -> {
                val r = parseRatio(text) ?: return false
                customRatio = r.coerceIn(0.3f, 1.6f)
                updateFrame()
                bindCamera()
            }
            else -> return false
        }
        return true
    }

    // ---------- lenses and formats ----------
    internal fun scanLenses(provider: ProcessCameraProvider) {
        val r = Lenses.scan(provider)
        lensOpts = r.opts
        lensIndex = r.startIndex
        currentSelector = Lenses.selectorFor(lensOpts[lensIndex])
    }

    internal fun refreshFormats(provider: ProcessCameraProvider) {
        val formats = mutableListOf(ImageCapture.OUTPUT_FORMAT_JPEG)
        try {
            val caps = ImageCapture.getImageCaptureCapabilities(
                provider.getCameraInfo(currentSelector)
            )
            val supported = caps.supportedOutputFormats
            if (supported.contains(ImageCapture.OUTPUT_FORMAT_RAW)) {
                formats.add(ImageCapture.OUTPUT_FORMAT_RAW)
            }
            if (supported.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)) {
                formats.add(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
            }
        } catch (e: Exception) {
        }
        val old = formatList.getOrNull(formatIndex)
        formatList = formats
        val idx = if (old != null) formats.indexOf(old) else 0
        formatIndex = if (idx < 0) 0 else idx
    }

    internal fun switchLens(i: Int) {
        if (bracketing || merging || capturing) return
        if (i == lensIndex || i !in lensOpts.indices) return
        val provider = cameraProvider ?: return
        val o = lensOpts[i]
        lensIndex = i
        currentSelector = Lenses.selectorFor(o)
        resetState()
        refreshFormats(provider)
        buildPreview()
        buildImageCapture()
        controlsReady = false
        bindCamera()
        try {
            camera?.cameraControl?.setZoomRatio(o.zoom)
        } catch (e: Exception) {
        }
        updateBottomRow()
        refreshButtons()
        val mm = if (o.eqMm > 0f) "  (~${o.eqMm.toInt()}mm equivalent)" else ""
        say("Lens ${o.label}$mm")
    }

    // ---------- camera build and bind ----------
    internal fun pickFpsRange(provider: ProcessCameraProvider): Range<Int>? {
        if (lightIndex == 0) return null
        return try {
            val info = Camera2CameraInfo.from(provider.getCameraInfo(currentSelector))
            val ranges = info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
            )
            var best: Range<Int>? = null
            if (ranges != null) {
                for (r in ranges) {
                    val cur = best
                    if (lightIndex == 1) {
                        if (r.upper < 30) continue
                        if (cur == null ||
                            abs(r.lower - 24) < abs(cur.lower - 24) ||
                            (abs(r.lower - 24) == abs(cur.lower - 24) && r.upper > cur.upper)
                        ) {
                            best = r
                        }
                    } else {
                        if (r.upper < 24) continue
                        if (cur == null ||
                            r.lower < cur.lower ||
                            (r.lower == cur.lower && r.upper > cur.upper)
                        ) {
                            best = r
                        }
                    }
                }
            }
            best
        } catch (e: Exception) {
            null
        }
    }

    internal fun buildPreview() {
        val provider = cameraProvider ?: return
        val b = Preview.Builder().setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build()
        )
        val fps = pickFpsRange(provider)
        if (fps != null) {
            try {
                Camera2Interop.Extender(b)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
            } catch (e: Exception) {
            }
        }
        preview = b.build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
    }

    internal fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider
            scanLenses(provider)
            formatIndex = 0
            refreshFormats(provider)
            buildPreview()
            buildImageCapture()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    internal fun buildImageCapture() {
        val format = formatList[formatIndex]
        val builder = ImageCapture.Builder().setOutputFormat(format)
        if (format == ImageCapture.OUTPUT_FORMAT_JPEG) {
            val sel = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
            if (hiRes) {
                sel.setAllowedResolutionMode(
                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                )
            }
            val mode = when (speedNames[speedIndex]) {
                "FAST" -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                "ZSL" -> ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
                else -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            }
            builder.setResolutionSelector(sel.build())
                .setCaptureMode(mode)
                .setJpegQuality(100)
        }
        imageCapture = builder.build()
    }

    internal fun buildAnalysis() {
        val a = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        a.setAnalyzer(analysisExec, frameAnalyzer)
        analysis = a
    }

    internal fun applyOverlayState() {
        frameAnalyzer.histMode = histIndex
        frameAnalyzer.peakMode = peakIndex
        frameAnalyzer.level = peakLevel
        histView.mode = histIndex
        histView.visibility = if (histIndex != 0) View.VISIBLE else View.GONE
        peakView.visibility = if (peakIndex != 0) View.VISIBLE else View.GONE
        if (peakIndex == 0) peakView.update(null, 0)
    }

    internal fun syncAnalysis() {
        applyOverlayState()
        val need = histIndex != 0 || peakIndex != 0
        if (need == analysisBound) return
        val before = imageCapture?.resolutionInfo?.resolution
        if (need) buildAnalysis() else analysis = null
        bindCamera()
        if (need && before != null) {
            uiHandler.postDelayed({
                val after = imageCapture?.resolutionInfo?.resolution
                if (after != null &&
                    after.width.toLong() * after.height < before.width.toLong() * before.height * 7 / 10
                ) {
                    say("HIST/PEAK lowers the photo size on this phone. Turn them off for full size.", true)
                }
            }, 1000L)
        }
    }

    internal fun bindCamera() {
        val provider = cameraProvider ?: return
        val p = preview ?: return
        val ic = imageCapture ?: return
        val r = currentRatio()
        val keepZoom = camera?.cameraInfo?.zoomState?.value?.zoomRatio
        val viewPort = ViewPort.Builder(
            Rational((r * 1000).toInt(), 1000),
            previewView.display?.rotation ?: Surface.ROTATION_0
        ).setScaleType(ViewPort.FILL_CENTER).build()
        val gb = UseCaseGroup.Builder().setViewPort(viewPort).addUseCase(p).addUseCase(ic)
        val an = analysis
        if (an != null) gb.addUseCase(an)
        val group = gb.build()
        try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(this, currentSelector, group)
            analysisBound = an != null
        } catch (e: Exception) {
            if (an != null) {
                analysis = null
                analysisBound = false
                histIndex = 0
                peakIndex = 0
                applyOverlayState()
                say("HIST/PEAK can't run together with photos on this phone", true)
                refreshButtons()
                bindCamera()
            } else if (hiRes) {
                hiRes = false
                buildImageCapture()
                say("HI-RES is not supported with this setup", true)
                refreshButtons()
                bindCamera()
            } else {
                say("Camera error: ${e.message}", true)
            }
            return
        }
        if (keepZoom != null && keepZoom > 1.01f) {
            try {
                camera?.cameraControl?.setZoomRatio(keepZoom)
            } catch (e: Exception) {
            }
        }
        if (torchOn) {
            try {
                camera?.cameraControl?.enableTorch(true)
            } catch (e: Exception) {
            }
        }
        if (!controlsReady) {
            controlsReady = true
            setupControls()
        } else {
            applyOptions()
            updateMeter()
        }
    }

    // ---------- capabilities ----------
    internal fun detectCaps() {
        val cam = camera ?: return
        hasManual = false
        hasFocus = false
        hasAf = false
        focusMin = 0f
        evSupported = false
        hasAeLock = false
        lookSupported = false
        hiResSupported = false
        hasTorch = false
        edgeModes = IntArray(0)
        nrModes = IntArray(0)
        toneModes = IntArray(0)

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
                ssMax = minOf(ssR.upper, 30_000_000_000L)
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
            val afAvail = info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES
            ) ?: IntArray(0)
            hasAf = afAvail.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) &&
                afAvail.contains(CameraMetadata.CONTROL_AF_MODE_AUTO)
            edgeModes = info.getCameraCharacteristic(
                CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES
            ) ?: IntArray(0)
            nrModes = info.getCameraCharacteristic(
                CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES
            ) ?: IntArray(0)
            toneModes = info.getCameraCharacteristic(
                CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
            ) ?: IntArray(0)
            lookSupported = toneModes.contains(CameraMetadata.TONEMAP_MODE_PRESET_CURVE) ||
                edgeModes.size > 1 || nrModes.size > 1

            val awbAvail = info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES
            ) ?: IntArray(0)
            awbList.clear()
            awbList.add(CameraMetadata.CONTROL_AWB_MODE_AUTO)
            val presets = listOf(
                CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
                CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
                CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT,
                CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT,
                CameraMetadata.CONTROL_AWB_MODE_SHADE
            )
            for (m in presets) {
                if (awbAvail.contains(m)) awbList.add(m)
            }

            val map = info.getCameraCharacteristic(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
            )
            val hi = map?.getHighResolutionOutputSizes(ImageFormat.JPEG)
            var hiOk = hi != null && hi.isNotEmpty()
            if (!hiOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                hiOk = info.getCameraCharacteristic(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION
                ) != null
            }
            hiResSupported = hiOk
        } catch (e: Exception) {
        }

        try {
            hasTorch = cam.cameraInfo.hasFlashUnit()
        } catch (e: Exception) {
        }

        speedNames.clear()
        speedNames.add("QUAL")
        speedNames.add("FAST")
        try {
            if (cam.cameraInfo.isZslSupported) speedNames.add("ZSL")
        } catch (e: Exception) {
        }
        if (speedIndex >= speedNames.size) speedIndex = 0

        val ev = cam.cameraInfo.exposureState
        if (ev.isExposureCompensationSupported) {
            evSupported = true
            evMin = ev.exposureCompensationRange.lower
            evMax = ev.exposureCompensationRange.upper
            evStep = ev.exposureCompensationStep.toFloat()
        }

        hwMeter = false
        try {
            val probe = FocusMeteringAction.Builder(
                SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f, 0.3f),
                FocusMeteringAction.FLAG_AE
            ).build()
            if (cam.cameraInfo.isFocusMeteringSupported(probe)) hwMeter = true
        } catch (e: Exception) {
        }
        meterNames.clear()
        meterNames.add("MATRIX")
        if (hwMeter || evSupported) {
            meterNames.add("CENTER")
            meterNames.add("SPOT")
        }

        bracketModes.clear()
        bracketModes.add("OFF")
        if (evSupported || hasManual) {
            bracketModes.add("EXP 3")
            bracketModes.add("EXP 5")
        }
        if (hasFocus) {
            bracketModes.add("FOC 3")
            bracketModes.add("FOC 5")
        }
        bracket1Modes.clear()
        bracket1Modes.add("OFF")
        if ((evSupported || hasManual) && hasFocus) {
            bracket1Modes.add("E3F3")
            bracket1Modes.add("E3F5")
            bracket1Modes.add("E5F3")
            bracket1Modes.add("E5F5")
        }
        bracket2Modes.clear()
        bracket2Modes.add("OFF")
        if (hasFocus) {
            bracket2Modes.add("STK3")
            bracket2Modes.add("STK5")
        }
        if (evSupported || hasManual) {
            bracket2Modes.add("HDR3")
            bracket2Modes.add("HDR5")
        }
        bokehNames.clear()
        bokehNames.add("OFF")
        bokehNames.add("RADIAL")
        if (hasFocus) bokehNames.add("DEPTH")

        if (bracketIndex >= bracketModes.size) bracketIndex = 0
        if (bracket1Index >= bracket1Modes.size) bracket1Index = 0
        if (bracket2Index >= bracket2Modes.size) bracket2Index = 0
        if (bokehIndex >= bokehNames.size) bokehIndex = 0
        if (awbIndex >= awbList.size) awbIndex = 0
        if (meterIndex >= meterNames.size) meterIndex = 0
    }

    // ---------- camera options ----------
    internal fun applyOptions() {
        val cam = camera ?: return
        try {
            val b = CaptureRequestOptions.Builder()
            val iso = manualIso
            val ss = manualShutter
            val focus = manualFocus
            if (iso != null && ss != null) {
                val evScale =
                    if (evSupported) Math.pow(2.0, (evIndex * evStep).toDouble()) else 1.0
                val eff = Math.round(ss * evScale).coerceIn(ssMin, ssMax)
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, eff)
            } else {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON
                )
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, aeLock)
                if (evSupported) {
                    b.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                        (evIndex + meterOffset).coerceIn(evMin, evMax)
                    )
                }
            }
            if (focus != null) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
            } else {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    if (afLock) CameraMetadata.CONTROL_AF_MODE_AUTO
                    else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }
            val awb = awbList.getOrElse(awbIndex) { CameraMetadata.CONTROL_AWB_MODE_AUTO }
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, awb)

            if (lookIndex != 0) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO
                )
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_EFFECT_MODE, CameraMetadata.CONTROL_EFFECT_MODE_OFF
                )
                if (toneModes.contains(CameraMetadata.TONEMAP_MODE_PRESET_CURVE)) {
                    b.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_PRESET_CURVE
                    )
                    b.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_PRESET_CURVE,
                        CameraMetadata.TONEMAP_PRESET_CURVE_SRGB
                    )
                }
                val wantEdge =
                    if (lookIndex == 2) CameraMetadata.EDGE_MODE_OFF
                    else CameraMetadata.EDGE_MODE_FAST
                if (edgeModes.contains(wantEdge)) {
                    b.setCaptureRequestOption(CaptureRequest.EDGE_MODE, wantEdge)
                }
                val wantNr =
                    if (lookIndex == 2 &&
                        nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)
                    ) CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL
                    else CameraMetadata.NOISE_REDUCTION_MODE_FAST
                if (nrModes.contains(wantNr)) {
                    b.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, wantNr)
                }
            }
            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(b.build())
        } catch (e: Exception) {
            say("Control error: ${e.message}")
        }
    }

    internal fun applyEv() {
        val cam = camera ?: return
        if (!evSupported) return
        val idx = (evIndex + meterOffset).coerceIn(evMin, evMax)
        try {
            cam.cameraControl.setExposureCompensationIndex(idx)
        } catch (e: Exception) {
        }
        applyOptions()
    }

    // ---------- tap focus, tap exposure and metering ----------
    internal fun mPoint(u: Float, v: Float, size: Float): MeteringPoint {
        val vw = previewView.width.toFloat()
        val vh = previewView.height.toFloat()
        return if (vw > 0f && vh > 0f) {
            previewView.meteringPointFactory.createPoint(u * vw, v * vh, size)
        } else {
            SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(u, v, size)
        }
    }

    internal fun ringColor(c: Int) {
        if (!::focusRing.isInitialized) return
        (focusRing.background as? GradientDrawable)?.setStroke(dp(2), c)
    }

    internal fun tapFocusMeter(mode: String) {
        val cam = camera ?: return
        val wantAf = manualFocus == null
        val wantAe = manualIso == null && !aeLock
        meterRestore?.let { uiHandler.removeCallbacks(it) }
        stopTapExposure()
        ringColor(Color.WHITE)
        try {
            val tap = mPoint(subjU, subjV, 0.12f)
            val aePoint = when {
                !hwMeter -> tap
                mode == "CENTER" -> mPoint(0.5f, 0.5f, 0.6f)
                mode == "SPOT" -> mPoint(meterU, meterV, 0.05f)
                else -> tap
            }
            val hwAe = hwMeter && wantAe
            var builder: FocusMeteringAction.Builder? = null
            if (wantAf) {
                builder = FocusMeteringAction.Builder(tap, FocusMeteringAction.FLAG_AF)
                if (hwAe) builder.addPoint(aePoint, FocusMeteringAction.FLAG_AE)
            } else if (hwAe) {
                builder = FocusMeteringAction.Builder(aePoint, FocusMeteringAction.FLAG_AE)
            }
            if (builder != null) {
                if (afLock || !wantAf) builder.disableAutoCancel()
                val fut = cam.cameraControl.startFocusAndMetering(builder.build())
                fut.addListener({
                    try {
                        val r = fut.get()
                        ringColor(
                            if (!wantAf) Color.parseColor("#FFD54F")
                            else if (r.isFocusSuccessful) Color.parseColor("#34C759")
                            else Color.parseColor("#FF453A")
                        )
                    } catch (e: CancellationException) {
                    } catch (e: Exception) {
                        ringColor(Color.parseColor("#FF453A"))
                    }
                }, ContextCompat.getMainExecutor(this))
            } else {
                ringColor(Color.parseColor("#FFD54F"))
            }
            if (wantAe && !hwMeter && evSupported && meterIndex == 0) startTapExposure()
            if (hwMeter && wantAf && mode != "MATRIX") {
                val r = Runnable { applyHwMeter() }
                meterRestore = r
                uiHandler.postDelayed(r, 5400L)
            }
        } catch (e: Exception) {
        }
    }

    internal val tapExpTick: Runnable = object : Runnable {
        override fun run() {
            if (tapExpLoops <= 0) return
            tapExpLoops--
            try {
                tapExpStep()
            } catch (e: Exception) {
            }
            if (tapExpLoops > 0) uiHandler.postDelayed(this, 260L)
        }
    }

    internal fun startTapExposure() {
        meterU = subjU
        meterV = subjV
        tapExpLoops = 14
        tapExpStable = 0
        uiHandler.removeCallbacks(tapExpTick)
        uiHandler.postDelayed(tapExpTick, 350L)
    }

    internal fun stopTapExposure() {
        tapExpLoops = 0
        uiHandler.removeCallbacks(tapExpTick)
    }

    private fun tapExpStep() {
        if (manualIso != null || aeLock || bracketing || capturing || merging) {
            tapExpLoops = 0
            return
        }
        val pv = previewView
        if (pv.width == 0 || pv.height == 0) return
        val bmp = pv.bitmap ?: return
        val lum = regionLuma(bmp, "SPOT")
        bmp.recycle()
        if (lum < 0f) return
        val userStops = evIndex * evStep
        val target = (118.0 * Math.pow(2.0, (userStops / 2.2f).toDouble()))
            .toFloat().coerceIn(30f, 225f)
        val errStops = (2.2 * Math.log((target / max(lum, 1f)).toDouble()) / Math.log(2.0)).toFloat()
        if (abs(errStops) < 0.12f) {
            tapExpStable++
            if (tapExpStable >= 3) tapExpLoops = 0
            return
        }
        tapExpStable = 0
        val step = errStops * 0.6f / evStep
        var delta = Math.round(step).coerceIn(-3, 3)
        if (delta == 0 && abs(errStops) > 0.2f) delta = if (errStops > 0f) 1 else -1
        if (delta == 0) return
        val newOff = (meterOffset + delta).coerceIn(evMin - evIndex, evMax - evIndex)
        if (newOff == meterOffset) return
        meterOffset = newOff
        applyEv()
    }

    internal fun applyHwMeter() {
        if (!hwMeter) return
        val cam = camera ?: return
        val mode = meterNames.getOrNull(meterIndex) ?: "MATRIX"
        try {
            when (mode) {
                "CENTER" -> cam.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(
                        mPoint(0.5f, 0.5f, 0.6f), FocusMeteringAction.FLAG_AE
                    ).disableAutoCancel().build()
                )
                "SPOT" -> cam.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(
                        mPoint(meterU, meterV, 0.05f), FocusMeteringAction.FLAG_AE
                    ).disableAutoCancel().build()
                )
                else -> if (!afLock) cam.cameraControl.cancelFocusAndMetering()
            }
        } catch (e: Exception) {
        }
    }

    internal fun updateMeter() {
        meterOffset = 0
        applyEv()
        applyHwMeter()
        updateMeterMark()
    }

    internal val meterTick: Runnable = object : Runnable {
        override fun run() {
            if (!meterLoopOn) return
            try {
                doSoftMeter()
            } catch (e: Exception) {
            }
            if (meterLoopOn) uiHandler.postDelayed(this, 600L)
        }
    }

    internal fun startMeterLoop() {
        if (meterLoopOn) return
        meterLoopOn = true
        uiHandler.postDelayed(meterTick, 600L)
    }

    internal fun stopMeterLoop() {
        meterLoopOn = false
        uiHandler.removeCallbacks(meterTick)
    }

    private fun lumaOf(p: Int): Float =
        ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f

    private fun regionLuma(bmp: Bitmap, mode: String): Float {
        val bw = bmp.width
        val bh = bmp.height
        if (bw < 8 || bh < 8) return -1f
        var sum = 0.0
        var wsum = 0.0
        if (mode == "CENTER") {
            val n = 24
            for (j in 0 until n) {
                for (i in 0 until n) {
                    val u = (i + 0.5f) / n
                    val v = (j + 0.5f) / n
                    val dx = u - 0.5f
                    val dy = v - 0.5f
                    val wgt = Math.exp(-((dx * dx + dy * dy) / 0.08).toDouble())
                    val p = bmp.getPixel((u * (bw - 1)).toInt(), (v * (bh - 1)).toInt())
                    sum += wgt * lumaOf(p)
                    wsum += wgt
                }
            }
        } else {
            val half = 0.035f * min(bw, bh)
            val cx = meterU * (bw - 1)
            val cy = meterV * (bh - 1)
            for (j in 0 until 7) {
                for (i in 0 until 7) {
                    val x = (cx + (i - 3) * half / 3f).toInt().coerceIn(0, bw - 1)
                    val y = (cy + (j - 3) * half / 3f).toInt().coerceIn(0, bh - 1)
                    sum += lumaOf(bmp.getPixel(x, y))
                    wsum += 1.0
                }
            }
        }
        return if (wsum > 0.0) (sum / wsum).toFloat() else -1f
    }

    private fun doSoftMeter() {
        val mode = meterNames.getOrNull(meterIndex) ?: return
        if (mode == "MATRIX" || hwMeter) return
        if (!evSupported || manualIso != null || aeLock) return
        if (bracketing || capturing || merging) return
        val pv = previewView
        if (pv.width == 0 || pv.height == 0) return
        val bmp = pv.bitmap ?: return
        val lum = regionLuma(bmp, mode)
        bmp.recycle()
        if (lum < 0f) return
        val userStops = evIndex * evStep
        val target = (118.0 * Math.pow(2.0, (userStops / 2.2f).toDouble()))
            .toFloat().coerceIn(30f, 225f)
        val errStops = (2.2 * Math.log((target / max(lum, 1f)).toDouble()) / Math.log(2.0)).toFloat()
        if (abs(errStops) < 0.12f) return
        val step = errStops * 0.6f / evStep
        var delta = Math.round(step).coerceIn(-3, 3)
        if (delta == 0 && abs(errStops) > 0.2f) delta = if (errStops > 0f) 1 else -1
        if (delta == 0) return
        val newOff = (meterOffset + delta).coerceIn(evMin - evIndex, evMax - evIndex)
        if (newOff == meterOffset) return
        meterOffset = newOff
        applyEv()
    }

    // ---------- zoom, B&W, torch, timer ----------
    internal fun toggleBw() {
        bwOn = !bwOn
        syncPreviewMode()
        refreshButtons()
        say(
            if (bwOn) "B&W ON: JPEG photos are saved in black and white. DNG stays in color."
            else "B&W OFF",
            true
        )
    }

    internal fun toggleZoom() {
        val cam = camera ?: return
        val z = cam.cameraInfo.zoomState.value ?: return
        val cur = z.zoomRatio
        val target = (if (cur < 1.5f) 2f else 1f)
            .coerceIn(z.minZoomRatio, min(z.maxZoomRatio, 10f))
        cam.cameraControl.setZoomRatio(target)
        zoomBtn.text = fmtZoom(target)
        val eq = lensOpts.getOrNull(lensIndex)?.eqMm ?: 0f
        val mm = if (eq > 0f) "  (~${(eq * target).toInt()}mm, 35mm equivalent)" else ""
        say("Zoom ${fmtZoom(target)}$mm")
    }

    internal fun toggleTorch() {
        val cam = camera ?: return
        torchOn = !torchOn
        try {
            cam.cameraControl.enableTorch(torchOn)
        } catch (e: Exception) {
        }
        refreshButtons()
        say(if (torchOn) "Torch ON" else "Torch OFF")
    }

    internal fun cancelTimer() {
        timerRunning = false
        uiHandler.removeCallbacks(timerTick)
        if (::countdown.isInitialized) countdown.hideNow()
    }

    internal val timerTick: Runnable = object : Runnable {
        override fun run() {
            if (!timerRunning) return
            timerLeft--
            if (timerLeft <= 0) {
                timerRunning = false
                countdown.hideNow()
                doCapture()
            } else {
                countdown.show(timerLeft)
                sfx.tick()
                uiHandler.postDelayed(this, 1000L)
            }
        }
    }

    // ---------- reset ----------
    internal fun resetState() {
        manualIso = null
        manualShutter = null
        manualFocus = null
        aeLock = false
        afLock = false
        evIndex = 0
        evHint = false
        lookIndex = 0
        awbIndex = 0
        colorIndex = 0
        bokehIndex = 0
        bracketIndex = 0
        bracket1Index = 0
        bracket2Index = 0
        combineOn = false
        bwOn = false
        apertureP = 15
        edgeP = 60
        subjU = 0.5f
        subjV = 0.5f
        meterIndex = 0
        meterOffset = 0
        meterU = 0.5f
        meterV = 0.5f
        speedIndex = 0
        peakIndex = 0
        peakLevel = 20
        histIndex = 0
        analysis = null
        timerIndex = 0
        cancelTimer()
        stopTapExposure()
        if (torchOn) {
            torchOn = false
            try {
                camera?.cameraControl?.enableTorch(false)
            } catch (e: Exception) {
            }
        }
        active = null
        closePanel()
        stopMeterLoop()
        syncPreviewMode()
        applyOverlayState()
        updateMeterMark()
        Extras.onReset(this)
    }

    internal fun resetAll(resetZoom: Boolean) {
        if (bracketing || merging || capturing) return
        val speedWas = speedIndex
        resetState()
        speedIndex = speedWas
        syncAnalysis()
        applyOptions()
        try {
            camera?.cameraControl?.cancelFocusAndMetering()
        } catch (e: Exception) {
        }
        updateMeter()
        if (resetZoom) {
            try {
                val base = lensOpts.getOrNull(lensIndex)?.zoom ?: 1f
                camera?.cameraControl?.setZoomRatio(base)
                zoomBtn.text = fmtZoom(base)
            } catch (e: Exception) {
            }
        }
        refreshButtons()
        say("Reset: all manual settings are back to auto")
    }

    // ---------- photo ----------
    internal fun outputOptions(
        fileName: String,
        mime: String,
        folder: String
    ): ImageCapture.OutputFileOptions {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            }
        }
        return ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
    }

    internal fun shoot(folder: String?, baseName: String?, onFinished: ((Boolean) -> Unit)?) {
        val capture = imageCapture
        if (capture == null) {
            onFinished?.invoke(false)
            return
        }
        val format = formatList[formatIndex]
        val base = baseName ?: "CamMC_${System.currentTimeMillis()}"
        val dir = folder ?: "Pictures/CamMC"
        val expected = if (format == ImageCapture.OUTPUT_FORMAT_RAW_JPEG) 2 else 1
        var done = 0
        var finished = false

        val callback = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                done++
                if (done == expected && !finished) {
                    finished = true
                    onFinished?.invoke(true)
                }
            }

            override fun onError(e: ImageCaptureException) {
                say("Error: ${e.message}", true)
                if (!finished) {
                    finished = true
                    onFinished?.invoke(false)
                }
            }
        }
        val executor = ContextCompat.getMainExecutor(this)

        sfx.shutter()
        when (format) {
            ImageCapture.OUTPUT_FORMAT_RAW -> capture.takePicture(
                outputOptions("$base.dng", "image/x-adobe-dng", dir), executor, callback
            )
            ImageCapture.OUTPUT_FORMAT_RAW_JPEG -> capture.takePicture(
                outputOptions("$base.dng", "image/x-adobe-dng", dir),
                outputOptions("$base.jpg", "image/jpeg", dir),
                executor,
                callback
            )
            else -> capture.takePicture(
                outputOptions("$base.jpg", "image/jpeg", dir), executor, callback
            )
        }
    }

    internal fun shootToFile(file: File, onDone: (Boolean) -> Unit) {
        val capture = imageCapture
        if (capture == null) {
            onDone(false)
            return
        }
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        sfx.shutter()
        capture.takePicture(options, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    onDone(true)
                }

                override fun onError(e: ImageCaptureException) {
                    say("Error: ${e.message}", true)
                    onDone(false)
                }
            })
    }

    internal fun takePhoto() {
        if (timerRunning) {
            cancelTimer()
            say("Timer cancelled")
            return
        }
        if (bracketing || merging || capturing) return
        val secs = timerSecs[timerIndex]
        if (secs <= 0) {
            doCapture()
            return
        }
        timerRunning = true
        timerLeft = secs
        countdown.show(timerLeft)
        sfx.tick()
        uiHandler.postDelayed(timerTick, 1000L)
    }

    internal fun doCapture() {
        if (bracketing || merging || capturing) return
        if (Extras.capture(this)) return
        when (bracket2Modes[bracket2Index]) {
            "STK3" -> { runBracket(0, 3, true); return }
            "STK5" -> { runBracket(0, 5, true); return }
            "HDR3" -> { runBracket(3, 0, true); return }
            "HDR5" -> { runBracket(5, 0, true); return }
        }
        when (bracket1Modes[bracket1Index]) {
            "E3F3" -> { runBracket(3, 3, combineOn); return }
            "E3F5" -> { runBracket(3, 5, combineOn); return }
            "E5F3" -> { runBracket(5, 3, combineOn); return }
            "E5F5" -> { runBracket(5, 5, combineOn); return }
        }
        when (bracketModes[bracketIndex]) {
            "EXP 3" -> { runBracket(3, 0, combineOn); return }
            "EXP 5" -> { runBracket(5, 0, combineOn); return }
            "FOC 3" -> { runBracket(0, 3, combineOn); return }
            "FOC 5" -> { runBracket(0, 5, combineOn); return }
        }

        val bokehMode = bokehNames[bokehIndex]
        if (colorIndex != 0 || bokehMode != "OFF" || bwOn) {
            if (formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
                say("COLOR, BOKEH and B&W need JPEG. Tap FORMAT to switch to JPEG.", true)
                return
            }
            if (bokehMode == "DEPTH") {
                runDepth()
                return
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val tf = File(cacheDir, "fx_$stamp.jpg")
            capturing = true
            showBusy()
            shootToFile(tf) { ok ->
                capturing = false
                if (ok) {
                    startProcess(
                        listOf(tf),
                        if (bokehMode == "RADIAL") 1 else 0,
                        apertureStrength(),
                        colorIndex,
                        bwOn,
                        stamp
                    )
                } else {
                    hideBusy()
                }
            }
            return
        }

        capturing = true
        showBusy()
        shoot(null, null) { ok ->
            capturing = false
            if (ok) finishOk() else hideBusy()
        }
    }

    internal fun runDepth() {
        if (camera == null) return
        if (!hasFocus) {
            say("This phone has no manual focus", true)
            return
        }
        val origFocus = manualFocus
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val stops = listOf(1f, 0.5f, 0f).map { it * focusMin }
        val temps = ArrayList<File>()
        val handler = Handler(Looper.getMainLooper())
        var i = 0
        bracketing = true
        say("Hold the phone still")

        fun restore() {
            manualFocus = origFocus
            applyOptions()
            bracketing = false
            refreshButtons()
        }

        fun next() {
            if (i >= stops.size) {
                restore()
                startProcess(temps, 2, apertureStrength(), colorIndex, bwOn, stamp)
                return
            }
            manualFocus = stops[i]
            applyOptions()
            showBusy("${i + 1}/3")
            handler.postDelayed({
                val tf = File(cacheDir, "fx_${stamp}_$i.jpg")
                shootToFile(tf) { ok ->
                    if (ok) {
                        temps.add(tf)
                        i++
                        next()
                    } else {
                        restore()
                        hideBusy()
                        temps.forEach { it.delete() }
                    }
                }
            }, 900L)
        }

        next()
    }

    internal fun startProcess(
        files: List<File>,
        bokeh: Int,
        strength: Float,
        color: Int,
        mono: Boolean,
        stamp: String
    ) {
        merging = true
        showBusy("0%")
        val su = subjU
        val sv = subjV
        val ed = edgeP / 100f
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = Saver.orientationDegrees(files[0].path)
                val raw = Saver.rawPoint(su, sv, deg)
                val bmp = Merger.process(
                    files, bokeh, strength, color, mono, raw.first, raw.second, ed
                ) { s ->
                    runOnUiThread { statusCircle.setBusy(s) }
                }
                ok = Saver.saveFinal(this, bmp, deg, "CamMC_FX_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the processed photo"
            } catch (t: Throwable) {
                try {
                    Saver.copyFileToGallery(this, files[0], "CamMC_$stamp", "Pictures/CamMC")
                } catch (e: Throwable) {
                }
                msg = "Processing failed (${t.javaClass.simpleName}). Original photo saved"
            }
            files.forEach { it.delete() }
            runOnUiThread {
                merging = false
                if (ok) finishOk() else finishFail(msg)
            }
        }.start()
    }

    internal fun startMerge(
        files: List<File>,
        expCount: Int,
        focCount: Int,
        stamp: String,
        label: String
    ) {
        merging = true
        showBusy("0%")
        val mono = bwOn
        val color = colorIndex
        Thread {
            var ok = false
            var msg = ""
            try {
                val groups: List<List<File>> = when {
                    expCount > 0 && focCount > 0 -> files.chunked(expCount)
                    expCount > 0 -> listOf(files)
                    else -> files.map { listOf(it) }
                }
                val deg = Saver.orientationDegrees(files[0].path)
                val bmp = Merger.merge(groups, color, mono) { s ->
                    runOnUiThread { statusCircle.setBusy(s) }
                }
                ok = Saver.saveFinal(this, bmp, deg, "${label}_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the merged photo"
            } catch (t: Throwable) {
                val folder = "Pictures/CamMC/${label}_$stamp"
                try {
                    files.forEachIndexed { idx, f ->
                        Saver.copyFileToGallery(
                            this, f, "${label}_${idx + 1}of${files.size}", folder
                        )
                    }
                } catch (e: Throwable) {
                }
                msg = "Merge failed (${t.javaClass.simpleName}). Original shots saved in $folder"
            }
            files.forEach { it.delete() }
            runOnUiThread {
                merging = false
                if (ok) finishOk() else finishFail(msg)
            }
        }.start()
    }

    internal fun runBracket(expCount: Int, focCount: Int, merge: Boolean) {
        if (camera == null) return
        val origIso = manualIso
        val origSs = manualShutter
        val origFocus = manualFocus
        val origEv = evIndex
        val origLock = aeLock

        if (merge && formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            say("Merging needs JPEG. Tap FORMAT to switch to JPEG.", true)
            return
        }
        if (expCount > 0 && origIso == null && !evSupported) {
            say("Set ISO and SHUTTER first for exposure bracketing", true)
            return
        }
        if (focCount > 0 && !hasFocus) {
            say("This phone has no manual focus", true)
            return
        }

        val evStops: List<Float?> = when (expCount) {
            0 -> listOf<Float?>(null)
            3 -> listOf<Float?>(-1f, 0f, 1f)
            else -> listOf<Float?>(-2f, -1f, 0f, 1f, 2f)
        }
        val focStops: List<Float?> = when {
            focCount == 0 -> listOf<Float?>(null)
            origFocus != null -> {
                val step = focusMin * 0.1f
                val h = focCount / 2
                (-h..h).map { (origFocus + it * step).coerceIn(0f, focusMin) }
            }
            focCount == 3 -> listOf(1f, 0.5f, 0f).map { it * focusMin }
            else -> listOf(1f, 0.75f, 0.5f, 0.25f, 0f).map { it * focusMin }
        }

        val steps = ArrayList<Pair<Float?, Float?>>()
        for (f in focStops) {
            for (e in evStops) {
                steps.add(Pair(e, f))
            }
        }
        val total = steps.size
        val combined = expCount > 0 && focCount > 0

        val label = when {
            merge && combined -> "MIX_E${expCount}F${focCount}"
            merge && focCount > 0 -> "STK$focCount"
            merge -> "HDR$expCount"
            combined -> "E${expCount}F${focCount}"
            expCount > 0 -> "EXP$expCount"
            else -> "FOC$focCount"
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val folder = "Pictures/CamMC/${label}_$stamp"
        val temps = ArrayList<File>()

        bracketing = true
        aeLock = false
        say("Hold the phone still")
        val handler = Handler(Looper.getMainLooper())
        var i = 0
        var lastFocus: Float? = origFocus

        fun restore() {
            manualIso = origIso
            manualShutter = origSs
            manualFocus = origFocus
            evIndex = origEv
            aeLock = origLock
            applyOptions()
            applyEv()
            bracketing = false
            refreshButtons()
        }

        fun next() {
            if (i >= total) {
                restore()
                if (merge) {
                    startMerge(temps, expCount, focCount, stamp, label)
                } else {
                    finishOk()
                }
                return
            }
            val e = steps[i].first
            val f = steps[i].second
            var usedEv = false
            var focusChanged = false

            if (e != null) {
                if (origIso != null && origSs != null) {
                    manualShutter = Math.round(origSs * Math.pow(2.0, e.toDouble()))
                        .coerceIn(ssMin, ssMax)
                } else {
                    evIndex = (origEv + Math.round(e / evStep)).coerceIn(evMin, evMax)
                    usedEv = true
                }
            }
            if (f != null) {
                if (f != lastFocus) focusChanged = true
                manualFocus = f
                lastFocus = f
            }
            applyOptions()
            if (usedEv) applyEv()
            val wait = if (focusChanged || usedEv) 800L else 300L

            val fileName = if (combined) {
                val fi = i / evStops.size + 1
                val ei = i % evStops.size + 1
                "${label}_F${fi}_E${ei}"
            } else {
                "${label}_${i + 1}of$total"
            }

            showBusy("${i + 1}/$total")
            handler.postDelayed({
                if (merge) {
                    val tf = File(cacheDir, "merge_${stamp}_$i.jpg")
                    shootToFile(tf) { ok ->
                        if (ok) {
                            temps.add(tf)
                            i++
                            next()
                        } else {
                            restore()
                            hideBusy()
                            temps.forEach { it.delete() }
                        }
                    }
                } else {
                    shoot(folder, fileName) { ok ->
                        if (ok) {
                            i++
                            next()
                        } else {
                            restore()
                            hideBusy()
                        }
                    }
                }
            }, wait)
        }

        next()
    }
}
