package com.cammc.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.min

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
    var level = 20

    private var lastH = 0L
    private var lastP = 0L
    private val waveCols = 96
    private val waveRows = 64

    private var lum = IntArray(0)
    private var blur = IntArray(0)
    private var mag = IntArray(0)
    private var prevA = IntArray(0)
    private val gradHist = IntArray(2048)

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

    private fun max1(v: Int): Int = if (v < 1) 1 else v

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

    private fun peak(buf: ByteBuffer, rs: Int, ps: Int, crop: Rect, mode: Int, rot: Int) {
        val limit = buf.limit()
        val w = crop.width()
        val h = crop.height()
        if (w < 16 || h < 16) return
        val n = w * h
        if (lum.size != n) {
            lum = IntArray(n)
            blur = IntArray(n)
            mag = IntArray(n)
            prevA = IntArray(n)
        }

        // 1. luminance of the visible area
        for (y in 0 until h) {
            var i = (crop.top + y) * rs + crop.left * ps
            val row = y * w
            for (x in 0 until w) {
                if (i + 2 < limit) {
                    lum[row + x] = ((buf.get(i).toInt() and 0xFF) * 77 +
                        (buf.get(i + 1).toInt() and 0xFF) * 151 +
                        (buf.get(i + 2).toInt() and 0xFF) * 28) shr 8
                }
                i += ps
            }
        }

        // 2. light blur to remove sensor noise (horizontal, then vertical)
        for (y in 0 until h) {
            val row = y * w
            mag[row] = lum[row] * 4
            mag[row + w - 1] = lum[row + w - 1] * 4
            for (x in 1 until w - 1) {
                mag[row + x] = lum[row + x - 1] + 2 * lum[row + x] + lum[row + x + 1]
            }
        }
        for (x in 0 until w) {
            blur[x] = lum[x]
            blur[(h - 1) * w + x] = lum[(h - 1) * w + x]
        }
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 0 until w) {
                blur[row + x] = (mag[row - w + x] + 2 * mag[row + x] + mag[row + w + x]) shr 4
            }
        }

        // 3. edge strength
        java.util.Arrays.fill(gradHist, 0)
        for (y in 1 until h - 1) {
            val r0 = (y - 1) * w
            val r1 = y * w
            val r2 = (y + 1) * w
            for (x in 1 until w - 1) {
                val a = blur[r0 + x - 1]
                val b = blur[r0 + x]
                val c = blur[r0 + x + 1]
                val d = blur[r1 + x - 1]
                val f = blur[r1 + x + 1]
                val g = blur[r2 + x - 1]
                val hh = blur[r2 + x]
                val k = blur[r2 + x + 1]
                val gx = (c + 2 * f + k) - (a + 2 * d + g)
                val gy = (g + 2 * hh + k) - (a + 2 * b + c)
                val m = abs(gx) + abs(gy)
                mag[r1 + x] = m
                gradHist[min(m, 2047)]++
            }
        }
        for (x in 0 until w) {
            mag[x] = 0
            mag[(h - 1) * w + x] = 0
        }
        for (y in 0 until h) {
            mag[y * w] = 0
            mag[y * w + w - 1] = 0
        }

        // 4. keep only the strongest edges
        val edges = mode == 2
        val lvl = level.coerceIn(0, 100)
        val frac = if (edges) 0.02 + lvl * 0.0014 else 0.004 + lvl * 0.0012
        val target = (n * frac).toInt()
        var acc = 0
        var th = 2047
        var bin = 2047
        while (bin >= 0) {
            acc += gradHist[bin]
            if (acc >= target) {
                th = bin
                break
            }
            bin--
        }
        val floor = if (edges) 70 else 110
        if (th < floor) th = floor

        // 5. thin the edges to one pixel and smooth flicker
        val out = IntArray(n)
        val color = if (edges) 0xFFFFFF else 0x39FF14
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val m = mag[i]
                var on = false
                if (m >= th) {
                    if ((m >= mag[i - 1] && m >= mag[i + 1]) ||
                        (m >= mag[i - w] && m >= mag[i + w])
                    ) on = true
                }
                val pa = prevA[i]
                var a = 0
                if (on) a = 235 else if (pa > 90) a = pa / 2
                prevA[i] = a
                if (a > 0) out[i] = (a shl 24) or color
            }
        }
        onPeak(Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888), rot)
    }
}
