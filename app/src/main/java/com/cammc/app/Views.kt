package com.cammc.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class LensOpt(
    val cameraId: String?,
    val zoom: Float,
    val eqMm: Float,
    val label: String
)

class GridView(context: Context) : View(context) {
    var mode = 1
        set(v) {
            field = v
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 255, 255, 255)
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }
    private val spiralPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 255, 214, 80)
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val path = Path()
    private val mat = Matrix()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        when (mode) {
            1 -> lines(canvas, w, h, floatArrayOf(1f / 3f, 2f / 3f))
            2 -> lines(canvas, w, h, floatArrayOf(0.25f, 0.5f, 0.75f))
            3 -> lines(canvas, w, h, floatArrayOf(0.382f, 0.618f))
            4 -> spiral(canvas, w, h)
            5 -> triangle(canvas, w, h)
            6 -> {
                canvas.drawLine(0f, 0f, w, h, paint)
                canvas.drawLine(w, 0f, 0f, h, paint)
                canvas.drawLine(w / 2, 0f, w / 2, h, paint)
                canvas.drawLine(0f, h / 2, w, h / 2, paint)
            }
            7 -> {
                canvas.drawLine(w / 2, 0f, w / 2, h, paint)
                canvas.drawLine(0f, h / 2, w, h / 2, paint)
                canvas.drawCircle(w / 2, h / 2, min(w, h) * 0.08f, paint)
            }
            8 -> perspective(canvas, w, h)
            9 -> {
                val s = min(w, h)
                val l = (w - s) / 2f
                val t = (h - s) / 2f
                canvas.drawRect(l, t, l + s, t + s, paint)
            }
            10 -> {
                val bh = min(h, w * 9f / 16f)
                val t = (h - bh) / 2f
                canvas.drawRect(0f, t, w, t + bh, paint)
            }
        }
    }

    private fun lines(canvas: Canvas, w: Float, h: Float, f: FloatArray) {
        for (x in f) {
            canvas.drawLine(w * x, 0f, w * x, h, paint)
            canvas.drawLine(0f, h * x, w, h * x, paint)
        }
    }

    private fun triangle(canvas: Canvas, w: Float, h: Float) {
        canvas.drawLine(0f, 0f, w, h, paint)
        val len2 = w * w + h * h
        val t1 = (w * w) / len2
        canvas.drawLine(w, 0f, t1 * w, t1 * h, paint)
        val t2 = (h * h) / len2
        canvas.drawLine(0f, h, t2 * w, t2 * h, paint)
    }

    private fun perspective(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2f
        val cy = h / 2f
        for (i in 0 until 16) {
            val a = Math.PI * 2.0 * i / 16.0
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            val tx = if (abs(c) > 0.0001f) (w / 2f) / abs(c) else Float.MAX_VALUE
            val ty = if (abs(s) > 0.0001f) (h / 2f) / abs(s) else Float.MAX_VALUE
            val t = min(tx, ty)
            canvas.drawLine(cx, cy, cx + c * t, cy + s * t, paint)
        }
    }

    private fun spiral(canvas: Canvas, w: Float, h: Float) {
        val phi = 1.618034f
        var x = 0f
        var y = 0f
        var rw = phi
        var rh = 1f
        path.reset()
        for (i in 0 until 10) {
            when (i % 4) {
                0 -> {
                    val s = rh
                    path.arcTo(RectF(x, y, x + 2 * s, y + 2 * s), 180f, 90f, i == 0)
                    x += s
                    rw -= s
                }
                1 -> {
                    val s = rw
                    path.arcTo(RectF(x - s, y, x + s, y + 2 * s), 270f, 90f, false)
                    y += s
                    rh -= s
                }
                2 -> {
                    val s = rh
                    path.arcTo(RectF(x + rw - s, y, x + rw + s, y + 2 * s), 270f, -90f, false)
                    rw -= s
                }
                else -> {
                    val s = rw
                    path.arcTo(RectF(x, y + rh - 2 * s, x + 2 * s, y + rh), 90f, 90f, false)
                    rh -= s
                }
            }
        }
        mat.reset()
        mat.setScale(w / phi, h)
        path.transform(mat)
        canvas.drawPath(path, spiralPaint)
    }
}

class PeakView(context: Context) : View(context) {
    private var mask: Bitmap? = null
    private var rot = 0
    private val m = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun update(bmp: Bitmap?, rotation: Int) {
        mask = bmp
        rot = rotation
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val b = mask ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        val bw = b.width.toFloat()
        val bh = b.height.toFloat()
        val dw = if (rot % 180 == 0) bw else bh
        val dh = if (rot % 180 == 0) bh else bw
        m.reset()
        m.postTranslate(-bw / 2f, -bh / 2f)
        m.postRotate(rot.toFloat())
        m.postScale(vw / dw, vh / dh)
        m.postTranslate(vw / 2f, vh / 2f)
        canvas.drawBitmap(b, m, paint)
    }
}

class ShutterView(context: Context) : View(context) {
    var busy: Boolean = false
        set(value) {
            field = value
            animateTo(target())
        }
    var onBurst: ((Boolean) -> Unit)? = null
    private var downX = 0f
    private var bursting = false
    private val slop = 36f * context.resources.displayMetrics.density
    private var innerScale = 0.80f
    private var anim: ValueAnimator? = null
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }

    private fun target(): Float = when {
        busy -> 0.62f
        isPressed -> 0.68f
        else -> 0.80f
    }

    private fun animateTo(t: Float) {
        anim?.cancel()
        val a = ValueAnimator.ofFloat(innerScale, t)
        val grow = t > innerScale
        a.duration = if (grow) 240L else 90L
        a.interpolator = if (grow) OvershootInterpolator(2.2f) else DecelerateInterpolator()
        a.addUpdateListener {
            innerScale = it.animatedValue as Float
            invalidate()
        }
        a.start()
        anim = a
    }

    override fun setPressed(pressed: Boolean) {
        val was = isPressed
        super.setPressed(pressed)
        if (was != pressed) animateTo(target())
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!isEnabled && !bursting) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                bursting = false
                isPressed = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!bursting && onBurst != null && ev.x < downX - slop) {
                    bursting = true
                    onBurst?.invoke(true)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                isPressed = false
                if (bursting) {
                    bursting = false
                    onBurst?.invoke(false)
                } else {
                    val inside = ev.x >= 0f && ev.x <= width && ev.y >= 0f && ev.y <= height
                    if (inside) performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (bursting) {
                    bursting = false
                    onBurst?.invoke(false)
                }
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun performClick(): Boolean {
        return super.performClick()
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
        fillPaint.color = if (busy) Color.parseColor("#8A8A8A") else Color.WHITE
        canvas.drawCircle(cx, cy, outer * innerScale, fillPaint)
    }
}

class StatusCircle(context: Context) : View(context) {
    private var state = 0
    private var label = ""
    private var angle = 0f
    private var prog = 0f
    private var anim: ValueAnimator? = null
    private val green = Color.parseColor("#29A634")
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
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#29A634")
        strokeJoin = Paint.Join.MITER
        strokeCap = Paint.Cap.BUTT
    }
    private val path = Path()
    private val seg = Path()
    private val pm = PathMeasure()

    fun setIdle() {
        anim?.cancel()
        state = 0
        label = ""
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
        invalidate()
    }

    fun setBusy(text: String) {
        if (state == 2) anim?.cancel()
        state = 1
        label = text
        invalidate()
    }

    fun setDone() {
        anim?.cancel()
        state = 2
        label = ""
        prog = 0f
        animate().cancel()
        scaleX = 0.7f
        scaleY = 0.7f
        animate().scaleX(1f).scaleY(1f)
            .setDuration(320)
            .setInterpolator(OvershootInterpolator(2.4f))
            .start()
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 380L
        a.interpolator = DecelerateInterpolator(1.4f)
        a.addUpdateListener {
            prog = it.animatedValue as Float
            invalidate()
        }
        a.start()
        anim = a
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
        when (state) {
            1 -> {
                ringPaint.color = Color.argb(150, 255, 255, 255)
                canvas.drawCircle(cx, cy, rad, ringPaint)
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
                ringPaint.color = green
                canvas.drawCircle(cx, cy, rad, ringPaint)
                val d = rad * 2f
                val ox = cx - rad
                val oy = cy - rad
                path.reset()
                path.moveTo(ox + d * 0.27f, oy + d * 0.52f)
                path.lineTo(ox + d * 0.43f, oy + d * 0.69f)
                path.lineTo(ox + d * 0.74f, oy + d * 0.33f)
                pm.setPath(path, false)
                seg.reset()
                pm.getSegment(0f, pm.length * prog, seg, true)
                checkPaint.strokeWidth = rad * 0.26f
                canvas.drawPath(seg, checkPaint)
            }
            else -> {
                ringPaint.color = Color.argb(150, 255, 255, 255)
                canvas.drawCircle(cx, cy, rad, ringPaint)
            }
        }
    }
}

class RingScroll(context: Context) : HorizontalScrollView(context) {
    var onTick: (() -> Unit)? = null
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
            onTick?.invoke()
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
