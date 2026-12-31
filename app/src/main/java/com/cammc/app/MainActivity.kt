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
    private lateinit var shakeMeter: ShakeMeterView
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
        uiHandler.postDelayed(r, 1800L)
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
        val side = max(0, (screenW - fw) / 2) + dp(10)
        histView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = side
            topMargin = max(dp(60), frameBottom - dp(86) - dp(10))
        }
        shakeMeter.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            rightMargin = side
            topMargin = dp(56) + dp(10)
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

    // ---------- slider panel ----------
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

    internal fun select(name: String) {
        SettingsUi.close(this)
        GroupUi.close(this)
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

    // ---------- ring buttons ----------
    private fun addButton(name: String, onClick: () -> Unit) {
        val b = pillButton(name)
        b.setOnClickListener {
            sfx.tap()
            if (name != "SETTINGS") SettingsUi.close(this)
            if (name != GroupUi.openName) GroupUi.close(this)
            onClick()
            b.post { ring.centerOn(b) }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
        ).apply { setMargins(dp(5), 0, dp(5), 0) }
        bar.addView(b, lp)
        buttons[name] = b
    }

    override fun setupControls() {
        detectCaps()
        bar.removeAllViews()
        buttons.clear()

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
        addButton("WB") { GroupUi.toggle(this, "WB") }
        if (bracketModes.size > 1 || bracket1Modes.size > 1 || bracket2Modes.size > 1) {
            addButton("BRACKET") { GroupUi.toggle(this, "BRACKET") }
        }
        addButton("MULTI") { GroupUi.toggle(this, "MULTI") }
        addButton("ASSIST") { GroupUi.toggle(this, "ASSIST") }
        addButton("LOOK") { GroupUi.toggle(this, "LOOK") }
        addButton("QUALITY") { GroupUi.toggle(this, "QUALITY") }
        if (hasTorch) addButton("TORCH") { toggleTorch() }
        addButton("AI") { GroupUi.toggle(this, "AI") }
        addButton("SETTINGS") { SettingsUi.toggle(this) }

        updateBottomRow()
        refreshButtons()
        updateMeterMark()
        ring.refresh()
    }

    private fun ringLabel(name: String): String = when (name) {
        "AE" -> if (aeLock) "AE-L" else "AE-C"
        "AF" -> if (afLock) "AF-L" else "AF-C"
        "METER" -> "METER " + meterNames[meterIndex]
        "WB" -> when {
            PostFx.wbK != 0 -> "WB ${PostFx.wbK}K"
            awbIndex != 0 -> "WB " + awbName(awbList[awbIndex])
            else -> "WB"
        }
        "TORCH" -> if (torchOn) "TORCH ON" else "TORCH"
        else -> name
    }

    private fun ringTint(name: String): Int? {
        if (name == active) return cActive
        if (GroupUi.openName == name) return cActive
        return when (name) {
            "SETTINGS" -> if (SettingsUi.isOpen) cActive else if (PostFx.wmMode != 0) cOn else null
            "AE" -> if (aeLock) cRed else null
            "AF" -> if (afLock) cRed else null
            "TORCH" -> if (torchOn) cWarm else null
            "ISO", "SHUTTER" -> if (manualIso != null) cOn else null
            "EV" -> if (evIndex != 0) cOn else null
            "FOCUS" -> if (manualFocus != null) cOn else null
            "METER" -> if (meterIndex != 0) cOn else null
            "WB" ->
                if (PostFx.wbK != 0 || PostFx.wbTint != 0 || awbIndex != 0) cOn else null
            "BRACKET" ->
                if (bracketIndex != 0 || bracket1Index != 0 || bracket2Index != 0 || combineOn) cOn else null
            "MULTI" ->
                if (Stab.steadyOn || Stab.bestIndex != 0 || AiZoom.index != 0 ||
                    LongExp.index != 0 || NightSr.nightIndex != 0 || NightSr.superIndex != 0 ||
                    Boost.index != 0 || timerIndex != 0
                ) cOn else null
            "ASSIST" -> if (peakIndex != 0 || histIndex != 0) cOn else null
            "LOOK" -> if (lookIndex != 0 || colorIndex != 0 || bokehIndex != 0) cOn else null
            "QUALITY" ->
                if (speedIndex != 0 || hiRes || lightIndex != 0 ||
                    formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG
                ) cOn else null
            else -> null
        }
    }

    override fun refreshButtons() {
        if (!uiReady) return
        for ((name, b) in buttons) {
            b.text = ringLabel(name)
            b.background = glass(ringTint(name), false, 22)
        }
        bwBtn.background = glass(if (bwOn) cOn else null, true)
        for ((i, b) in lensBtns.withIndex()) {
            b.background = glass(if (i == lensIndex) cActive else null, true)
        }
        shakeMeter.visibility = if (Stab.steadyOn) View.VISIBLE else View.GONE
        GroupUi.refresh()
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
            lensBox.visibility = View.INVISIBLE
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
        shakeMeter = ShakeMeterView(this)
        shakeMeter.visibility = View.GONE
        root.addView(
            shakeMeter,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                rightMargin = dp(10)
                topMargin = dp(66)
            }
        )
        Shake.onLevel = { l -> shakeMeter.set(l) }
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
        resetBtn = roundButton("RESET", 10f) {
            SettingsUi.close(this)
            GroupUi.close(this)
            resetAll(true)
        }
        resetBtn.background = glass(cRed, true)
        lensBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            visibility = View.INVISIBLE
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
            setPadding(dp(27), 0, dp(27), 0)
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
                    if (scaleDetector.isInProgress) return true
                    if (SettingsUi.isOpen || GroupUi.isOpen) {
                        SettingsUi.close(this@MainActivity)
                        GroupUi.close(this@MainActivity)
                        return true
                    }
                    onTapPreview(e.x, e.y)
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
        Shake.stop()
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
        if (Stab.steadyOn) Shake.start(this)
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
