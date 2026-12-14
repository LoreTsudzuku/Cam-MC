package com.cammc.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class LensOpt(
    val cameraId: String?,
    val zoom: Float,
    val eqMm: Float,
    val label: String
)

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
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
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
        animate().cancel()
        scaleX = 0.55f
        scaleY = 0.55f
        animate().scaleX(1f).scaleY(1f)
            .setDuration(300)
            .setInterpolator(OvershootInterpolator(3f))
            .start()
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
