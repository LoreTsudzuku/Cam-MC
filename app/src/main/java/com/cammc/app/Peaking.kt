package com.cammc.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlin.math.abs

class PeakAnalyzer(private val onMask: (Bitmap, Int) -> Unit) : ImageAnalysis.Analyzer {
    @Volatile
    var threshold: Int = 38
    private var last = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - last < 80L) return
            last = now
            val plane = image.planes[0]
            val buf = plane.buffer
            val rs = plane.rowStride
            val ps = plane.pixelStride
            val crop = image.cropRect
            val ow = crop.width() / 2
            val oh = crop.height() / 2
            if (ow < 8 || oh < 8) return
            val out = IntArray(ow * oh)
            val th = threshold
            val limit = buf.limit()
            for (oy in 1 until oh - 1) {
                val y = crop.top + oy * 2
                for (ox in 1 until ow - 1) {
                    val x = crop.left + ox * 2
                    val i = y * rs + x * ps
                    if (i - rs < 0 || i + rs >= limit) continue
                    val c = buf.get(i).toInt() and 0xFF
                    val l = buf.get(i - ps).toInt() and 0xFF
                    val r = buf.get(i + ps).toInt() and 0xFF
                    val u = buf.get(i - rs).toInt() and 0xFF
                    val d = buf.get(i + rs).toInt() and 0xFF
                    val lap = abs(4 * c - l - r - u - d)
                    if (lap > th) {
                        val a = (150 + (lap - th) * 3).coerceAtMost(255)
                        out[oy * ow + ox] = (a shl 24) or 0x39FF14
                    }
                }
            }
            val bmp = Bitmap.createBitmap(out, ow, oh, Bitmap.Config.ARGB_8888)
            onMask(bmp, image.imageInfo.rotationDegrees)
        } catch (e: Exception) {
        } finally {
            image.close()
        }
    }
}
