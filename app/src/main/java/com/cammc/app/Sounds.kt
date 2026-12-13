package com.cammc.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaActionSound
import android.media.SoundPool
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class SoundFx(context: Context) {
    private val rate = 22050
    var enabled = true
    private val pool: SoundPool
    private val ids = HashMap<String, Int>()
    private val ready = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val action = MediaActionSound()

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) ready.add(id)
        }
        try {
            action.load(MediaActionSound.SHUTTER_CLICK)
        } catch (e: Exception) {
        }
        load(context, "tick", tickSamples())
        load(context, "tap", tapSamples())
        load(context, "done", doneSamples())
    }

    private fun load(context: Context, name: String, samples: ShortArray) {
        try {
            val f = File(context.cacheDir, "sfx_$name.wav")
            f.writeBytes(wav(samples))
            ids[name] = pool.load(f.absolutePath, 1)
        } catch (e: Exception) {
        }
    }

    private fun play(name: String, vol: Float) {
        if (!enabled) return
        val id = ids[name] ?: return
        if (!ready.contains(id)) return
        pool.play(id, vol, vol, 1, 0, 1f)
    }

    fun tick() = play("tick", 0.5f)

    fun tap() = play("tap", 0.6f)

    fun done() = play("done", 0.5f)

    fun shutter() {
        if (!enabled) return
        try {
            action.play(MediaActionSound.SHUTTER_CLICK)
        } catch (e: Exception) {
        }
    }

    fun release() {
        try {
            pool.release()
            action.release()
        } catch (e: Exception) {
        }
    }

    private fun synth(durationMs: Int, f: (Float) -> Float): ShortArray {
        val n = rate * durationMs / 1000
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i / rate.toFloat()
            val v = f(t).coerceIn(-1f, 1f)
            out[i] = (v * 32767f).toInt().toShort()
        }
        return out
    }

    private fun tickSamples(): ShortArray = synth(24) { t ->
        val env = exp(-t * 230f)
        (sin(2f * PI.toFloat() * 2800f * t) * 0.7f + (Random.nextFloat() - 0.5f) * 0.5f) * env * 0.6f
    }

    private fun tapSamples(): ShortArray = synth(32) { t ->
        val env = exp(-t * 140f)
        val thump = sin(2f * PI.toFloat() * 180f * t) * exp(-t * 90f) * 0.5f
        (sin(2f * PI.toFloat() * 1300f * t) * 0.6f * env + thump) * 0.7f
    }

    private fun doneSamples(): ShortArray = synth(260) { t ->
        val first = t < 0.12f
        val tt = if (first) t else t - 0.12f
        val f = if (first) 880f else 1320f
        val env = exp(-tt * 14f) * min(1f, tt * 400f)
        sin(2f * PI.toFloat() * f * tt) * env * 0.5f
    }

    private fun wav(samples: ShortArray): ByteArray {
        val dataLen = samples.size * 2
        val b = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray())
        b.putInt(36 + dataLen)
        b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray())
        b.putInt(16)
        b.putShort(1)
        b.putShort(1)
        b.putInt(rate)
        b.putInt(rate * 2)
        b.putShort(2)
        b.putShort(16)
        b.put("data".toByteArray())
        b.putInt(dataLen)
        for (s in samples) b.putShort(s)
        return b.array()
    }
}
