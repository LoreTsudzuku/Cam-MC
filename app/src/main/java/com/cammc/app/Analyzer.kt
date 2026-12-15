package com.cammc.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import kotlin.math.abs

class FrameStats(
    val luma: IntArray,
    val r: IntArray,
    val g: IntArray,
    val b: IntArray,
    val wave: Bitmap?
)

class FrameAnalyzer(
    private val onStats: (FrameStats) -> Unit,
    private val onPeak: (Bitmap, Int) -> Unit
) : ImageAnalysis.Analyzer {

    @Volatile
    var histMode = 0

    @Volatile
    var peakMode = 0

    @Volatile
    var peakThreshold = 38

    private var lastH = 0L
    private var lastP = 0L
    private val waveCols = 96
    private val waveRows = 64

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            val hm = histMode
            val pm = peakMode
            val doH = hm != 0 && now - lastH >= 100L
            val doP = pm != 0 && now - lastP >= 80L
            if (!doH && !doP) return
            val plane = image.planes[0]
            val buf = plane.buffer
            val rs = plane.rowStride
            val ps = plane.pixelStride
            val crop = image.cropRect
            if (doH) {
                lastH = now
                hist(buf, rs, ps, crop, hm)
            }
            if (doP) {
                lastP = now
                peak(buf, rs, ps, crop, pm, image.imageInfo.rotationDegrees)
            }
        } catch (e: Exception) {
        } finally {
            image.close()
        }
    }

    private fun lum(buf: ByteBuffer, i: Int): Int =
        ((buf.get(i).toInt() and 0xFF) * 77 +
            (buf.get(i + 1).toInt() and 0xFF) * 151 +
            (buf.get(i + 2).toInt() and 0xFF) * 28) shr 8

    private fun hist(buf: ByteBuffer, rs: Int, ps: Int, crop: Rect, mode: Int) {
        val limit = buf.limit()
        val lumH = IntArray(256)
        val rH = IntArray(256)
        val gH = IntArray(256)
        val bH = IntArray(256)
        val wave = if (mode == 6) IntArray(waveCols * waveRows) else null
        val cw = max1(crop.width())
        var y = crop.top
        while (y < crop.bottom) {
            val rowBase = y * rs
            var x = crop.left
            while (x < crop.right) {
                val i = rowBase + x * ps
                if (i + 2 < limit) {
                    val r = buf.get(i).toInt() and 0xFF
                    val g = buf.get(i + 1).toInt() and 0xFF
                    val b = buf.get(i + 2).toInt() and 0xFF
                    val l = (r * 77 + g * 151 + b * 28) shr 8
                    lumH[l]++
                    rH[r]++
                    gH[g]++
                    bH[b]++
                    if (wave != null) {
                        val col = ((x - crop.left) * waveCols / cw).coerceIn(0, waveCols - 1)
                        wave[col * waveRows + (l shr 2)]++
                    }
                }
                x += 2
            }
            y += 2
        }
        var wbmp: Bitmap? = null
        if (wave != null) {
            var mx = 1
            for (v in wave) if (v > mx) mx = v
            val px = IntArray(waveCols * waveRows)
            for (c in 0 until waveCols) {
                for (lv in 0 until waveRows) {
                    val v = wave[c * waveRows + lv]
                    if (v > 0) {
                        val a = (255.0 * Math.sqrt(v.toDouble() / mx)).toInt().coerceIn(45, 255)
                        px[(waveRows - 1 - lv) * waveCols + c] = Color.argb(a, 140, 255, 170)
                    }
                }
            }
            wbmp = Bitmap.createBitmap(px, waveCols, waveRows, Bitmap.Config.ARGB_8888)
        }
        onStats(FrameStats(lumH, rH, gH, bH, wbmp))
    }

    private fun max1(v: Int): Int = if (v < 1) 1 else v

    private fun peak(buf: ByteBuffer, rs: Int, ps: Int, crop: Rect, mode: Int, rot: Int) {
        val limit = buf.limit()
        val ow = crop.width() / 2
        val oh = crop.height() / 2
        if (ow < 8 || oh < 8) return
        val out = IntArray(ow * oh)
        val edges = mode == 2
        val th = if (edges) 22 else peakThreshold
        val color = if (edges) 0xFFFFFF else 0x39FF14
        for (oy in 1 until oh - 1) {
            val y = crop.top + oy * 2
            for (ox in 1 until ow - 1) {
                val x = crop.left + ox * 2
                val i = y * rs + x * ps
                if (i - rs < 0 || i - ps < 0 || i + rs + 2 >= limit) continue
                val c = lum(buf, i)
                val l = lum(buf, i - ps)
                val r = lum(buf, i + ps)
                val u = lum(buf, i - rs)
                val d = lum(buf, i + rs)
                val lap = abs(4 * c - l - r - u - d)
                if (lap > th) {
                    val base = if (edges) 120 else 150
                    val a = (base + (lap - th) * 3).coerceAtMost(255)
                    out[oy * ow + ox] = (a shl 24) or color
                }
            }
        }
        onPeak(Bitmap.createBitmap(out, ow, oh, Bitmap.Config.ARGB_8888), rot)
    }
}
