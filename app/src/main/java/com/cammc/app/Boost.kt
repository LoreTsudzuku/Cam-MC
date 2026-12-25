package com.cammc.app

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.Looper
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ImageCapture
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCamera2Interop::class)
internal object Boost {
    var hqOn = true
    var index = 0
    private val counts = intArrayOf(0, 4, 8)

    fun label(): String = if (index == 0) "BOOST" else "BOOST " + counts[index]

    fun reset() {
        index = 0
    }

    private fun has(a: IntArray?, v: Int): Boolean = a != null && a.contains(v)

    fun toggleHq(core: CamCore) {
        hqOn = !hqOn
        if (hqOn) applyNow(core) else core.applyOptions()
        core.refreshButtons()
        core.say(
            if (hqOn) "HQ ON: maximum camera processing on every photo"
            else "HQ OFF: the phone's normal processing",
            true
        )
    }

    fun cycle(core: CamCore) {
        LongExp.reset()
        NightSr.reset()
        index = (index + 1) % counts.size
        core.refreshButtons()
        core.say(
            if (index == 0) "Boost off"
            else "BOOST: takes ${counts[index]} frames, aligns and merges them for a cleaner photo. Hold steady",
            true
        )
    }

    fun applyNow(core: CamCore) {
        if (!hqOn) return
        val cam = core.camera ?: return
        try {
            val b = CaptureRequestOptions.Builder()
            hq(core, b)
            Camera2CameraControl.from(cam.cameraControl).addCaptureRequestOptions(b.build())
        } catch (e: Exception) {
        }
    }

    fun hq(core: CamCore, b: CaptureRequestOptions.Builder) {
        if (!hqOn) return
        val cam = core.camera ?: return
        try {
            val info = Camera2CameraInfo.from(cam.cameraInfo)
            if (core.lookIndex == 0) {
                val nr = info.getCameraCharacteristic(
                    CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES
                )
                if (has(nr, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)) {
                    b.setCaptureRequestOption(
                        CaptureRequest.NOISE_REDUCTION_MODE,
                        CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
                    )
                }
                val ed = info.getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
                if (has(ed, CameraMetadata.EDGE_MODE_HIGH_QUALITY)) {
                    b.setCaptureRequestOption(
                        CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY
                    )
                }
                val tm = info.getCameraCharacteristic(
                    CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
                )
                if (has(tm, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)) {
                    b.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY
                    )
                }
            }
            val ab = info.getCameraCharacteristic(
                CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES
            )
            if (has(ab, CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)) {
                b.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                    CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                )
            }
            val sh = info.getCameraCharacteristic(CameraCharacteristics.SHADING_AVAILABLE_MODES)
            if (has(sh, CameraMetadata.SHADING_MODE_HIGH_QUALITY)) {
                b.setCaptureRequestOption(
                    CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_HIGH_QUALITY
                )
            }
            val hp = info.getCameraCharacteristic(
                CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES
            )
            if (has(hp, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)) {
                b.setCaptureRequestOption(
                    CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY
                )
            }
            val ois = info.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
            )
            if (has(ois, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
                b.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
        } catch (e: Exception) {
        }
    }

    fun capture(core: CamCore): Boolean {
        if (index == 0) return false
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            core.say("BOOST needs JPEG. Tap FORMAT to switch to JPEG.", true)
            return true
        }
        if (core.camera == null) return true

        val n = counts[index]
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val temps = ArrayList<File>()
        val handler = Handler(Looper.getMainLooper())
        val lockAe = core.manualIso == null && core.hasAeLock && !core.aeLock
        val origLock = core.aeLock
        var i = 0

        core.bracketing = true
        core.say("Hold steady: merging $n frames for a cleaner photo", true)
        core.sfx.shutter()
        core.sfx.enabled = false
        core.showBusy("...")

        fun restore() {
            if (lockAe) {
                core.aeLock = origLock
                core.applyOptions()
            }
            core.sfx.enabled = core.soundOn
            core.bracketing = false
            core.refreshButtons()
        }

        fun next() {
            if (i >= n) {
                restore()
                startMerge(core, temps, stamp)
                return
            }
            core.showBusy("${i + 1}/$n")
            handler.postDelayed({
                if (i == 0 && lockAe) {
                    core.aeLock = true
                    core.applyOptions()
                    applyNow(core)
                }
                val tf = File(core.cacheDir, "bs_${stamp}_$i.jpg")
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
            }, if (i == 0) 450L else 80L)
        }

        next()
        return true
    }

    private fun startMerge(core: CamCore, files: List<File>, stamp: String) {
        core.merging = true
        core.showBusy("0%")
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = Saver.orientationDegrees(files[0].path)
                val bmp = NightSrApi.night(files) { s ->
                    core.runOnUiThread { core.statusCircle.setBusy(s) }
                }
                ok = Saver.saveFinal(core, bmp, deg, "BOOST_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the photo"
            } catch (t: Throwable) {
                try {
                    Saver.copyFileToGallery(core, files[0], "BOOST_${stamp}_1", "Pictures/CamMC")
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
