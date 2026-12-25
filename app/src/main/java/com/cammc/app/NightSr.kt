package com.cammc.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class NsSrc(path: String) {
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

internal class AGray(val l: IntArray, val w: Int, val h: Int)

internal class RefData(
    val c: AGray,
    val m: AGray,
    val n: AGray,
    val cs: Int,
    val ms: Int
)

internal fun sampleFor(w: Int, maxW: Int): Int {
    var s = 1
    while (w / s > maxW) s *= 2
    return s
}

internal fun imageWidth(path: String): Int {
    val o = BitmapFactory.Options()
    o.inJustDecodeBounds = true
    BitmapFactory.decodeFile(path, o)
    return o.outWidth
}

internal fun grayOf(bmp: Bitmap): AGray {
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

internal fun decodeGray(path: String, sample: Int): AGray {
    val o = BitmapFactory.Options()
    o.inSampleSize = sample
    val b = BitmapFactory.decodeFile(path, o) ?: throw IllegalStateException("decode")
    return grayOf(b)
}

internal fun decodeCentralGray(path: String): AGray {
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

internal fun sadAt(a: AGray, b: AGray, dx: Int, dy: Int, margin: Int, step: Int): Long {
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

internal fun searchInt(a: AGray, b: AGray, cx: Int, cy: Int, r: Int, step: Int): IntArray {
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

internal fun sharpness(g: AGray): Long {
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

internal fun pickRef(files: List<File>): Int {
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

internal fun refDataOf(path: String, w: Int): RefData {
    val cs = sampleFor(w, 640)
    val ms = max(1, cs / 4)
    return RefData(decodeGray(path, cs), decodeGray(path, ms), decodeCentralGray(path), cs, ms)
}

internal fun alignTo(ref: RefData, path: String, sub: Boolean): FloatArray {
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

internal fun liftTone(bmp: Bitmap, mean: Double) {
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
