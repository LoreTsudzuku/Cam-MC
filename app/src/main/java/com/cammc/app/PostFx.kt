package com.cammc.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.Paint
import android.graphics.Typeface
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.ExifInterface
import android.os.Build
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object PostFx {
    @Volatile
    var wbK: Int = 0

    @Volatile
    var wbTint: Int = 0

    @Volatile
    var wmMode: Int = 0

    @Volatile
    var wmLocation: Boolean = false

    @Volatile
    var wmInfo: Boolean = true

    @Volatile
    var wmDevice: String = Build.MODEL

    @Volatile
    var place: String = ""

    @Volatile
    var srcPath: String? = null

    val wmNames = arrayOf("OFF", "BAR", "DARK", "TEXT")

    fun resetWb() {
        wbK = 0
        wbTint = 0
    }

    private fun kelvinRgb(kelvin: Double): DoubleArray {
        val t = kelvin / 100.0
        val r: Double
        val g: Double
        val b: Double
        if (t <= 66.0) {
            r = 255.0
            g = 99.4708025861 * Math.log(t) - 161.1195681661
        } else {
            r = 329.698727446 * Math.pow(t - 60.0, -0.1332047592)
            g = 288.1221695283 * Math.pow(t - 60.0, -0.0755148492)
        }
        if (t >= 66.0) {
            b = 255.0
        } else if (t <= 19.0) {
            b = 1.0
        } else {
            b = 138.5177312231 * Math.log(t - 10.0) - 305.0447927307
        }
        return doubleArrayOf(
            r.coerceIn(1.0, 255.0), g.coerceIn(1.0, 255.0), b.coerceIn(1.0, 255.0)
        )
    }

    fun wbGains(): FloatArray? {
        if (wbK == 0 && wbTint == 0) return null
        val k = if (wbK == 0) 5500 else wbK
        val ref = kelvinRgb(5500.0)
        val c = kelvinRgb(k.toDouble())
        var gr = ref[0] / c[0]
        var gg = ref[1] / c[1]
        var gb = ref[2] / c[2]
        gg *= (1.0 - 0.35 * (wbTint / 100.0))
        val s = 1.0 / (0.299 * gr + 0.587 * gg + 0.114 * gb)
        gr = (gr * s).coerceIn(0.5, 2.0)
        gg = (gg * s).coerceIn(0.5, 2.0)
        gb = (gb * s).coerceIn(0.5, 2.0)
        return floatArrayOf(gr.toFloat(), gg.toFloat(), gb.toFloat())
    }

    fun previewMatrix(): ColorMatrix? {
        val g = wbGains() ?: return null
        return ColorMatrix(
            floatArrayOf(
                g[0], 0f, 0f, 0f, 0f,
                0f, g[1], 0f, 0f, 0f,
                0f, 0f, g[2], 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    fun applyWb(src: Bitmap): Bitmap {
        val g = wbGains() ?: return src
        val bmp = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true)
        val w = bmp.width
        val h = bmp.height
        val gr = (g[0] * 256f).toInt()
        val gg = (g[1] * 256f).toInt()
        val gb = (g[2] * 256f).toInt()
        val rows = max(16, 1_000_000 / w)
        val buf = IntArray(w * rows)
        var y = 0
        while (y < h) {
            val n = min(rows, h - y)
            bmp.getPixels(buf, 0, w, 0, y, w, n)
            for (i in 0 until w * n) {
                val p = buf[i]
                val r = min(255, (((p shr 16) and 255) * gr) shr 8)
                val gch = min(255, (((p shr 8) and 255) * gg) shr 8)
                val b = min(255, ((p and 255) * gb) shr 8)
                buf[i] = (p and (0xFF shl 24)) or (r shl 16) or (gch shl 8) or b
            }
            bmp.setPixels(buf, 0, w, 0, y, w, n)
            y += n
        }
        return bmp
    }

    private fun exifLine(path: String?): String {
        if (path == null) return ""
        return try {
            val ex = ExifInterface(path)
            val parts = ArrayList<String>()
            val f35 = ex.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
            if (f35 > 0) parts.add("${f35}mm")
            val fn = ex.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            if (fn > 0.0) parts.add("f/" + String.format(Locale.US, "%.1f", fn))
            val et = ex.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            if (et > 0.0) {
                parts.add(
                    if (et >= 0.5) String.format(Locale.US, "%.1fs", et)
                    else "1/" + Math.round(1.0 / et) + "s"
                )
            }
            val iso = ex.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0)
            if (iso > 0) parts.add("ISO$iso")
            parts.joinToString(" ")
        } catch (e: Exception) {
            ""
        }
    }

    private fun fit(p: Paint, text: String, startSize: Float, minSize: Float, maxW: Float): Float {
        var s = startSize
        p.textSize = s
        while (p.measureText(text) > maxW && s > minSize) {
            s *= 0.94f
            p.textSize = s
        }
        return s
    }

    fun watermark(ctx: Context, src: Bitmap, srcPath: String?): Bitmap {
        val mode = wmMode
        if (mode == 0) return src
        val w = src.width
        val h = src.height
        val unit = min(w, h) * 0.030f
        val dateText = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val info = if (wmInfo) exifLine(srcPath) else ""
        val placeText = if (wmLocation) place else ""
        val device = wmDevice
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val normal = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (mode == 3) {
            val bmp = if (src.isMutable) src else (src.copy(Bitmap.Config.ARGB_8888, true) ?: return src)
            val c = Canvas(bmp)
            paint.setShadowLayer(unit * 0.25f, 0f, unit * 0.08f, Color.argb(200, 0, 0, 0))
            paint.color = Color.WHITE
            val pad = unit * 1.2f
            var y = h - pad
            val lines = ArrayList<Triple<String, Float, Typeface>>()
            if (placeText.isNotEmpty()) lines.add(Triple(placeText, 0.95f, normal))
            lines.add(Triple(dateText, 0.95f, normal))
            if (info.isNotEmpty()) lines.add(Triple(info, 0.95f, normal))
            lines.add(Triple(device, 1.3f, bold))
            for (ln in lines) {
                paint.typeface = ln.third
                val sz = fit(paint, ln.first, unit * ln.second, unit * 0.5f, w - pad * 2f)
                paint.textSize = sz
                c.drawText(ln.first, pad, y, paint)
                y -= sz * 1.35f
            }
            return bmp
        }

        val dark = mode == 2
        val barH = (unit * 4.0f).toInt()
        val out = Bitmap.createBitmap(w, h + barH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(src, 0f, 0f, null)
        paint.style = Paint.Style.FILL
        paint.color = if (dark) Color.rgb(16, 16, 18) else Color.WHITE
        c.drawRect(0f, h.toFloat(), w.toFloat(), (h + barH).toFloat(), paint)
        val main = if (dark) Color.WHITE else Color.rgb(20, 20, 22)
        val sub = if (dark) Color.rgb(172, 172, 178) else Color.rgb(112, 112, 118)
        val pad = unit * 1.3f

        val er = unit * 1.05f
        val ecx = w - pad - er
        val ecy = h + barH / 2f
        paint.color = main
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit * 0.16f
        c.drawCircle(ecx, ecy, er, paint)
        c.drawCircle(ecx, ecy, er * 0.55f, paint)
        paint.style = Paint.Style.FILL
        c.drawCircle(ecx, ecy, er * 0.18f, paint)

        val rx = ecx - er - unit * 0.9f
        paint.typeface = normal
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = unit * 0.86f
        val rightW = max(paint.measureText(dateText), paint.measureText(placeText))
        val leftMax = rx - rightW - pad * 2f

        val top = h.toFloat()
        val barF = barH.toFloat()
        val twoLine = info.isNotEmpty()
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = bold
        paint.color = main
        val s1 = fit(paint, device, unit * 1.18f, unit * 0.55f, leftMax)
        paint.textSize = s1
        val y1 = if (twoLine) top + barF * 0.46f else top + barF / 2f + s1 * 0.35f
        c.drawText(device, pad, y1, paint)
        if (twoLine) {
            paint.typeface = normal
            paint.color = sub
            val s2 = fit(paint, info, unit * 0.86f, unit * 0.5f, leftMax)
            paint.textSize = s2
            c.drawText(info, pad, top + barF * 0.80f, paint)
        }

        paint.textAlign = Paint.Align.RIGHT
        paint.typeface = normal
        paint.textSize = unit * 0.86f
        if (placeText.isNotEmpty()) {
            paint.color = main
            c.drawText(dateText, rx, top + barF * 0.46f, paint)
            paint.color = sub
            c.drawText(placeText, rx, top + barF * 0.80f, paint)
        } else {
            paint.color = main
            c.drawText(dateText, rx, top + barF / 2f + unit * 0.3f, paint)
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun refreshLocation(ctx: Context) {
        if (!wmLocation) return
        Thread {
            try {
                val fine = ContextCompat.checkSelfPermission(
                    ctx, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val coarse = ContextCompat.checkSelfPermission(
                    ctx, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (!fine && !coarse) return@Thread
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                var best: Location? = null
                for (p in lm.getProviders(true)) {
                    val l = try {
                        lm.getLastKnownLocation(p)
                    } catch (e: SecurityException) {
                        null
                    }
                    val cur = best
                    if (l != null && (cur == null || l.time > cur.time)) best = l
                }
                val loc = best ?: return@Thread
                var text = String.format(Locale.US, "%.4f, %.4f", loc.latitude, loc.longitude)
                try {
                    val geo = Geocoder(ctx, Locale.getDefault())
                    val list = geo.getFromLocation(loc.latitude, loc.longitude, 1)
                    if (list != null && list.isNotEmpty()) {
                        val a = list[0]
                        val city = a.locality ?: a.subAdminArea ?: a.subLocality ?: a.adminArea
                        val parts = ArrayList<String>()
                        if (city != null) parts.add(city)
                        val country = a.countryName
                        if (country != null) parts.add(country)
                        if (parts.isNotEmpty()) text = parts.joinToString(", ")
                    }
                } catch (e: Exception) {
                }
                place = text
            } catch (t: Throwable) {
            }
        }.start()
    }
}
