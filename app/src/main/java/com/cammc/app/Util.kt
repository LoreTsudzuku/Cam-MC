package com.cammc.app

import android.hardware.camera2.CameraMetadata
import androidx.camera.core.ImageCapture
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

fun fNumber(p: Int): Float =
    (1.4 * Math.pow(16.0 / 1.4, p / 100.0)).toFloat()

fun fNumberToProgress(f: Float): Int =
    (Math.log(f / 1.4) / Math.log(16.0 / 1.4) * 100.0).toInt().coerceIn(0, 100)

fun expMap(p: Int, lo: Double, hi: Double): Double =
    lo * Math.pow(hi / lo, p / 100.0)

fun expInv(v: Double, lo: Double, hi: Double): Int =
    (Math.log(v / lo) / Math.log(hi / lo) * 100).toInt().coerceIn(0, 100)

fun fmtShutter(ns: Long): String {
    val s = ns / 1_000_000_000.0
    return if (s >= 0.5) String.format("%.1fs", s) else "1/" + Math.round(1.0 / s)
}

fun fmtZoom(r: Float): String {
    val rr = Math.round(r * 10f) / 10f
    return if (abs(rr - Math.round(rr).toFloat()) < 0.05f) "${Math.round(rr)}x"
    else String.format("%.1fx", rr)
}

fun awbName(m: Int): String = when (m) {
    CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "DAY"
    CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "CLOUD"
    CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "TUNGSTEN"
    CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "FLUOR"
    CameraMetadata.CONTROL_AWB_MODE_SHADE -> "SHADE"
    else -> "AUTO"
}

fun formatName(f: Int): String = when (f) {
    ImageCapture.OUTPUT_FORMAT_RAW -> "RAW"
    ImageCapture.OUTPUT_FORMAT_RAW_JPEG -> "RAW+JPG"
    else -> "JPEG"
}

fun parseNum(t: String): Double? {
    val s = t.trim().lowercase().replace(",", ".").replace("+", "")
    return s.toDoubleOrNull()
}

fun parseShutter(t: String): Double? {
    val s = t.trim().lowercase().replace(",", ".")
        .replace("sec", "").replace("s", "").replace(" ", "")
    if (s.isEmpty()) return null
    if (s.contains("/")) {
        val parts = s.split("/")
        if (parts.size != 2) return null
        val a = parts[0].toDoubleOrNull() ?: return null
        val b = parts[1].toDoubleOrNull() ?: return null
        if (b == 0.0) return null
        return a / b
    }
    return s.toDoubleOrNull()
}

fun parseRatio(t: String): Float? {
    val s = t.trim().replace(",", ".").replace("x", ":").replace("/", ":")
    if (s.contains(":")) {
        val parts = s.split(":")
        if (parts.size != 2) return null
        val a = parts[0].trim().toFloatOrNull() ?: return null
        val b = parts[1].trim().toFloatOrNull() ?: return null
        if (a <= 0f || b <= 0f) return null
        return min(a, b) / max(a, b)
    }
    val v = s.toFloatOrNull() ?: return null
    if (v <= 0f) return null
    return if (v > 1f) 1f / v else v
}
