package com.cammc.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageCapture
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private class LxSrc(path: String) {
    private val dec: BitmapRegionDecoder = BitmapRegionDecoder.newInstance(path, false)!!
    val w: Int = dec.width
    val h: Int = dec.height

    fun rows(y0: Int, y1: Int): IntArray {
        val opts = BitmapFactory.Options()
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        val bmp = dec.decodeRegion(Rect(0, y0, w, y1), opts)
            ?: throw IllegalStateException("Cannot read image")
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        bmp.recycle()
        return px
    }

    fun close() {
        try {
            dec.recycle()
        } catch (e: Exception) {
        }
    }
}

internal object LongExp {
    private val names = arrayOf(
        "OFF", "BLUR 8", "BLUR 16", "BLUR 32", "TRAIL 15", "TRAIL 30", "TRAIL 60"
    )
    private val counts = intArrayOf(0, 8, 16, 32, 15, 30, 60)
    var index = 0

    fun label(): String = if (index == 0) "LONG" else "LONG " + names[index]

    fun reset() {
        index = 0
    }

    fun cycle(core: CamCore) {
        index = (index + 1) % names.size
        core.refreshButtons()
        core.say(
            when {
                index == 0 -> "Long exposure off"
                index <= 3 ->
                    "BLUR: averages ${counts[index]} shots for silky water and smooth motion. Use a tripod"
                else ->
                    "TRAIL: merges ${counts[index]} shots into light and star trails. Use a tripod and CAP FAST"
            },
            true
        )
    }

    fun capture(core: CamCore): Boolean {
        if (index == 0) return false
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            core.say("LONG needs JPEG. Tap FORMAT to switch to JPEG.", true)
            return true
        }
        if (core.camera == null) return true

        val n = counts[index]
        val trails = index >= 4
        val mono = core.bwOn
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val temps = ArrayList<File>()
        val handler = Handler(Looper.getMainLooper())
        val lockAe = core.manualIso == null && core.hasAeLock && !core.aeLock
        val origLock = core.aeLock
        var i = 0

        core.bracketing = true
        core.say("Keep the phone very still", true)
        core.sfx.shutter()
        core.sfx.enabled = false
        if (lockAe) {
            core.aeLock = true
            core.applyOptions()
        }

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
                startMerge(core, temps, trails, mono, stamp)
                return
            }
            core.showBusy("${i + 1}/$n")
            handler.postDelayed({
                val tf = File(core.cacheDir, "lx_${stamp}_$i.jpg")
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
            }, if (i == 0) 700L else 0L)
        }

        next()
        return true
    }

    private fun startMerge(
        core: CamCore,
        files: List<File>,
        trails: Boolean,
        mono: Boolean,
        stamp: String
    ) {
        core.merging = true
        core.showBusy("0%")
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = Saver.orientationDegrees(files[0].path)
                val bmp = stack(files, trails, mono) { s ->
                    core.runOnUiThread { core.statusCircle.setBusy(s) }
                }
                val name = (if (trails) "TRAIL_" else "BLUR_") + stamp
                ok = Saver.saveFinal(core, bmp, deg, name, "Pictures/CamMC")
                if (!ok) msg = "Could not save the long exposure"
            } catch (t: Throwable) {
                try {
                    Saver.copyFileToGallery(core, files[0], "LONG_${stamp}_1", "Pictures/CamMC")
                } catch (e: Throwable) {
                }
                msg = "Long exposure failed (${t.javaClass.simpleName}). First frame saved"
            }
            files.forEach { it.delete() }
            core.runOnUiThread {
                core.merging = false
                if (ok) core.finishOk() else core.finishFail(msg)
            }
        }.start()
    }

    private fun stack(
        files: List<File>,
        trails: Boolean,
        mono: Boolean,
        progress: (String) -> Unit
    ): Bitmap {
        val srcs = ArrayList<LxSrc>()
        try {
            for (f in files) srcs.add(LxSrc(f.path))
            val w = srcs[0].w
            val h = srcs[0].h
            for (s in srcs) {
                if (s.w != w || s.h != h) throw IllegalStateException("Size mismatch")
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val sr = max(64, 1_000_000 / w)
            val cnt = srcs.size
            var y0 = 0
            while (y0 < h) {
                val y1 = min(h, y0 + sr)
                val n = w * (y1 - y0)
                val sumR = IntArray(n)
                val sumG = IntArray(n)
                val sumB = IntArray(n)
                val maxR = IntArray(n)
                val maxG = IntArray(n)
                val maxB = IntArray(n)
                for (s in srcs) {
                    val px = s.rows(y0, y1)
                    for (i in 0 until n) {
                        val p = px[i]
                        val r = (p shr 16) and 255
                        val g = (p shr 8) and 255
                        val b = p and 255
                        sumR[i] += r
                        sumG[i] += g
                        sumB[i] += b
                        if (trails) {
                            if (r > maxR[i]) maxR[i] = r
                            if (g > maxG[i]) maxG[i] = g
                            if (b > maxB[i]) maxB[i] = b
                        }
                    }
                }
                val res = IntArray(n)
                for (i in 0 until n) {
                    var r = sumR[i] / cnt
                    var g = sumG[i] / cnt
                    var b = sumB[i] / cnt
                    if (trails) {
                        val lm = (maxR[i] * 77 + maxG[i] * 151 + maxB[i] * 28) shr 8
                        val la = (r * 77 + g * 151 + b * 28) shr 8
                        val wgt = ((lm - la - 18) / 40f).coerceIn(0f, 1f)
                        if (wgt > 0f) {
                            r = (r + (maxR[i] - r) * wgt).toInt()
                            g = (g + (maxG[i] - g) * wgt).toInt()
                            b = (b + (maxB[i] - b) * wgt).toInt()
                        }
                    }
                    if (mono) {
                        val y = (r * 77 + g * 151 + b * 28) shr 8
                        r = y
                        g = y
                        b = y
                    }
                    res[i] = (255 shl 24) or (r.coerceIn(0, 255) shl 16) or
                        (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
                }
                out.setPixels(res, 0, w, 0, y0, w, y1 - y0)
                progress("${y1 * 100 / h}%")
                y0 = y1
            }
            return out
        } finally {
            for (s in srcs) s.close()
        }
    }
}

internal object Burst {
    private var active = false
    private var count = 0
    private var folder = ""
    private var stamp = ""

    fun run(core: CamCore, start: Boolean) {
        if (!start) {
            active = false
            return
        }
        if (active) return
        if (core.bracketing || core.merging || core.capturing) return
        if (core.camera == null) return
        active = true
        count = 0
        stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        folder = "Pictures/CamMC/BURST_$stamp"
        core.capturing = true
        core.say("Burst: keep holding, release to stop")
        shootNext(core)
    }

    private fun shootNext(core: CamCore) {
        if (!active || count >= 99) {
            finish(core)
            return
        }
        count++
        val n = count
        core.showBusy("$n")
        core.shoot(folder, "BURST_${stamp}_" + String.format(Locale.US, "%03d", n)) { ok ->
            if (!ok) {
                active = false
                finish(core)
            } else if (active && count < 99) {
                shootNext(core)
            } else {
                finish(core)
            }
        }
    }

    private fun finish(core: CamCore) {
        active = false
        core.capturing = false
        if (count > 0) {
            core.finishOk()
            core.say("Burst saved: $count photos in $folder", true)
        } else {
            core.hideBusy()
        }
    }
}
