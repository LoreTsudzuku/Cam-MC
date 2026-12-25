package com.cammc.app

import android.graphics.Bitmap
import android.media.ExifInterface
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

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

internal object NightSrApi {
    fun night(files: List<File>, progress: (String) -> Unit): Bitmap =
        nightBitmap(files, progress)

    fun sup(files: List<File>, zoom: Float, progress: (String) -> Unit): Bitmap =
        superBitmap(files, zoom, progress)

    fun meter(path: String): Pair<Double, Int>? = meterFrom(path)
}
