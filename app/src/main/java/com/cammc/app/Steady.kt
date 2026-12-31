package com.cammc.app

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.camera.core.ImageCapture
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

internal object Shake : SensorEventListener {
    @Volatile
    var level = 0f
    var onLevel: ((Float) -> Unit)? = null
    private var mgr: SensorManager? = null
    private var running = false

    fun hasSensor(ctx: Context): Boolean {
        val m = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        return m.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
    }

    fun start(ctx: Context) {
        if (running) return
        val m = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val s = m.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        mgr = m
        m.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
        running = true
    }

    fun stop() {
        try {
            mgr?.unregisterListener(this)
        } catch (e: Exception) {
        }
        running = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        val mag = sqrt(x * x + y * y + z * z)
        level = level * 0.8f + mag * 0.2f
        onLevel?.invoke(level)
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}

class ShakeMeterView(context: Context) : View(context) {
    private val dens = context.resources.displayMetrics.density
    private var v = 0f
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun set(level: Float) {
        v = level
        postInvalidateOnAnimation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((124 * dens).toInt(), (30 * dens).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        bgPaint.color = Color.argb(125, 8, 10, 14)
        canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, bgPaint)
        val steady = v < 0.05f
        val col = when {
            steady -> Color.rgb(52, 199, 89)
            v < 0.16f -> Color.rgb(255, 159, 10)
            else -> Color.rgb(255, 69, 58)
        }
        textPaint.color = col
        textPaint.textSize = 9.5f * dens
        canvas.drawText(if (steady) "STEADY" else "HOLD STILL", 12f * dens, 12.5f * dens, textPaint)
        val x0 = 12f * dens
        val x1 = w - 12f * dens
        val y = h - 8f * dens
        barPaint.color = Color.argb(70, 255, 255, 255)
        barPaint.strokeWidth = 4f * dens
        barPaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x0, y, x1, y, barPaint)
        val frac = (1f - v / 0.5f).coerceIn(0.04f, 1f)
        barPaint.color = col
        canvas.drawLine(x0, y, x0 + (x1 - x0) * frac, y, barPaint)
    }
}

internal object Stab {
    var steadyOn = false
    var bestIndex = 0
    private val counts = intArrayOf(0, 3, 5)
    private var waiting = false
    private var passing = false

    fun steadyLabel(): String = if (steadyOn) "STEADY ON" else "STEADY"

    fun bestLabel(): String = if (bestIndex == 0) "BEST OF N" else "BEST OF " + counts[bestIndex]

    fun clearBest() {
        bestIndex = 0
    }

    fun reset() {
        steadyOn = false
        bestIndex = 0
        waiting = false
        Shake.stop()
    }

    fun toggleSteady(core: CamCore) {
        if (!steadyOn && !Shake.hasSensor(core)) {
            core.say("This phone has no gyroscope, so STEADY is not available", true)
            return
        }
        steadyOn = !steadyOn
        if (steadyOn) Shake.start(core) else Shake.stop()
        core.refreshButtons()
        core.say(
            if (steadyOn) "STEADY: press CLICK and the photo fires at the steadiest moment (up to 2 seconds)"
            else "STEADY off",
            true
        )
    }

    fun cycleBest(core: CamCore) {
        LongExp.reset()
        NightSr.reset()
        Boost.reset()
        AiZoom.reset()
        bestIndex = (bestIndex + 1) % counts.size
        core.refreshButtons()
        core.say(
            if (bestIndex == 0) "BEST OF N off"
            else "BEST OF ${counts[bestIndex]}: takes ${counts[bestIndex]} quick frames and keeps the sharpest. It replaces BKT modes while on",
            true
        )
    }

    fun capture(core: CamCore): Boolean {
        if (waiting) return true
        if (steadyOn && !passing) {
            startWait(core)
            return true
        }
        if (bestIndex != 0) return runBest(core)
        return false
    }

    private fun startWait(core: CamCore) {
        waiting = true
        Shake.start(core)
        core.showBusy("...")
        core.say("Hold still: waiting for the steadiest moment")
        val h = Handler(Looper.getMainLooper())
        val t0 = SystemClock.elapsedRealtime()
        var stable = 0
        val r = object : Runnable {
            override fun run() {
                if (!waiting) return
                if (Shake.level < 0.05f) stable++ else stable = 0
                val late = SystemClock.elapsedRealtime() - t0 > 2000L
                if (stable >= 5 || late) {
                    waiting = false
                    core.hideBusy()
                    passing = true
                    try {
                        core.doCapture()
                    } finally {
                        passing = false
                    }
                } else {
                    h.postDelayed(this, 25L)
                }
            }
        }
        h.postDelayed(r, 60L)
    }

    private fun runBest(core: CamCore): Boolean {
        if (core.formatList[core.formatIndex] != ImageCapture.OUTPUT_FORMAT_JPEG) {
            core.say("BEST OF N needs JPEG. Tap FORMAT to switch to JPEG.", true)
            return true
        }
        if (core.camera == null) return true
        val n = counts[bestIndex]
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val temps = ArrayList<File>()
        val handler = Handler(Looper.getMainLooper())
        var i = 0

        core.bracketing = true
        core.sfx.shutter()
        core.sfx.enabled = false
        core.showBusy("...")

        fun restore() {
            core.sfx.enabled = core.soundOn
            core.bracketing = false
            core.refreshButtons()
        }

        fun next() {
            if (i >= n) {
                restore()
                pick(core, temps, stamp)
                return
            }
            core.showBusy("${i + 1}/$n")
            handler.postDelayed({
                val tf = File(core.cacheDir, "bn_${stamp}_$i.jpg")
                core.shootToFile(tf) { ok ->
                    if (ok) {
                        temps.add(tf)
                        i++
                        next()
                    } else {
                        restore()
                        core.hideBusy()
                        temps.forEach { it.delete() }
                    }
                }
            }, if (i == 0) 150L else 40L)
        }

        next()
        return true
    }

    private fun pick(core: CamCore, files: List<File>, stamp: String) {
        core.merging = true
        core.showBusy("...")
        Thread {
            var ok = false
            var msg = ""
            try {
                val best = pickRef(files)
                val f = files[best]
                val deg = Saver.orientationDegrees(f.path)
                val opts = BitmapFactory.Options()
                opts.inMutable = true
                val bmp = BitmapFactory.decodeFile(f.path, opts)
                    ?: throw IllegalStateException("decode")
                ok = Saver.saveFinal(core, bmp, deg, "BEST_$stamp", "Pictures/CamMC")
                if (!ok) msg = "Could not save the photo"
            } catch (t: Throwable) {
                try {
                    Saver.copyFileToGallery(core, files[0], "BEST_${stamp}_1", "Pictures/CamMC")
                } catch (e: Throwable) {
                }
                msg = "BEST OF N failed (${t.javaClass.simpleName}). First frame saved"
            }
            files.forEach { it.delete() }
            core.runOnUiThread {
                core.merging = false
                if (ok) core.finishOk() else core.finishFail(msg)
            }
        }.start()
    }
}
