package com.cammc.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.ImageCapture
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private class AiCancel : Exception()

private class AiCrop(val bmp: Bitmap, val fullW: Int, val fullH: Int)

@Volatile
private var aiCancel = false

private fun aiDims(path: String): IntArray {
    val o = BitmapFactory.Options()
    o.inJustDecodeBounds = true
    BitmapFactory.decodeFile(path, o)
    return intArrayOf(o.outWidth, o.outHeight)
}

private fun aiLoadCrop(path: String, zoom: Float, targetW: Int): AiCrop {
    val dec = BitmapRegionDecoder.newInstance(path, false)!!
    try {
        val w = dec.width
        val h = dec.height
        val cw = Math.round(w / zoom).coerceIn(16, w)
        val ch = Math.round(h / zoom).coerceIn(16, h)
        val x0 = (w - cw) / 2
        val y0 = (h - ch) / 2
        var sample = 1
        if (targetW > 0) {
            while (cw / (sample * 2) >= targetW) sample *= 2
        }
        val o = BitmapFactory.Options()
        o.inSampleSize = sample
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        val raw = dec.decodeRegion(Rect(x0, y0, x0 + cw, y0 + ch), o)
            ?: throw IllegalStateException("decode")
        var out = raw
        if (targetW > 0 && raw.width != targetW) {
            val nh = Math.round(raw.height * targetW.toFloat() / raw.width)
            out = Bitmap.createScaledBitmap(raw, targetW, max(1, nh), true)
            if (out !== raw) raw.recycle()
        }
        return AiCrop(out, w, h)
    } finally {
        try {
            dec.recycle()
        } catch (e: Exception) {
        }
    }
}

private fun aiPlainZoom(path: String, zoom: Float): Bitmap {
    val c = aiLoadCrop(path, zoom, 0)
    val out = Bitmap.createScaledBitmap(c.bmp, c.fullW, c.fullH, true)
    if (out !== c.bmp) c.bmp.recycle()
    return out
}

private fun aiPatch(path: String, tw: Int, th: Int): IntArray {
    val dec = BitmapRegionDecoder.newInstance(path, false)!!
    try {
        val x0 = max(0, (dec.width - tw) / 2)
        val y0 = max(0, (dec.height - th) / 2)
        val o = BitmapFactory.Options()
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        val b = dec.decodeRegion(Rect(x0, y0, x0 + tw, y0 + th), o)
            ?: throw IllegalStateException("decode")
        val px = IntArray(tw * th)
        b.getPixels(px, 0, tw, 0, 0, min(tw, b.width), min(th, b.height))
        b.recycle()
        return px
    } finally {
        try {
            dec.recycle()
        } catch (e: Exception) {
        }
    }
}

private fun aiStarts(len: Int, t: Int, stride: Int): List<Int> {
    val l = ArrayList<Int>()
    var x = 0
    while (true) {
        val s = min(x, len - t)
        l.add(s)
        if (s + t >= len) break
        x += stride
    }
    return l
}

private fun aiLuma(p: Int): Int =
    (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 151 + (p and 255) * 28) shr 8

private fun aiIsFlat(px: IntArray, inW: Int, tx: Int, ty: Int, tw: Int, th: Int): Boolean {
    var sum = 0L
    var n = 0
    var y = ty
    while (y < ty + th - 2) {
        var x = tx
        while (x < tx + tw - 2) {
            val a = aiLuma(px[y * inW + x])
            val b = aiLuma(px[y * inW + x + 2])
            val c = aiLuma(px[(y + 2) * inW + x])
            sum += abs(a - b) + abs(a - c)
            n++
            x += 3
        }
        y += 3
    }
    return n > 0 && sum.toFloat() / n < 4f
}

private fun aiEta(s: Long): String = if (s >= 90L) "${(s + 30L) / 60L} min" else "$s s"

private class AiRunner(
    val interp: Interpreter,
    val tw: Int,
    val th: Int,
    val ow: Int,
    val oh: Int
) {
    private val inBuf = ByteBuffer.allocateDirect(4 * tw * th * 3).order(ByteOrder.nativeOrder())
    private val outBuf = ByteBuffer.allocateDirect(4 * ow * oh * 3).order(ByteOrder.nativeOrder())
    val outF = FloatArray(ow * oh * 3)
    var inScale = 1f
    var outScale = 1f

    fun run(px: IntArray, inW: Int, tx: Int, ty: Int) {
        inBuf.rewind()
        for (y in 0 until th) {
            val row = (ty + y) * inW + tx
            for (x in 0 until tw) {
                val p = px[row + x]
                inBuf.putFloat(((p shr 16) and 255) * inScale)
                inBuf.putFloat(((p shr 8) and 255) * inScale)
                inBuf.putFloat((p and 255) * inScale)
            }
        }
        inBuf.rewind()
        outBuf.rewind()
        interp.run(inBuf, outBuf)
        outBuf.rewind()
        outBuf.asFloatBuffer().get(outF)
    }

    fun outMean(): Float {
        var s = 0.0
        for (v in outF) s += v
        return (s / outF.size).toFloat() * outScale
    }
}

private fun aiFindModel(core: CamCore): String? {
    return try {
        val names = core.assets.list("")?.filter { it.endsWith(".tflite", ignoreCase = true) }
            ?: return null
        names.firstOrNull { it.contains("x4v3", true) || it.contains("general", true) }
            ?: names.firstOrNull()
    } catch (e: Exception) {
        null
    }
}

private fun aiUpscale(
    core: CamCore,
    model: String,
    file: File,
    zoom: Float,
    budgetMs: Long,
    progress: (String) -> Unit
): Bitmap {
    val bytes = core.assets.open(model).use { it.readBytes() }
    val mb = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
    mb.put(bytes)
    mb.rewind()
    val opts = Interpreter.Options()
    opts.setNumThreads(max(2, min(4, Runtime.getRuntime().availableProcessors())))
    val interp = Interpreter(mb, opts)
    try {
        if (interp.getInputTensor(0).dataType() != DataType.FLOAT32) {
            throw IllegalStateException("Model type")
        }
        val ins = interp.getInputTensor(0).shape()
        val outs = interp.getOutputTensor(0).shape()
        if (ins.size != 4 || outs.size != 4 || ins[3] != 3 || outs[3] != 3) {
            throw IllegalStateException("Model layout")
        }
        val th = ins[1]
        val tw = ins[2]
        val oh = outs[1]
        val ow = outs[2]
        val scale = ow / tw
        if (th != tw || oh != ow || scale < 2 || oh != th * scale) {
            throw IllegalStateException("Model shape")
        }
        val runner = AiRunner(interp, tw, th, ow, oh)

        core.runOnUiThread { core.say("AI ZOOM: measuring your phone's speed...") }
        val patch = aiPatch(file.path, tw, th)
        var inMean = 0.0
        for (p in patch) {
            inMean += ((p shr 16) and 255) + ((p shr 8) and 255) + (p and 255)
        }
        inMean /= (patch.size * 3.0)
        runner.inScale = 1f / 255f
        runner.outScale = 255f
        runner.run(patch, tw, 0, 0)
        val mA = runner.outMean().toDouble()
        runner.inScale = 1f
        runner.outScale = 1f
        runner.run(patch, tw, 0, 0)
        val mB = runner.outMean().toDouble()
        val eA = if (mA.isNaN()) 1e9 else abs(mA - inMean)
        val eB = if (mB.isNaN()) 1e9 else abs(mB - inMean)
        if (eA < eB) {
            runner.inScale = 1f / 255f
            runner.outScale = 255f
        } else {
            runner.inScale = 1f
            runner.outScale = 1f
        }
        val tb = SystemClock.elapsedRealtime()
        runner.run(patch, tw, 0, 0)
        val tileMs = max(1L, SystemClock.elapsedRealtime() - tb)

        val dims = aiDims(file.path)
        val cropW = Math.round(dims[0] / zoom).coerceIn(16, dims[0])
        val cropH = Math.round(dims[1] / zoom).coerceIn(16, dims[1])
        val m = max(2, tw / 12)
        val stride = tw - 2 * m
        val cap = min(cropW, 1600)
        var w = cap
        var found = false
        while (w >= 384) {
            val h = Math.round(cropH.toFloat() * w / cropW)
            if (w >= tw && h >= th) {
                val nx = ceil((w - tw).toFloat() / stride).toInt() + 1
                val ny = ceil((h - th).toFloat() / stride).toInt() + 1
                if (nx.toLong() * ny * tileMs * 0.85 <= budgetMs) {
                    found = true
                    break
                }
            }
            w -= 32
        }
        if (!found) w = min(cap, 384)

        val crop = aiLoadCrop(file.path, zoom, w)
        val src = crop.bmp
        val inW = src.width
        val inH = src.height
        if (inW < tw || inH < th) throw IllegalStateException("Model shape")
        val xs = aiStarts(inW, tw, stride)
        val ys = aiStarts(inH, th, stride)
        val total = xs.size * ys.size
        val estS = (total * tileMs * 0.85 / 1000.0).toLong()
        val heavy = !found && estS * 1000L > budgetMs * 3L / 2L
        core.runOnUiThread {
            core.say(
                "AI ZOOM: about ${aiEta(estS)}. Tap the circle to cancel" +
                    (if (heavy) "\nThis model is heavy for your phone. A lighter model would be faster" else ""),
                true
            )
        }

        val px = IntArray(inW * inH)
        src.getPixels(px, 0, inW, 0, 0, inW, inH)
        val inter = Bitmap.createBitmap(inW * scale, inH * scale, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(inter)
        canvas.drawBitmap(src, null, Rect(0, 0, inW * scale, inH * scale), Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()

        var done = 0
        val t0 = SystemClock.elapsedRealtime()
        for (ty in ys) {
            for (tx in xs) {
                if (aiCancel) throw AiCancel()
                val l = if (tx == 0) 0 else m
                val r = if (tx + tw >= inW) tw else tw - m
                val tp = if (ty == 0) 0 else m
                val bt = if (ty + th >= inH) th else th - m
                if (!aiIsFlat(px, inW, tx, ty, tw, th)) {
                    runner.run(px, inW, tx, ty)
                    val rw = (r - l) * scale
                    val rh = (bt - tp) * scale
                    val res = IntArray(rw * rh)
                    val of = runner.outF
                    val os = runner.outScale
                    for (yy in 0 until rh) {
                        val sy = tp * scale + yy
                        for (xx in 0 until rw) {
                            val sx = l * scale + xx
                            val i = (sy * ow + sx) * 3
                            val cr = (of[i] * os).toInt().coerceIn(0, 255)
                            val cg = (of[i + 1] * os).toInt().coerceIn(0, 255)
                            val cb = (of[i + 2] * os).toInt().coerceIn(0, 255)
                            res[yy * rw + xx] = (255 shl 24) or (cr shl 16) or (cg shl 8) or cb
                        }
                    }
                    inter.setPixels(res, 0, rw, (tx + l) * scale, (ty + tp) * scale, rw, rh)
                }
                done++
                if (done == 6 && total > 12) {
                    val avg = (SystemClock.elapsedRealtime() - t0) / done
                    val left = avg * (total - done) / 1000L
                    core.runOnUiThread {
                        core.say("AI ZOOM: about ${aiEta(left)} left. Tap the circle to cancel", true)
                    }
                }
                progress("${done * 100 / total}%")
            }
        }
        if (inter.width == crop.fullW && inter.height == crop.fullH) return inter
        val fin = Bitmap.createScaledBitmap(inter, crop.fullW, crop.fullH, true)
        if (fin !== inter) inter.recycle()
        return fin
    } finally {
        interp.close()
    }
}

internal object AiZoom {
    var index = 0
    private val budgets = longArrayOf(0L, 20_000L, 45_000L, 90_000L)
    private val names = arrayOf("OFF", "QUICK", "BALANCED", "BEST")

    fun label(): String = if (index == 0) "AI ZOOM" else "AI ZOOM " + names[index]

    fun reset() {
        index = 0
    }

    fun cycle(core: CamCore) {
        LongExp.reset()
        NightSr.reset()
        Boost.reset()
        Stab.clearBest()
        index = (index + 1) % names.size
        core.refreshButtons()
        core.say(
            if (index == 0) "AI ZOOM off"
            else "AI ZOOM ${names[index]}: about ${budgets[index] / 1000L} seconds. Zoom in first (1.5x or more), hold steady, press CLICK. Tap the circle to cancel",
            true
        )
    }

    fun capture(core: CamCore): Boolean {
        if (index == 0) return false
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            core.say("AI ZOOM needs JPEG. Tap FORMAT to switch to JPEG.", true)
            return true
        }
        val cam = core.camera ?: return true
        val model = aiFindModel(core)
        if (model == null) {
            core.say("AI model not found. Upload the .tflite file into app/src/main/assets on GitHub", true)
            return true
        }
        val zoom = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
        if (zoom < 1.3f) {
            core.say("AI ZOOM needs zoom of 1.5x or more. Tap the 1x button or pinch to zoom first", true)
            return true
        }
        val budget = budgets[index]
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val tf = File(core.cacheDir, "ai_$stamp.jpg")

        core.bracketing = true
        core.showBusy("...")
        core.say("Hold steady: capturing the full frame", true)
        try {
            cam.cameraControl.setZoomRatio(1f)
        } catch (e: Exception) {
        }
        Handler(Looper.getMainLooper()).postDelayed({
            core.shootToFile(tf) { ok ->
                try {
                    cam.cameraControl.setZoomRatio(zoom)
                } catch (e: Exception) {
                }
                core.bracketing = false
                if (!ok) {
                    tf.delete()
                    core.hideBusy()
                } else {
                    process(core, model, tf, zoom, budget, stamp)
                }
            }
        }, 700L)
        return true
    }

    private fun process(
        core: CamCore,
        model: String,
        file: File,
        zoom: Float,
        budget: Long,
        stamp: String
    ) {
        aiCancel = false
        core.merging = true
        core.showBusy("...")
        core.statusCircle.setOnClickListener {
            aiCancel = true
            core.say("Cancelling...")
        }
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = Saver.orientationDegrees(file.path)
                val bmp = aiUpscale(core, model, file, zoom, budget) { s ->
                    core.runOnUiThread { core.statusCircle.setBusy(s) }
                }
                ok = Saver.saveFinal(core, bmp, deg, "AIZOOM_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the photo"
            } catch (c: AiCancel) {
                msg = "AI ZOOM cancelled"
            } catch (t: Throwable) {
                try {
                    val deg = Saver.orientationDegrees(file.path)
                    val plain = aiPlainZoom(file.path, zoom)
                    ok = Saver.saveFinal(core, plain, deg, "ZOOM_$stamp", "Pictures/CamMC")
                    msg = "AI failed (${t.javaClass.simpleName}: ${(t.message ?: "").take(60)}). Saved a normal zoom photo instead"
                } catch (e: Throwable) {
                    msg = "AI ZOOM failed (${t.javaClass.simpleName}: ${(t.message ?: "").take(60)})"
                }
            }
            file.delete()
            core.runOnUiThread {
                core.merging = false
                core.statusCircle.setOnClickListener(null)
                core.statusCircle.isClickable = false
                if (ok) {
                    core.finishOk()
                    if (msg.isNotEmpty()) core.say(msg, true)
                } else {
                    core.finishFail(msg)
                }
            }
        }.start()
    }
}
