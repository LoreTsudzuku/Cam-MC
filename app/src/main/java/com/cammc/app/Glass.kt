package com.cammc.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min

private fun lighten(c: Int, f: Float): Int {
    val r = Color.red(c) + ((255 - Color.red(c)) * f).toInt()
    val g = Color.green(c) + ((255 - Color.green(c)) * f).toInt()
    val b = Color.blue(c) + ((255 - Color.blue(c)) * f).toInt()
    return Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
}

class GlassDrawable(
    private val density: Float,
    private val tint: Int?,
    private val round: Boolean,
    private val radiusDp: Int,
    private val clear: Boolean
) : Drawable() {

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 0, 0, 0)
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(48, 255, 255, 255)
    }
    private val box = RectF()
    private val tmp = RectF()
    private val gloss = RectF()
    private var pressed = false
    private var rad = 0f
    private val tr = if (tint != null) Color.red(tint) else 120
    private val tg = if (tint != null) Color.green(tint) else 170
    private val tb = if (tint != null) Color.blue(tint) else 255

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        box.set(bounds)
        val w = box.width()
        val h = box.height()
        if (w <= 0f || h <= 0f) return
        rad = if (round) min(w, h) / 2f else min(density * radiusDp, min(w, h) / 2f)

        val top: Int
        val bot: Int
        if (tint != null) {
            top = Color.argb(205, tr, tg, tb)
            bot = Color.argb(140, tr, tg, tb)
        } else if (clear) {
            top = Color.argb(108, 255, 255, 255)
            bot = Color.argb(42, 255, 255, 255)
        } else {
            top = Color.argb(205, 40, 42, 52)
            bot = Color.argb(185, 12, 13, 18)
        }
        bodyPaint.shader = LinearGradient(
            0f, box.top, 0f, box.bottom, top, bot, Shader.TileMode.CLAMP
        )

        if (tint != null) {
            val lt = lighten(tint, 0.45f)
            bandPaint.shader = LinearGradient(
                0f, box.top, 0f, box.bottom,
                intArrayOf(
                    Color.argb(0, 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                    Color.argb(150, Color.red(lt), Color.green(lt), Color.blue(lt))
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            val horiz = LinearGradient(
                box.left, 0f, box.right, 0f,
                intArrayOf(
                    Color.rgb(64, 150, 255),
                    Color.rgb(150, 100, 255),
                    Color.rgb(255, 150, 80)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            val vert = LinearGradient(
                0f, box.top, 0f, box.bottom,
                intArrayOf(
                    Color.argb(0, 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                    Color.argb(95, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            bandPaint.shader = ComposeShader(horiz, vert, PorterDuff.Mode.DST_IN)
        }

        gloss.set(
            box.left + density * 3.5f,
            box.top + density * 1.6f,
            box.right - density * 3.5f,
            box.top + h * 0.48f
        )
        if (gloss.bottom <= gloss.top) gloss.bottom = gloss.top + 1f
        glossPaint.shader = LinearGradient(
            0f, gloss.top, 0f, gloss.bottom,
            Color.argb(105, 255, 255, 255), Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )

        rimPaint.strokeWidth = density * 1.3f
        val acc = if (tint != null) lighten(tint, 0.55f) else Color.rgb(190, 215, 255)
        rimPaint.shader = LinearGradient(
            box.left, box.top, box.right, box.bottom,
            intArrayOf(
                Color.argb(240, 255, 255, 255),
                Color.argb(60, 255, 255, 255),
                Color.argb(44, 255, 255, 255),
                Color.argb(215, Color.red(acc), Color.green(acc), Color.blue(acc))
            ),
            floatArrayOf(0f, 0.3f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (box.width() <= 0f || box.height() <= 0f) return
        if (tint != null) {
            for (i in 6 downTo 1) {
                val e = density * 1.3f * i
                tmp.set(
                    box.left - e,
                    box.top - e + density * 2.5f,
                    box.right + e,
                    box.bottom + e + density * 2.5f
                )
                glowPaint.color = Color.argb(26 * (7 - i) / 6, tr, tg, tb)
                canvas.drawRoundRect(tmp, rad + e, rad + e, glowPaint)
            }
        }
        if (clear) canvas.drawRoundRect(box, rad, rad, basePaint)
        canvas.drawRoundRect(box, rad, rad, bodyPaint)

        tmp.set(box)
        tmp.inset(density * 1.2f, density * 1.2f)
        val ir = max(0f, rad - density * 1.2f)
        canvas.drawRoundRect(tmp, ir, ir, bandPaint)

        val gr = min(ir, gloss.height() / 2f)
        canvas.drawRoundRect(gloss, gr, gr, glossPaint)

        val half = rimPaint.strokeWidth / 2f
        tmp.set(box)
        tmp.inset(half, half)
        val rr = max(0f, rad - half)
        canvas.drawRoundRect(tmp, rr, rr, rimPaint)

        if (pressed) canvas.drawRoundRect(box, rad, rad, pressPaint)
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

class GlassSlider(context: Context) : View(context) {
    private val dens = context.resources.displayMetrics.density

    var max: Int = 100
        set(v) {
            field = if (v < 1) 1 else v
            if (progress > field) progress = field
            invalidate()
        }

    var progress: Int = 0
        set(v) {
            field = v.coerceIn(0, max)
            invalidate()
        }

    var onProgress: ((Int, Boolean) -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onTick: (() -> Unit)? = null

    private var grow = 0f
    private var anim: ValueAnimator? = null
    private var lastBucket = -1
    private val thumbR = 15f * dens
    private val trackH = 9f * dens
    private val rect = RectF()
    private val tmp = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dens
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 120, 200, 255)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 0, 0, 0)
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * dens
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            View.resolveSize((220f * dens).toInt(), widthMeasureSpec),
            (46f * dens).toInt()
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
        val p = Math.round(frac * max)
        if (p != progress) {
            progress = p
            onProgress?.invoke(p, true)
            val bucket = if (max <= 20) p else p * 20 / max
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
        val frac = progress.toFloat() / max
        val tx = left + (right - left) * frac
        val half = trackH / 2f
        val ext = thumbR * 0.55f

        rect.set(left - ext, cy - half, right + ext, cy + half)
        trackPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            Color.argb(190, 8, 9, 12), Color.argb(120, 40, 44, 54),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, half, half, trackPaint)
        trackRim.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            Color.argb(120, 255, 255, 255), Color.argb(40, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        tmp.set(rect)
        tmp.inset(trackRim.strokeWidth / 2f, trackRim.strokeWidth / 2f)
        canvas.drawRoundRect(tmp, half, half, trackRim)

        if (tx > rect.left + 1f) {
            canvas.drawRoundRect(
                rect.left - 2f * dens, rect.top - 3f * dens,
                tx, rect.bottom + 3f * dens,
                half + 3f * dens, half + 3f * dens, glowPaint
            )
            tmp.set(rect.left + dens, rect.top + dens, tx, rect.bottom - dens)
            fillPaint.shader = LinearGradient(
                rect.left, 0f, rect.right, 0f,
                Color.rgb(110, 190, 255), Color.rgb(255, 255, 255),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(tmp, half - dens, half - dens, fillPaint)
        }

        val sw = thumbR * (1f + 0.5f * grow)
        val sh = thumbR * (1f + 0.08f * grow)
        tmp.set(tx - sw, cy - sh, tx + sw, cy + sh)
        canvas.drawRoundRect(
            tmp.left - dens, tmp.top + 2f * dens,
            tmp.right + dens, tmp.bottom + 4f * dens,
            sh + dens, sh + dens, shadowPaint
        )
        thumbPaint.shader = LinearGradient(
            0f, tmp.top, 0f, tmp.bottom,
            Color.argb(245, 255, 255, 255), Color.argb(200, 205, 220, 240),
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
            Color.argb(255, 255, 255, 255), Color.argb(90, 160, 190, 230),
            Shader.TileMode.CLAMP
        )
        tmp.inset(rimPaint.strokeWidth / 2f, rimPaint.strokeWidth / 2f)
        canvas.drawRoundRect(tmp, sh, sh, rimPaint)
    }
}

class GlassPanel(context: Context) : FrameLayout(context) {
    private val dens = context.resources.displayMetrics.density
    private val backdrop = ImageView(context)
    private val layer = View(context)
    val content = LinearLayout(context)

    init {
        backdrop.scaleType = ImageView.ScaleType.FIT_XY
        backdrop.visibility = View.INVISIBLE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            backdrop.setRenderEffect(
                RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP)
            )
        }
        layer.background = GlassDrawable(dens, null, false, 20, true)
        content.orientation = LinearLayout.VERTICAL
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 20f * dens)
            }
        }
        clipToOutline = true
    }

    fun setBackdrop(bmp: Bitmap?) {
        backdrop.setImageBitmap(bmp)
        backdrop.visibility = if (bmp == null) View.INVISIBLE else View.VISIBLE
    }
}
