package com.spstudio.app

import android.content.Context
import android.graphics.*
import android.widget.*
import kotlin.math.*

class Detail {
    // 0 luma noise, 1 color noise, 2 shadow weighting, 3 sharpen, 4 radius,
    // 5 edge-only, 6 halo control, 7 defringe, 8 dither, 9 multiscale
    val v = IntArray(10)
    var view = 0
    var healing = false
    var size = 60
}

// kind 0 = spot repair, kind 1 = hot and dead pixels
class Op(val kind: Int, val x: Float = 0f, val y: Float = 0f, val r: Float = 0f,
         val sx: Float = 0f, val sy: Float = 0f)

object Repair {
    private fun lum(c: Int) = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10

    private fun at(b: Bitmap, x: Float, y: Float) =
        b.getPixel(x.roundToInt().coerceIn(0, b.width - 1), y.roundToInt().coerceIn(0, b.height - 1))

    private fun ringScore(b: Bitmap, x: Float, y: Float, sx: Float, sy: Float, r: Float): Float {
        var total = 0f
        for (i in 0 until 16) {
            val a = i * (PI / 8).toFloat()
            val dx = cos(a) * r
            val dy = sin(a) * r
            val p = at(b, x + dx, y + dy)
            val q = at(b, sx + dx, sy + dy)
            total += abs(Color.red(p) - Color.red(q)) + abs(Color.green(p) - Color.green(q)) +
                abs(Color.blue(p) - Color.blue(q))
        }
        return total
    }

    private fun ringMean(b: Bitmap, x: Float, y: Float, r: Float): FloatArray {
        val m = FloatArray(3)
        for (i in 0 until 16) {
            val a = i * (PI / 8).toFloat()
            val p = at(b, x + cos(a) * r, y + sin(a) * r)
            m[0] += Color.red(p)
            m[1] += Color.green(p)
            m[2] += Color.blue(p)
        }
        for (k in 0..2) m[k] /= 16f
        return m
    }

    // Looks around the spot for the patch that matches its surroundings best
    fun pick(b: Bitmap, x: Float, y: Float, r: Float): PointF {
        var best = PointF(x + r * 2.6f, y)
        var score = Float.MAX_VALUE
        for (d in listOf(2.6f, 4f)) for (i in 0 until 8) {
            val a = i * (PI / 4).toFloat()
            val sx = x + cos(a) * r * d
            val sy = y + sin(a) * r * d
            val margin = r * 1.6f
            if (sx < margin || sy < margin || sx > b.width - margin || sy > b.height - margin) continue
            val s = ringScore(b, x, y, sx, sy, r * 1.4f)
            if (s < score) {
                score = s
                best = PointF(sx, sy)
            }
        }
        return best
    }

    fun apply(b: Bitmap, op: Op) {
        if (op.kind == 1) {
            hot(b)
            return
        }
        val dm = ringMean(b, op.x, op.y, op.r * 1.35f)
        val sm = ringMean(b, op.sx, op.sy, op.r * 1.35f)
        val shift = FloatArray(3) { dm[it] - sm[it] }
        val x0 = max(0, (op.x - op.r).toInt())
        val x1 = min(b.width - 1, (op.x + op.r).toInt() + 1)
        val y0 = max(0, (op.y - op.r).toInt())
        val y1 = min(b.height - 1, (op.y + op.r).toInt() + 1)
        if (x1 < x0 || y1 < y0) return
        val w = x1 - x0 + 1
        val h = y1 - y0 + 1
        val out = IntArray(w * h)
        fun blend(old: Int, patch: Float, a: Float) =
            (old + (patch - old) * a).roundToInt().coerceIn(0, 255)
        for (j in 0 until h) for (i in 0 until w) {
            val px = x0 + i
            val py = y0 + j
            val o = b.getPixel(px, py)
            val d = hypot(px - op.x, py - op.y) / op.r
            if (d >= 1f) {
                out[j * w + i] = o
                continue
            }
            val t = ((d - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val a = 1f - t * t * (3f - 2f * t)
            val s = at(b, px + op.sx - op.x, py + op.sy - op.y)
            out[j * w + i] = Color.argb(Color.alpha(o),
                blend(Color.red(o), Color.red(s) + shift[0], a),
                blend(Color.green(o), Color.green(s) + shift[1], a),
                blend(Color.blue(o), Color.blue(s) + shift[2], a))
        }
        b.setPixels(out, 0, w, x0, y0, w, h)
    }

    // A pixel far brighter or darker than all 8 neighbours is replaced by their average
    fun hot(b: Bitmap) {
        val w = b.width
        val h = b.height
        if (w < 3 || h < 3) return
        var cur = IntArray(w)
        var next = IntArray(w)
        b.getPixels(cur, 0, w, 0, 0, w, 1)
        var prev = cur.copyOf()
        b.getPixels(next, 0, w, 0, 1, w, 1)
        for (y in 0 until h) {
            val out = cur.copyOf()
            for (x in 1 until w - 1) {
                val p = cur[x]
                val l = lum(p)
                var lo = 255
                var hi = 0
                var r = 0
                var g = 0
                var bl = 0
                for (k in 0..7) {
                    val q = when (k) {
                        0 -> prev[x - 1]
                        1 -> prev[x]
                        2 -> prev[x + 1]
                        3 -> cur[x - 1]
                        4 -> cur[x + 1]
                        5 -> next[x - 1]
                        6 -> next[x]
                        else -> next[x + 1]
                    }
                    val ql = lum(q)
                    lo = min(lo, ql)
                    hi = max(hi, ql)
                    r += Color.red(q)
                    g += Color.green(q)
                    bl += Color.blue(q)
                }
                if (l > hi + 45 || l < lo - 45) out[x] = Color.argb(Color.alpha(p), r / 8, g / 8, bl / 8)
            }
            b.setPixels(out, 0, w, 0, y, w, 1)
            prev = cur
            cur = next
            next = IntArray(w)
            if (y + 2 < h) b.getPixels(next, 0, w, 0, y + 2, w, 1) else next = cur.copyOf()
        }
    }
}

fun detailPanel(context: Context, panel: LinearLayout, d: Detail, repairs: Int,
                redraw: () -> Unit, refill: () -> Unit, hot: () -> Unit, undoSpot: () -> Unit) {
    fun note(s: String) = panel.addView(TextView(context).apply {
        text = s
        setTextColor(Color.LTGRAY)
        setPadding(0, 16, 0, 8)
    })
    fun bar(name: String, low: Int, high: Int, start: Int, reset: Int, set: (Int) -> Unit) {
        val label = TextView(context)
        label.setTextColor(Color.WHITE)
        label.text = "$name  $start"
        val seek = SeekBar(context)
        seek.min = low
        seek.max = high
        seek.progress = start
        seek.tag = reset
        seek.setPadding(32, 16, 32, 32)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                if (!user) return
                set(p)
                label.text = "$name  $p"
                redraw()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        panel.addView(label)
        panel.addView(seek)
    }
    fun slider(name: String, i: Int) = bar(name, 0, 100, d.v[i], 0) { d.v[i] = it }
    fun buttons(vararg items: Pair<String, () -> Unit>) {
        val row = LinearLayout(context)
        for ((name, action) in items) row.addView(Button(context).apply {
            text = name
            isAllCaps = false
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(row)
    }

    note("Noise reduction keeps edges. Shadow weighting removes more noise from dark areas.")
    slider("Luminance noise reduction", 0)
    slider("Color noise reduction", 1)
    slider("More in shadows", 2)
    note("Sharpening")
    slider("Sharpen amount", 3)
    slider("Sharpen radius", 4)
    slider("Edges only (edge-aware)", 5)
    slider("Halo suppression", 6)
    slider("Multiscale detail", 9)
    note("Fixes")
    slider("Defringe (purple edges)", 7)
    slider("Dither (reduces banding)", 8)

    note("Detail view (preview only, never saved)")
    val names = listOf("Off", "High-pass", "Low-pass")
    buttons(*names.mapIndexed { i, n ->
        (if (d.view == i) "● $n" else n) to { d.view = i; redraw(); refill() }
    }.toTypedArray())

    note("Repair: tap a spot and the best matching nearby patch is copied over it. " +
        "$repairs repair(s) made.")
    bar("Spot size", 10, 200, d.size, 60) { d.size = it }
    buttons(
        (if (d.healing) "● Spot heal on" else "Spot heal") to { d.healing = !d.healing; refill() },
        "Undo repair" to { undoSpot() })
    buttons("Fix hot / dead pixels" to { hot() },
        "Reset detail" to { d.v.fill(0); d.view = 0; redraw(); refill() })
}
