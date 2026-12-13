package com.cammc.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Range
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraFilter
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class GridView(context: Context) : View(context) {
    var mode = 1
    private val paint = Paint().apply {
        color = Color.argb(170, 255, 255, 255)
        strokeWidth = 2f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        when (mode) {
            1 -> lines(canvas, w, h, floatArrayOf(1f / 3f, 2f / 3f))
            2 -> lines(canvas, w, h, floatArrayOf(0.382f, 0.618f))
            3 -> {
                canvas.drawLine(0f, 0f, w, h, paint)
                canvas.drawLine(w, 0f, 0f, h, paint)
                canvas.drawLine(w / 2, 0f, w / 2, h, paint)
                canvas.drawLine(0f, h / 2, w, h / 2, paint)
            }
        }
    }

    private fun lines(canvas: Canvas, w: Float, h: Float, f: FloatArray) {
        for (x in f) {
            canvas.drawLine(w * x, 0f, w * x, h, paint)
            canvas.drawLine(0f, h * x, w, h * x, paint)
        }
    }
}

class ShutterView(context: Context) : View(context) {
    var busy: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val sw = r * 0.09f
        ringPaint.strokeWidth = sw
        val outer = r - sw
        canvas.drawCircle(cx, cy, outer, ringPaint)
        val inner = when {
            busy -> outer * 0.62f
            isPressed -> outer * 0.70f
            else -> outer * 0.80f
        }
        fillPaint.color = if (busy) Color.parseColor("#8A8A8A") else Color.WHITE
        canvas.drawCircle(cx, cy, inner, fillPaint)
    }
}

class StatusCircle(context: Context) : View(context) {
    private var state = 0
    private var label = ""
    private var angle = 0f
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(150, 255, 255, 255)
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#EF6C00")
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun setIdle() {
        state = 0
        label = ""
        invalidate()
    }

    fun setBusy(text: String) {
        state = 1
        label = text
        invalidate()
    }

    fun setDone() {
        state = 2
        label = ""
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val sw = r * 0.09f
        val rad = r - sw
        ringPaint.strokeWidth = sw
        arcPaint.strokeWidth = sw * 1.5f
        canvas.drawCircle(cx, cy, rad, ringPaint)
        when (state) {
            1 -> {
                angle = (angle + 8f) % 360f
                canvas.drawArc(
                    RectF(cx - rad, cy - rad, cx + rad, cy + rad),
                    angle, 100f, false, arcPaint
                )
                if (label.isNotEmpty()) {
                    textPaint.textSize = rad * 0.52f
                    textPaint.color = Color.WHITE
                    val ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(label, cx, ty, textPaint)
                }
                postInvalidateOnAnimation()
            }
            2 -> {
                textPaint.textSize = rad * 0.95f
                textPaint.color = Color.parseColor("#66BB6A")
                val ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText("✓", cx, ty, textPaint)
            }
        }
    }
}

class RingScroll(context: Context) : HorizontalScrollView(context) {
    private val dens = context.resources.displayMetrics.density
    private var touching = false
    private var lastIdx = -1
    private val snapper = Runnable { snapNow() }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    private fun content(): LinearLayout? = getChildAt(0) as? LinearLayout

    fun refresh() {
        post {
            scrollTo(0, 0)
            applyEffect()
        }
    }

    fun centerOn(v: View) {
        smoothScrollTo(max(0, v.left + v.width / 2 - width / 2), 0)
    }

    private fun applyEffect(): Int {
        val c = content() ?: return -1
        if (width == 0) return -1
        val center = scrollX + width / 2f
        val half = width / 2f
        var nearest = -1
        var best = Float.MAX_VALUE
        for (i in 0 until c.childCount) {
            val v = c.getChildAt(i)
            val vc = v.left + v.width / 2f
            val dist = abs(vc - center)
            if (dist < best) {
                best = dist
                nearest = i
            }
            val a = (dist / half).coerceIn(0f, 1f)
            val s = 1f - 0.30f * a * a
            v.scaleX = s
            v.scaleY = s
            v.alpha = (1f - 0.9f * a * a).coerceIn(0.1f, 1f)
            v.translationY = a * a * 9f * dens
        }
        return nearest
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val c = content()
        if (c != null && c.childCount > 0 && width > 0) {
            val fw = c.getChildAt(0).width
            val lw = c.getChildAt(c.childCount - 1).width
            val pl = max(0, width / 2 - fw / 2)
            val pr = max(0, width / 2 - lw / 2)
            if (c.paddingLeft != pl || c.paddingRight != pr) {
                post { c.setPadding(pl, 0, pr, 0) }
            }
        }
        lastIdx = applyEffect()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val idx = applyEffect()
        if (idx != lastIdx) {
            lastIdx = idx
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        if (!touching) scheduleSnap()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                removeCallbacks(snapper)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                scheduleSnap()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun scheduleSnap() {
        removeCallbacks(snapper)
        postDelayed(snapper, 100)
    }

    private fun snapNow() {
        if (touching) return
        val c = content() ?: return
        if (c.childCount == 0) return
        val center = scrollX + width / 2f
        var target = scrollX
        var best = Float.MAX_VALUE
        for (i in 0 until c.childCount) {
            val v = c.getChildAt(i)
            val vc = v.left + v.width / 2f
            val d = abs(vc - center)
            if (d < best) {
                best = d
                target = (vc - width / 2f).toInt()
            }
        }
        if (abs(target - scrollX) > 2) smoothScrollTo(max(0, target), 0)
    }
}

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

        // spread depth from textured areas into flat areas
        val dc = FloatArray(n)
        for (i in 0 until n) dc[i] = d[i] * conf[i]
        boxBlur(dc, t, w, h, 8)
        val cs = conf.copyOf()
        boxBlur(cs, t, w, h, 8)
        for (i in 0 until n) {
            d[i] = if (cs[i] > 0.03f) dc[i] / cs[i] else d[i]
        }

        // depth of the subject around the chosen point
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

        // hard cutoff: subject area gets no blur at all
        val m = FloatArray(n)
        val lo = 0.22f
        val hi = 0.85f
        for (i in 0 until n) {
            val x = ((abs(d[i] - ds) - lo) / (hi - lo)).coerceIn(0f, 1f)
            m[i] = x * x * (3f - 2f * x)
        }

        // snap mask edges onto the real edges of the photo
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
        val kCount = 48
        val rots = 8
        val tabX = FloatArray(rots * kCount)
        val tabY = FloatArray(rots * kCount)
        val tabR = FloatArray(kCount)
        for (rot in 0 until rots) {
            for (k in 0 until kCount) {
                val rr = sqrt((k + 0.5f) / kCount)
                val ang = k * 2.39996323f + rot * 0.7853982f / 1.7f
                tabX[rot * kCount + k] = rr * cos(ang)
                tabY[rot * kCount + k] = rr * sin(ang)
                tabR[k] = rr
            }
        }
        val rad = FloatArray(n)
        for (i in 0 until n) rad[i] = m[i] * rMax
        val out = IntArray(n)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val r = rad[i]
                if (r < 1.2f) {
                    out[i] = px[i]
                    continue
                }
                val rot = (x * 7 + y * 13) and 7
                val tb = rot * kCount
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var sw = 0f
                for (k in 0 until kCount) {
                    val sx = (x + tabX[tb + k] * r).toInt().coerceIn(0, w - 1)
                    val sy = (y + tabY[tb + k] * r).toInt().coerceIn(0, h - 1)
                    val si = sy * w + sx
                    val p = px[si]
                    val pr = (p shr 16) and 255
                    val pg = (p shr 8) and 255
                    val pb = p and 255
                    val lum = (pr * 3 + pg * 6 + pb) / 2550f
                    val hl = ((lum - 0.65f) / 0.35f).coerceIn(0f, 1f)
                    var wt = 1f + 14f * hl * hl
                    if (rad[si] < tabR[k] * r * 0.5f) wt *= 0.06f
                    sr += wt * pr
                    sg += wt * pg
                    sb += wt * pb
                    sw += wt
                }
                val rr = (sr / sw).toInt().coerceIn(0, 255)
                val gg = (sg / sw).toInt().coerceIn(0, 255)
                val bb = (sb / sw).toInt().coerceIn(0, 255)
                out[i] = (255 shl 24) or (rr shl 16) or (gg shl 8) or bb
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
        m: FloatArray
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
                val al = (mm * 1.6f).coerceIn(0f, 1f)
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
        if (bokeh == 2) {
            progress("...")
            val d = depthMask(files, sx, sy, edge)
            baseFile = files[d.subject]
            smallPic = d.smalls[d.subject]
            maskArr = d.m
        } else if (bokeh == 1) {
            val sp = decodeMax(files[0].path, SMALL_SIDE)
            smallPic = sp
            maskArr = radialMask(sp.w, sp.h)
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
                    compositeStrip(px, w, rows, ey0, h, blur, small.w, small.h, mask)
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

@OptIn(ExperimentalCamera2Interop::class)
class MainActivity : AppCompatActivity() {

    private class LensOpt(
        val cameraId: String?,
        val zoom: Float,
        val eqMm: Float,
        val label: String
    )

    private lateinit var rootView: FrameLayout
    private lateinit var previewView: PreviewView
    private lateinit var frame: FrameLayout
    private lateinit var grid: GridView
    private lateinit var ring: RingScroll
    private lateinit var bar: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var panelLabel: TextView
    private lateinit var seek: SeekBar
    private lateinit var shutterBtn: ShutterView
    private lateinit var statusCircle: StatusCircle
    private lateinit var bwBtn: Button
    private lateinit var zoomBtn: Button
    private lateinit var resetBtn: Button
    private lateinit var lensBox: LinearLayout
    private val lensBtns = mutableListOf<Button>()
    private lateinit var msgView: TextView
    private lateinit var focusRing: View
    private lateinit var meterMark: View
    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var tapDetector: GestureDetector
    private val uiHandler = Handler(Looper.getMainLooper())
    private var doneRunnable: Runnable? = null
    private var msgRunnable: Runnable? = null
    private var meterRestore: Runnable? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var controlsReady = false
    private var currentSelector: CameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var lensOpts: List<LensOpt> = emptyList()
    private var lensIndex = 0
    private var previewCompat = false

    private val buttons = mutableMapOf<String, Button>()
    private var active: String? = null

    private var hasManual = false
    private var isoMin = 100
    private var isoMax = 100
    private var ssMin = 1000000L
    private var ssMax = 1000000L
    private var hasFocus = false
    private var focusMin = 0f
    private var evSupported = false
    private var evMin = 0
    private var evMax = 0
    private var evStep = 1f
    private var hasAeLock = false

    private var manualIso: Int? = null
    private var manualShutter: Long? = null
    private var manualFocus: Float? = null
    private var aeLock = false
    private var evIndex = 0

    private val ratioNames = listOf("4:3", "3:2", "16:9", "1:1", "CUSTOM")
    private val ratioValues = listOf(3f / 4f, 2f / 3f, 9f / 16f, 1f, 0.75f)
    private var ratioIndex = 0
    private var customRatio = 0.75f

    private val gridNames = listOf("OFF", "3x3", "GOLD", "DIAG")
    private var gridMode = 1

    private var formatList = mutableListOf(ImageCapture.OUTPUT_FORMAT_JPEG)
    private var formatIndex = 0

    private val bracketModes = mutableListOf("OFF")
    private var bracketIndex = 0
    private val bracket1Modes = mutableListOf("OFF")
    private var bracket1Index = 0
    private val bracket2Modes = mutableListOf("OFF")
    private var bracket2Index = 0
    private var combineOn = false
    private var bracketing = false
    private var merging = false
    private var capturing = false

    private var bwOn = false
    private val colorNames = listOf("OFF", "SOFT", "NATURAL")
    private var colorIndex = 0
    private val bokehNames = mutableListOf("OFF", "RADIAL")
    private var bokehIndex = 0
    private var apertureP = 15
    private var edgeP = 60
    private var subjU = 0.5f
    private var subjV = 0.5f

    private val meterNames = mutableListOf("MATRIX")
    private var meterIndex = 0
    private var meterU = 0.5f
    private var meterV = 0.5f
    private var hwMeter = false
    private var meterOffset = 0
    private var meterLoopOn = false

    private var hiRes = false
    private var hiResSupported = false

    private val lookNames = listOf("STD", "NATURAL", "NEUTRAL")
    private var lookIndex = 0
    private var lookSupported = false
    private var edgeModes = IntArray(0)
    private var nrModes = IntArray(0)
    private var toneModes = IntArray(0)
    private val awbList = mutableListOf(CameraMetadata.CONTROL_AWB_MODE_AUTO)
    private var awbIndex = 0
    private val speedNames = mutableListOf("QUAL", "FAST")
    private var speedIndex = 0

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else say("Camera permission is needed", true)
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun currentRatio(): Float =
        if (ratioIndex == 4) customRatio else ratioValues[ratioIndex]

    private fun formatName(f: Int): String = when (f) {
        ImageCapture.OUTPUT_FORMAT_RAW -> "RAW"
        ImageCapture.OUTPUT_FORMAT_RAW_JPEG -> "RAW+JPG"
        else -> "JPEG"
    }

    private fun awbName(m: Int): String = when (m) {
        CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "DAY"
        CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "CLOUD"
        CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "TUNGSTEN"
        CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "FLUOR"
        CameraMetadata.CONTROL_AWB_MODE_SHADE -> "SHADE"
        else -> "AUTO"
    }

    private fun fNumber(p: Int): Float =
        (1.4 * Math.pow(16.0 / 1.4, p / 100.0)).toFloat()

    private fun apertureStrength(): Float {
        val f = fNumber(apertureP)
        val s = (1f / f - 1f / 16f) / (1f / 1.4f - 1f / 16f)
        return s.coerceIn(0f, 1f)
    }

    private fun fmtZoom(r: Float): String {
        val rr = Math.round(r * 10f) / 10f
        return if (abs(rr - Math.round(rr).toFloat()) < 0.05f) "${Math.round(rr)}x"
        else String.format("%.1fx", rr)
    }

    // ---------- look and feel helpers ----------

    private fun bg(color: String, round: Boolean, radiusDp: Int = 20): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(color))
            if (round) shape = GradientDrawable.OVAL
            else cornerRadius = dp(radiusDp).toFloat()
        }

    private fun pillButton(text: String): Button = Button(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Color.WHITE)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(16), 0, dp(16), 0)
        background = bg("#444444", false)
        stateListAnimator = null
    }

    private fun roundButton(text: String, textSp: Float, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = textSp
            setAllCaps(false)
            setTextColor(Color.WHITE)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, 0, 0, 0)
            background = bg("#444444", true)
            stateListAnimator = null
            setOnClickListener { onClick() }
        }

    private fun positionMsg() {
        val rootH = rootView.height
        if (rootH == 0) return
        msgView.measure(
            View.MeasureSpec.makeMeasureSpec(
                resources.displayMetrics.widthPixels - dp(24), View.MeasureSpec.AT_MOST
            ),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = msgView.measuredHeight
        val fh = frame.layoutParams?.height ?: 0
        val desired = dp(56) + fh + dp(6)
        val limit = rootH - dp(176) - h
        val top = if (desired <= limit) desired else max(dp(60), limit)
        msgView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = top
        }
    }

    private fun say(text: String, slow: Boolean = false) {
        if (!::msgView.isInitialized || !::rootView.isInitialized) return
        msgRunnable?.let { uiHandler.removeCallbacks(it) }
        msgView.animate().cancel()
        msgView.text = text
        positionMsg()
        msgView.alpha = 0f
        msgView.visibility = View.VISIBLE
        msgView.animate().alpha(1f).setDuration(150).start()
        val r = Runnable {
            msgView.animate().alpha(0f).setDuration(250)
                .withEndAction { msgView.visibility = View.GONE }
                .start()
        }
        msgRunnable = r
        uiHandler.postDelayed(r, if (slow) 3800L else 2200L)
    }

    // ---------- progress circle ----------

    private fun showBusy(label: String = "") {
        doneRunnable?.let { uiHandler.removeCallbacks(it) }
        statusCircle.setBusy(label)
        shutterBtn.isEnabled = false
        shutterBtn.busy = true
    }

    private fun hideBusy() {
        doneRunnable?.let { uiHandler.removeCallbacks(it) }
        statusCircle.setIdle()
        shutterBtn.isEnabled = true
        shutterBtn.busy = false
    }

    private fun finishOk() {
        doneRunnable?.let { uiHandler.removeCallbacks(it) }
        statusCircle.setDone()
        shutterBtn.isEnabled = true
        shutterBtn.busy = false
        val r = Runnable { statusCircle.setIdle() }
        doneRunnable = r
        uiHandler.postDelayed(r, 1600L)
    }

    private fun finishFail(msg: String) {
        hideBusy()
        say(msg, true)
    }

    // ---------- preview view ----------

    private fun makePreviewView(compat: Boolean): PreviewView {
        val pv = PreviewView(this)
        pv.scaleType = PreviewView.ScaleType.FILL_CENTER
        pv.implementationMode =
            if (compat) PreviewView.ImplementationMode.COMPATIBLE
            else PreviewView.ImplementationMode.PERFORMANCE
        pv.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            tapDetector.onTouchEvent(event)
            true
        }
        return pv
    }

    private fun swapPreview(compat: Boolean) {
        val old = previewView
        val nv = makePreviewView(compat)
        frame.addView(nv, 0)
        frame.removeView(old)
        previewView = nv
        previewCompat = compat
        preview?.setSurfaceProvider(nv.surfaceProvider)
        applyBwPreview()
    }

    private fun syncPreviewMode() {
        if (!::previewView.isInitialized || !::frame.isInitialized) return
        if (previewCompat != bwOn) swapPreview(bwOn) else applyBwPreview()
    }

    private fun applyBwPreview() {
        if (!::previewView.isInitialized) return
        if (bwOn && previewCompat) {
            val cm = ColorMatrix()
            cm.setSaturation(0f)
            val p = Paint()
            p.colorFilter = ColorMatrixColorFilter(cm)
            previewView.setLayerType(View.LAYER_TYPE_HARDWARE, p)
        } else {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        rootView = root
        root.setBackgroundColor(Color.BLACK)

        frame = FrameLayout(this)
        previewView = makePreviewView(false)
        grid = GridView(this)
        focusRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.WHITE)
            }
            visibility = View.GONE
        }
        meterMark = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.parseColor("#FFD54F"))
            }
            visibility = View.GONE
        }
        frame.addView(previewView)
        frame.addView(grid)
        frame.addView(meterMark, FrameLayout.LayoutParams(10, 10))
        frame.addView(focusRing, FrameLayout.LayoutParams(dp(64), dp(64)))
        root.addView(frame, FrameLayout.LayoutParams(10, 10))
        updateFrame()

        shutterBtn = ShutterView(this).apply {
            setOnClickListener { takePhoto() }
        }
        root.addView(
            shutterBtn,
            FrameLayout.LayoutParams(dp(72), dp(72)).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(34)
            }
        )

        statusCircle = StatusCircle(this)
        root.addView(
            statusCircle,
            FrameLayout.LayoutParams(dp(54), dp(54)).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                bottomMargin = dp(43)
                marginStart = dp(24)
            }
        )

        bwBtn = roundButton("B&W", 11f) { toggleBw() }
        zoomBtn = roundButton("1x", 13f) { toggleZoom() }
        resetBtn = roundButton("RESET", 10f) { resetAll(true) }
        resetBtn.background = bg("#C62828", true)
        lensBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        val leftBox = LinearLayout(this).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            addView(bwBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val midBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(zoomBtn, LinearLayout.LayoutParams(dp(52), dp(52)))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(leftBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(midBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(lensBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        root.addView(
            row,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
                gravity = Gravity.BOTTOM
                bottomMargin = dp(122)
            }
        )
        root.addView(
            resetBtn,
            FrameLayout.LayoutParams(dp(54), dp(54)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = dp(43)
                marginEnd = dp(24)
            }
        )

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ring = RingScroll(this).apply {
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            addView(
                bar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        root.addView(
            ring,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(56)).apply {
                gravity = Gravity.TOP
            }
        )
        val notch = View(this).apply {
            background = bg("#FFFFFF", false, 2)
        }
        root.addView(
            notch,
            FrameLayout.LayoutParams(dp(26), dp(3)).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(52)
            }
        )

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setPadding(dp(16), dp(8), dp(16), dp(8))
            visibility = View.GONE
        }
        panelLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        seek = SeekBar(this)
        panel.addView(panelLabel)
        panel.addView(seek)
        root.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(56)
            }
        )

        msgView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            maxWidth = resources.displayMetrics.widthPixels - dp(40)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = bg("#E6202020", false, 18)
            visibility = View.GONE
        }
        root.addView(
            msgView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(500)
            }
        )
        setContentView(root)

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val name = active ?: return
                panelLabel.text = labelFor(name, p)
                if (!fromUser) return
                when (name) {
                    "ISO" -> {
                        manualIso = isoAt(p)
                        if (manualShutter == null) manualShutter = defShutter()
                        applyOptions()
                    }
                    "SHUTTER" -> {
                        manualShutter = ssAt(p)
                        if (manualIso == null) manualIso = defIso()
                        applyOptions()
                    }
                    "EV" -> {
                        evIndex = evMin + p
                        applyEv()
                    }
                    "FOCUS" -> {
                        manualFocus = focusMin * p / 100f
                        applyOptions()
                    }
                    "RATIO" -> {
                        customRatio = 0.4f + p / 100f * 1.2f
                    }
                    "APERT" -> {
                        apertureP = p
                    }
                    "EDGE" -> {
                        edgeP = p
                    }
                }
                refreshButtons()
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}

            override fun onStopTrackingTouch(s: SeekBar?) {
                if (active == "RATIO") {
                    updateFrame()
                    bindCamera()
                }
            }
        })

        scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return true
                    val zoom = cam.cameraInfo.zoomState.value ?: return true
                    val maxZoom = minOf(zoom.maxZoomRatio, 10f)
                    val newRatio = (zoom.zoomRatio * detector.scaleFactor)
                        .coerceIn(zoom.minZoomRatio, maxZoom)
                    cam.cameraControl.setZoomRatio(newRatio)
                    zoomBtn.text = fmtZoom(newRatio)
                    return true
                }
            })
        tapDetector = GestureDetector(this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    if (!scaleDetector.isInProgress) onTapPreview(e.x, e.y)
                    return true
                }
            })

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera()
        else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    override fun onPause() {
        super.onPause()
        stopMeterLoop()
    }

    override fun onResume() {
        super.onResume()
        if (!hwMeter && meterIndex != 0 && meterNames.size > 1) startMeterLoop()
    }

    // ---------- tap, focus and metering ----------

    private fun onTapPreview(x: Float, y: Float) {
        val vw = previewView.width.toFloat()
        val vh = previewView.height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        subjU = (x / vw).coerceIn(0f, 1f)
        subjV = (y / vh).coerceIn(0f, 1f)
        showFocusRing(x, y)
        val mode = meterNames.getOrNull(meterIndex) ?: "MATRIX"
        if (mode == "SPOT") {
            meterU = subjU
            meterV = subjV
            updateMeterMark()
        }
        tapFocusMeter(mode)
        if (bokehNames.getOrNull(bokehIndex) == "DEPTH") {
            say("Subject set. Hold still and press CLICK")
        }
    }

    private fun mPoint(u: Float, v: Float, size: Float): MeteringPoint {
        val vw = previewView.width.toFloat()
        val vh = previewView.height.toFloat()
        return if (vw > 0f && vh > 0f) {
            previewView.meteringPointFactory.createPoint(u * vw, v * vh, size)
        } else {
            SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(u, v, size)
        }
    }

    private fun tapFocusMeter(mode: String) {
        val cam = camera ?: return
        val wantAf = manualFocus == null
        val effMode = if (hwMeter) mode else "MATRIX"
        meterRestore?.let { uiHandler.removeCallbacks(it) }
        try {
            val af = mPoint(subjU, subjV, 0.15f)
            val builder: FocusMeteringAction.Builder? = when (effMode) {
                "CENTER", "SPOT" -> {
                    val ae = if (effMode == "CENTER") mPoint(0.5f, 0.5f, 0.6f)
                    else mPoint(meterU, meterV, 0.05f)
                    if (wantAf) {
                        FocusMeteringAction.Builder(af, FocusMeteringAction.FLAG_AF)
                            .addPoint(ae, FocusMeteringAction.FLAG_AE)
                    } else {
                        FocusMeteringAction.Builder(ae, FocusMeteringAction.FLAG_AE)
                            .disableAutoCancel()
                    }
                }
                else -> {
                    if (wantAf) FocusMeteringAction.Builder(af, FocusMeteringAction.FLAG_AF)
                    else null
                }
            }
            if (builder != null) {
                cam.cameraControl.startFocusAndMetering(builder.build())
            }
            if (wantAf && effMode != "MATRIX") {
                val r = Runnable { applyHwMeter() }
                meterRestore = r
                uiHandler.postDelayed(r, 5400L)
            }
        } catch (e: Exception) {
        }
    }

    private fun applyHwMeter() {
        if (!hwMeter) return
        val cam = camera ?: return
        val mode = meterNames.getOrNull(meterIndex) ?: "MATRIX"
        try {
            when (mode) {
                "CENTER" -> cam.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(
                        mPoint(0.5f, 0.5f, 0.6f), FocusMeteringAction.FLAG_AE
                    ).disableAutoCancel().build()
                )
                "SPOT" -> cam.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(
                        mPoint(meterU, meterV, 0.05f), FocusMeteringAction.FLAG_AE
                    ).disableAutoCancel().build()
                )
                else -> cam.cameraControl.cancelFocusAndMetering()
            }
        } catch (e: Exception) {
        }
    }

    private fun updateMeter() {
        meterOffset = 0
        applyEv()
        applyHwMeter()
        updateMeterMark()
    }

    private fun applyEv() {
        val cam = camera ?: return
        if (!evSupported) return
        val idx = (evIndex + meterOffset).coerceIn(evMin, evMax)
        try {
            cam.cameraControl.setExposureCompensationIndex(idx)
        } catch (e: Exception) {
        }
    }

    private val meterTick = object : Runnable {
        override fun run() {
            if (!meterLoopOn) return
            try {
                doSoftMeter()
            } catch (e: Exception) {
            }
            if (meterLoopOn) uiHandler.postDelayed(this, 600L)
        }
    }

    private fun startMeterLoop() {
        if (meterLoopOn) return
        meterLoopOn = true
        uiHandler.postDelayed(meterTick, 600L)
    }

    private fun stopMeterLoop() {
        meterLoopOn = false
        uiHandler.removeCallbacks(meterTick)
    }

    private fun lumaOf(p: Int): Float =
        ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f

    private fun regionLuma(bmp: Bitmap, mode: String): Float {
        val bw = bmp.width
        val bh = bmp.height
        if (bw < 8 || bh < 8) return -1f
        var sum = 0.0
        var wsum = 0.0
        if (mode == "CENTER") {
            val n = 24
            for (j in 0 until n) {
                for (i in 0 until n) {
                    val u = (i + 0.5f) / n
                    val v = (j + 0.5f) / n
                    val dx = u - 0.5f
                    val dy = v - 0.5f
                    val wgt = Math.exp(-((dx * dx + dy * dy) / 0.08).toDouble())
                    val p = bmp.getPixel((u * (bw - 1)).toInt(), (v * (bh - 1)).toInt())
                    sum += wgt * lumaOf(p)
                    wsum += wgt
                }
            }
        } else {
            val half = 0.035f * min(bw, bh)
            val cx = meterU * (bw - 1)
            val cy = meterV * (bh - 1)
            for (j in 0 until 7) {
                for (i in 0 until 7) {
                    val x = (cx + (i - 3) * half / 3f).toInt().coerceIn(0, bw - 1)
                    val y = (cy + (j - 3) * half / 3f).toInt().coerceIn(0, bh - 1)
                    sum += lumaOf(bmp.getPixel(x, y))
                    wsum += 1.0
                }
            }
        }
        return if (wsum > 0.0) (sum / wsum).toFloat() else -1f
    }

    private fun doSoftMeter() {
        val mode = meterNames.getOrNull(meterIndex) ?: return
        if (mode == "MATRIX" || hwMeter) return
        if (!evSupported || manualIso != null || aeLock) return
        if (bracketing || capturing || merging) return
        val pv = previewView
        if (pv.width == 0 || pv.height == 0) return
        val bmp = pv.bitmap ?: return
        val lum = regionLuma(bmp, mode)
        bmp.recycle()
        if (lum < 0f) return
        val userStops = evIndex * evStep
        val target = (118.0 * Math.pow(2.0, (userStops / 2.2f).toDouble()))
            .toFloat().coerceIn(30f, 225f)
        val errStops = (2.2 * Math.log((target / max(lum, 1f)).toDouble()) / Math.log(2.0)).toFloat()
        if (abs(errStops) < 0.12f) return
        val step = errStops * 0.6f / evStep
        var delta = Math.round(step).coerceIn(-3, 3)
        if (delta == 0 && abs(errStops) > 0.2f) delta = if (errStops > 0f) 1 else -1
        if (delta == 0) return
        val newOff = (meterOffset + delta).coerceIn(evMin - evIndex, evMax - evIndex)
        if (newOff == meterOffset) return
        meterOffset = newOff
        applyEv()
    }

    private fun updateMeterMark() {
        val mode = meterNames.getOrNull(meterIndex) ?: "MATRIX"
        if (mode == "MATRIX") {
            meterMark.visibility = View.GONE
            return
        }
        frame.post {
            val vw = previewView.width
            val vh = previewView.height
            if (vw > 0 && vh > 0) {
                val w = if (mode == "CENTER") (vw * 0.6f).toInt() else dp(30)
                val h = if (mode == "CENTER") (vh * 0.6f).toInt() else dp(30)
                val cx = if (mode == "CENTER") vw / 2f else meterU * vw
                val cy = if (mode == "CENTER") vh / 2f else meterV * vh
                meterMark.layoutParams = FrameLayout.LayoutParams(w, h).apply {
                    leftMargin = (cx - w / 2f).toInt()
                    topMargin = (cy - h / 2f).toInt()
                }
                meterMark.alpha = 0.85f
                meterMark.visibility = View.VISIBLE
            }
        }
    }

    private fun showFocusRing(x: Float, y: Float) {
        val s = dp(64)
        focusRing.layoutParams = FrameLayout.LayoutParams(s, s).apply {
            leftMargin = (x - s / 2f).toInt()
            topMargin = (y - s / 2f).toInt()
        }
        focusRing.animate().cancel()
        focusRing.alpha = 1f
        focusRing.visibility = View.VISIBLE
        focusRing.animate().alpha(0f).setStartDelay(900).setDuration(500)
            .withEndAction { focusRing.visibility = View.GONE }
            .start()
    }

    private fun updateFrame() {
        val screenW = resources.displayMetrics.widthPixels
        val maxH = resources.displayMetrics.heightPixels - dp(56) - dp(176)
        val r = currentRatio()
        val w = minOf(screenW, (maxH * r).toInt())
        val h = (w / r).toInt()
        frame.layoutParams = FrameLayout.LayoutParams(w, h).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dp(56)
        }
    }

    // ---------- lenses ----------

    private fun idOf(info: CameraInfo): String? = try {
        Camera2CameraInfo.from(info).cameraId
    } catch (e: Exception) {
        null
    }

    private fun isBack(info: CameraInfo): Boolean = try {
        Camera2CameraInfo.from(info).getCameraCharacteristic(
            CameraCharacteristics.LENS_FACING
        ) == CameraCharacteristics.LENS_FACING_BACK
    } catch (e: Exception) {
        false
    }

    private fun eqMmOf(info: CameraInfo): Float = try {
        val c2 = Camera2CameraInfo.from(info)
        val f = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val s = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (f == null || f.isEmpty() || s == null) 0f
        else {
            val diag = sqrt(s.width * s.width + s.height * s.height)
            if (diag <= 0f) 0f else f[0] * 43.27f / diag
        }
    } catch (e: Exception) {
        0f
    }

    private fun selectorFor(o: LensOpt): CameraSelector {
        val id = o.cameraId ?: return CameraSelector.DEFAULT_BACK_CAMERA
        return CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_BACK)
            .addCameraFilter(CameraFilter { infos -> infos.filter { idOf(it) == id } })
            .build()
    }

    private fun scanLenses(provider: ProcessCameraProvider) {
        val list = ArrayList<LensOpt>()
        var startIndex = 0
        try {
            val defInfo = provider.getCameraInfo(CameraSelector.DEFAULT_BACK_CAMERA)
            val defId = idOf(defInfo)
            val defEq = eqMmOf(defInfo)
            val cand = ArrayList<Pair<String?, Float>>()
            cand.add(Pair(defId, defEq))
            if (defEq > 0f) {
                for (info in provider.availableCameraInfos) {
                    if (!isBack(info)) continue
                    val id = idOf(info) ?: continue
                    if (id == defId) continue
                    val eq = eqMmOf(info)
                    if (eq <= 0f) continue
                    if (cand.any { it.second > 0f && abs(it.second - eq) / eq < 0.05f }) continue
                    cand.add(Pair(id, eq))
                }
            }
            for (c in cand) {
                val ratio = if (defEq > 0f && c.second > 0f) c.second / defEq else 1f
                list.add(LensOpt(c.first, 1f, c.second, fmtZoom(ratio)))
            }
            val minZ = defInfo.zoomState.value?.minZoomRatio ?: 1f
            if (defEq > 0f && minZ < 0.95f && cand.none { it.second < defEq * 0.9f }) {
                list.add(LensOpt(defId, minZ, defEq * minZ, fmtZoom(minZ)))
            }
            list.sortBy { it.eqMm }
            startIndex = list.indexOfFirst { it.cameraId == defId && it.zoom == 1f }
            if (startIndex < 0) startIndex = 0
        } catch (e: Exception) {
            list.clear()
            list.add(LensOpt(null, 1f, 0f, "1x"))
        }
        if (list.isEmpty()) list.add(LensOpt(null, 1f, 0f, "1x"))
        lensOpts = list
        lensIndex = startIndex
        currentSelector = selectorFor(list[startIndex])
    }

    private fun refreshFormats(provider: ProcessCameraProvider) {
        val formats = mutableListOf(ImageCapture.OUTPUT_FORMAT_JPEG)
        try {
            val caps = ImageCapture.getImageCaptureCapabilities(
                provider.getCameraInfo(currentSelector)
            )
            val supported = caps.supportedOutputFormats
            if (supported.contains(ImageCapture.OUTPUT_FORMAT_RAW)) {
                formats.add(ImageCapture.OUTPUT_FORMAT_RAW)
            }
            if (supported.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)) {
                formats.add(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
            }
        } catch (e: Exception) {
        }
        val old = formatList.getOrNull(formatIndex)
        formatList = formats
        val idx = if (old != null) formats.indexOf(old) else 0
        formatIndex = if (idx < 0) 0 else idx
    }

    private fun switchLens(i: Int) {
        if (bracketing || merging || capturing) return
        if (i == lensIndex || i !in lensOpts.indices) return
        val provider = cameraProvider ?: return
        val o = lensOpts[i]
        lensIndex = i
        currentSelector = selectorFor(o)
        resetState()
        refreshFormats(provider)
        buildPreview()
        buildImageCapture()
        controlsReady = false
        bindCamera()
        try {
            camera?.cameraControl?.setZoomRatio(o.zoom)
        } catch (e: Exception) {
        }
        updateBottomRow()
        refreshButtons()
        val mm = if (o.eqMm > 0f) "  (~${o.eqMm.toInt()}mm equivalent)" else ""
        say("Lens ${o.label}$mm")
    }

    // ---------- bottom row: B&W, zoom, reset ----------

    private fun toggleBw() {
        bwOn = !bwOn
        syncPreviewMode()
        refreshButtons()
        say(
            if (bwOn) "B&W ON: JPEG photos are saved in black and white. DNG stays in color."
            else "B&W OFF",
            true
        )
    }

    private fun toggleZoom() {
        val cam = camera ?: return
        val z = cam.cameraInfo.zoomState.value ?: return
        val cur = z.zoomRatio
        val target = (if (cur < 1.5f) 2f else 1f)
            .coerceIn(z.minZoomRatio, min(z.maxZoomRatio, 10f))
        cam.cameraControl.setZoomRatio(target)
        zoomBtn.text = fmtZoom(target)
        val eq = lensOpts.getOrNull(lensIndex)?.eqMm ?: 0f
        val mm = if (eq > 0f) "  (~${(eq * target).toInt()}mm, 35mm equivalent)" else ""
        say("Zoom ${fmtZoom(target)}$mm")
    }

    private fun updateBottomRow() {
        val cam = camera ?: return
        val z = cam.cameraInfo.zoomState.value
        zoomBtn.visibility =
            if (z != null && z.maxZoomRatio >= 2f) View.VISIBLE else View.GONE
        zoomBtn.text = fmtZoom(z?.zoomRatio ?: 1f)

        lensBox.removeAllViews()
        lensBtns.clear()
        if (lensOpts.size > 1) {
            lensBox.visibility = View.VISIBLE
            for ((i, o) in lensOpts.withIndex()) {
                val b = roundButton(o.label, 11f) { switchLens(i) }
                lensBox.addView(
                    b,
                    LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                        setMargins(dp(3), 0, dp(3), 0)
                    }
                )
                lensBtns.add(b)
            }
        } else {
            lensBox.visibility = View.GONE
        }
    }

    private fun resetState() {
        manualIso = null
        manualShutter = null
        manualFocus = null
        aeLock = false
        evIndex = 0
        lookIndex = 0
        awbIndex = 0
        colorIndex = 0
        bokehIndex = 0
        bracketIndex = 0
        bracket1Index = 0
        bracket2Index = 0
        combineOn = false
        bwOn = false
        apertureP = 15
        edgeP = 60
        subjU = 0.5f
        subjV = 0.5f
        meterIndex = 0
        meterOffset = 0
        meterU = 0.5f
        meterV = 0.5f
        speedIndex = 0
        active = null
        panel.visibility = View.GONE
        stopMeterLoop()
        syncPreviewMode()
        updateMeterMark()
    }

    private fun resetAll(resetZoom: Boolean) {
        if (bracketing || merging || capturing) return
        val speedWas = speedIndex
        resetState()
        speedIndex = speedWas
        applyOptions()
        updateMeter()
        if (resetZoom) {
            try {
                val base = lensOpts.getOrNull(lensIndex)?.zoom ?: 1f
                camera?.cameraControl?.setZoomRatio(base)
                zoomBtn.text = fmtZoom(base)
            } catch (e: Exception) {
            }
        }
        refreshButtons()
        say("Reset: all manual settings are back to auto")
    }

    // ---------- camera ----------

    private fun pickFpsRange(provider: ProcessCameraProvider): Range<Int>? = try {
        val info = Camera2CameraInfo.from(provider.getCameraInfo(currentSelector))
        val ranges = info.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
        )
        var best: Range<Int>? = null
        if (ranges != null) {
            for (r in ranges) {
                if (r.upper < 30) continue
                val cur = best
                if (cur == null ||
                    abs(r.lower - 24) < abs(cur.lower - 24) ||
                    (abs(r.lower - 24) == abs(cur.lower - 24) && r.upper > cur.upper)
                ) {
                    best = r
                }
            }
        }
        best
    } catch (e: Exception) {
        null
    }

    private fun buildPreview() {
        val provider = cameraProvider ?: return
        val b = Preview.Builder().setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build()
        )
        val fps = pickFpsRange(provider)
        if (fps != null) {
            try {
                Camera2Interop.Extender(b)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
            } catch (e: Exception) {
            }
        }
        preview = b.build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider
            scanLenses(provider)
            formatIndex = 0
            refreshFormats(provider)
            buildPreview()
            buildImageCapture()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun buildImageCapture() {
        val format = formatList[formatIndex]
        val builder = ImageCapture.Builder().setOutputFormat(format)
        if (format == ImageCapture.OUTPUT_FORMAT_JPEG) {
            val sel = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
            if (hiRes) {
                sel.setAllowedResolutionMode(
                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                )
            }
            val mode = when (speedNames[speedIndex]) {
                "FAST" -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                "ZSL" -> ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
                else -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            }
            builder.setResolutionSelector(sel.build())
                .setCaptureMode(mode)
                .setJpegQuality(100)
        }
        imageCapture = builder.build()
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        val p = preview ?: return
        val ic = imageCapture ?: return
        val r = currentRatio()
        val viewPort = ViewPort.Builder(
            Rational((r * 1000).toInt(), 1000),
            previewView.display?.rotation ?: Surface.ROTATION_0
        ).setScaleType(ViewPort.FILL_CENTER).build()
        val group = UseCaseGroup.Builder()
            .setViewPort(viewPort)
            .addUseCase(p)
            .addUseCase(ic)
            .build()
        try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(this, currentSelector, group)
        } catch (e: Exception) {
            if (hiRes) {
                hiRes = false
                buildImageCapture()
                say("HI-RES is not supported with this setup", true)
                refreshButtons()
                bindCamera()
            } else {
                say("Camera error: ${e.message}", true)
            }
            return
        }
        if (!controlsReady) {
            controlsReady = true
            setupControls()
        } else {
            applyOptions()
            updateMeter()
        }
    }

    // ---------- manual controls ----------

    private fun setupControls() {
        val cam = camera ?: return
        bar.removeAllViews()
        buttons.clear()

        hasManual = false
        hasFocus = false
        focusMin = 0f
        evSupported = false
        hasAeLock = false
        lookSupported = false
        hiResSupported = false
        edgeModes = IntArray(0)
        nrModes = IntArray(0)
        toneModes = IntArray(0)

        try {
            val info = Camera2CameraInfo.from(cam.cameraInfo)
            val caps = info.getCameraCharacteristic(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
            )
            val manual = caps?.contains(
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
            ) == true
            val isoR = info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
            )
            val ssR = info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
            )
            if (manual && isoR != null && ssR != null) {
                isoMin = isoR.lower
                isoMax = isoR.upper
                ssMin = ssR.lower
                ssMax = minOf(ssR.upper, 1_000_000_000L)
                hasManual = true
            }
            val minFocus = info.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
            ) ?: 0f
            focusMin = minFocus
            hasFocus = minFocus > 0f
            hasAeLock = info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE
            ) == true

            edgeModes = info.getCameraCharacteristic(
                CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES
            ) ?: IntArray(0)
            nrModes = info.getCameraCharacteristic(
                CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES
            ) ?: IntArray(0)
            toneModes = info.getCameraCharacteristic(
                CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
            ) ?: IntArray(0)
            lookSupported = toneModes.contains(CameraMetadata.TONEMAP_MODE_PRESET_CURVE) ||
                edgeModes.size > 1 || nrModes.size > 1

            val awbAvail = info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES
            ) ?: IntArray(0)
            awbList.clear()
            awbList.add(CameraMetadata.CONTROL_AWB_MODE_AUTO)
            val presets = listOf(
                CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
                CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
                CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT,
                CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT,
                CameraMetadata.CONTROL_AWB_MODE_SHADE
            )
            for (m in presets) {
                if (awbAvail.contains(m)) awbList.add(m)
            }

            val map = info.getCameraCharacteristic(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
            )
            val hi = map?.getHighResolutionOutputSizes(ImageFormat.JPEG)
            var hiOk = hi != null && hi.isNotEmpty()
            if (!hiOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                hiOk = info.getCameraCharacteristic(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION
                ) != null
            }
            hiResSupported = hiOk
        } catch (e: Exception) {
        }

        speedNames.clear()
        speedNames.add("QUAL")
        speedNames.add("FAST")
        try {
            if (cam.cameraInfo.isZslSupported) speedNames.add("ZSL")
        } catch (e: Exception) {
        }
        if (speedIndex >= speedNames.size) speedIndex = 0

        val ev = cam.cameraInfo.exposureState
        if (ev.isExposureCompensationSupported) {
            evSupported = true
            evMin = ev.exposureCompensationRange.lower
            evMax = ev.exposureCompensationRange.upper
            evStep = ev.exposureCompensationStep.toFloat()
        }

        hwMeter = false
        try {
            val probe = FocusMeteringAction.Builder(
                SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f, 0.3f),
                FocusMeteringAction.FLAG_AE
            ).build()
            if (cam.cameraInfo.isFocusMeteringSupported(probe)) hwMeter = true
        } catch (e: Exception) {
        }
        meterNames.clear()
        meterNames.add("MATRIX")
        if (hwMeter || evSupported) {
            meterNames.add("CENTER")
            meterNames.add("SPOT")
        }

        bracketModes.clear()
        bracketModes.add("OFF")
        if (evSupported || hasManual) {
            bracketModes.add("EXP 3")
            bracketModes.add("EXP 5")
        }
        if (hasFocus) {
            bracketModes.add("FOC 3")
            bracketModes.add("FOC 5")
        }

        bracket1Modes.clear()
        bracket1Modes.add("OFF")
        if ((evSupported || hasManual) && hasFocus) {
            bracket1Modes.add("E3F3")
            bracket1Modes.add("E3F5")
            bracket1Modes.add("E5F3")
            bracket1Modes.add("E5F5")
        }

        bracket2Modes.clear()
        bracket2Modes.add("OFF")
        if (hasFocus) {
            bracket2Modes.add("STK3")
            bracket2Modes.add("STK5")
        }
        if (evSupported || hasManual) {
            bracket2Modes.add("HDR3")
            bracket2Modes.add("HDR5")
        }

        bokehNames.clear()
        bokehNames.add("OFF")
        bokehNames.add("RADIAL")
        if (hasFocus) bokehNames.add("DEPTH")

        if (bracketIndex >= bracketModes.size) bracketIndex = 0
        if (bracket1Index >= bracket1Modes.size) bracket1Index = 0
        if (bracket2Index >= bracket2Modes.size) bracket2Index = 0
        if (bokehIndex >= bokehNames.size) bokehIndex = 0
        if (awbIndex >= awbList.size) awbIndex = 0
        if (meterIndex >= meterNames.size) meterIndex = 0

        if (hasManual) {
            addButton("ISO") { select("ISO") }
            addButton("SHUTTER") { select("SHUTTER") }
        }
        if (hasFocus) addButton("FOCUS") { select("FOCUS") }
        if (evSupported) addButton("EV") { select("EV") }
        if (hasAeLock) addButton("AE") {
            if (manualIso != null) {
                say("Tap RESET first. Manual ISO/SHUTTER overrides AE.")
            } else {
                aeLock = !aeLock
                applyOptions()
                refreshButtons()
                say(
                    if (aeLock) "AE-L: exposure locked (still subject)"
                    else "AE-C: exposure follows the scene (moving subject)"
                )
            }
        }
        if (meterNames.size > 1) addButton("METER") {
            meterIndex = (meterIndex + 1) % meterNames.size
            updateMeter()
            if (!hwMeter) {
                if (meterIndex != 0) startMeterLoop() else stopMeterLoop()
            }
            refreshButtons()
            val how = if (hwMeter) "" else " (software metering)"
            val base = when (meterNames[meterIndex]) {
                "CENTER" -> "CENTER: exposure is weighted to the middle of the frame$how"
                "SPOT" -> "SPOT: exposure is read from one small spot$how. Tap the preview to move it"
                else -> "MATRIX: the phone meters the whole frame (default)"
            }
            val extra = if (manualIso != null && meterIndex != 0)
                "\nManual ISO/SHUTTER is on, so metering has no effect until you tap RESET"
            else ""
            say(base + extra, true)
        }
        if (lookSupported) addButton("LOOK") {
            lookIndex = (lookIndex + 1) % lookNames.size
            applyOptions()
            refreshButtons()
            say(
                when (lookIndex) {
                    1 -> "NATURAL: effects off, sRGB tone curve, mild sharpening"
                    2 -> "NEUTRAL: like NATURAL, with sharpening off if supported"
                    else -> "STD: phone default processing"
                }
            )
        }
        if (awbList.size > 1) addButton("WB") {
            awbIndex = (awbIndex + 1) % awbList.size
            applyOptions()
            refreshButtons()
        }
        addButton("CAP") {
            speedIndex = (speedIndex + 1) % speedNames.size
            buildImageCapture()
            bindCamera()
            refreshButtons()
            say(
                when (speedNames[speedIndex]) {
                    "FAST" -> "FAST: quicker capture, lighter processing (JPEG)"
                    "ZSL" -> "ZSL: saves the frame you see in the preview (JPEG)"
                    else -> "QUAL: slower capture, maximum quality (JPEG)"
                },
                true
            )
        }
        if (hiResSupported) addButton("HI-RES") {
            hiRes = !hiRes
            buildImageCapture()
            bindCamera()
            refreshButtons()
            uiHandler.postDelayed({
                val s = imageCapture?.resolutionInfo?.resolution
                val txt = if (s != null) {
                    val mp = String.format("%.1f", s.width * s.height / 1_000_000f)
                    "${s.width}x${s.height} (~$mp MP)"
                } else "unknown size"
                say("HI-RES ${if (hiRes) "ON" else "OFF"}: photo size $txt", true)
            }, 700L)
        }
        addButton("COLOR") {
            colorIndex = (colorIndex + 1) % colorNames.size
            refreshButtons()
            say(
                when (colorIndex) {
                    1 -> "COLOR SOFT: lower saturation, reds pulled back, mild sharpening (JPEG)"
                    2 -> "COLOR NATURAL: stronger toning down of colors and reds (JPEG)"
                    else -> "COLOR OFF: photo saved exactly as the phone made it"
                },
                true
            )
        }
        addButton("BOKEH") {
            bokehIndex = (bokehIndex + 1) % bokehNames.size
            refreshButtons()
            say(
                when (bokehNames[bokehIndex]) {
                    "RADIAL" -> "RADIAL: sharp center, blurred edges with disc bokeh. Set blur with APERT (JPEG)"
                    "DEPTH" -> "DEPTH: tap your subject on the preview, hold still, then press CLICK (JPEG)"
                    else -> "BOKEH OFF"
                },
                true
            )
        }
        addButton("APERT") { select("APERT") }
        if (hasFocus) addButton("EDGE") { select("EDGE") }
        addButton("RATIO") {
            ratioIndex = (ratioIndex + 1) % ratioNames.size
            if (active == "RATIO") {
                active = null
                panel.visibility = View.GONE
            }
            updateFrame()
            bindCamera()
            if (ratioIndex == 4) select("RATIO")
            refreshButtons()
        }
        addButton("GRID") {
            gridMode = (gridMode + 1) % gridNames.size
            grid.mode = gridMode
            grid.invalidate()
            refreshButtons()
        }
        if (formatList.size > 1) addButton("FORMAT") {
            formatIndex = (formatIndex + 1) % formatList.size
            buildImageCapture()
            bindCamera()
            refreshButtons()
            val f = formatList[formatIndex]
            if (f != ImageCapture.OUTPUT_FORMAT_JPEG) {
                say("${formatName(f)}: DNG saves the full sensor, ratio crop does not apply to it", true)
            }
        }
        if (bracketModes.size > 1) addButton("BKT") {
            bracketIndex = (bracketIndex + 1) % bracketModes.size
            if (bracketIndex != 0) {
                bracket1Index = 0
                bracket2Index = 0
            }
            refreshButtons()
            say(
                when (bracketModes[bracketIndex]) {
                    "EXP 3" -> "Exposure bracket: 3 shots (-1, 0, +1 EV)"
                    "EXP 5" -> "Exposure bracket: 5 shots (-2 to +2 EV)"
                    "FOC 3" -> "Focus bracket: 3 shots"
                    "FOC 5" -> "Focus bracket: 5 shots"
                    else -> "Bracketing off"
                }
            )
        }
        if (bracket1Modes.size > 1) addButton("BKT-1") {
            bracket1Index = (bracket1Index + 1) % bracket1Modes.size
            if (bracket1Index != 0) {
                bracketIndex = 0
                bracket2Index = 0
            }
            refreshButtons()
            say(
                when (bracket1Modes[bracket1Index]) {
                    "E3F3" -> "Combined: 3 exposures x 3 focus points = 9 shots"
                    "E3F5" -> "Combined: 3 exposures x 5 focus points = 15 shots"
                    "E5F3" -> "Combined: 5 exposures x 3 focus points = 15 shots"
                    "E5F5" -> "Combined: 5 exposures x 5 focus points = 25 shots"
                    else -> "Combined bracketing off"
                }
            )
        }
        if (bracket2Modes.size > 1) addButton("BKT-2") {
            bracket2Index = (bracket2Index + 1) % bracket2Modes.size
            if (bracket2Index != 0) {
                bracketIndex = 0
                bracket1Index = 0
            }
            refreshButtons()
            say(
                when (bracket2Modes[bracket2Index]) {
                    "STK3" -> "Focus stack: 3 shots merged into 1 photo (JPEG only)"
                    "STK5" -> "Focus stack: 5 shots merged into 1 photo (JPEG only)"
                    "HDR3" -> "Exposure merge: 3 shots into 1 photo (JPEG only)"
                    "HDR5" -> "Exposure merge: 5 shots into 1 photo (JPEG only)"
                    else -> "Auto-merge off"
                }
            )
        }
        if (bracketModes.size > 1 || bracket1Modes.size > 1) addButton("COMBINE") {
            combineOn = !combineOn
            refreshButtons()
            say(
                if (combineOn)
                    "COMBINE ON: BKT and BKT-1 sets are merged into ONE photo and the extra shots are deleted (JPEG only)"
                else
                    "COMBINE OFF: every shot is saved separately in a folder",
                true
            )
        }
        updateBottomRow()
        refreshButtons()
        updateMeterMark()
        ring.refresh()
    }

    private fun addButton(name: String, onClick: () -> Unit) {
        val b = pillButton(name)
        b.setOnClickListener {
            onClick()
            b.post { ring.centerOn(b) }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
        ).apply { setMargins(dp(5), 0, dp(5), 0) }
        bar.addView(b, lp)
        buttons[name] = b
    }

    private fun refreshButtons() {
        for ((name, b) in buttons) {
            when (name) {
                "AE" -> b.text = if (aeLock) "AE-L" else "AE-C"
                "METER" -> b.text = "METER " + meterNames[meterIndex]
                "LOOK" -> b.text = "LOOK " + lookNames[lookIndex]
                "WB" -> b.text = "WB " + awbName(awbList[awbIndex])
                "CAP" -> b.text = "CAP " + speedNames[speedIndex]
                "HI-RES" -> b.text = if (hiRes) "HI-RES ON" else "HI-RES OFF"
                "COLOR" -> b.text = "COLOR " + colorNames[colorIndex]
                "BOKEH" -> b.text = "BOKEH " + bokehNames[bokehIndex]
                "APERT" -> b.text = String.format("APERT f/%.1f", fNumber(apertureP))
                "EDGE" -> b.text = "EDGE $edgeP"
                "RATIO" -> b.text = "RATIO " + ratioNames[ratioIndex]
                "GRID" -> b.text = "GRID " + gridNames[gridMode]
                "FORMAT" -> b.text = formatName(formatList[formatIndex])
                "BKT" -> b.text = "BKT " + bracketModes[bracketIndex]
                "BKT-1" -> b.text = "BKT-1 " + bracket1Modes[bracket1Index]
                "BKT-2" -> b.text = "BKT-2 " + bracket2Modes[bracket2Index]
                "COMBINE" -> b.text = if (combineOn) "COMBINE ON" else "COMBINE OFF"
            }
            val on = when (name) {
                "ISO", "SHUTTER" -> manualIso != null
                "EV" -> evIndex != 0
                "FOCUS" -> manualFocus != null
                "METER" -> meterIndex != 0
                "LOOK" -> lookIndex != 0
                "WB" -> awbIndex != 0
                "CAP" -> speedIndex != 0
                "HI-RES" -> hiRes
                "COLOR" -> colorIndex != 0
                "BOKEH" -> bokehIndex != 0
                "COMBINE" -> combineOn
                else -> false
            }
            val color = when {
                name == active -> "#EF6C00"
                name == "AE" -> if (aeLock) "#C62828" else "#1565C0"
                name == "FORMAT" ->
                    if (formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) "#6A1B9A"
                    else "#444444"
                name == "BKT" -> if (bracketIndex != 0) "#00838F" else "#444444"
                name == "BKT-1" -> if (bracket1Index != 0) "#00695C" else "#444444"
                name == "BKT-2" -> if (bracket2Index != 0) "#AD1457" else "#444444"
                on -> "#2E7D32"
                else -> "#444444"
            }
            b.background = bg(color, false)
        }
        bwBtn.background = bg(if (bwOn) "#2E7D32" else "#444444", true)
        for ((i, b) in lensBtns.withIndex()) {
            b.background = bg(if (i == lensIndex) "#EF6C00" else "#444444", true)
        }
    }

    private fun select(name: String) {
        if (active == name) {
            active = null
            panel.visibility = View.GONE
            refreshButtons()
            return
        }
        active = name
        panel.visibility = View.VISIBLE
        when (name) {
            "ISO" -> {
                seek.max = 100
                seek.progress = expInv(
                    (manualIso ?: defIso()).toDouble(), isoMin.toDouble(), isoMax.toDouble()
                )
            }
            "SHUTTER" -> {
                seek.max = 100
                seek.progress = expInv(
                    (manualShutter ?: defShutter()).toDouble(), ssMin.toDouble(), ssMax.toDouble()
                )
            }
            "EV" -> {
                seek.max = evMax - evMin
                seek.progress = evIndex - evMin
            }
            "FOCUS" -> {
                seek.max = 100
                seek.progress = (((manualFocus ?: 0f) / focusMin) * 100).toInt().coerceIn(0, 100)
            }
            "RATIO" -> {
                seek.max = 100
                seek.progress = ((customRatio - 0.4f) / 1.2f * 100).toInt().coerceIn(0, 100)
            }
            "APERT" -> {
                seek.max = 100
                seek.progress = apertureP
            }
            "EDGE" -> {
                seek.max = 100
                seek.progress = edgeP
            }
        }
        panelLabel.text = labelFor(name, seek.progress)
        refreshButtons()
    }

    private fun applyOptions() {
        val cam = camera ?: return
        try {
            val b = CaptureRequestOptions.Builder()
            val iso = manualIso
            val ss = manualShutter
            val focus = manualFocus
            if (iso != null && ss != null) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, ss)
            } else {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON
                )
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, aeLock)
            }
            if (focus != null) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
            } else {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }

            val awb = awbList.getOrElse(awbIndex) { CameraMetadata.CONTROL_AWB_MODE_AUTO }
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, awb)

            if (lookIndex != 0) {
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO
                )
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_EFFECT_MODE, CameraMetadata.CONTROL_EFFECT_MODE_OFF
                )
                if (toneModes.contains(CameraMetadata.TONEMAP_MODE_PRESET_CURVE)) {
                    b.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_PRESET_CURVE
                    )
                    b.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_PRESET_CURVE,
                        CameraMetadata.TONEMAP_PRESET_CURVE_SRGB
                    )
                }
                val wantEdge =
                    if (lookIndex == 2) CameraMetadata.EDGE_MODE_OFF
                    else CameraMetadata.EDGE_MODE_FAST
                if (edgeModes.contains(wantEdge)) {
                    b.setCaptureRequestOption(CaptureRequest.EDGE_MODE, wantEdge)
                }
                val wantNr =
                    if (lookIndex == 2 &&
                        nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)
                    ) CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL
                    else CameraMetadata.NOISE_REDUCTION_MODE_FAST
                if (nrModes.contains(wantNr)) {
                    b.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, wantNr)
                }
            }

            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(b.build())
        } catch (e: Exception) {
            say("Control error: ${e.message}")
        }
    }

    // ---------- value helpers ----------

    private fun expMap(p: Int, min: Double, max: Double): Double =
        min * Math.pow(max / min, p / 100.0)

    private fun expInv(v: Double, min: Double, max: Double): Int =
        (Math.log(v / min) / Math.log(max / min) * 100).toInt().coerceIn(0, 100)

    private fun defIso(): Int = 200.coerceIn(isoMin, isoMax)

    private fun defShutter(): Long = 16_666_666L.coerceIn(ssMin, ssMax)

    private fun isoAt(p: Int): Int =
        Math.round(expMap(p, isoMin.toDouble(), isoMax.toDouble())).toInt().coerceIn(isoMin, isoMax)

    private fun ssAt(p: Int): Long =
        Math.round(expMap(p, ssMin.toDouble(), ssMax.toDouble())).coerceIn(ssMin, ssMax)

    private fun fmtShutter(ns: Long): String {
        val s = ns / 1_000_000_000.0
        return if (s >= 0.5) String.format("%.1fs", s) else "1/" + Math.round(1.0 / s)
    }

    private fun labelFor(name: String, p: Int): String = when (name) {
        "ISO" -> "ISO ${isoAt(p)}"
        "SHUTTER" -> "SHUTTER ${fmtShutter(ssAt(p))}"
        "EV" -> String.format("EV %+.1f", (evMin + p) * evStep)
        "RATIO" -> String.format("CUSTOM  1 : %.2f", 1f / (0.4f + p / 100f * 1.2f))
        "APERT" -> String.format("APERTURE f/%.1f   (lower f = more blur)", fNumber(p))
        "EDGE" -> "EDGE $p   (higher = tighter outline, lower = softer)"
        else -> {
            val d = focusMin * p / 100f
            if (d < 0.01f) "FOCUS ∞" else String.format("FOCUS %.2f m", 1f / d)
        }
    }

    // ---------- photo ----------

    private fun outputOptions(
        fileName: String,
        mime: String,
        folder: String
    ): ImageCapture.OutputFileOptions {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            }
        }
        return ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
    }

    private fun shoot(folder: String?, baseName: String?, onFinished: ((Boolean) -> Unit)?) {
        val capture = imageCapture
        if (capture == null) {
            onFinished?.invoke(false)
            return
        }
        val format = formatList[formatIndex]
        val base = baseName ?: "CamMC_${System.currentTimeMillis()}"
        val dir = folder ?: "Pictures/CamMC"
        val expected = if (format == ImageCapture.OUTPUT_FORMAT_RAW_JPEG) 2 else 1
        var done = 0
        var finished = false

        val callback = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                done++
                if (done == expected && !finished) {
                    finished = true
                    onFinished?.invoke(true)
                }
            }

            override fun onError(e: ImageCaptureException) {
                say("Error: ${e.message}", true)
                if (!finished) {
                    finished = true
                    onFinished?.invoke(false)
                }
            }
        }
        val executor = ContextCompat.getMainExecutor(this)

        when (format) {
            ImageCapture.OUTPUT_FORMAT_RAW -> capture.takePicture(
                outputOptions("$base.dng", "image/x-adobe-dng", dir), executor, callback
            )
            ImageCapture.OUTPUT_FORMAT_RAW_JPEG -> capture.takePicture(
                outputOptions("$base.dng", "image/x-adobe-dng", dir),
                outputOptions("$base.jpg", "image/jpeg", dir),
                executor,
                callback
            )
            else -> capture.takePicture(
                outputOptions("$base.jpg", "image/jpeg", dir), executor, callback
            )
        }
    }

    private fun shootToFile(file: File, onDone: (Boolean) -> Unit) {
        val capture = imageCapture
        if (capture == null) {
            onDone(false)
            return
        }
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(options, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    onDone(true)
                }

                override fun onError(e: ImageCaptureException) {
                    say("Error: ${e.message}", true)
                    onDone(false)
                }
            })
    }

        private fun takePhoto() {
        if (bracketing || merging || capturing) return
        when (bracket2Modes[bracket2Index]) {
            "STK3" -> { runBracket(0, 3, true); return }
            "STK5" -> { runBracket(0, 5, true); return }
            "HDR3" -> { runBracket(3, 0, true); return }
            "HDR5" -> { runBracket(5, 0, true); return }
        }
        when (bracket1Modes[bracket1Index]) {
            "E3F3" -> { runBracket(3, 3, combineOn); return }
            "E3F5" -> { runBracket(3, 5, combineOn); return }
            "E5F3" -> { runBracket(5, 3, combineOn); return }
            "E5F5" -> { runBracket(5, 5, combineOn); return }
        }
        when (bracketModes[bracketIndex]) {
            "EXP 3" -> { runBracket(3, 0, combineOn); return }
            "EXP 5" -> { runBracket(5, 0, combineOn); return }
            "FOC 3" -> { runBracket(0, 3, combineOn); return }
            "FOC 5" -> { runBracket(0, 5, combineOn); return }
        }

        val bokehMode = bokehNames[bokehIndex]
        if (colorIndex != 0 || bokehMode != "OFF" || bwOn) {
            if (formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
                say("COLOR, BOKEH and B&W need JPEG. Tap FORMAT to switch to JPEG.", true)
                return
            }
            if (bokehMode == "DEPTH") {
                runDepth()
                return
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val tf = File(cacheDir, "fx_$stamp.jpg")
            capturing = true
            showBusy()
            shootToFile(tf) { ok ->
                capturing = false
                if (ok) {
                    startProcess(
                        listOf(tf),
                        if (bokehMode == "RADIAL") 1 else 0,
                        apertureStrength(),
                        colorIndex,
                        bwOn,
                        stamp
                    )
                } else {
                    hideBusy()
                }
            }
            return
        }

        capturing = true
        showBusy()
        shoot(null, null) { ok ->
            capturing = false
            if (ok) finishOk() else hideBusy()
        }
    }

    private fun runDepth() {
        if (camera == null) return
        if (!hasFocus) {
            say("This phone has no manual focus", true)
            return
        }
        val origFocus = manualFocus
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val stops = listOf(1f, 0.5f, 0f).map { it * focusMin }
        val temps = ArrayList<File>()
        val handler = Handler(Looper.getMainLooper())
        var i = 0
        bracketing = true
        say("Hold the phone still")

        fun restore() {
            manualFocus = origFocus
            applyOptions()
            bracketing = false
            refreshButtons()
        }

        fun next() {
            if (i >= stops.size) {
                restore()
                startProcess(temps, 2, apertureStrength(), colorIndex, bwOn, stamp)
                return
            }
            manualFocus = stops[i]
            applyOptions()
            showBusy("${i + 1}/3")
            handler.postDelayed({
                val tf = File(cacheDir, "fx_${stamp}_$i.jpg")
                shootToFile(tf) { ok ->
                    if (ok) {
                        temps.add(tf)
                        i++
                        next()
                    } else {
                        restore()
                        hideBusy()
                        temps.forEach { it.delete() }
                    }
                }
            }, 900L)
        }

        next()
    }

    private fun rawPoint(u: Float, v: Float, deg: Int): Pair<Float, Float> = when (deg) {
        90 -> Pair(v, 1f - u)
        180 -> Pair(1f - u, 1f - v)
        270 -> Pair(1f - v, u)
        else -> Pair(u, v)
    }

    private fun startProcess(
        files: List<File>,
        bokeh: Int,
        strength: Float,
        color: Int,
        mono: Boolean,
        stamp: String
    ) {
        merging = true
        showBusy("0%")
        val su = subjU
        val sv = subjV
        val ed = edgeP / 100f
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = orientationDegrees(files[0].path)
                val raw = rawPoint(su, sv, deg)
                val bmp = Merger.process(
                    files, bokeh, strength, color, mono, raw.first, raw.second, ed
                ) { s ->
                    runOnUiThread { statusCircle.setBusy(s) }
                }
                ok = saveFinal(bmp, deg, "CamMC_FX_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the processed photo"
            } catch (t: Throwable) {
                try {
                    copyFileToGallery(files[0], "CamMC_$stamp", "Pictures/CamMC")
                } catch (e: Throwable) {
                }
                msg = "Processing failed (${t.javaClass.simpleName}). Original photo saved"
            }
            files.forEach { it.delete() }
            runOnUiThread {
                merging = false
                if (ok) finishOk() else finishFail(msg)
            }
        }.start()
    }

    private fun runBracket(expCount: Int, focCount: Int, merge: Boolean) {
        if (camera == null) return
        val origIso = manualIso
        val origSs = manualShutter
        val origFocus = manualFocus
        val origEv = evIndex
        val origLock = aeLock

        if (merge && formatList[formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            say("Merging needs JPEG. Tap FORMAT to switch to JPEG.", true)
            return
        }
        if (expCount > 0 && origIso == null && !evSupported) {
            say("Set ISO and SHUTTER first for exposure bracketing", true)
            return
        }
        if (focCount > 0 && !hasFocus) {
            say("This phone has no manual focus", true)
            return
        }

        val evStops: List<Float?> = when (expCount) {
            0 -> listOf<Float?>(null)
            3 -> listOf<Float?>(-1f, 0f, 1f)
            else -> listOf<Float?>(-2f, -1f, 0f, 1f, 2f)
        }
        val focStops: List<Float?> = when {
            focCount == 0 -> listOf<Float?>(null)
            origFocus != null -> {
                val step = focusMin * 0.1f
                val h = focCount / 2
                (-h..h).map { (origFocus + it * step).coerceIn(0f, focusMin) }
            }
            focCount == 3 -> listOf(1f, 0.5f, 0f).map { it * focusMin }
            else -> listOf(1f, 0.75f, 0.5f, 0.25f, 0f).map { it * focusMin }
        }

        val steps = ArrayList<Pair<Float?, Float?>>()
        for (f in focStops) {
            for (e in evStops) {
                steps.add(Pair(e, f))
            }
        }
        val total = steps.size
        val combined = expCount > 0 && focCount > 0

        val label = when {
            merge && combined -> "MIX_E${expCount}F${focCount}"
            merge && focCount > 0 -> "STK$focCount"
            merge -> "HDR$expCount"
            combined -> "E${expCount}F${focCount}"
            expCount > 0 -> "EXP$expCount"
            else -> "FOC$focCount"
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val folder = "Pictures/CamMC/${label}_$stamp"
        val temps = ArrayList<File>()

        bracketing = true
        aeLock = false
        say("Hold the phone still")
        val handler = Handler(Looper.getMainLooper())
        var i = 0
        var lastFocus: Float? = origFocus

        fun restore() {
            manualIso = origIso
            manualShutter = origSs
            manualFocus = origFocus
            evIndex = origEv
            aeLock = origLock
            applyOptions()
            applyEv()
            bracketing = false
            refreshButtons()
        }

        fun next() {
            if (i >= total) {
                restore()
                if (merge) {
                    startMerge(temps, expCount, focCount, stamp, label)
                } else {
                    finishOk()
                }
                return
            }
            val e = steps[i].first
            val f = steps[i].second
            var usedEv = false
            var focusChanged = false

            if (e != null) {
                if (origIso != null && origSs != null) {
                    manualShutter = Math.round(origSs * Math.pow(2.0, e.toDouble()))
                        .coerceIn(ssMin, ssMax)
                } else {
                    evIndex = (origEv + Math.round(e / evStep)).coerceIn(evMin, evMax)
                    usedEv = true
                }
            }
            if (f != null) {
                if (f != lastFocus) focusChanged = true
                manualFocus = f
                lastFocus = f
            }
            applyOptions()
            if (usedEv) applyEv()
            val wait = if (focusChanged || usedEv) 800L else 300L

            val fileName = if (combined) {
                val fi = i / evStops.size + 1
                val ei = i % evStops.size + 1
                "${label}_F${fi}_E${ei}"
            } else {
                "${label}_${i + 1}of$total"
            }

            showBusy("${i + 1}/$total")
            handler.postDelayed({
                if (merge) {
                    val tf = File(cacheDir, "merge_${stamp}_$i.jpg")
                    shootToFile(tf) { ok ->
                        if (ok) {
                            temps.add(tf)
                            i++
                            next()
                        } else {
                            restore()
                            hideBusy()
                            temps.forEach { it.delete() }
                        }
                    }
                } else {
                    shoot(folder, fileName) { ok ->
                        if (ok) {
                            i++
                            next()
                        } else {
                            restore()
                            hideBusy()
                        }
                    }
                }
            }, wait)
        }

        next()
    }

    // ---------- saving and merging ----------

    private fun orientationDegrees(path: String): Int = try {
        when (ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (e: Exception) {
        0
    }

    private fun galleryValues(name: String, folder: String): ContentValues =
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            }
        }

    private fun writeOrientation(uri: Uri, deg: Int) {
        try {
            contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val ex = ExifInterface(pfd.fileDescriptor)
                val v = when (deg) {
                    90 -> ExifInterface.ORIENTATION_ROTATE_90
                    180 -> ExifInterface.ORIENTATION_ROTATE_180
                    270 -> ExifInterface.ORIENTATION_ROTATE_270
                    else -> ExifInterface.ORIENTATION_NORMAL
                }
                ex.setAttribute(ExifInterface.TAG_ORIENTATION, v.toString())
                ex.saveAttributes()
            }
        } catch (e: Throwable) {
        }
    }

    private fun saveFinal(bmp: Bitmap, deg: Int, name: String, folder: String): Boolean {
        var out = bmp
        var rotated = deg == 0
        if (deg != 0) {
            try {
                val m = Matrix()
                m.postRotate(deg.toFloat())
                out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                rotated = true
                bmp.recycle()
            } catch (e: Throwable) {
                out = bmp
            }
        }
        val uri = contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, galleryValues(name, folder)
        ) ?: return false
        val ok = contentResolver.openOutputStream(uri)?.use {
            out.compress(Bitmap.CompressFormat.JPEG, 100, it)
        } ?: false
        if (ok && !rotated) writeOrientation(uri, deg)
        return ok
    }

    private fun copyFileToGallery(f: File, name: String, folder: String) {
        val uri = contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, galleryValues(name, folder)
        ) ?: return
        contentResolver.openOutputStream(uri)?.use { out ->
            f.inputStream().use { it.copyTo(out) }
        }
    }

    private fun startMerge(
        files: List<File>,
        expCount: Int,
        focCount: Int,
        stamp: String,
        label: String
    ) {
        merging = true
        showBusy("0%")
        val mono = bwOn
        val color = colorIndex
        Thread {
            var ok = false
            var msg = ""
            try {
                val groups: List<List<File>> = when {
                    expCount > 0 && focCount > 0 -> files.chunked(expCount)
                    expCount > 0 -> listOf(files)
                    else -> files.map { listOf(it) }
                }
                val deg = orientationDegrees(files[0].path)
                val bmp = Merger.merge(groups, color, mono) { s ->
                    runOnUiThread { statusCircle.setBusy(s) }
                }
                ok = saveFinal(bmp, deg, "${label}_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the merged photo"
            } catch (t: Throwable) {
                val folder = "Pictures/CamMC/${label}_$stamp"
                try {
                    files.forEachIndexed { idx, f ->
                        copyFileToGallery(f, "${label}_${idx + 1}of${files.size}", folder)
                    }
                } catch (e: Throwable) {
                }
                msg = "Merge failed (${t.javaClass.simpleName}). Original shots saved in $folder"
            }
            files.forEach { it.delete() }
            runOnUiThread {
                merging = false
                if (ok) finishOk() else finishFail(msg)
            }
        }.start()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            takePhoto()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
