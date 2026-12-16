package com.cammc.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min

class GlassDrawable(
    private val density: Float,
    private val tint: Int?,
    private val round: Boolean,
    private val radiusDp: Int,
    private val clear: Boolean
) : Drawable() {

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(46, 255, 255, 255)
    }
    private val box = RectF()
    private val tmp = RectF()
    private val gloss = RectF()
    private val low = RectF()
    private val shape = Path()
    private var pressed = false
    private var rad = 0f
    private val tr = if (tint != null) Color.red(tint) else 255
    private val tg = if (tint != null) Color.green(tint) else 255
    private val tb = if (tint != null) Color.blue(tint) else 255

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        box.set(bounds)
        val w = box.width()
        val h = box.height()
        if (w <= 0f || h <= 0f) return
        rad = if (round) min(w, h) / 2f else min(density * radiusDp, min(w, h) / 2f)

        shape.reset()
        shape.addRoundRect(box, rad, rad, Path.Direction.CW)

        val topA = if (clear) 58 else 96
        val botA = if (clear) 34 else 52
        bodyPaint.shader = LinearGradient(
            0f, box.top, 0f, box.bottom,
            Color.argb(topA, 255, 255, 255), Color.argb(botA, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        if (tint != null) {
            tintPaint.shader = LinearGradient(
                0f, box.top, 0f, box.bottom,
                Color.argb(190, tr, tg, tb), Color.argb(130, tr, tg, tb),
                Shader.TileMode.CLAMP
            )
        }

        gloss.set(box.left, box.top, box.right, box.top + h * 0.46f)
        glossPaint.shader = LinearGradient(
            0f, gloss.top, 0f, gloss.bottom,
            Color.argb(92, 255, 255, 255), Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )

        low.set(box.left, box.top + h * 0.62f, box.right, box.bottom)
        lowPaint.shader = LinearGradient(
            0f, low.top, 0f, low.bottom,
            Color.argb(0, 255, 255, 255),
            Color.argb(if (tint != null) 66 else 38, 255, 255, 255),
            Shader.TileMode.CLAMP
        )

        rimPaint.strokeWidth = density * 1.2f
        rimPaint.shader = LinearGradient(
            box.left, box.top, box.right, box.bottom,
            intArrayOf(
                Color.argb(235, 255, 255, 255),
                Color.argb(70, 255, 255, 255),
                Color.argb(60, 255, 255, 255),
                Color.argb(160, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (box.width() <= 0f || box.height() <= 0f) return

        canvas.save()
        canvas.clipPath(shape)
        canvas.drawRoundRect(box, rad, rad, bodyPaint)
        if (tint != null) canvas.drawRoundRect(box, rad, rad, tintPaint)
        canvas.drawRect(low, lowPaint)
        canvas.drawRect(gloss, glossPaint)
        if (pressed) canvas.drawRoundRect(box, rad, rad, pressPaint)
        canvas.restore()

        val half = rimPaint.strokeWidth / 2f
        tmp.set(box)
        tmp.inset(half, half)
        val rr = max(0f, rad - half)
        canvas.drawRoundRect(tmp, rr, rr, rimPaint)
    }

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val p = state.contains(android.R.attr.state_pressed)
        if (p != pressed) {
            pressed = p
            invalidateSelf()
            return true
        }
        return false
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

class PanelDrawable(private val density: Float, private val radiusDp: Int) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(214, 14, 15, 18)
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(80, 255, 255, 255)
        strokeWidth = density * 1.1f
    }
    private val box = RectF()

    override fun draw(canvas: Canvas) {
        box.set(bounds)
        if (box.width() <= 0f || box.height() <= 0f) return
        val r = density * radiusDp
        canvas.drawRoundRect(box, r, r, fill)
        val half = rim.strokeWidth / 2f
        box.inset(half, half)
        val rr = max(0f, r - half)
        canvas.drawRoundRect(box, rr, rr, rim)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object Glass {
    fun make(
        density: Float,
        tint: Int?,
        round: Boolean,
        radiusDp: Int = 22,
        clear: Boolean = false
    ): Drawable = GlassDrawable(density, tint, round, radiusDp, clear)

    fun drawable(
        density: Float,
        tint: Int?,
        round: Boolean,
        heightDp: Int,
        radiusDp: Int = 22
    ): Drawable = GlassDrawable(density, tint, round, radiusDp, false)

    fun pressable(v: View) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.animate().cancel()
                    view.animate().scaleX(0.92f).scaleY(0.92f)
                        .setDuration(90)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().cancel()
                    view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(280)
                        .setInterpolator(OvershootInterpolator(2.5f))
                        .start()
                }
            }
            false
        }
    }
}

object Frost {
    fun slice(src: Bitmap, fromFrac: Float, toFrac: Float, outW: Int, outH: Int): Bitmap? {
        try {
            val sw = src.width
            val sh = src.height
            if (sw < 4 || sh < 4) return null
            val y0 = (sh * fromFrac).toInt().coerceIn(0, sh - 1)
            val y1 = (sh * toFrac).toInt().coerceIn(y0 + 1, sh)
            val crop = Bitmap.createBitmap(src, 0, y0, sw, y1 - y0)
            val mid = Bitmap.createScaledBitmap(
                crop, max(2, sw / 10), max(2, (y1 - y0) / 10), true
            )
            val small = Bitmap.createScaledBitmap(mid, max(2, outW), max(2, outH), true)
            if (crop !== src && crop !== mid && crop !== small) crop.recycle()
            if (mid !== small && mid !== src) mid.recycle()
            return small
        } catch (e: Throwable) {
            return null
        }
    }
}

class GlassSlider(context: Context) : View(context) {
    private val dens = context.resources.displayMetrics.density

    var maxValue: Int = 100
        set(v) {
            field = if (v < 1) 1 else v
            if (progress > field) progress = field
            invalidate()
        }

    var progress: Int = 0
        set(v) {
            field = v.coerceIn(0, maxValue)
            invalidate()
        }

    var onProgress: ((Int, Boolean) -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onTick: (() -> Unit)? = null

    private var grow = 0f
    private var anim: ValueAnimator? = null
    private var lastBucket = -1
    private val thumbR = 14f * dens
    private val trackH = 8f * dens
    private val rect = RectF()
    private val tmp = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dens
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(55, 150, 205, 255)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 0, 0, 0)
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * dens
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            View.resolveSize((220f * dens).toInt(), widthMeasureSpec),
            (38f * dens).toInt()
        )
    }

    private fun animateGrow(target: Float) {
        anim?.cancel()
        val a = ValueAnimator.ofFloat(grow, target)
        a.duration = if (target > grow) 240L else 200L
        a.interpolator =
            if (target > grow) OvershootInterpolator(2f) else DecelerateInterpolator()
        a.addUpdateListener {
            grow = it.animatedValue as Float
            invalidate()
        }
        a.start()
        anim = a
    }

    private fun updateFromX(x: Float) {
        val pad = thumbR + 3f * dens
        val span = width - 2f * pad
        if (span <= 0f) return
        val frac = ((x - pad) / span).coerceIn(0f, 1f)
        val p = Math.round(frac * maxValue)
        if (p != progress) {
            progress = p
            onProgress?.invoke(p, true)
            val bucket = if (maxValue <= 20) p else p * 20 / maxValue
            if (bucket != lastBucket) {
                lastBucket = bucket
                onTick?.invoke()
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                animateGrow(1f)
                updateFromX(ev.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateFromX(ev.x)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animateGrow(0f)
                onStop?.invoke()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cy = h / 2f
        val pad = thumbR + 3f * dens
        val left = pad
        val right = w - pad
        val frac = progress.toFloat() / maxValue
        val tx = left + (right - left) * frac
        val half = trackH / 2f
        val ext = thumbR * 0.55f

        rect.set(left - ext, cy - half, right + ext, cy + half)
        trackPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            Color.argb(80, 255, 255, 255), Color.argb(34, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, half, half, trackPaint)
        trackRim.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            Color.argb(160, 255, 255, 255), Color.argb(55, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        tmp.set(rect)
        tmp.inset(trackRim.strokeWidth / 2f, trackRim.strokeWidth / 2f)
        canvas.drawRoundRect(tmp, half, half, trackRim)

        if (tx > rect.left + 1f) {
            canvas.drawRoundRect(
                rect.left - 2f * dens, rect.top - 2f * dens,
                tx, rect.bottom + 2f * dens,
                half + 2f * dens, half + 2f * dens, glowPaint
            )
            tmp.set(rect.left + dens, rect.top + dens, tx, rect.bottom - dens)
            fillPaint.shader = LinearGradient(
                rect.left, 0f, rect.right, 0f,
                Color.rgb(170, 215, 255), Color.rgb(255, 255, 255),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(tmp, half - dens, half - dens, fillPaint)
        }

        val sw = thumbR * (1f + 0.5f * grow)
        val sh = thumbR * (1f + 0.08f * grow)
        tmp.set(tx - sw, cy - sh, tx + sw, cy + sh)
        canvas.drawRoundRect(
            tmp.left - dens, tmp.top + 2f * dens,
            tmp.right + dens, tmp.bottom + 3f * dens,
            sh + dens, sh + dens, shadowPaint
        )
        thumbPaint.shader = LinearGradient(
            0f, tmp.top, 0f, tmp.bottom,
            Color.argb(250, 255, 255, 255), Color.argb(215, 222, 232, 245),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tmp, sh, sh, thumbPaint)
        glossPaint.shader = LinearGradient(
            0f, tmp.top, 0f, tmp.centerY(),
            Color.argb(150, 255, 255, 255), Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(
            tmp.left + 3f * dens, tmp.top + 1.5f * dens,
            tmp.right - 3f * dens, tmp.centerY(),
            sh / 2f, sh / 2f, glossPaint
        )
        rimPaint.shader = LinearGradient(
            tmp.left, tmp.top, tmp.right, tmp.bottom,
            Color.argb(255, 255, 255, 255), Color.argb(110, 200, 215, 235),
            Shader.TileMode.CLAMP
        )
        tmp.inset(rimPaint.strokeWidth / 2f, rimPaint.strokeWidth / 2f)
        canvas.drawRoundRect(tmp, sh, sh, rimPaint)
    }
}

class GlassPanel(context: Context, private val cornerDp: Int = 20) : FrameLayout(context) {
    private val dens = context.resources.displayMetrics.density
    private val layer = View(context)
    val content = LinearLayout(context)
    private val isBar = cornerDp == 0 || cornerDp == 26

    init {
        layer.background = PanelDrawable(dens, cornerDp)
        content.orientation = LinearLayout.VERTICAL
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerDp * dens)
            }
        }
        clipToOutline = true
        if (isBar) visibility = View.GONE
    }

    fun setBackdrop(bmp: Bitmap?) {
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        content.measure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val h = content.measuredHeight
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }
}

class GlassField(context: Context) : EditText(context) {
    init {
        val d = context.resources.displayMetrics.density
        setTextColor(Color.WHITE)
        setHintTextColor(Color.argb(150, 255, 255, 255))
        textSize = 15f
        gravity = Gravity.CENTER
        setSingleLine(true)
        imeOptions = EditorInfo.IME_ACTION_DONE
        background = GlassDrawable(d, null, false, 14, false)
        setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
    }
}
