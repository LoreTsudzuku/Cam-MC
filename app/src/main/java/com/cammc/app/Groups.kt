package com.cammc.app

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.ImageCapture

internal class GroupRow(
    val label: () -> String,
    val on: () -> Boolean,
    val onTap: () -> Unit
)

internal object GroupUi {
    private var panel: GlassPanel? = null
    private val rows = ArrayList<Pair<TextView, GroupRow>>()
    private var dens = 1f
    private val green = Color.parseColor("#34C759")

    var openName: String? = null
        private set

    val isOpen: Boolean
        get() = openName != null

    fun toggle(core: CamCore, name: String) {
        if (openName == name) close(core) else show(core, name)
    }

    fun show(core: CamCore, name: String) {
        SettingsUi.close(core)
        core.active = null
        core.closePanel()
        dens = core.resources.displayMetrics.density
        var p = panel
        if (p == null || p.parent !== core.rootView) {
            p = GlassPanel(core, 22)
            core.rootView.addView(
                p,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.TOP
                    topMargin = core.dp(62)
                    leftMargin = core.dp(12)
                    rightMargin = core.dp(12)
                }
            )
            panel = p
        }
        val c = p.content
        c.removeAllViews()
        c.setPadding(core.dp(12), core.dp(10), core.dp(12), core.dp(5))
        rows.clear()
        for (r in rowsFor(core, name)) {
            val tv = makeRow(core, r)
            c.addView(tv)
            rows.add(Pair(tv, r))
        }
        openName = name
        refresh()
        p.animate().cancel()
        if (p.visibility != View.VISIBLE) {
            p.alpha = 0f
            p.translationY = -core.dp(14).toFloat()
            p.visibility = View.VISIBLE
        }
        p.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()
        core.refreshButtons()
    }

    fun close(core: CamCore) {
        if (openName == null) return
        openName = null
        val p = panel ?: return
        p.animate().cancel()
        p.animate().alpha(0f).translationY(-core.dp(10).toFloat()).setDuration(170)
            .withEndAction { p.visibility = View.GONE }
            .start()
        core.refreshButtons()
    }

    fun refresh() {
        if (openName == null) return
        for ((tv, r) in rows) {
            tv.text = r.label()
            tv.background = Glass.make(dens, if (r.on()) green else null, false, 14)
        }
    }

    private fun makeRow(core: CamCore, r: GroupRow): TextView {
        val tv = TextView(core)
        tv.setTextColor(Color.WHITE)
        tv.textSize = 14f
        tv.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setPadding(core.dp(16), 0, core.dp(16), 0)
        tv.setShadowLayer(3f, 0f, 1f, Color.argb(120, 0, 0, 0))
        Glass.pressable(tv)
        tv.setOnClickListener {
            core.sfx.tap()
            r.onTap()
            refresh()
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, core.dp(42)
        )
        lp.bottomMargin = core.dp(5)
        tv.layoutParams = lp
        return tv
    }

    private fun sel(core: CamCore, name: String) {
        close(core)
        (core as? MainActivity)?.select(name)
    }

    private fun rowsFor(core: CamCore, name: String): List<GroupRow> {
        val l = ArrayList<GroupRow>()
        when (name) {
            "WB" -> {
                if (core.awbList.size > 1) {
                    l.add(GroupRow(
                        { "WB PRESET    " + awbName(core.awbList[core.awbIndex]) },
                        { core.awbIndex != 0 }
                    ) {
                        core.awbIndex = (core.awbIndex + 1) % core.awbList.size
                        core.applyOptions()
                        core.refreshButtons()
                    })
                }
                l.add(GroupRow(
                    { if (PostFx.wbK == 0) "WB KELVIN    AUTO  ›" else "WB KELVIN    ${PostFx.wbK}K  ›" },
                    { PostFx.wbK != 0 }
                ) { sel(core, "WB K") })
                l.add(GroupRow(
                    { "TINT    ${PostFx.wbTint}  ›" },
                    { PostFx.wbTint != 0 }
                ) { sel(core, "TINT") })
            }
            "BRACKET" -> {
                if (core.bracketModes.size > 1) {
                    l.add(GroupRow(
                        { "BKT    " + core.bracketModes[core.bracketIndex] },
                        { core.bracketIndex != 0 }
                    ) {
                        core.bracketIndex = (core.bracketIndex + 1) % core.bracketModes.size
                        if (core.bracketIndex != 0) {
                            core.bracket1Index = 0
                            core.bracket2Index = 0
                            Stab.clearBest()
                        }
                        core.refreshButtons()
                        core.say(
                            when (core.bracketModes[core.bracketIndex]) {
                                "EXP 3" -> "Exposure bracket: 3 shots (-1, 0, +1 EV)"
                                "EXP 5" -> "Exposure bracket: 5 shots (-2 to +2 EV)"
                                "FOC 3" -> "Focus bracket: 3 shots"
                                "FOC 5" -> "Focus bracket: 5 shots"
                                else -> "Bracketing off"
                            }
                        )
                    })
                }
                if (core.bracket1Modes.size > 1) {
                    l.add(GroupRow(
                        { "BKT-1    " + core.bracket1Modes[core.bracket1Index] },
                        { core.bracket1Index != 0 }
                    ) {
                        core.bracket1Index = (core.bracket1Index + 1) % core.bracket1Modes.size
                        if (core.bracket1Index != 0) {
                            core.bracketIndex = 0
                            core.bracket2Index = 0
                            Stab.clearBest()
                        }
                        core.refreshButtons()
                        core.say(
                            when (core.bracket1Modes[core.bracket1Index]) {
                                "E3F3" -> "Combined: 3 exposures x 3 focus points = 9 shots"
                                "E3F5" -> "Combined: 3 exposures x 5 focus points = 15 shots"
                                "E5F3" -> "Combined: 5 exposures x 3 focus points = 15 shots"
                                "E5F5" -> "Combined: 5 exposures x 5 focus points = 25 shots"
                                else -> "Combined bracketing off"
                            }
                        )
                    })
                }
                if (core.bracket2Modes.size > 1) {
                    l.add(GroupRow(
                        { "BKT-2    " + core.bracket2Modes[core.bracket2Index] },
                        { core.bracket2Index != 0 }
                    ) {
                        core.bracket2Index = (core.bracket2Index + 1) % core.bracket2Modes.size
                        if (core.bracket2Index != 0) {
                            core.bracketIndex = 0
                            core.bracket1Index = 0
                            Stab.clearBest()
                        }
                        core.refreshButtons()
                        core.say(
                            when (core.bracket2Modes[core.bracket2Index]) {
                                "STK3" -> "Focus stack: 3 shots merged into 1 photo (JPEG only)"
                                "STK5" -> "Focus stack: 5 shots merged into 1 photo (JPEG only)"
                                "HDR3" -> "Exposure merge: 3 shots into 1 photo (JPEG only)"
                                "HDR5" -> "Exposure merge: 5 shots into 1 photo (JPEG only)"
                                else -> "Auto-merge off"
                            }
                        )
                    })
                }
                if (core.bracketModes.size > 1 || core.bracket1Modes.size > 1) {
                    l.add(GroupRow(
                        { "COMBINE    " + (if (core.combineOn) "ON" else "OFF") },
                        { core.combineOn }
                    ) {
                        core.combineOn = !core.combineOn
                        core.refreshButtons()
                        core.say(
                            if (core.combineOn)
                                "COMBINE ON: BKT and BKT-1 sets are merged into ONE photo (JPEG only)"
                            else "COMBINE OFF: every shot is saved separately in a folder",
                            true
                        )
                    })
                }
            }
            "MULTI" -> {
                l.add(GroupRow({ Extras.label(core, "STEADY") }, { Stab.steadyOn }) {
                    Stab.toggleSteady(core)
                })
                l.add(GroupRow({ Extras.label(core, "BEST OF N") }, { Stab.bestIndex != 0 }) {
                    Stab.cycleBest(core)
                })
                l.add(GroupRow(
                    { if (core.timerIndex == 0) "TIMER    OFF" else "TIMER    ${core.timerSecs[core.timerIndex]}s" },
                    { core.timerIndex != 0 }
                ) {
                    core.timerIndex = (core.timerIndex + 1) % core.timerSecs.size
                    core.refreshButtons()
                    core.say(
                        if (core.timerIndex == 0) "Timer off"
                        else "Timer ${core.timerSecs[core.timerIndex]}s: press CLICK, tap it again to cancel",
                        true
                    )
                })
                l.add(GroupRow({ Extras.label(core, "LONG") }, { LongExp.index != 0 }) {
                    AiZoom.reset()
                    Stab.clearBest()
                    LongExp.cycle(core)
                })
                l.add(GroupRow({ Extras.label(core, "NIGHT") }, { NightSr.nightIndex != 0 }) {
                    AiZoom.reset()
                    Stab.clearBest()
                    NightSr.cycleNight(core)
                })
                l.add(GroupRow({ Extras.label(core, "SUPER") }, { NightSr.superIndex != 0 }) {
                    AiZoom.reset()
                    Stab.clearBest()
                    NightSr.cycleSuper(core)
                })
                l.add(GroupRow({ Extras.label(core, "BOOST") }, { Boost.index != 0 }) {
                    AiZoom.reset()
                    Stab.clearBest()
                    Boost.cycle(core)
                })
                l.add(GroupRow({ Extras.label(core, "AI ZOOM") }, { AiZoom.index != 0 }) {
                    Stab.clearBest()
                    AiZoom.cycle(core)
                })
                l.add(GroupRow({ "BURST    slide CLICK left" }, { false }) {
                    core.say("BURST: slide the CLICK button to the left and hold. Release to stop", true)
                })
            }
            "ASSIST" -> {
                l.add(GroupRow(
                    { "PEAK    " + arrayOf("OFF", "GREEN", "EDGES")[core.peakIndex] },
                    { core.peakIndex != 0 }
                ) {
                    core.peakIndex = (core.peakIndex + 1) % 3
                    core.syncAnalysis()
                    core.refreshButtons()
                    core.say(
                        when (core.peakIndex) {
                            1 -> "PEAK GREEN: neon green on the sharpest edges"
                            2 -> "PEAK EDGES: white outline on all strong edges"
                            else -> "Peaking off"
                        },
                        true
                    )
                })
                l.add(GroupRow({ "PEAK LEVEL    ${core.peakLevel}  ›" }, { false }) {
                    sel(core, "PKLVL")
                })
                l.add(GroupRow(
                    { "HISTOGRAM    " + arrayOf("OFF", "LUMA", "RGB", "RED", "GREEN", "BLUE", "WAVE")[core.histIndex] },
                    { core.histIndex != 0 }
                ) {
                    core.histIndex = (core.histIndex + 1) % 7
                    core.syncAnalysis()
                    core.refreshButtons()
                })
                l.add(GroupRow({ "GRID    " + core.gridNames[core.gridMode] }, { false }) {
                    core.gridMode = (core.gridMode + 1) % core.gridNames.size
                    core.grid.mode = core.gridMode
                    core.refreshButtons()
                })
            }
            "LOOK" -> {
                if (core.lookSupported) {
                    l.add(GroupRow(
                        { "LOOK    " + core.lookNames[core.lookIndex] },
                        { core.lookIndex != 0 }
                    ) {
                        core.lookIndex = (core.lookIndex + 1) % core.lookNames.size
                        core.applyOptions()
                        core.refreshButtons()
                        core.say(
                            when (core.lookIndex) {
                                1 -> "NATURAL: effects off, sRGB tone curve, mild sharpening"
                                2 -> "NEUTRAL: like NATURAL, with sharpening off if supported"
                                else -> "STD: phone default processing"
                            }
                        )
                    })
                }
                l.add(GroupRow(
                    { "COLOR    " + core.colorNames[core.colorIndex] },
                    { core.colorIndex != 0 }
                ) {
                    core.colorIndex = (core.colorIndex + 1) % core.colorNames.size
                    core.refreshButtons()
                    core.say(
                        when (core.colorIndex) {
                            1 -> "COLOR SOFT: lower saturation, reds pulled back (JPEG)"
                            2 -> "COLOR NATURAL: stronger toning down of colors and reds (JPEG)"
                            else -> "COLOR OFF: photo saved as the phone made it"
                        },
                        true
                    )
                })
                l.add(GroupRow(
                    { "BOKEH    " + core.bokehNames[core.bokehIndex] },
                    { core.bokehIndex != 0 }
                ) {
                    core.bokehIndex = (core.bokehIndex + 1) % core.bokehNames.size
                    core.refreshButtons()
                    core.say(
                        when (core.bokehNames[core.bokehIndex]) {
                            "RADIAL" -> "RADIAL: AI cutout with round bokeh behind your subject (JPEG)"
                            "DEPTH" -> "DEPTH: tap your subject, hold still, then press CLICK (JPEG)"
                            else -> "BOKEH OFF"
                        },
                        true
                    )
                })
                l.add(GroupRow(
                    { String.format("APERTURE    f/%.1f  ›", fNumber(core.apertureP)) },
                    { false }
                ) { sel(core, "APERT") })
                if (core.hasFocus) {
                    l.add(GroupRow({ "EDGE    ${core.edgeP}  ›" }, { false }) { sel(core, "EDGE") })
                }
            }
            "QUALITY" -> {
                l.add(GroupRow(
                    { "CAP    " + core.speedNames[core.speedIndex] },
                    { core.speedIndex != 0 }
                ) {
                    core.speedIndex = (core.speedIndex + 1) % core.speedNames.size
                    core.buildImageCapture()
                    core.bindCamera()
                    core.refreshButtons()
                    core.say(
                        when (core.speedNames[core.speedIndex]) {
                            "FAST" -> "FAST: quicker capture, lighter processing"
                            "ZSL" -> "ZSL: saves the frame you see in the preview"
                            else -> "QUAL: slower capture, maximum quality"
                        },
                        true
                    )
                })
                if (core.hiResSupported) {
                    l.add(GroupRow(
                        { "HI-RES    " + (if (core.hiRes) "ON" else "OFF") },
                        { core.hiRes }
                    ) {
                        core.hiRes = !core.hiRes
                        core.buildImageCapture()
                        core.bindCamera()
                        core.refreshButtons()
                        core.uiHandler.postDelayed({
                            val s = core.imageCapture?.resolutionInfo?.resolution
                            val txt = if (s != null) {
                                val mp = String.format("%.1f", s.width * s.height / 1_000_000f)
                                "${s.width}x${s.height} (~$mp MP)"
                            } else "unknown size"
                            core.say("HI-RES ${if (core.hiRes) "ON" else "OFF"}: photo size $txt", true)
                        }, 700L)
                    })
                }
                l.add(GroupRow({ Extras.label(core, "HQ") }, { Boost.hqOn }) {
                    Boost.toggleHq(core)
                })
                if (core.formatList.size > 1) {
                    l.add(GroupRow(
                        { "FORMAT    " + formatName(core.formatList[core.formatIndex]) },
                        { core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG }
                    ) {
                        core.formatIndex = (core.formatIndex + 1) % core.formatList.size
                        core.buildImageCapture()
                        core.bindCamera()
                        core.refreshButtons()
                        val f = core.formatList[core.formatIndex]
                        if (f != ImageCapture.OUTPUT_FORMAT_JPEG) {
                            core.say("${formatName(f)}: DNG saves the full sensor, ratio crop does not apply to it", true)
                        }
                    })
                }
                l.add(GroupRow(
                    { "LIGHT    " + arrayOf("AUTO", "SMOOTH", "NIGHT")[core.lightIndex] },
                    { core.lightIndex != 0 }
                ) {
                    core.lightIndex = (core.lightIndex + 1) % 3
                    core.buildPreview()
                    core.bindCamera()
                    core.refreshButtons()
                    core.say(
                        when (core.lightIndex) {
                            1 -> "LIGHT SMOOTH: steadier preview, darker in dim light"
                            2 -> "LIGHT NIGHT: brighter preview in dim light, may smear when you move"
                            else -> "LIGHT AUTO: the phone decides (default)"
                        },
                        true
                    )
                })
                l.add(GroupRow({ "RATIO    " + core.ratioNames[core.ratioIndex] }, { false }) {
                    core.ratioIndex = (core.ratioIndex + 1) % core.ratioNames.size
                    if (core.active == "RATIO") {
                        core.active = null
                        core.closePanel()
                    }
                    core.updateFrame()
                    core.bindCamera()
                    if (core.ratioIndex == 4) sel(core, "RATIO")
                    core.refreshButtons()
                })
            }
            "AI" -> {
                l.add(GroupRow({ "AI ASSIST    COMING SOON" }, { false }) {
                    core.say("The AI assistant arrives in the AI build. Everything stays manual until then", true)
                })
                l.add(GroupRow({ Extras.label(core, "AI ZOOM") }, { false }) {
                    AiZoom.cycle(core)
                })
            }
        }
        return l
    }
}
