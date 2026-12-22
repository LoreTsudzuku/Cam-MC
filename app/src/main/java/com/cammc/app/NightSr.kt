package com.cammc.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageCapture
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private class NsSrc(path: String) {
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

private class AGray(val l: IntArray, val w: Int, val h: Int)

private class RefData(
    val c: AGray,
    val m: AGray,
    val n: AGray,
    val cs: Int,
    val ms: Int
)

private fun sampleFor(w: Int, maxW: Int): Int {
    var s = 1
    while (w / s > maxW) s *= 2
    return s
}

private fun imageWidth(path: String): Int {
    val o = BitmapFactory.Options()
    o.inJustDecodeBounds = true
    BitmapFactory.decodeFile(path, o)
    return o.outWidth
}

private fun grayOf(bmp: Bitmap): AGray {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    for (i in px.indices) {
        val p = px[i]
        px[i] = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 151 + (p and 255) * 28) shr 8
    }
    bmp.recycle()
    return AGray(px, w, h)
}

private fun decodeGray(path: String, sample: Int): AGray {
    val o = BitmapFactory.Options()
    o.inSampleSize = sample
    val b = BitmapFactory.decodeFile(path, o) ?: throw IllegalStateException("decode")
    return grayOf(b)
}

private fun decodeCentralGray(path: String): AGray {
    val d = BitmapRegionDecoder.newInstance(path, false)!!
    try {
        val w = d.width
        val h = d.height
        val frac = if (w > 5000) 4 else 2
        val rw = w / frac
        val rh = h / frac
        val x0 = (w - rw) / 2
        val y0 = (h - rh) / 2
        val o = BitmapFactory.Options()
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        val b = d.decodeRegion(Rect(x0, y0, x0 + rw, y0 + rh), o)
            ?: throw IllegalStateException("decode")
        return grayOf(b)
    } finally {
        try {
            d.recycle()
        } catch (e: Exception) {
        }
    }
}

private fun sadAt(a: AGray, b: AGray, dx: Int, dy: Int, margin: Int, step: Int): Long {
    var sum = 0L
    val w = a.w
    val h = a.h
    var y = margin
    while (y < h - margin) {
        val ra = y * w
        val rb = (y + dy) * w + dx
        var x = margin
        while (x < w - margin) {
            val d = a.l[ra + x] - b.l[rb + x]
            sum += if (d < 0) -d else d
            x += step
        }
        y += step
    }
    return sum
}

private fun searchInt(a: AGray, b: AGray, cx: Int, cy: Int, r: Int, step: Int): IntArray {
    val margin = max(abs(cx), abs(cy)) + r + 2
    if (margin * 3 > min(a.w, a.h)) return intArrayOf(cx, cy)
    var best = Long.MAX_VALUE
    var bx = cx
    var by = cy
    for (dy in cy - r..cy + r) {
        for (dx in cx - r..cx + r) {
            val s = sadAt(a, b, dx, dy, margin, step)
            if (s < best) {
                best = s
                bx = dx
                by = dy
            }
        }
    }
    return intArrayOf(bx, by)
}

private fun sharpness(g: AGray): Long {
    var s = 0L
    val w = g.w
    var y = 1
    while (y < g.h - 1) {
        val r = y * w
        var x = 1
        while (x < w - 1) {
            val c = g.l[r + x]
            s += abs(c - g.l[r + x + 1]) + abs(c - g.l[r + w + x])
            x += 2
        }
        y += 2
    }
    return s
}

private fun pickRef(files: List<File>): Int {
    val cs = sampleFor(imageWidth(files[0].path), 640)
    var best = -1L
    var bi = 0
    for ((i, f) in files.withIndex()) {
        val s = sharpness(decodeGray(f.path, cs))
        if (s > best) {
            best = s
            bi = i
        }
    }
    return bi
}

private fun refDataOf(path: String, w: Int): RefData {
    val cs = sampleFor(w, 640)
    val ms = max(1, cs / 4)
    return RefData(decodeGray(path, cs), decodeGray(path, ms), decodeCentralGray(path), cs, ms)
}

private fun alignTo(ref: RefData, path: String, sub: Boolean): FloatArray {
    val fc = decodeGray(path, ref.cs)
    val c = searchInt(ref.c, fc, 0, 0, 8, 1)
    val r1 = max(1, ref.cs / ref.ms)
    val fm = decodeGray(path, ref.ms)
    val m = searchInt(ref.m, fm, c[0] * r1, c[1] * r1, 4, 2)
    val fn = decodeCentralGray(path)
    val n = searchInt(ref.n, fn, m[0] * ref.ms, m[1] * ref.ms, ref.ms + 1, 3)
    var fx = 0f
    var fy = 0f
    if (sub) {
        val mg = max(abs(n[0]), abs(n[1])) + 3
        if (mg * 3 <= min(ref.n.w, ref.n.h)) {
            val s0 = sadAt(ref.n, fn, n[0], n[1], mg, 1).toDouble()
            val xm = sadAt(ref.n, fn, n[0] - 1, n[1], mg, 1).toDouble()
            val xp = sadAt(ref.n, fn, n[0] + 1, n[1], mg, 1).toDouble()
            val ym = sadAt(ref.n, fn, n[0], n[1] - 1, mg, 1).toDouble()
            val yp = sadAt(ref.n, fn, n[0], n[1] + 1, mg, 1).toDouble()
            val dxd = xm - 2.0 * s0 + xp
            val dyd = ym - 2.0 * s0 + yp
            if (dxd > 1e-6) fx = (0.5 * (xm - xp) / dxd).toFloat().coerceIn(-0.5f, 0.5f)
            if (dyd > 1e-6) fy = (0.5 * (ym - yp) / dyd).toFloat().coerceIn(-0.5f, 0.5f)
        }
    }
    return floatArrayOf(n[0] + fx, n[1] + fy)
}

private fun liftTone(bmp: Bitmap, mean: Double) {
    if (mean >= 100.0) return
    val gain = (100.0 / max(mean, 8.0)).coerceIn(1.0, 3.5).toFloat()
    if (gain < 1.06f) return
    val sc = FloatArray(256)
    for (l in 0..255) {
        val y = l / 255f
        sc[l] = gain / (1f + (gain - 1f) * y)
    }
    val w = bmp.width
    val h = bmp.height
    val rows = max(32, 500_000 / w)
    val buf = IntArray(w * rows)
    var y0 = 0
    while (y0 < h) {
        val n = min(rows, h - y0)
        bmp.getPixels(buf, 0, w, 0, y0, w, n)
        for (i in 0 until w * n) {
            val p = buf[i]
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            val s = sc[(r * 77 + g * 151 + b * 28) shr 8]
            buf[i] = (255 shl 24) or
                (min(255, (r * s).toInt()) shl 16) or
                (min(255, (g * s).toInt()) shl 8) or
                min(255, (b * s).toInt())
        }
        bmp.setPixels(buf, 0, w, 0, y0, w, n)
        y0 += n
    }
}

private fun nightBitmap(files: List<File>, progress: (String) -> Unit): Bitmap {
    val w0 = imageWidth(files[0].path)
    val refI = pickRef(files)
    val refD = refDataOf(files[refI].path, w0)
    val shifts = ArrayList<FloatArray>()
    for ((k, f) in files.withIndex()) {
        if (k == refI) shifts.add(floatArrayOf(0f, 0f))
        else shifts.add(alignTo(refD, f.path, false))
        progress("${(k + 1) * 35 / files.size}%")
    }
    val srcs = files.map { NsSrc(it.path) }
    try {
        val w = srcs[0].w
        val h = srcs[0].h
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val sr = max(32, 500_000 / w)
        var lumSum = 0L
        var y0 = 0
        while (y0 < h) {
            val y1 = min(h, y0 + sr)
            val rows = y1 - y0
            val n = w * rows
            val ref = srcs[refI].rows(y0, y1)
            val accR = FloatArray(n)
            val accG = FloatArray(n)
            val accB = FloatArray(n)
            val accW = FloatArray(n)
            for (i in 0 until n) {
                val p = ref[i]
                accR[i] = ((p shr 16) and 255).toFloat()
                accG[i] = ((p shr 8) and 255).toFloat()
                accB[i] = (p and 255).toFloat()
                accW[i] = 1f
            }
            for (k in files.indices) {
                if (k == refI) continue
                val dx = Math.round(shifts[k][0])
                val dy = Math.round(shifts[k][1])
                val cy0 = max(0, y0 + dy)
                val cy1 = min(h, y1 + dy)
                if (cy1 <= cy0) continue
                val px = srcs[k].rows(cy0, cy1)
                for (r in 0 until rows) {
                    val fy = y0 + r + dy
                    if (fy < 0 || fy >= h) continue
                    val lr = (fy - cy0) * w
                    val rr = r * w
                    for (x in 0 until w) {
                        val fx = x + dx
                        if (fx < 0 || fx >= w) continue
                        val p = px[lr + fx]
                        val q = ref[rr + x]
                        val pr = (p shr 16) and 255
                        val pg = (p shr 8) and 255
                        val pb = p and 255
                        val qr = (q shr 16) and 255
                        val qg = (q shr 8) and 255
                        val qb = q and 255
                        val d = abs(((pr * 77 + pg * 151 + pb * 28) - (qr * 77 + qg * 151 + qb * 28)) shr 8)
                        val t = d / 48f
                        val wg = 1f / (1f + t * t * t * t)
                        val i = rr + x
                        accR[i] += pr * wg
                        accG[i] += pg * wg
                        accB[i] += pb * wg
                        accW[i] += wg
                    }
                }
            }
            val res = IntArray(n)
            for (i in 0 until n) {
                val iw = 1f / accW[i]
                val r = (accR[i] * iw + 0.5f).toInt().coerceIn(0, 255)
                val g = (accG[i] * iw + 0.5f).toInt().coerceIn(0, 255)
                val b = (accB[i] * iw + 0.5f).toInt().coerceIn(0, 255)
                res[i] = (255 shl 24) or (r shl 16) or (g shl 8) or b
                lumSum += (r * 77 + g * 151 + b * 28) shr 8
            }
            out.setPixels(res, 0, w, 0, y0, w, rows)
            progress("${35 + y1 * 60 / h}%")
            y0 = y1
        }
        val mean = lumSum.toDouble() / (w.toLong() * h.toLong())
        liftTone(out, mean)
        progress("99%")
        return out
    } finally {
        for (s in srcs) s.close()
    }
}

private fun putPx(
    aR: FloatArray, aG: FloatArray, aB: FloatArray, aW: FloatArray,
    w: Int, hh: Int, x: Int, y: Int, r: Float, g: Float, b: Float, wt: Float
) {
    if (x < 0 || x >= w || y < 0 || y >= hh || wt <= 0f) return
    val i = y * w + x
    aR[i] += r * wt
    aG[i] += g * wt
    aB[i] += b * wt
    aW[i] += wt
}

private fun lerp4(ca: Int, cb: Int, cc: Int, cd: Int, fx: Float, fy: Float): Float =
    (ca * (1f - fx) + cb * fx) * (1f - fy) + (cc * (1f - fx) + cd * fx) * fy

private fun superBitmap(files: List<File>, zoom: Float, progress: (String) -> Unit): Bitmap {
    val w0 = imageWidth(files[0].path)
    val refI = pickRef(files)
    val refD = refDataOf(files[refI].path, w0)
    val shifts = ArrayList<FloatArray>()
    for ((k, f) in files.withIndex()) {
        if (k == refI) shifts.add(floatArrayOf(0f, 0f))
        else shifts.add(alignTo(refD, f.path, true))
        progress("${(k + 1) * 30 / files.size}%")
    }
    val srcs = files.map { NsSrc(it.path) }
    try {
        val w = srcs[0].w
        val h = srcs[0].h
        val cw = Math.round(w / zoom).coerceIn(8, w)
        val ch = Math.round(h / zoom).coerceIn(8, h)
        val cx0 = (w - cw) / 2f
        val cy0 = (h - ch) / 2f
        val scx = w.toFloat() / cw
        val scy = h.toFloat() / ch
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val hs = max(32, 500_000 / w)
        val bw = 0.35f
        var y0 = 0
        while (y0 < h) {
            val y1 = min(h, y0 + hs)
            val hsr = y1 - y0
            val n = w * hsr
            val aR = FloatArray(n)
            val aG = FloatArray(n)
            val aB = FloatArray(n)
            val aW = FloatArray(n)
            for (k in files.indices) {
                val sx = shifts[k][0]
                val sy = shifts[k][1]
                val uyMin = max(0, floor((y0 - 1) / scy + cy0 + sy).toInt() - 1)
                val uyMax = min(h - 1, ceil(y1 / scy + cy0 + sy).toInt() + 1)
                if (uyMax < uyMin) continue
                val uxMin = max(0, floor(-1f / scx + cx0 + sx).toInt() - 1)
                val uxMax = min(w - 1, ceil(w / scx + cx0 + sx).toInt() + 1)
                if (uxMax < uxMin) continue
                val px = srcs[k].rows(uyMin, uyMax + 1)
                for (uy in uyMin..uyMax) {
                    val rowBase = (uy - uyMin) * w
                    val fyp = (uy - sy - cy0) * scy - y0
                    val iy = floor(fyp).toInt()
                    if (iy < -1 || iy >= hsr) continue
                    val ay = fyp - iy
                    for (ux in uxMin..uxMax) {
                        val fxp = (ux - sx - cx0) * scx
                        val ix = floor(fxp).toInt()
                        if (ix < -1 || ix >= w) continue
                        val ax = fxp - ix
                        val p = px[rowBase + ux]
                        val r = ((p shr 16) and 255).toFloat()
                        val g = ((p shr 8) and 255).toFloat()
                        val b = (p and 255).toFloat()
                        putPx(aR, aG, aB, aW, w, hsr, ix, iy, r, g, b, (1f - ax) * (1f - ay))
                        putPx(aR, aG, aB, aW, w, hsr, ix + 1, iy, r, g, b, ax * (1f - ay))
                        putPx(aR, aG, aB, aW, w, hsr, ix, iy + 1, r, g, b, (1f - ax) * ay)
                        putPx(aR, aG, aB, aW, w, hsr, ix + 1, iy + 1, r, g, b, ax * ay)
                    }
                }
            }

            val rr0 = max(0, floor(y0 / scy + cy0).toInt() - 1)
            val rr1 = min(h, max(rr0 + 2, ceil(y1 / scy + cy0).toInt() + 3))
            val refPx = srcs[refI].rows(rr0, rr1)
            val res = IntArray(n)
            for (r in 0 until hsr) {
                val uy = (y0 + r) / scy + cy0
                var iy0 = floor(uy).toInt()
                val fy = uy - iy0
                iy0 = iy0.coerceIn(rr0, rr1 - 2)
                val row0 = (iy0 - rr0) * w
                val row1 = (iy0 + 1 - rr0) * w
                for (x in 0 until w) {
                    val ux = x / scx + cx0
                    var ix0 = floor(ux).toInt()
                    val fx = ux - ix0
                    ix0 = ix0.coerceIn(0, w - 2)
                    val pa = refPx[row0 + ix0]
                    val pb = refPx[row0 + ix0 + 1]
                    val pc = refPx[row1 + ix0]
                    val pd = refPx[row1 + ix0 + 1]
                    val br = lerp4(
                        (pa shr 16) and 255, (pb shr 16) and 255,
                        (pc shr 16) and 255, (pd shr 16) and 255, fx, fy
                    )
                    val bg = lerp4(
                        (pa shr 8) and 255, (pb shr 8) and 255,
                        (pc shr 8) and 255, (pd shr 8) and 255, fx, fy
                    )
                    val bb = lerp4(pa and 255, pb and 255, pc and 255, pd and 255, fx, fy)
                    val i = r * w + x
                    val wt = aW[i] + bw
                    val orr = ((aR[i] + br * bw) / wt + 0.5f).toInt().coerceIn(0, 255)
                    val og = ((aG[i] + bg * bw) / wt + 0.5f).toInt().coerceIn(0, 255)
                    val ob = ((aB[i] + bb * bw) / wt + 0.5f).toInt().coerceIn(0, 255)
                    res[i] = (255 shl 24) or (orr shl 16) or (og shl 8) or ob
                }
            }
            out.setPixels(res, 0, w, 0, y0, w, hsr)
            progress("${30 + y1 * 69 / h}%")
            y0 = y1
        }
        return out
    } finally {
        for (s in srcs) s.close()
    }
}

private fun meterFrom(path: String): Pair<Double, Int>? {
    return try {
        val ex = ExifInterface(path)
        val et = ex.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
        var iso = ex.getAttributeInt("ISOSpeedRatings", 0)
        if (iso <= 0) iso = ex.getAttributeInt("PhotographicSensitivity", 0)
        if (et <= 0.0 || iso <= 0) null else Pair(et, iso)
    } catch (e: Exception) {
        null
    }
}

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
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_F
