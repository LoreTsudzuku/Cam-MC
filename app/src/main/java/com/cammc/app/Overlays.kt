package com.cammc.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.TextView

class HistogramView(context: Context) : View(context) {
    private val dens = context.resources.displayMetrics.density

    var mode: Int = 1
        set(v) {
            field = v
            postInvalidateOnAnimation()
        }

    @Volatile
    private var stats: FrameStats? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(40, 255, 255, 255)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val src = Rect()
    private val dst = RectF()
    private val path = Path()
    private val names = arrayOf("", "LUMA", "RGB", "RED", "GREEN", "BLUE", "WAVE")

    fun update(s: FrameStats) {
        stats = s
        postInvalidateOnAnimation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((168 * dens).toInt(), (86 * dens).toInt())
    }

    private fun bins(
        canvas: Canvas,
        d: IntArray,
        color: Int,
        alpha: Int,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        outline: Boolean
    ) {
        var mx = 1
        for (i in 1..254) if (d[i] > mx) mx = d[i]
        val n = 128
        path.reset()
        path.moveTo(x0, y1)
        for (k in 0 until n) {
            val a = k * 2
            val v = (d[a] + d[a + 1]).toFloat() / 2f
            val t = Math.sqrt((v / mx).toDouble()).toFloat().coerceAtMost(1f)
            val x = x0 + (x1 - x0) * k / (n - 1f)
            path.lineTo(x, y1 - t * (y1 - y0))
        }
        path.lineTo(x1, y1)
        path.close()
        fillPaint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawPath(path, fillPaint)
        if (outline) {
            linePaint.strokeWidth = 1.1f * dens
            linePaint.color = Color.argb(225, 255, 255, 255)
            canvas.drawPath(path, linePaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rr = 14f * dens
        box.set(0f, 0f, w, h)
        bgPaint.color = Color.argb(125, 8, 10, 14)
        canvas.drawRoundRect(box, rr, rr, bgPaint)
        rimPaint.strokeWidth = 1.2f * dens
        rimPaint.color = Color.argb(120, 255, 255, 255)
        box.inset(0.6f * dens, 0.6f * dens)
        canvas.drawRoundRect(box, rr, rr, rimPaint)

        textPaint.textSize = 9.5f * dens
        textPaint.color = Color.argb(215, 255, 255, 255)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(names.getOrElse(mode) { "" }, 9f * dens, 14f * dens, textPaint)

        val s = stats ?: return
        val x0 = 9f * dens
        val x1 = w - 9f * dens
        val y0 = 22f * dens
        val y1 = h - 9f * dens

        guidePaint.strokeWidth = dens
        for (k in 1..3) {
            val gx = x0 + (x1 - x0) * k / 4f
            canvas.drawLine(gx, y0, gx, y1, guidePaint)
        }

        when (mode) {
            1 -> bins(canvas, s.luma, Color.WHITE, 150, x0, y0, x1, y1, true)
            2 -> {
                bins(canvas, s.r, Color.rgb(255, 80, 80), 120, x0, y0, x1, y1, false)
                bins(canvas, s.g, Color.rgb(90, 255, 120), 120, x0, y0, x1, y1, false)
                bins(canvas, s.b, Color.rgb(100, 150, 255), 120, x0, y0, x1, y1, false)
            }
            3 -> bins(canvas, s.r, Color.rgb(255, 80, 80), 175, x0, y0, x1, y1, true)
            4 -> bins(canvas, s.g, Color.rgb(90, 255, 120), 175, x0, y0, x1, y1, true)
            5 -> bins(canvas, s.b, Color.rgb(100, 150, 255), 175, x0, y0, x1, y1, true)
            6 -> {
                val wb = s.wave
                if (wb != null) {
                    src.set(0, 0, wb.width, wb.height)
                    dst.set(x0, y0, x1, y1)
                    canvas.drawBitmap(wb, src, dst, bmpPaint)
                }
            }
        }

        var tot = 0
        var hi = 0
        var lo = 0
        for (i in 0 until 256) {
            val v = s.luma[i]
            tot += v
            if (i >= 250) hi += v
            if (i <= 4) lo += v
        }
        if (tot > 0) {
            textPaint.textAlign = Paint.Align.RIGHT
            if (hi * 100L > tot * 2L) {
                textPaint.color = Color.rgb(255, 90, 90)
                canvas.drawText("▲", w - 9f * dens, 14f * dens, textPaint)
            }
            if (lo * 100L > tot * 5L) {
                textPaint.color = Color.rgb(110, 160, 255)
                canvas.drawText("▼", w - 24f * dens, 14f * dens, textPaint)
            }
        }
    }
}

class CountdownView(context: Context) : TextView(context) {
    init {
        setTextColor(Color.WHITE)
        textSize = 110f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        setShadowLayer(18f, 0f, 3f, Color.argb(160, 0, 0, 0))
        visibility = View.GONE
    }

    fun show(n: Int) {
        animate().cancel()
        text = n.toString()
        visibility = View.VISIBLE
        alpha = 0f
        scaleX = 1.6f
        scaleY = 1.6f
        animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(280)
            .setInterpolator(OvershootInterpolator(1.6f))
            .withEndAction {
                animate().alpha(0f).setStartDelay(480).setDuration(220).start()
            }
            .start()
    }

    fun hideNow() {
        animate().cancel()
        alpha = 0f
        visibility = View.GONE
    }
}
