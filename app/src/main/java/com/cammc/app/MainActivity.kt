package com.cammc.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import kotlin.math.max

@OptIn(ExperimentalCamera2Interop::class)
class MainActivity : CamCore() {

    private val buttons = mutableMapOf<String, Button>()
    private var doneRunnable: Runnable? = null
    private var msgRunnable: Runnable? = null
    private var extraSpec: PanelSpec? = null
    private val cActive = Color.parseColor("#4F8CFF")
    private val cOn = Color.parseColor("#34C759")
    private val cRed = Color.parseColor("#FF453A")
    private val cWarm = Color.parseColor("#FF9F0A")

    private val locLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val ok = res.values.any { it }
            if (ok) {
                PostFx.wmLocation = true
                PostFx.refreshLocation(this)
                say("Location ON: uses the phone's last known position", true)
            } else {
                PostFx.wmLocation = false
                say("Location permission was denied", true)
            }
            SettingsUi.refresh()
        }

    fun askLocation() {
        locLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    // ---------- look helpers ----------
    private fun glass(tint: Int?, round: Boolean, rDp: Int = 22, clear: Boolean = false): Drawable =
        Glass.make(resources.displayMetrics.density, tint, round, rDp, clear)

    private fun bg(color: String, rDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(rDp).toFloat()
    }

    private fun pillButton(text: String): Button = Button(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Color.WHITE)
        setShadowLayer(3f, 0f, 1f, Color.argb(120, 0, 0, 0))
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(16), 0, dp(16), 0)
        background = glass(null, false, 22)
        stateListAnimator = null
        Glass.pressable(this)
    }

    private fun roundButton(text: String, textSp: Float, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = textSp
            setAllCaps(false)
            setTextColor(Color.WHITE)
            setShadowLayer(3f, 0f, 1f, Color.argb(120, 0, 0, 0))
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, 0, 0, 0)
            background = glass(null, true)
            stateListAnimator = null
            Glass.pressable(this)
            setOnClickListener {
                sfx.tap()
                onClick()
            }
        }

    // ---------- messages and progress circle ----------
    private fun positionMsg() {
        val rootH = rootView.height
        if (rootH == 0) return
        msgView.measure(
            View.MeasureSpec.makeMeasureSpec(
                resources.displayMetrics.widthPixels - dp(24), View.MeasureSpec.AT_MOST
            ),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = msgView.measuredHeight
        val fh = frame.layoutParams?.height ?: 0
        val desired = dp(56) + fh + dp(6)
        val limit = rootH - dp(176) - h
        val top = if (desired <= limit) desired else max(dp(60), limit)
        msgView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = top
        }
    }

    override fun say(text: String, slow: Boolean) {
        if (!uiReady) return
        msgRunnable?.let { uiHandler.removeCallbacks(it) }
        msgView.animate().cancel()
        msgView.text = text
        positionMsg()
        msgView.alpha = 0f
        msgView.translationY = dp(10).toFloat()
        msgView.visibility = View.VISIBLE
        msgView.animate().alpha(1f).translationY(0f).setDuration(200)
            .setInterpolator(DecelerateInterpolator()).start()
        val r = Runnable {
            msgView.animate().alpha(0f).translationY(dp(6).toFloat()).setDuration(240)
                .withEndAction { msgView.visibility = View.GONE }
                .start()
        }
        msgRunnable = r
        uiHandler.postDelayed(r, if (slow) 3800L else 2200L)
    }

    override fun showBusy(label: String) {
        doneRunnable?.let { uiHandler.removeCallbacks(it) }
        statusCircle.setBusy(label)
        shutterBtn.isEnabled = false
        shutterBtn.busy = true
    }

    override fun hideBusy() {
        doneRunnable?.let { uiHandler.removeCallbacks(it) }
        statusCircle.setIdle()
        shutterBtn.isEnabled = true
        shutterBtn.busy = false
    }

    override fun finishOk() {
        doneRunnable?.let { uiHandler.removeCallbacks(it) }
        statusCircle.setDone()
        sfx.done()
        shutterBtn.isEnabled = true
        shutterBtn.busy = false
        val r = Runnable { statusCircle.setIdle() }
        doneRunnable = r
        uiHandler.postDelayed(r, 1600L)
    }

    override fun finishFail(msg: String) {
        hideBusy()
        say(msg, true)
    }

    // ---------- preview view ----------
    private fun makePreviewView(compat: Boolean): PreviewView {
        val pv = PreviewView(this)
        pv.scaleType = PreviewView.ScaleType.FILL_CENTER
        pv.implementationMode =
            if (compat) PreviewView.ImplementationMode.COMPATIBLE
            else PreviewView.ImplementationMode.PERFORMANCE
        pv.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            tapDetector.onTouchEvent(event)
            true
        }
        return pv
    }

    private fun swapPreview(compat: Boolean) {
        val old = previewView
        val nv = makePreviewView(compat)
        frame.addView(nv, 0)
        frame.removeView(old)
        previewView = nv
        previewCompat = compat
        preview?.setSurfaceProvider(nv.surfaceProvider)
        applyPreviewFilter()
    }

    override fun syncPreviewMode() {
        if (!uiReady) return
        val need = bwOn || Extras.previewMatrix(this) != null
        if (previewCompat != need) swapPreview(need) else applyPreviewFilter()
    }

    private fun applyPreviewFilter() {
        val wb = Extras.previewMatrix(this)
        if (previewCompat && (bwOn || wb != null)) {
            val cm = ColorMatrix()
            if (bwOn) cm.setSaturation(0f)
            if (wb != null) cm.postConcat(wb)
            val p = Paint()
            p.colorFilter = ColorMatrixColorFilter(cm)
            previewView.setLayerType(View.LAYER_TYPE_HARDWARE, p)
        } else {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }

    // ---------- layout ----------
    override fun updateFrame() {
        val screenW = resources.displayMetrics.widthPixels
        val maxH = resources.displayMetrics.heightPixels - dp(56) - dp(176)
        val r = currentRatio()
        val w = minOf(screenW, (maxH * r).toInt())
        val h = (w / r).toInt()
        frame.layoutParams = FrameLayout.LayoutParams(w, h).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dp(56)
        }
        rootView.post { layoutOverlays() }
    }

    private fun layoutOverlays() {
        if (!uiReady) return
        val rootH = rootView.height
        if (rootH == 0) return
        val fh = frame.layoutParams?.height ?: 0
        val fw = frame.layoutParams?.width ?: 0
        val frameBottom = dp(56) + fh
        val screenW = rootView.width
        histView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = max(0, (screenW - fw) / 2) + dp(10)
            topMargin = max(dp(60), frameBottom - dp(86) - dp(10))
        }
        countdown.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = max(dp(60), dp(56) + fh / 2 - dp(80))
        }
    }

    // ---------- intro animation ----------
    private fun introViews(): List<View> =
        listOf(ring, bottomRow, statusCircle, shutterBtn, resetBtn)

    private fun runIntro() {
        val d = dp(64).toFloat()
        frame.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(700)
            .setInterpolator(DecelerateInterpolator(2.2f)).start()
        ring.translationY = -d
        ring.postDelayed({
            ring.animate().translationY(0f).alpha(1f).setDuration(560)
                .setInterpolator(DecelerateInterpolator(2f)).start()
        }, 120L)
        val bottoms = listOf<View>(bottomRow, statusCircle, shutterBtn, resetBtn)
        for ((i, v) in bottoms.withIndex()) {
            v.translationY = d
            v.postDelayed({
                v.animate().translationY(0f).alpha(1f).setDuration(600)
                    .setInterpolator(OvershootInterpolator(1.1f)).start()
            }, 200L + i * 70L)
        }
    }

    // ---------- panel ----------
    private fun openPanel() {
        panelBox.animate().cancel()
        if (panelBox.visibility != View.VISIBLE) {
            panelBox.alpha = 0f
            panelBox.translationY = -dp(14).toFloat()
            panelBox.visibility = View.VISIBLE
        }
        panelBox.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    override fun closePanel() {
        if (!uiReady) return
        panelBox.hideKeyboard()
        panelBox.animate().cancel()
        panelBox.animate().alpha(0f).translationY(-dp(10).toFloat()).setDuration(170)
            .withEndAction { panelBox.visibility = View.GONE }
            .start()
    }

    private fun labelFor(name: String, p: Int): String = when (name) {
        "ISO" -> "ISO ${isoAt(p)}"
        "SHUTTER" -> "SHUTTER ${fmtShutter(ssAt(p))}"
        "EV" -> String.format("EV %+.1f", (evMin + p) * evStep)
        "RATIO" -> String.format("CUSTOM  1 : %.2f", 1f / (0.4f + p / 100f * 1.2f))
        "APERT" -> String.format("APERTURE f/%.1f", fNumber(p))
        "EDGE" -> "EDGE $p"
        "PKLVL" -> "PEAK LEVEL $p"
        else -> {
            val d = focusMin * p / 100f
            if (d < 0.01f) "FOCUS ∞" else String.format("FOCUS %.2f m", 1f / d)
        }
    }

    private fun configurePanel(name: String) {
        val s = panelBox.slider
        val spec = extraSpec
        if (spec != null) {
            s.maxValue = spec.max
            s.progress = spec.progress
            panelBox.valueText.text = spec.label(s.progress)
            panelBox.setHintText(spec.hint)
            return
        }
        var hint = ""
        when (name) {
            "ISO" -> {
                s.maxValue = 100
                s.progress = expInv(
                    (manualIso ?: defIso()).toDouble(), isoMin.toDouble(), isoMax.toDouble()
                )
                hint = "type ISO ($isoMin-$isoMax), e.g. 400"
            }
            "SHUTTER" -> {
                s.maxValue = 100
                s.progress = expInv(
                    (manualShutter ?: defShutter()).toDouble(), ssMin.toDouble(), ssMax.toDouble()
                )
                hint = "type time, e.g. 1/250 or 0.5"
            }
            "EV" -> {
                s.maxValue = evMax - evMin
                s.progress = evIndex - evMin
                hint = "type stops, e.g. +1.3"
            }
            "FOCUS" -> {
                s.maxValue = 100
                s.progress = (((manualFocus ?: 0f) / focusMin) * 100).toInt().coerceIn(0, 100)
                hint = "type meters, e.g. 0.3 or inf"
            }
            "RATIO" -> {
                s.maxValue = 100
                s.progress = ((customRatio - 0.4f) / 1.2f * 100).toInt().coerceIn(0, 100)
                hint = "type ratio, e.g. 4:5 or 1.6"
            }
            "APERT" -> {
                s.maxValue = 100
                s.progress = apertureP
                hint = "type f-number, e.g. 2.8"
            }
            "EDGE" -> {
                s.maxValue = 100
                s.progress = edgeP
                hint = "type 0-100, e.g. 60"
            }
            "PKLVL" -> {
                s.maxValue = 100
                s.progress = peakLevel
                hint = "type 0-100, e.g. 20"
            }
        }
        panelBox.valueText.text = labelFor(name, s.progress)
        panelBox.setHintText(hint)
    }

    private fun select(name: String) {
        SettingsUi.close(this)
        if (active == name) {
            active = null
            closePanel()
            refreshButtons()
            return
        }
        active = name
        if (name == "EV") evHint = false
        extraSpec = Extras.panel(this, name)
        panelBox.clearField()
        openPanel()
        configurePanel(name)
        refreshButtons()
    }

    private fun onSlider(p: Int, fromUser: Boolean) {
        val name = active ?: return
        val spec = extraSpec
        if (spec != null) {
            panelBox.valueText.text = spec.label(p)
            if (fromUser) spec.onSlide(p)
            refreshButtons()
            return
        }
        panelBox.valueText.text = labelFor(name, p)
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
                if (manualIso != null) applyOptions() else applyEv()
                if (!evHint) {
                    if (aeLock) {
                        evHint = true
                        say("AE-L is on. Tap AE to unlock, then EV works", true)
                    } else if (manualIso != null) {
                        evHint = true
                        say("Manual mode: EV changes the shutter time", true)
                    }
                }
            }
            "FOCUS" -> {
                manualFocus = focusMin * p / 100f
                applyOptions()
            }
            "RATIO" -> customRatio = 0.4f + p / 100f * 1.2f
            "APERT" -> apertureP = p
            "EDGE" -> edgeP = p
            "PKLVL" -> {
                peakLevel = p
                frameAnalyzer.level = p
            }
        }
        refreshButtons()
    }

    private fun onSliderStop() {
        if (active == "RATIO") {
            updateFrame()
            bindCamera()
        }
    }

    private fun submitTyped(t: String) {
        val name = active ?: return
        val spec = extraSpec
        val ok = if (spec != null) spec.onType(t) else applyTyped(name, t)
        if (ok) {
            if (spec != null) extraSpec = Extras.panel(this, name)
            configurePanel(name)
            panelBox.clearField()
            panelBox.hideKeyboard()
            refreshButtons()
            sfx.done()
        } else {
            say("That value does not work for $name", true)
        }
    }

    // ---------- buttons ----------
    private fun addButton(name: String, onClick: () -> Unit) {
        val b = pillButton(name)
        b.setOnClickListener {
            sfx.tap()
            onClick()
            b.post { ring.centerOn(b) }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
        ).apply { setMargins(dp(5), 0, dp(5), 0) }
        bar.addView(b, lp)
        buttons[name] = b
    }

    private fun addExtras(slot: Int) {
        for (d in Extras.defs(this, slot, ::select)) {
            addButton(d.name) { d.onTap() }
        }
    }

    override fun setupControls() {
        detectCaps()
        bar.removeAllViews()
        buttons.clear()

        addExtras(0)

        if (hasManual) {
            addButton("ISO") { select("ISO") }
            addButton("SHUTTER") { select("SHUTTER") }
        }
        if (hasFocus) addButton("FOCUS") { select("FOCUS") }
        if (evSupported) addButton("EV") { select("EV") }
        if (hasAeLock) addButton("AE") {
            if (manualIso != null) {
                say("Tap RESET first. Manual ISO/SHUTTER overrides AE.")
            } else {
                aeLock = !aeLock
                applyOptions()
                refreshButtons()
                say(
                    if (aeLock) "AE-L: exposure locked (still subject)"
                    else "AE-C: exposure follows the scene (moving subject)"
                )
            }
        }
        if (hasAf) addButton("AF") {
            if (manualFocus != null) {
                say("Manual FOCUS is on. Tap RESET first.")
            } else {
                afLock = !afLock
                applyOptions()
                if (!afLock) {
                    try {
                        camera?.cameraControl?.cancelFocusAndMetering()
                    } catch (e: Exception) {
                    }
                    applyHwMeter()
                }
                refreshButtons()
                say(
                    if (afLock) "AF-L: focus locked. Tap the preview to lock on a new spot"
                    else "AF-C: focus keeps tracking your subject",
                    true
                )
            }
        }
        if (meterNames.size > 1) addButton("METER") {
            meterIndex = (meterIndex + 1) % meterNames.size
            updateMeter()
            if (!hwMeter) {
                if (meterIndex != 0) startMeterLoop() else stopMeterLoop()
            }
            refreshButtons()
            val how = if (hwMeter) "" else " (software metering)"
            val base = when (meterNames[meterIndex]) {
                "CENTER" -> "CENTER: exposure is weighted to the middle of the frame$how"
                "SPOT" -> "SPOT: exposure is read from one small spot$how. Tap the preview to move it"
                else -> "MATRIX: the phone meters the whole frame (default)"
            }
            val extra = if (manualIso != null && meterIndex != 0)
                "\nManual ISO/SHUTTER is on, so metering has no effect until you tap RESET"
            else ""
            say(base + extra, true)
        }
        addButton("PEAK") {
            peakIndex = (peakIndex + 1) % 3
            syncAnalysis()
            refreshButtons()
            say(
                when (peakIndex) {
                    1 -> "PEAK GREEN: neon green on the sharpest edges. Tune it with PEAK LVL"
                    2 -> "PEAK EDGES: white outline on all strong edges"
                    else -> "Peaking off"
                },
                true
            )
        }
        addButton("PKLVL") { select("PKLVL") }
        addButton("HIST") {
            histIndex = (histIndex + 1) % 7
            syncAnalysis()
            refreshButtons()
            val names = arrayOf("off", "LUMA", "RGB", "RED", "GREEN", "BLUE", "WAVEFORM")
            say("Histogram: ${names[histIndex]}", false)
        }
        if (hasTorch) addButton("TORCH") { toggleTorch() }
        addButton("TIMER") {
            timerIndex = (timerIndex + 1) % timerSecs.size
            refreshButtons()
            say(
                if (timerIndex == 0) "Timer off"
                else "Timer ${timerSecs[timerIndex]}s: press CLICK, tap it again to cancel",
                true
            )
        }
        addButton("LIGHT") {
            lightIndex = (lightIndex + 1) % 3
            buildPreview()
            bindCamera()
            refreshButtons()
            say(
                when (lightIndex) {
                    1 -> "LIGHT SMOOTH: steadier preview, darker in dim light"
                    2 -> "LIGHT NIGHT: brighter preview in dim light, may smear when you move"
                    else -> "LIGHT AUTO: the phone decides (default)"
                },
                true
            )
        }
        if (lookSupported) addButton("LOOK") {
            lookIndex = (lookIndex + 1) % lookNames.size
            applyOptions()
            refreshButtons()
            say(
                when (lookIndex) {
                    1 -> "NATURAL: effects off, sRGB tone curve, mild sharpening"
                    2 -> "NEUTRAL: like NATURAL, with sharpening off if supported"
                    else -> "STD: phone default processing"
                }
            )
        }
        if (awbList.size > 1) addButton("WB") {
            awbIndex = (awbIndex + 1) % awbList.size
            applyOptions()
            refreshButtons()
        }
        addExtras(1)
        addButton("CAP") {
            speedIndex = (speedIndex + 1) % speedNames.size
            buildImageCapture()
            bindCamera()
            refreshButtons()
            say(
                when (speedNames[speedIndex]) {
                    "FAST" -> "FAST: quicker capture, lighter processing (JPEG)"
                    "ZSL" -> "ZSL: saves the frame you see in the preview (JPEG)"
                    else -> "QUAL: slower capture, maximum quality (JPEG)"
                },
                true
            )
        }
        if (hiResSupported) addButton("HI-RES") {
            hiRes = !hiRes
            buildImageCapture()
            bindCamera()
            refreshButtons()
            uiHandler.postDelayed({
                val s = imageCapture?.resolutionInfo?.resolution
                val txt = if (s != null) {
                    val mp = String.format("%.1f", s.width * s.height / 1_000_000f)
                    "${s.width}x${s.height} (~$mp MP)"
                } else "unknown size"
                say("HI-RES ${if (hiRes) "ON" else "OFF"}: photo size $txt", true)
            }, 700L)
        }
        addButton("COLOR") {
            colorIndex = (colorIndex + 1) % colorNames.size
            refreshButtons()
            say(
                when (colorIndex) {
                    1 -> "COLOR SOFT: lower saturation, reds pulled back, mild sharpening (JPEG)"
                    2 -> "COLOR NATURAL: stronger toning down of colors and reds (JPEG)"
                    else -> "COLOR OFF: photo saved exactly as the phone made it"
                },
                true
            )
        }
        addButton("BOKEH") {
            bokehIndex = (bokehIndex + 1) % bokehNames.size
            refreshButtons()
            say(
                when (bokehNames[bokehIndex]) {
                    "RADIAL" -> "RADIAL: AI cutout with round bokeh behind your subject (JPEG)"
                    "DEPTH" -> "DEPTH: tap your subject on the preview, hold still, then press CLICK (JPEG)"
                    else -> "BOKEH OFF"
                },
                true
            )
        }
        addButton("APERT") { select("APERT") }
        if (hasFocus) addButton("EDGE") { select("EDGE") }
        addButton("RATIO") {
            ratioIndex = (ratioIndex + 1) % ratioNames.size
            if (active == "RATIO") {
                active = null
                closePanel()
            }
            updateFrame()
            bindCamera()
            if (ratioIndex == 4) select("RATIO")
            refreshButtons()
        }
        addButton("GRID") {
            gridMode = (gridMode + 1) % gridNames.size
            grid.mode = gridMode
            refreshButtons()
        }
        addButton("SOUND") {
            soundOn = !soundOn
            sfx.enabled = soundOn
            refreshButtons()
            say(if (soundOn) "Sound ON" else "Sound OFF")
        }
        if (formatList.size > 1) addButton("FORMAT") {
            formatIndex = (formatIndex + 1) % formatList.size
            buildImageCapture()
            bindCamera()
            refreshButtons()
            val f = formatList[formatIndex]
            if (f != ImageCapture.OUTPUT_FORMAT_JPEG) {
                say("${formatName(f)}: DNG saves the full sensor, ratio crop does not apply to it", true)
            }
        }
        if (bracketModes.size > 1) addButton("BKT") {
            bracketIndex = (bracketIndex + 1) % bracketModes.size
            if (bracketIndex != 0) {
                bracket1Index = 0
                bracket2Index = 0
            }
            refreshButtons()
            say(
                when (bracketModes[bracketIndex]) {
                    "EXP 3" -> "Exposure bracket: 3 shots (-1, 0, +1 EV)"
                    "EXP 5" -> "Exposure bracket: 5 shots (-2 to +2 EV)"
                    "FOC 3" -> "Focus bracket: 3 shots"
                    "FOC 5" -> "Focus bracket: 5 shots"
                    else -> "Bracketing off"
                }
            )
        }
        if (bracket1Modes.size > 1) addButton("BKT-1") {
            bracket1Index = (bracket1Index + 1) % bracket1Modes.size
            if (bracket1Index != 0) {
                bracketIndex = 0
                bracket2Index = 0
            }
            refreshButtons()
            say(
                when (bracket1Modes[bracket1Index]) {
                    "E3F3" -> "Combined: 3 exposures x 3 focus points = 9 shots"
                    "E3F5" -> "Combined: 3 exposures x 5 focus points = 15 shots"
                    "E5F3" -> "Combined: 5 exposures x 3 focus points = 15 shots"
                    "E5F5" -> "Combined: 5 exposures x 5 focus points = 25 shots"
                    else -> "Combined bracketing off"
                }
            )
        }
        if (bracket2Modes.size > 1) addButton("BKT-2") {
            bracket2Index = (bracket2Index + 1) % bracket2Modes.size
            if (bracket2Index != 0) {
                bracketIndex = 0
                bracket1Index = 0
            }
            refreshButtons()
            say(
                when (bracket2Modes[bracket2Index]) {
                    "STK3" -> "Focus stack: 3 shots merged into 1 photo (JPEG only)"
                    "STK5" -> "Focus stack: 5 shots merged into 1 photo (JPEG only)"
                    "HDR3" -> "Exposure merge: 3 shots into 1 photo (JPEG only)"
                    "HDR5" -> "Exposure merge: 5 shots into 1 photo (JPEG only)"
                    else -> "Auto-merge off"
                }
            )
        }
        if (bracketModes.size > 1 || bracket1Modes.size > 1) addButton("COMBINE") {
            combineOn = !combineOn
            refreshButtons()
            say(
                if (combineOn)
                    "COMBINE ON: BKT and BKT-1 sets are merged into ONE photo and the extra shots are deleted (JPEG only)"
                else
                    "COMBINE OFF: every shot is saved separately in a folder",
                true
            )
        }
        addExtras(2)
        updateBottomRow()
        refreshButtons()
        updateMeterMark()
        ring.refresh()
    }

    private fun tintFor(name: String): Int? {
        if (name == active) return cActive
        if (name == "AE") return if (aeLock) cRed else null
        if (name == "AF") return if (afLock) cRed else null
        if (name == "TORCH") return if (torchOn) cWarm else null
        val on = when (name) {
            "ISO", "SHUTTER" -> manualIso != null
            "EV" -> evIndex != 0
            "FOCUS" -> manualFocus != null
            "METER" -> meterIndex != 0
            "PEAK" -> peakIndex != 0
            "HIST" -> histIndex != 0
            "TIMER" -> timerIndex != 0
            "LIGHT" -> lightIndex != 0
            "LOOK" -> lookIndex != 0
            "WB" -> awbIndex != 0
            "CAP" -> speedIndex != 0
            "HI-RES" -> hiRes
            "COLOR" -> colorIndex != 0
            "BOKEH" -> bokehIndex != 0
            "SOUND" -> soundOn
            "COMBINE" -> combineOn
            "BKT" -> bracketIndex != 0
            "BKT-1" -> bracket1Index != 0
            "BKT-2" -> bracket2Index != 0
            "FORMAT" -> formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG
            else -> false
        }
        return if (on) cOn else null
    }

    override fun refreshButtons() {
        if (!uiReady) return
        for ((name, b) in buttons) {
            if (Extras.isExtra(name)) {
                b.text = Extras.label(this, name)
                b.background = glass(Extras.tint(this, name), false, 22)
                continue
            }
            when (name) {
                "AE" -> b.text = if (aeLock) "AE-L" else "AE-C"
                "AF" -> b.text = if (afLock) "AF-L" else "AF-C"
                "METER" -> b.text = "METER " + meterNames[meterIndex]
                "PEAK" -> b.text = "PEAK " + arrayOf("OFF", "GREEN", "EDGES")[peakIndex]
                "PKLVL" -> b.text = "PEAK LVL $peakLevel"
                "HIST" -> b.text =
                    "HIST " + arrayOf("OFF", "LUMA", "RGB", "RED", "GREEN", "BLUE", "WAVE")[histIndex]
                "TORCH" -> b.text = if (torchOn) "TORCH ON" else "TORCH OFF"
                "TIMER" -> b.text =
                    if (timerIndex == 0) "TIMER OFF" else "TIMER ${timerSecs[timerIndex]}s"
                "LIGHT" -> b.text = "LIGHT " + arrayOf("AUTO", "SMOOTH", "NIGHT")[lightIndex]
                "LOOK" -> b.text = "LOOK " + lookNames[lookIndex]
                "WB" -> b.text = "WB " + awbName(awbList[awbIndex])
                "CAP" -> b.text = "CAP " + speedNames[speedIndex]
                "HI-RES" -> b.text = if (hiRes) "HI-RES ON" else "HI-RES OFF"
                "COLOR" -> b.text = "COLOR " + colorNames[colorIndex]
                "BOKEH" -> b.text = "BOKEH " + bokehNames[bokehIndex]
                "APERT" -> b.text = String.format("APERT f/%.1f", fNumber(apertureP))
                "EDGE" -> b.text = "EDGE $edgeP"
                "RATIO" -> b.text = "RATIO " + ratioNames[ratioIndex]
                "GRID" -> b.text = "GRID " + gridNames[gridMode]
                "SOUND" -> b.text = if (soundOn) "SOUND ON" else "SOUND OFF"
                "FORMAT" -> b.text = formatName(formatList[formatIndex])
                "BKT" -> b.text = "BKT " + bracketModes[bracketIndex]
                "BKT-1" -> b.text = "BKT-1 " + bracket1Modes[bracket1Index]
                "BKT-2" -> b.text = "BKT-2 " + bracket2Modes[bracket2Index]
                "COMBINE" -> b.text = if (combineOn) "COMBINE ON" else "COMBINE OFF"
            }
            b.background = glass(tintFor(name), false, 22)
        }
        bwBtn.background = glass(if (bwOn) cOn else null, true)
        for ((i, b) in lensBtns.withIndex()) {
            b.background = glass(if (i == lensIndex) cActive else null, true)
        }
    }

    override fun updateBottomRow() {
        val cam = camera ?: return
        val z = cam.cameraInfo.zoomState.value
        zoomBtn.visibility =
            if (z != null && z.maxZoomRatio >= 2f) View.VISIBLE else View.GONE
        zoomBtn.text = fmtZoom(z?.zoomRatio ?: 1f)

        lensBox.removeAllViews()
        lensBtns.clear()
        if (lensOpts.size > 1) {
            lensBox.visibility = View.VISIBLE
            for ((i, o) in lensOpts.withIndex()) {
                val b = roundButton(o.label, 11f) { switchLens(i) }
                lensBox.addView(
                    b,
                    LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                        setMargins(dp(3), 0, dp(3), 0)
                    }
                )
                lensBtns.add(b)
            }
        } else {
            lensBox.visibility = View.GONE
        }
    }

    // ---------- tap and meter mark ----------
    private fun onTapPreview(x: Float, y: Float) {
        val vw = previewView.width.toFloat()
        val vh = previewView.height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        sfx.tap()
        subjU = (x / vw).coerceIn(0f, 1f)
        subjV = (y / vh).coerceIn(0f, 1f)
        showFocusRing(x, y)
        val mode = meterNames.getOrNull(meterIndex) ?: "MATRIX"
        if (mode == "SPOT") {
            meterU = subjU
            meterV = subjV
            updateMeterMark()
        }
        tapFocusMeter(mode)
        if (bokehNames.getOrNull(bokehIndex) == "DEPTH") {
            say("Subject set. Hold still and press CLICK")
        }
    }

    override fun updateMeterMark() {
        if (!uiReady) return
        val mode = meterNames.getOrNull(meterIndex) ?: "MATRIX"
        if (mode == "MATRIX") {
            meterMark.visibility = View.GONE
            return
        }
        frame.post {
            val vw = previewView.width
            val vh = previewView.height
            if (vw > 0 && vh > 0) {
                val w = if (mode == "CENTER") (vw * 0.6f).toInt() else dp(30)
                val h = if (mode == "CENTER") (vh * 0.6f).toInt() else dp(30)
                val cx = if (mode == "CENTER") vw / 2f else meterU * vw
                val cy = if (mode == "CENTER") vh / 2f else meterV * vh
                meterMark.layoutParams = FrameLayout.LayoutParams(w, h).apply {
                    leftMargin = (cx - w / 2f).toInt()
                    topMargin = (cy - h / 2f).toInt()
                }
                meterMark.alpha = 0.85f
                meterMark.visibility = View.VISIBLE
            }
        }
    }

    private fun showFocusRing(x: Float, y: Float) {
        val s = dp(64)
        focusRing.layoutParams = FrameLayout.LayoutParams(s, s).apply {
            leftMargin = (x - s / 2f).toInt()
            topMargin = (y - s / 2f).toInt()
        }
        focusRing.animate().cancel()
        focusRing.scaleX = 1.6f
        focusRing.scaleY = 1.6f
        focusRing.alpha = 0f
        focusRing.visibility = View.VISIBLE
        focusRing.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setStartDelay(0)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                focusRing.animate().alpha(0f).setStartDelay(1800).setDuration(400)
                    .withEndAction { focusRing.visibility = View.GONE }
                    .start()
            }
            .start()
    }

    // ---------- lifecycle ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sfx = SoundFx(this)

        val root = FrameLayout(this)
        rootView = root
        root.setBackgroundColor(Color.BLACK)

        frame = FrameLayout(this)
        previewView = makePreviewView(false)
        grid = GridView(this)
        peakView = PeakView(this)
        peakView.visibility = View.GONE
        focusRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.WHITE)
            }
            visibility = View.GONE
        }
        meterMark = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.parseColor("#FFD54F"))
            }
            visibility = View.GONE
        }
        frame.addView(previewView)
        frame.addView(peakView)
        frame.addView(grid)
        frame.addView(meterMark, FrameLayout.LayoutParams(10, 10))
        frame.addView(focusRing, FrameLayout.LayoutParams(dp(64), dp(64)))
        root.addView(frame, FrameLayout.LayoutParams(10, 10))

        histView = HistogramView(this)
        histView.visibility = View.GONE
        root.addView(
            histView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = dp(10)
                topMargin = dp(380)
            }
        )
        countdown = CountdownView(this)
        root.addView(
            countdown,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(200)
            }
        )

        shutterBtn = ShutterView(this).apply {
            setOnClickListener { takePhoto() }
            onBurst = { start -> Extras.burst(this@MainActivity, start) }
        }
        root.addView(
            shutterBtn,
            FrameLayout.LayoutParams(dp(72), dp(72)).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(34)
            }
        )
        statusCircle = StatusCircle(this)
        root.addView(
            statusCircle,
            FrameLayout.LayoutParams(dp(54), dp(54)).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                bottomMargin = dp(43)
                marginStart = dp(24)
            }
        )

        bwBtn = roundButton("B&W", 11f) { toggleBw() }
        zoomBtn = roundButton("1x", 13f) { toggleZoom() }
        resetBtn = roundButton("RESET", 10f) { resetAll(true) }
        resetBtn.background = glass(cRed, true)
        lensBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        val leftBox = LinearLayout(this).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            addView(bwBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val midBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(zoomBtn, LinearLayout.LayoutParams(dp(52), dp(52)))
        }
        bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(leftBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(midBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(lensBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        root.addView(
            bottomRow,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
                gravity = Gravity.BOTTOM
                bottomMargin = dp(122)
            }
        )
        root.addView(
            resetBtn,
            FrameLayout.LayoutParams(dp(54), dp(54)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = dp(43)
                marginEnd = dp(24)
            }
        )

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ring = RingScroll(this).apply {
            onTick = { sfx.tick() }
            addView(
                bar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        root.addView(
            ring,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(56)).apply {
                gravity = Gravity.TOP
            }
        )
        val notch = View(this).apply { background = bg("#FFFFFF", 2) }
        root.addView(
            notch,
            FrameLayout.LayoutParams(dp(26), dp(3)).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(52)
            }
        )

        panelBox = ValuePanel(this)
        panelBox.visibility = View.GONE
        root.addView(
            panelBox,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(62)
                leftMargin = dp(12)
                rightMargin = dp(12)
            }
        )
        panelBox.slider.onProgress = { p, fromUser -> onSlider(p, fromUser) }
        panelBox.slider.onStop = { onSliderStop() }
        panelBox.slider.onTick = { sfx.tick() }
        panelBox.onSubmit = { t -> submitTyped(t) }

        msgView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            maxWidth = resources.displayMetrics.widthPixels - dp(40)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = bg("#E6202020", 18)
            visibility = View.GONE
        }
        root.addView(
            msgView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(500)
            }
        )
        setContentView(root)

        scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return true
                    val zoom = cam.cameraInfo.zoomState.value ?: return true
                    val maxZoom = minOf(zoom.maxZoomRatio, 10f)
                    val newRatio = (zoom.zoomRatio * detector.scaleFactor)
                        .coerceIn(zoom.minZoomRatio, maxZoom)
                    cam.cameraControl.setZoomRatio(newRatio)
                    zoomBtn.text = fmtZoom(newRatio)
                    return true
                }
            })
        tapDetector = GestureDetector(this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    if (!scaleDetector.isInProgress) onTapPreview(e.x, e.y)
                    return true
                }
            })

        for (v in introViews()) v.alpha = 0f
        frame.alpha = 0f
        frame.scaleX = 1.12f
        frame.scaleY = 1.12f

        uiReady = true
        updateFrame()
        root.post { runIntro() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera()
        else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    override fun onPause() {
        super.onPause()
        stopMeterLoop()
        cancelTimer()
        if (torchOn) {
            torchOn = false
            try {
                camera?.cameraControl?.enableTorch(false)
            } catch (e: Exception) {
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!hwMeter && meterIndex != 0 && meterNames.size > 1) startMeterLoop()
    }

    override fun onDestroy() {
        super.onDestroy()
        sfx.release()
        analysisExec.shutdown()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            takePhoto()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
