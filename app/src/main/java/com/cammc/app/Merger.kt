package com.cammc.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object Merger {
    private const val SMALL_SIDE = 1200
    private const val STRIP_PX = 1_000_000
    private const val HALO = 18

    class Pic(val px: IntArray, val w: Int, val h: Int)

    private class Depth(
        val m: FloatArray,
        val smalls: List<Pic>,
        val subject: Int
    )

    private class Src(path: String) {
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

    private fun stripRows(w: Int): Int = max(64, STRIP_PX / w)

    private fun decodeMax(path: String, maxSide: Int): Pic {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        val bmp = BitmapFactory.decodeFile(path, opts)
            ?: throw IllegalStateException("Cannot read image")
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        return Pic(px, w, h)
    }

    private fun gray(p: Int): Int =
        (((p shr 16) and 255) * 3 + ((p shr 8) and 255) * 6 + (p and 255)) / 10

    private fun contrast(px: IntArray, w: Int, h: Int, out: FloatArray) {
        java.util.Arrays.fill(out, 0f)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val l = 4 * gray(px[i]) - gray(px[i - 1]) - gray(px[i + 1]) -
                    gray(px[i - w]) - gray(px[i + w])
                out[i] = abs(l).toFloat()
            }
        }
    }

    private fun boxBlur(a: FloatArray, t: FloatArray, w: Int, h: Int, r: Int) {
        val k = (2 * r + 1).toFloat()
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (x in -r..r) sum += a[row + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                t[row + x] = sum / k
                val add = (x + r + 1).coerceAtMost(w - 1)
                val rem = (x - r).coerceAtLeast(0)
                sum += a[row + add] - a[row + rem]
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (y in -r..r) sum += t[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                a[y * w + x] = sum / k
                val add = (y + r + 1).coerceAtMost(h - 1)
                val rem = (y - r).coerceAtLeast(0)
                sum += t[add * w + x] - t[rem * w + x]
            }
        }
    }

    // ---------- strip based merging (full resolution, low memory) ----------

    private fun stackStrip(pics: List<IntArray>, w: Int, rows: Int): IntArray {
        val n = w * rows
        val result = pics[0].copyOf()
        val best = FloatArray(n)
        val s = FloatArray(n)
        val t = FloatArray(n)
        contrast(pics[0], w, rows, s)
        boxBlur(s, t, w, rows, 3)
        System.arraycopy(s, 0, best, 0, n)
        for (k in 1 until pics.size) {
            val p = pics[k]
            contrast(p, w, rows, s)
            boxBlur(s, t, w, rows, 3)
            for (i in 0 until n) {
                if (s[i] > best[i]) {
                    best[i] = s[i]
                    result[i] = p[i]
                }
            }
        }
        return result
    }

    private fun hdrStrip(pics: List<IntArray>, w: Int, rows: Int): IntArray {
        val n = w * rows
        val accR = FloatArray(n)
        val accG = FloatArray(n)
        val accB = FloatArray(n)
        val accW = FloatArray(n)
        val wt = FloatArray(n)
        val t = FloatArray(n)
        for (pic in pics) {
            contrast(pic, w, rows, wt)
            for (i in 0 until n) {
                val p = pic[i]
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                val lum = (r * 3 + g * 6 + b) / 2550f
                val d = lum - 0.5f
                wt[i] = exp(-(d * d) / 0.08f) * (0.1f + min(1f, wt[i] / 48f))
            }
            boxBlur(wt, t, w, rows, 8)
            for (i in 0 until n) {
                val p = pic[i]
                val wi = wt[i] + 1e-6f
                accR[i] += wi * ((p shr 16) and 255)
                accG[i] += wi * ((p shr 8) and 255)
                accB[i] += wi * (p and 255)
                accW[i] += wi
            }
        }
        val out = IntArray(n)
        for (i in 0 until n) {
            val r = (accR[i] / accW[i]).toInt().coerceIn(0, 255)
            val g = (accG[i] / accW[i]).toInt().coerceIn(0, 255)
            val b = (accB[i] / accW[i]).toInt().coerceIn(0, 255)
            out[i] = (255 shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    private fun monoInPlace(px: IntArray) {
        for (i in px.indices) {
            val p = px[i]
            val y = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 151 + (p and 255) * 28) shr 8
            px[i] = (255 shl 24) or (y shl 16) or (y shl 8) or y
        }
    }

    private fun colorize(px: IntArray, w: Int, h: Int, level: Int) {
        val sat = if (level == 1) 0.90f else 0.80f
        val skin = if (level == 1) 0.95f else 0.88f
        val amt = if (level == 1) 0.45f else 0.70f
        val n = w * h
        val yb = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            yb[i] = ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f +
                (p and 255) * 0.114f
        }
        val t = FloatArray(n)
        boxBlur(yb, t, w, h, 2)
        for (i in 0 until n) {
            val p = px[i]
            var r = ((p shr 16) and 255).toFloat()
            var g = ((p shr 8) and 255).toFloat()
            var b = (p and 255).toFloat()
            val y0 = r * 0.299f + g * 0.587f + b * 0.114f
            val d = (y0 - yb[i]) * amt
            r += d
            g += d
            b += d
            val y1 = y0 + d
            var s = sat
            if (r >= g && g >= b && r > b + 1f) {
                val hue = 60f * (g - b) / (r - b)
                if (hue < 60f) {
                    val wgt = if (hue <= 40f) 1f else (60f - hue) / 20f
                    s *= 1f - (1f - skin) * wgt
                }
            }
            r = (y1 + (r - y1) * s).coerceIn(0f, 255f)
            g = (y1 + (g - y1) * s).coerceIn(0f, 255f)
            b = (y1 + (b - y1) * s).coerceIn(0f, 255f)
            px[i] = (255 shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
        }
    }

    private fun finishPx(px: IntArray, w: Int, rows: Int, color: Int, mono: Boolean) {
        if (color != 0) colorize(px, w, rows, color)
        if (mono) monoInPlace(px)
    }

    fun merge(
        groups: List<List<File>>,
        color: Int,
        mono: Boolean,
        progress: (String) -> Unit
    ): Bitmap {
        val srcs = HashMap<String, Src>()
        try {
            for (g in groups) {
                for (f in g) srcs[f.path] = Src(f.path)
            }
            val first = srcs[groups[0][0].path]!!
            val w = first.w
            val h = first.h
            for (s in srcs.values) {
                if (s.w != w || s.h != h) throw IllegalStateException("Size mismatch")
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val sr = stripRows(w)
            var y0 = 0
            while (y0 < h) {
                val y1 = min(h, y0 + sr)
                val ey0 = max(0, y0 - HALO)
                val ey1 = min(h, y1 + HALO)
                val rows = ey1 - ey0
                val perGroup = ArrayList<IntArray>()
                for (g in groups) {
                    val pics = ArrayList<IntArray>()
                    for (f in g) pics.add(srcs[f.path]!!.rows(ey0, ey1))
                    perGroup.add(if (pics.size > 1) hdrStrip(pics, w, rows) else pics[0])
                }
                val px = if (perGroup.size > 1) stackStrip(perGroup, w, rows) else perGroup[0]
                finishPx(px, w, rows, color, mono)
                out.setPixels(px, (y0 - ey0) * w, w, 0, y0, w, y1 - y0)
                progress("${y1 * 100 / h}%")
                y0 = y1
            }
            return out
        } finally {
            for (s in srcs.values) s.close()
        }
    }

    // ---------- AI subject cutout ----------

    private var segClient: SubjectSegmenter? = null

    @Synchronized
    private fun segmenter(): SubjectSegmenter {
        val c = segClient
        if (c != null) return c
        val n = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build()
        )
        segClient = n
        return n
    }

    fun warmUp() {
        try {
            val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0xFF808080.toInt())
            try {
                Tasks.await(
                    segmenter().process(InputImage.fromBitmap(bmp, 0)),
                    90, TimeUnit.SECONDS
                )
            } catch (e: Throwable) {
            }
        } catch (e: Throwable) {
        }
    }

    private fun aiConfidence(small: Pic, deg: Int): FloatArray? {
        try {
            val rawBmp = Bitmap.createBitmap(small.px, small.w, small.h, Bitmap.Config.ARGB_8888)
            var up = rawBmp
            if (deg != 0) {
                val m = Matrix()
                m.postRotate(deg.toFloat())
                up = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
            }
            val wu = up.width
            val hu = up.height
            val result = Tasks.await(
                segmenter().process(InputImage.fromBitmap(up, 0)),
                30, TimeUnit.SECONDS
            )
            val fb = result.foregroundConfidenceMask ?: return null
            val n = wu * hu
            if (fb.capacity() < n) return null
            fb.rewind()
            val mu = FloatArray(n)
            fb.get(mu, 0, n)
            if (deg == 0) return mu
            val w = small.w
            val h = small.h
            val out = FloatArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val xu = when (deg) {
                        90 -> h - 1 - y
                        180 -> w - 1 - x
                        else -> y
                    }
                    val yu = when (deg) {
                        90 -> x
                        180 -> h - 1 - y
                        else -> w - 1 - x
                    }
                    out[y * w + x] = mu[yu * wu + xu]
                }
            }
            return out
        } catch (t: Throwable) {
            return null
        }
    }

    private fun refineAi(small: Pic, conf: FloatArray, edge: Float): FloatArray? {
        val w = small.w
        val h = small.h
        val n = w * h
        val m = FloatArray(n)
        var sum = 0.0
        for (i in 0 until n) {
            val f = ((conf[i] - 0.30f) / 0.40f).coerceIn(0f, 1f)
            m[i] = 1f - f
            sum += m[i]
        }
        val avg = sum / n
        if (avg < 0.03 || avg > 0.985) return null
        val guide = FloatArray(n)
        for (i in 0 until n) guide[i] = gray(small.px[i]) / 255f
        val r = (3 + 5 * (1f - edge)).toInt()
        val eps = 0.0002f + 0.006f * (1f - edge) * (1f - edge)
        val q = guidedFilter(guide, m, w, h, r, eps)
        for (i in 0 until n) {
            val x = ((q[i] - 0.15f) / 0.7f).coerceIn(0f, 1f)
            q[i] = x * x * (3f - 2f * x)
        }
        return q
    }

    // ---------- bokeh ----------

    private fun radialMask(w: Int, h: Int): FloatArray {
        val m = FloatArray(w * h)
        val diag = sqrt((w * w + h * h).toFloat()) / 2f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = x - w / 2f
                val dy = y - h / 2f
                val d = sqrt(dx * dx + dy * dy) / diag
                val t = ((d - 0.28f) / 0.5f).coerceIn(0f, 1f)
                m[y * w + x] = t * t * (3f - 2f * t)
            }
        }
        return m
    }

    private fun guidedFilter(
        g: FloatArray,
        p: FloatArray,
        w: Int,
        h: Int,
        r: Int,
        eps: Float
    ): FloatArray {
        val n = w * h
        val t = FloatArray(n)
        val meanG = g.copyOf()
        boxBlur(meanG, t, w, h, r)
        val meanP = p.copyOf()
        boxBlur(meanP, t, w, h, r)
        val corrG = FloatArray(n)
        for (i in 0 until n) corrG[i] = g[i] * g[i]
        boxBlur(corrG, t, w, h, r)
        val corrGP = FloatArray(n)
        for (i in 0 until n) corrGP[i] = g[i] * p[i]
        boxBlur(corrGP, t, w, h, r)
        val a = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val varG = corrG[i] - meanG[i] * meanG[i]
            val cov = corrGP[i] - meanG[i] * meanP[i]
            val ai = cov / (varG + eps)
            a[i] = ai
            b[i] = meanP[i] - ai * meanG[i]
        }
        boxBlur(a, t, w, h, r)
        boxBlur(b, t, w, h, r)
        val q = FloatArray(n)
        for (i in 0 until n) q[i] = a[i] * g[i] + b[i]
        return q
    }

    private fun depthMask(files: List<File>, sx: Float, sy: Float, edge: Float): Depth {
        val smalls = files.map { decodeMax(it.path, SMALL_SIDE) }
        val w = smalls[0].w
        val h = smalls[0].h
        val n = w * h
        val t = FloatArray(n)
        val sharp = ArrayList<FloatArray>()
        for (p in smalls) {
            if (p.w != w || p.h != h) throw IllegalStateException("Size mismatch")
            val s = FloatArray(n)
            contrast(p.px, w, h, s)
            boxBlur(s, t, w, h, 3)
            sharp.add(s)
        }
        val d = FloatArray(n)
        val conf = FloatArray(n)
        for (i in 0 until n) {
            var tot = 1f
            var acc = 0f
            for (k in sharp.indices) {
                val v = sharp[k][i]
                val vv = v * v
                tot += vv
                acc += k * vv
            }
            d[i] = acc / tot
            conf[i] = tot / (tot + 300f)
        }

        val dc = FloatArray(n)
        for (i in 0 until n) dc[i] = d[i] * conf[i]
        boxBlur(dc, t, w, h, 8)
        val cs = conf.copyOf()
        boxBlur(cs, t, w, h, 8)
        for (i in 0 until n) {
            d[i] = if (cs[i] > 0.03f) dc[i] / cs[i] else d[i]
        }

        val cx = (sx * w).toInt().coerceIn(0, w - 1)
        val cy = (sy * h).toInt().coerceIn(0, h - 1)
        val rx = maxOf(4, w * 5 / 100)
        val ry = maxOf(4, h * 5 / 100)
        var sum = 0f
        var cnt = 0f
        for (y in (cy - ry).coerceAtLeast(0)..(cy + ry).coerceAtMost(h - 1)) {
            for (x in (cx - rx).coerceAtLeast(0)..(cx + rx).coerceAtMost(w - 1)) {
                val i = y * w + x
                val wt = conf[i] + 0.02f
                sum += d[i] * wt
                cnt += wt
            }
        }
        val ds = if (cnt > 0f) sum / cnt else 1f
        val subj = Math.round(ds).coerceIn(0, files.size - 1)

        val m = FloatArray(n)
        val lo = 0.22f
        val hi = 0.85f
        for (i in 0 until n) {
            val x = ((abs(d[i] - ds) - lo) / (hi - lo)).coerceIn(0f, 1f)
            m[i] = x * x * (3f - 2f * x)
        }

        val guide = FloatArray(n)
        val base = smalls[subj]
        for (i in 0 until n) guide[i] = gray(base.px[i]) / 255f
        val r = (3 + 7 * (1f - edge)).toInt()
        val eps = 0.0003f + 0.01f * (1f - edge) * (1f - edge)
        val q = guidedFilter(guide, m, w, h, r, eps)
        for (i in 0 until n) {
            val x = ((q[i] - 0.2f) / 0.6f).coerceIn(0f, 1f)
            q[i] = x * x * (3f - 2f * x)
        }
        return Depth(q, smalls, subj)
    }

    private fun bokehBlur(src: Pic, m: FloatArray, rMax: Float): IntArray {
        val w = src.w
        val h = src.h
        val n = w * h
        val px = src.px

        val lum = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            lum[i] = (((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f +
                (p and 255) * 0.114f) / 255f
        }
        val lm = lum.copyOf()
        val tmpBuf = FloatArray(n)
        boxBlur(lm, tmpBuf, w, h, max(2, (rMax * 0.5f).toInt()))
        val hl = FloatArray(n)
        for (i in 0 until n) {
            val bright = ((lum[i] - 0.78f) / 0.22f).coerceIn(0f, 1f)
            val spike = ((lum[i] - lm[i] - 0.08f) / 0.25f).coerceIn(0f, 1f)
            hl[i] = bright * spike
        }

        val kCount = 64
        val rots = 8
        val tabX = FloatArray(rots * kCount)
        val tabY = FloatArray(rots * kCount)
        for (rot in 0 until rots) {
            for (k in 0 until kCount) {
                val rr = sqrt((k + 0.5f) / kCount)
                val ang = k * 2.39996323f + rot * 0.7853982f / 1.7f
                tabX[rot * kCount + k] = rr * cos(ang)
                tabY[rot * kCount + k] = rr * sin(ang)
            }
        }
        val out = IntArray(n)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val r = m[i] * rMax
                if (r < 1.2f) {
                    out[i] = px[i]
                    continue
                }
                val rot = (x * 7 + y * 13) and 7
                val tb = rot * kCount
                val mi = m[i]
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var sw = 0f
                for (k in 0 until kCount) {
                    val sx = (x + tabX[tb + k] * r).toInt().coerceIn(0, w - 1)
                    val sy = (y + tabY[tb + k] * r).toInt().coerceIn(0, h - 1)
                    val si = sy * w + sx
                    if (m[si] < mi * 0.6f - 0.05f) continue
                    val p = px[si]
                    val wt = 1f + 18f * hl[si]
                    sr += wt * ((p shr 16) and 255)
                    sg += wt * ((p shr 8) and 255)
                    sb += wt * (p and 255)
                    sw += wt
                }
                if (sw <= 0f) {
                    out[i] = px[i]
                } else {
                    val rr = (sr / sw).toInt().coerceIn(0, 255)
                    val gg = (sg / sw).toInt().coerceIn(0, 255)
                    val bb = (sb / sw).toInt().coerceIn(0, 255)
                    out[i] = (255 shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
            }
        }
        return out
    }

    private fun bil(c00: Int, c10: Int, c01: Int, c11: Int, fx: Float, fy: Float): Float =
        (c00 * (1f - fx) + c10 * fx) * (1f - fy) + (c01 * (1f - fx) + c11 * fx) * fy

    private fun compositeStrip(
        px: IntArray,
        w: Int,
        rows: Int,
        y0: Int,
        fullH: Int,
        blur: IntArray,
        bw: Int,
        bh: Int,
        m: FloatArray,
        gain: Float
    ) {
        val xi0 = IntArray(w)
        val xi1 = IntArray(w)
        val xt = FloatArray(w)
        for (x in 0 until w) {
            val fx = if (w > 1) x * (bw - 1f) / (w - 1f) else 0f
            val a = fx.toInt().coerceIn(0, bw - 1)
            xi0[x] = a
            xi1[x] = min(a + 1, bw - 1)
            xt[x] = fx - a
        }
        for (r in 0 until rows) {
            val y = y0 + r
            val fy = if (fullH > 1) y * (bh - 1f) / (fullH - 1f) else 0f
            val ya = fy.toInt().coerceIn(0, bh - 1)
            val yb = min(ya + 1, bh - 1)
            val ty = fy - ya
            val ra = ya * bw
            val rb = yb * bw
            for (x in 0 until w) {
                val a0 = ra + xi0[x]
                val a1 = ra + xi1[x]
                val b0 = rb + xi0[x]
                val b1 = rb + xi1[x]
                val fx = xt[x]
                val mt = m[a0] * (1f - fx) + m[a1] * fx
                val mb = m[b0] * (1f - fx) + m[b1] * fx
                val mm = mt * (1f - ty) + mb * ty
                val al = (mm * gain).coerceIn(0f, 1f)
                if (al <= 0.003f) continue
                val sp = px[r * w + x]
                val p00 = blur[a0]
                val p10 = blur[a1]
                val p01 = blur[b0]
                val p11 = blur[b1]
                val br = bil((p00 shr 16) and 255, (p10 shr 16) and 255,
                    (p01 shr 16) and 255, (p11 shr 16) and 255, fx, ty)
                val bg = bil((p00 shr 8) and 255, (p10 shr 8) and 255,
                    (p01 shr 8) and 255, (p11 shr 8) and 255, fx, ty)
                val bb = bil(p00 and 255, p10 and 255, p01 and 255, p11 and 255, fx, ty)
                val sr = (sp shr 16) and 255
                val sg = (sp shr 8) and 255
                val sb = sp and 255
                val rr = (sr * (1f - al) + br * al).toInt().coerceIn(0, 255)
                val gg = (sg * (1f - al) + bg * al).toInt().coerceIn(0, 255)
                val bl = (sb * (1f - al) + bb * al).toInt().coerceIn(0, 255)
                px[r * w + x] = (255 shl 24) or (rr shl 16) or (gg shl 8) or bl
            }
        }
    }

    fun process(
        files: List<File>,
        bokeh: Int,
        strength: Float,
        color: Int,
        mono: Boolean,
        sx: Float,
        sy: Float,
        edge: Float,
        progress: (String) -> Unit
    ): Bitmap {
        var baseFile: File = files[0]
        var smallPic: Pic? = null
        var maskArr: FloatArray? = null
        var gain = 1.6f
        if (bokeh == 2) {
            progress("...")
            val d = depthMask(files, sx, sy, edge)
            baseFile = files[d.subject]
            smallPic = d.smalls[d.subject]
            maskArr = d.m
        } else if (bokeh == 1) {
            val sp = decodeMax(files[0].path, SMALL_SIDE)
            smallPic = sp
            progress("AI")
            val deg = Saver.orientationDegrees(files[0].path)
            val conf = aiConfidence(sp, deg)
            val refined = if (conf != null) refineAi(sp, conf, edge) else null
            if (refined != null) {
                maskArr = refined
                gain = 1.0f
            } else {
                maskArr = radialMask(sp.w, sp.h)
            }
        }
        val small = smallPic
        val mask = maskArr
        var blurred: IntArray? = null
        if (small != null && mask != null) {
            val rMax = maxOf(small.w, small.h) * 0.06f * strength
            if (rMax >= 1.2f) {
                progress("...")
                blurred = bokehBlur(small, mask, rMax)
            }
        }
        val blur = blurred
        val src = Src(baseFile.path)
        try {
            val w = src.w
            val h = src.h
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val sr = stripRows(w)
            var y0 = 0
            while (y0 < h) {
                val y1 = min(h, y0 + sr)
                val ey0 = max(0, y0 - HALO)
                val ey1 = min(h, y1 + HALO)
                val rows = ey1 - ey0
                val px = src.rows(ey0, ey1)
                if (blur != null && small != null && mask != null) {
                    compositeStrip(px, w, rows, ey0, h, blur, small.w, small.h, mask, gain)
                }
                finishPx(px, w, rows, color, mono)
                out.setPixels(px, (y0 - ey0) * w, w, 0, y0, w, y1 - y0)
                progress("${y1 * 100 / h}%")
                y0 = y1
            }
            return out
        } finally {
            src.close()
        }
    }
}
