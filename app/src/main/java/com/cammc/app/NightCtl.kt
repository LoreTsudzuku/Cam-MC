package com.cammc.app

import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageCapture
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

internal object NightSr {
    var nightIndex = 0
    var superIndex = 0
    private val nightCounts = intArrayOf(0, 6, 10, 14)
    private val superCounts = intArrayOf(0, 8, 12)

    fun nightLabel(): String =
        if (nightIndex == 0) "NIGHT" else "NIGHT " + nightCounts[nightIndex]

    fun superLabel(): String =
        if (superIndex == 0) "SUPER" else "SUPER " + superCounts[superIndex]

    fun reset() {
        nightIndex = 0
        superIndex = 0
    }

    fun cycleNight(core: CamCore) {
        LongExp.reset()
        superIndex = 0
        nightIndex = (nightIndex + 1) % nightCounts.size
        core.refreshButtons()
        core.say(
            if (nightIndex == 0) "Night mode off"
            else "NIGHT: takes ${nightCounts[nightIndex]} handheld frames, aligns and merges them. Hold steady until the circle finishes",
            true
        )
    }

    fun cycleSuper(core: CamCore) {
        LongExp.reset()
        nightIndex = 0
        superIndex = (superIndex + 1) % superCounts.size
        core.refreshButtons()
        core.say(
            if (superIndex == 0) "Super zoom off"
            else "SUPER: zoom in first (1.5x or more), hold the phone naturally and press CLICK. Best on still scenes",
            true
        )
    }

    fun capture(core: CamCore): Boolean {
        if (nightIndex == 0 && superIndex == 0) return false
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            core.say("NIGHT and SUPER need JPEG. Tap FORMAT to switch to JPEG.", true)
            return true
        }
        if (core.camera == null) return true
        if (nightIndex != 0) runNight(core) else runSuper(core)
        return true
    }

    private fun runNight(core: CamCore) {
        val n = nightCounts[nightIndex]
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val origIso = core.manualIso
        val origSs = core.manualShutter
        val handler = Handler(Looper.getMainLooper())
        val temps = ArrayList<File>()
        var i = 0

        core.bracketing = true
        core.showBusy("...")
        core.say("Hold the phone steady", true)
        core.sfx.shutter()
        core.sfx.enabled = false

        fun restore() {
            core.manualIso = origIso
            core.manualShutter = origSs
            core.applyOptions()
            core.sfx.enabled = core.soundOn
            core.bracketing = false
            core.refreshButtons()
        }

        fun next() {
            if (i >= n) {
                restore()
                startMerge(core, temps, false, 1f, stamp)
                return
            }
            core.showBusy("${i + 1}/$n")
            handler.postDelayed({
                val tf = File(core.cacheDir, "ns_${stamp}_$i.jpg")
                core.shootToFile(tf) { ok ->
                    if (ok) {
                        temps.add(tf)
                        i++
                        next()
                    } else {
                        restore()
                        core.hideBusy()
                        temps.forEach { it.delete() }
                    }
                }
            }, if (i == 0) 500L else 60L)
        }

        fun begin(meter: Pair<Double, Int>?) {
            if (meter != null && origIso == null && core.hasManual) {
                val et = meter.first
                val iso = meter.second
                val t = min(et, 0.07)
                val ni = (et * iso / t).toInt().coerceIn(core.isoMin, core.isoMax)
                core.manualIso = ni
                core.manualShutter = Math.round(t * 1_000_000_000.0).coerceIn(core.ssMin, core.ssMax)
                core.applyOptions()
            }
            handler.postDelayed({ next() }, 700L)
        }

        if (origIso == null && core.hasManual) {
            val tf = File(core.cacheDir, "ns_${stamp}_meter.jpg")
            core.shootToFile(tf) { ok ->
                val m = if (ok) NightSrApi.meter(tf.path) else null
                tf.delete()
                begin(m)
            }
        } else {
            begin(null)
        }
    }

    private fun runSuper(core: CamCore) {
        val cam = core.camera ?: return
        val n = superCounts[superIndex]
        val zoom = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
        if (zoom < 1.3f) {
            core.say("SUPER needs zoom of 1.5x or more. Tap the 1x button or pinch to zoom first", true)
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val handler = Handler(Looper.getMainLooper())
        val temps = ArrayList<File>()
        var i = 0

        core.bracketing = true
        core.showBusy("...")
        core.say("Hold the phone naturally, not on a tripod", true)
        core.sfx.shutter()
        core.sfx.enabled = false
        try {
            cam.cameraControl.setZoomRatio(1f)
        } catch (e: Exception) {
        }

        fun restore() {
            try {
                cam.cameraControl.setZoomRatio(zoom)
            } catch (e: Exception) {
            }
            core.sfx.enabled = core.soundOn
            core.bracketing = false
            core.refreshButtons()
        }

        fun next() {
            if (i >= n) {
                restore()
                startMerge(core, temps, true, zoom, stamp)
                return
            }
            core.showBusy("${i + 1}/$n")
            handler.postDelayed({
                val tf = File(core.cacheDir, "sr_${stamp}_$i.jpg")
                core.shootToFile(tf) { ok ->
                    if (ok) {
                        temps.add(tf)
                        i++
                        next()
                    } else {
                        restore()
                        core.hideBusy()
                        temps.forEach { it.delete() }
                    }
                }
            }, if (i == 0) 700L else 120L)
        }

        next()
    }

    private fun startMerge(
        core: CamCore,
        files: List<File>,
        sup: Boolean,
        zoom: Float,
        stamp: String
    ) {
        core.merging = true
        core.showBusy("0%")
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = Saver.orientationDegrees(files[0].path)
                val prog = { s: String -> core.runOnUiThread { core.statusCircle.setBusy(s) } }
                val bmp = if (sup) NightSrApi.sup(files, zoom, prog)
                else NightSrApi.night(files, prog)
                val name = (if (sup) "SUPER_" else "NIGHT_") + stamp
                ok = Saver.saveFinal(core, bmp, deg, name, "Pictures/CamMC")
                if (!ok) msg = "Could not save the photo"
            } catch (t: Throwable) {
                try {
                    Saver.copyFileToGallery(core, files[0], "NS_${stamp}_1", "Pictures/CamMC")
                } catch (e: Throwable) {
                }
                msg = "Merge failed (${t.javaClass.simpleName}). First frame saved"
            }
            files.forEach { it.delete() }
            core.runOnUiThread {
                core.merging = false
                if (ok) core.finishOk() else core.finishFail(msg)
            }
        }.start()
    }
}
