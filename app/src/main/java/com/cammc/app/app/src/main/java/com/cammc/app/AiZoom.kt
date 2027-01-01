package com.cammc.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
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
import kotlin.math.max
import kotlin.math.min

private class AiCancel : Exception()

private class Crop(val bmp: Bitmap, val fullW: Int, val fullH: Int)

@Volatile
private var aiCancel = false

private fun loadCrop(path: String, zoom: Float, maxIn: Int): Crop {
    val dec = BitmapRegionDecoder.newInstance(path, false)!!
    try {
        val w = dec.width
        val h = dec.height
        val cw = Math.round(w / zoom).coerceIn(16, w)
        val ch = Math.round(h / zoom).coerceIn(16, h)
        val x0 = (w - cw) / 2
        val y0 = (h - ch) / 2
        var sample = 1
        if (maxIn > 0) {
            while (cw / (sample * 2) >= maxIn) sample *= 2
        }
        val o = BitmapFactory.Options()
        o.inSampleSize = sample
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        val raw = dec.decodeRegion(Rect(x0, y0, x0 + cw, y0 + ch), o)
            ?: throw IllegalStateException("decode")
        var out = raw
        if (maxIn > 0 && raw.width > maxIn) {
            val nh = Math.round(raw.height * maxIn.toFloat() / raw.width)
            out = Bitmap.createScaledBitmap(raw, maxIn, max(1, nh), true)
            if (out !== raw) raw.recycle()
        }
        return Crop(out, w, h)
    } finally {
        try {
            dec.recycle()
        } catch (e: Exception) {
        }
    }
}

private fun plainZoom(path: String, zoom: Float): Bitmap {
    val c = loadCrop(path, zoom, 0)
    val out = Bitmap.createScaledBitmap(c.bmp, c.fullW, c.fullH, true)
    if (out !== c.bmp) c.bmp.recycle()
    return out
}

private fun tileStarts(len: Int, t: Int, stride: Int): List<Int> {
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

private fun aiUpscale(
    core: CamCore,
    model: String,
    file: File,
    zoom: Float,
    maxIn: Int,
    progress: (String) -> Unit
): Bitmap {
    val crop = loadCrop(file.path, zoom, maxIn)
    val src = crop.bmp
    val inW = src.width
    val inH = src.height
    val px = IntArray(inW * inH)
    src.getPixels(px, 0, inW, 0, 0, inW, inH)
    src.recycle()

    val bytes = core.assets.open(model).use { it.readBytes() }
    val mb = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
    mb.put(bytes)
    mb.rewind()
    val opts = Interpreter.Options()
    opts.setNumThreads(4)
    val interp = Interpreter(mb, opts)
    try {
        if (interp.getInputTensor(0).dataType() != DataType.FLOAT32) {
            throw IllegalStateException("Model type")
        }
        val ins = interp.getInputTensor(0).shape()
        val outs = interp.getOutputTensor(0).shape()
        val th = ins[1]
        val tw = ins[2]
        val oh = outs[1]
        val ow = outs[2]
        val scale = ow / tw
        if (th != tw || oh != ow || scale < 2 || inW < tw || inH < th) {
            throw IllegalStateException("Model shape")
        }
        val m = max(2, tw / 12)
        val stride = tw - 2 * m
        val xs = tileStarts(inW, tw, stride)
        val ys = tileStarts(inH, th, stride)
        val total = xs.size * ys.size
        val inter = Bitmap.createBitmap(inW * scale, inH * scale, Bitmap.Config.ARGB_8888)
        val inBuf = ByteBuffer.allocateDirect(4 * tw * th * 3).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(4 * ow * oh * 3).order(ByteOrder.nativeOrder())
        val outF = FloatArray(ow * oh * 3)
        var done = 0
        val t0 = SystemClock.elapsedRealtime()

        for (ty in ys) {
            for (tx in xs) {
                if (aiCancel) throw AiCancel()
                inBuf.rewind()
                for (y in 0 until th) {
                    val row = (ty + y) * inW + tx
                    for (x in 0 until tw) {
                        val p = px[row + x]
                        inBuf.putFloat(((p shr 16) and 255).toFloat())
                        inBuf.putFloat(((p shr 8) and 255).toFloat())
                        inBuf.putFloat((p and 255).toFloat())
                    }
                }
                inBuf.rewind()
                outBuf.rewind()
                interp.run(inBuf, outBuf)
                outBuf.rewind()
                outBuf.asFloatBuffer().get(outF)

                val l = if (tx == 0) 0 else m
                val r = if (tx + tw >= inW) tw else tw - m
                val tp = if (ty == 0) 0 else m
                val bt = if (ty + th >= inH) th else th - m
                val rw = (r - l) * scale
                val rh = (bt - tp) * scale
                val res = IntArray(rw * rh)
                for (yy in 0 until rh) {
                    val sy = tp * scale + yy
                    for (xx in 0 until rw) {
                        val sx = l * scale + xx
                        val i = (sy * ow + sx) * 3
                        val cr = outF[i].toInt().coerceIn(0, 255)
                        val cg = outF[i + 1].toInt().coerceIn(0, 255)
                        val cb = outF[i + 2].toInt().coerceIn(0, 255)
                        res[yy * rw + xx] = (255 shl 24) or (cr shl 16) or (cg shl 8) or cb
                    }
                }
                inter.setPixels(res, 0, rw, (tx + l) * scale, (ty + tp) * scale, rw, rh)
                done++
                if (done == 3 || (done < 3 && done == total)) {
                    val avg = (SystemClock.elapsedRealtime() - t0) / done
                    val est = avg * total / 1000L
                    val txt = if (est >= 90L) "${(est + 30L) / 60L} min" else "$est s"
                    core.runOnUiThread {
                        core.say("AI ZOOM: about $txt left. Tap the circle to cancel", true)
                    }
                }
                progress("${done * 100 / total}%")
            }
        }
        val fin = Bitmap.createScaledBitmap(inter, crop.fullW, crop.fullH, true)
        if (fin !== inter) inter.recycle()
        return fin
    } finally {
        interp.close()
    }
}

private fun findModel(core: CamCore): String? {
    return try {
        val names = core.assets.list("")
        names?.firstOrNull { it.endsWith(".tflite", ignoreCase = true) }
    } catch (e: Exception) {
        null
    }
}

internal object AiZoom {
    var index = 0
    private val levels = intArrayOf(0, 640, 960, 1280)
    private val names = arrayOf("OFF", "FAST", "NORMAL", "HIGH")

    fun label(): String = if (index == 0) "AI ZOOM" else "AI ZOOM " + names[index]

    fun reset() {
        index = 0
    }

    fun cycle(core: CamCore) {
        LongExp.reset()
        NightSr.reset()
        Boost.reset()
        index = (index + 1) % levels.size
        core.refreshButtons()
        core.say(
            if (index == 0) "AI ZOOM off"
            else "AI ZOOM ${names[index]}: zoom in first (1.5x or more), hold steady, press CLICK. The app shows a time estimate. Tap the circle to cancel",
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
        val model = findModel(core)
        if (model == null) {
            core.say("AI model not found. Upload the .tflite file into app/src/main/assets on GitHub", true)
            return true
        }
        val zoom = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
        if (zoom < 1.3f) {
            core.say("AI ZOOM needs zoom of 1.5x or more. Tap the 1x button or pinch to zoom first", true)
            return true
        }
        val maxIn = levels[index]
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
                    process(core, model, tf, zoom, maxIn, stamp)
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
        maxIn: Int,
        stamp: String
    ) {
        aiCancel = false
        core.merging = true
        core.showBusy("0%")
        core.statusCircle.setOnClickListener {
            aiCancel = true
            core.say("Cancelling...")
        }
        Thread {
            var ok = false
            var msg = ""
            try {
                val deg = Saver.orientationDegrees(file.path)
                val bmp = aiUpscale(core, model, file, zoom, maxIn) { s ->
                    core.runOnUiThread { core.statusCircle.setBusy(s) }
                }
                ok = Saver.saveFinal(core, bmp, deg, "AIZOOM_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the photo"
            } catch (c: AiCancel) {
                msg = "AI ZOOM cancelled"
            } catch (t: Throwable) {
                try {
                    val deg = Saver.orientationDegrees(file.path)
                    val plain = plainZoom(file.path, zoom)
                    ok = Saver.saveFinal(core, plain, deg, "ZOOM_$stamp", "Pictures/CamMC")
                    msg = "AI failed (${t.javaClass.simpleName}). Saved a normal zoom photo instead"
                } catch (e: Throwable) {
                    msg = "AI ZOOM failed (${t.javaClass.simpleName})"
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
