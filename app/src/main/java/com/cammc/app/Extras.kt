package com.cammc.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.ImageCapture
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class ExtraDef(val name: String, val slot: Int, val onTap: () -> Unit)

internal class PanelSpec(
    val max: Int,
    val progress: Int,
    val hint: String,
    val label: (Int) -> String,
    val onSlide: (Int) -> Unit,
    val onType: (String) -> Boolean
)

internal object SettingsUi {
    private var panel: GlassPanel? = null
    private var open = false
    private val texts = ArrayList<Pair<TextView, () -> String>>()
    private var deviceField: GlassField? = null

    val isOpen: Boolean
        get() = open

    fun toggle(core: CamCore) {
        if (open) close(core) else show(core)
    }

    fun show(core: CamCore) {
        core.active = null
        core.closePanel()
        var p = panel
        if (p == null || p.parent !== core.rootView) {
            p = build(core)
            panel = p
        }
        refresh()
        p.animate().cancel()
        if (p.visibility != View.VISIBLE) {
            p.alpha = 0f
            p.translationY = -core.dp(14).toFloat()
            p.visibility = View.VISIBLE
        }
        p.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()
        open = true
        core.refreshButtons()
    }

    fun close(core: CamCore) {
        if (!open) return
        open = false
        val p = panel ?: return
        hideKeyboard(core)
        p.animate().cancel()
        p.animate().alpha(0f).translationY(-core.dp(10).toFloat()).setDuration(170)
            .withEndAction { p.visibility = View.GONE }
            .start()
        core.refreshButtons()
    }

    fun refresh() {
        for ((tv, f) in texts) tv.text = f()
    }

    private fun hideKeyboard(core: CamCore) {
        try {
            val imm = core.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val f = deviceField
            if (f != null) imm.hideSoftInputFromWindow(f.windowToken, 0)
        } catch (e: Exception) {
        }
        deviceField?.clearFocus()
    }

    private fun row(core: CamCore, label: () -> String, onTap: () -> Unit): TextView {
        val tv = TextView(core)
        tv.setTextColor(Color.WHITE)
        tv.textSize = 14f
        tv.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setPadding(core.dp(16), 0, core.dp(16), 0)
        tv.setShadowLayer(3f, 0f, 1f, Color.argb(120, 0, 0, 0))
        tv.background = Glass.make(core.resources.displayMetrics.density, null, false, 14)
        Glass.pressable(tv)
        tv.setOnClickListener {
            core.sfx.tap()
            onTap()
            refresh()
        }
        texts.add(Pair(tv, label))
        tv.text = label()
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, core.dp(44)
        )
        lp.bottomMargin = core.dp(6)
        tv.layoutParams = lp
        return tv
    }

    private fun build(core: CamCore): GlassPanel {
        val gp = GlassPanel(core, 22)
        val c = gp.content
        c.setPadding(core.dp(12), core.dp(10), core.dp(12), core.dp(4))
        texts.clear()

        c.addView(row(core, { "WATERMARK    ${PostFx.wmNames[PostFx.wmMode]}" }) {
            PostFx.wmMode = (PostFx.wmMode + 1) % PostFx.wmNames.size
            core.say(
                when (PostFx.wmMode) {
                    1 -> "BAR: white bar under the photo with device, settings and date"
                    2 -> "DARK: same bar in dark style"
                    3 -> "TEXT: small text over the corner of the photo"
                    else -> "Watermark off"
                },
                true
            )
        })
        c.addView(row(core, { "LOCATION    ${if (PostFx.wmLocation) "ON" else "OFF"}" }) {
            if (PostFx.wmLocation) {
                PostFx.wmLocation = false
                core.say("Location OFF")
            } else {
                val fine = ContextCompat.checkSelfPermission(
                    core, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val coarse = ContextCompat.checkSelfPermission(
                    core, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (fine || coarse) {
                    PostFx.wmLocation = true
                    PostFx.refreshLocation(core)
                    core.say("Location ON: uses the phone's last known position", true)
                } else {
                    (core as? MainActivity)?.askLocation()
                }
            }
        })
        c.addView(row(core, { "EXPOSURE INFO    ${if (PostFx.wmInfo) "ON" else "OFF"}" }) {
            PostFx.wmInfo = !PostFx.wmInfo
        })

        val devRow = LinearLayout(core)
        devRow.orientation = LinearLayout.HORIZONTAL
        devRow.gravity = Gravity.CENTER_VERTICAL
        val devLabel = TextView(core)
        devLabel.text = "DEVICE"
        devLabel.setTextColor(Color.WHITE)
        devLabel.textSize = 14f
        devLabel.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        devLabel.setPadding(core.dp(8), 0, 0, 0)
        val field = GlassField(core)
        field.hint = PostFx.wmDevice
        deviceField = field
        val setBtn = TextView(core)
        setBtn.text = "SET"
        setBtn.setTextColor(Color.WHITE)
        setBtn.textSize = 13f
        setBtn.gravity = Gravity.CENTER
        setBtn.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setBtn.background = Glass.make(
            core.resources.displayMetrics.density, Color.parseColor("#2979FF"), false, 14
        )
        Glass.pressable(setBtn)
        val applyName = {
            val t = field.text.toString().trim()
            if (t.isNotEmpty()) {
                PostFx.wmDevice = t
                field.setText("")
                field.hint = t
                hideKeyboard(core)
                core.sfx.done()
                core.say("Device name set to $t")
            }
        }
        setBtn.setOnClickListener { applyName() }
        field.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applyName()
                true
            } else false
        }
        devRow.addView(devLabel, LinearLayout.LayoutParams(0, core.dp(44), 1f))
        val fl = LinearLayout.LayoutParams(core.dp(150), core.dp(40))
        devRow.addView(field, fl)
        val bl = LinearLayout.LayoutParams(core.dp(56), core.dp(40))
        bl.marginStart = core.dp(8)
        devRow.addView(setBtn, bl)
        val dl = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, core.dp(46)
        )
        dl.bottomMargin = core.dp(6)
        c.addView(devRow, dl)

        c.addView(row(core, { "SOUND    ${if (core.soundOn) "ON" else "OFF"}" }) {
            core.soundOn = !core.soundOn
            core.sfx.enabled = core.soundOn
        })

        core.rootView.addView(
            gp,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = core.dp(62)
                leftMargin = core.dp(12)
                rightMargin = core.dp(12)
            }
        )
        gp.visibility = View.GONE
        return gp
    }
}

internal object Extras {
    private val names = setOf(
        "SETTINGS", "WB K", "TINT", "LONG", "BURST", "NIGHT", "SUPER", "HQ", "BOOST",
        "AI ZOOM", "STEADY", "BEST OF N"
    )
    private val blue = Color.parseColor("#4F8CFF")
    private val green = Color.parseColor("#34C759")

    fun isExtra(name: String): Boolean = names.contains(name)

    fun defs(core: CamCore, slot: Int, select: (String) -> Unit): List<ExtraDef> {
        val l = ArrayList<ExtraDef>()
        when (slot) {
            0 -> l.add(ExtraDef("SETTINGS", 0) { SettingsUi.toggle(core) })
            1 -> {
                l.add(ExtraDef("WB K", 1) { select("WB K") })
                l.add(ExtraDef("TINT", 1) { select("TINT") })
            }
            2 -> {
                l.add(ExtraDef("STEADY", 2) { Stab.toggleSteady(core) })
                l.add(ExtraDef("BEST OF N", 2) { Stab.cycleBest(core) })
                l.add(ExtraDef("AI ZOOM", 2) {
                    Stab.clearBest()
                    AiZoom.cycle(core)
                })
                l.add(ExtraDef("LONG", 2) {
                    AiZoom.reset()
                    Stab.clearBest()
                    LongExp.cycle(core)
                })
                l.add(ExtraDef("NIGHT", 2) {
                    AiZoom.reset()
                    Stab.clearBest()
                    NightSr.cycleNight(core)
                })
                l.add(ExtraDef("SUPER", 2) {
                    AiZoom.reset()
                    Stab.clearBest()
                    NightSr.cycleSuper(core)
                })
                l.add(ExtraDef("BOOST", 2) {
                    AiZoom.reset()
                    Stab.clearBest()
                    Boost.cycle(core)
                })
                l.add(ExtraDef("HQ", 2) { Boost.toggleHq(core) })
                l.add(ExtraDef("BURST", 2) {
                    core.say(
                        "BURST: slide the CLICK button to the left and hold. Release to stop. CAP FAST makes it quicker",
                        true
                    )
                })
            }
        }
        return l
    }

    fun label(core: CamCore, name: String): String = when (name) {
        "WB K" -> if (PostFx.wbK == 0) "WB K" else "WB ${PostFx.wbK}K"
        "TINT" -> if (PostFx.wbTint == 0) "TINT" else String.format(Locale.US, "TINT %+d", PostFx.wbTint)
        "LONG" -> LongExp.label()
        "NIGHT" -> NightSr.nightLabel()
        "SUPER" -> NightSr.superLabel()
        "BOOST" -> Boost.label()
        "HQ" -> if (Boost.hqOn) "HQ ON" else "HQ OFF"
        "AI ZOOM" -> AiZoom.label()
        "STEADY" -> Stab.steadyLabel()
        "BEST OF N" -> Stab.bestLabel()
        else -> name
    }

    fun tint(core: CamCore, name: String): Int? = when (name) {
        "SETTINGS" -> if (SettingsUi.isOpen) blue else null
        "WB K" -> if (core.active == name) blue else if (PostFx.wbK != 0) green else null
        "TINT" -> if (core.active == name) blue else if (PostFx.wbTint != 0) green else null
        "LONG" -> if (LongExp.index != 0) green else null
        "NIGHT" -> if (NightSr.nightIndex != 0) green else null
        "SUPER" -> if (NightSr.superIndex != 0) green else null
        "BOOST" -> if (Boost.index != 0) green else null
        "HQ" -> if (Boost.hqOn) green else null
        "AI ZOOM" -> if (AiZoom.index != 0) green else null
        "STEADY" -> if (Stab.steadyOn) green else null
        "BEST OF N" -> if (Stab.bestIndex != 0) green else null
        else -> null
    }

    fun panel(core: CamCore, name: String): PanelSpec? = when (name) {
        "WB K" -> {
            val k = if (PostFx.wbK == 0) 5500 else PostFx.wbK
            PanelSpec(
                100,
                ((k - 2500) / 65f).toInt().coerceIn(0, 100),
                "type Kelvin, e.g. 4000 (or auto)",
                { p -> "WB ${2500 + p * 65}K   (your light's temperature)" },
                { p ->
                    PostFx.wbK = 2500 + p * 65
                    core.syncPreviewMode()
                },
                { t ->
                    val s = t.trim().lowercase()
                    if (s == "auto" || s == "0") {
                        PostFx.wbK = 0
                        core.syncPreviewMode()
                        true
                    } else {
                        val v = parseNum(s)
                        if (v == null) {
                            false
                        } else {
                            PostFx.wbK = v.toInt().coerceIn(2000, 12000)
                            core.syncPreviewMode()
                            true
                        }
                    }
                }
            )
        }
        "TINT" -> PanelSpec(
            100,
            ((PostFx.wbTint + 100) / 2).coerceIn(0, 100),
            "type -100 to 100, e.g. 15",
            { p -> "TINT ${(p - 50) * 2}   (+ magenta, - green)" },
            { p ->
                PostFx.wbTint = (p - 50) * 2
                core.syncPreviewMode()
            },
            { t ->
                val v = parseNum(t)
                if (v == null) {
                    false
                } else {
                    PostFx.wbTint = v.toInt().coerceIn(-100, 100)
                    core.syncPreviewMode()
                    true
                }
            }
        )
        else -> null
    }

    fun previewMatrix(core: CamCore): ColorMatrix? = PostFx.previewMatrix()

    fun capture(core: CamCore): Boolean {
        Boost.applyNow(core)
        if (Stab.capture(core)) return true
        if (AiZoom.capture(core)) return true
        if (LongExp.capture(core)) return true
        if (NightSr.capture(core)) return true
        if (Boost.capture(core)) return true
        val needWb = PostFx.wbGains() != null
        val needWm = PostFx.wmMode != 0
        if (!needWb && !needWm) return false
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) return false
        if (core.bracket2Modes[core.bracket2Index] != "OFF") return false
        if (core.bracket1Modes[core.bracket1Index] != "OFF") return false
        if (core.bracketModes[core.bracketIndex] != "OFF") return false
        if (core.bokehNames[core.bokehIndex] != "OFF" || core.colorIndex != 0 || core.bwOn) return false

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val tf = File(core.cacheDir, "pl_$stamp.jpg")
        PostFx.refreshLocation(core)
        core.capturing = true
        core.showBusy()
        core.shootToFile(tf) { ok ->
            core.capturing = false
            if (!ok) {
                core.hideBusy()
            } else {
                core.merging = true
                core.showBusy("0%")
                Thread {
                    var saved = false
                    var msg = ""
                    try {
                        val deg = Saver.orientationDegrees(tf.path)
                        val opts = BitmapFactory.Options()
                        opts.inMutable = true
                        val bmp = BitmapFactory.decodeFile(tf.path, opts)
                            ?: throw IllegalStateException("decode")
                        saved = Saver.saveFinal(core, bmp, deg, "CamMC_$stamp", "Pictures/CamMC")
                        if (!saved) msg = "Could not save the photo"
                    } catch (t: Throwable) {
                        try {
                            Saver.copyFileToGallery(core, tf, "CamMC_$stamp", "Pictures/CamMC")
                        } catch (e: Throwable) {
                        }
                        msg = "Post-processing failed (${t.javaClass.simpleName}). Original photo saved"
                    }
                    tf.delete()
                    core.runOnUiThread {
                        core.merging = false
                        if (saved) core.finishOk() else core.finishFail(msg)
                    }
                }.start()
            }
        }
        return true
    }

    fun burst(core: CamCore, start: Boolean) {
        Burst.run(core, start)
    }

    fun onReset(core: CamCore) {
        PostFx.resetWb()
        LongExp.reset()
        NightSr.reset()
        Boost.reset()
        AiZoom.reset()
        Stab.reset()
        core.syncPreviewMode()
    }
}
