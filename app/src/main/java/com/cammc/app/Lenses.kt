package com.cammc.app

import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraFilter
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import kotlin.math.abs
import kotlin.math.sqrt

@OptIn(ExperimentalCamera2Interop::class)
object Lenses {
    class Result(val opts: List<LensOpt>, val startIndex: Int)

    fun idOf(info: CameraInfo): String? = try {
        Camera2CameraInfo.from(info).cameraId
    } catch (e: Exception) {
        null
    }

    private fun isBack(info: CameraInfo): Boolean = try {
        Camera2CameraInfo.from(info).getCameraCharacteristic(
            CameraCharacteristics.LENS_FACING
        ) == CameraCharacteristics.LENS_FACING_BACK
    } catch (e: Exception) {
        false
    }

    private fun eqMmOf(info: CameraInfo): Float = try {
        val c2 = Camera2CameraInfo.from(info)
        val f = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val s = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (f == null || f.isEmpty() || s == null) 0f
        else {
            val diag = sqrt(s.width * s.width + s.height * s.height)
            if (diag <= 0f) 0f else f[0] * 43.27f / diag
        }
    } catch (e: Exception) {
        0f
    }

    fun selectorFor(o: LensOpt): CameraSelector {
        val id = o.cameraId ?: return CameraSelector.DEFAULT_BACK_CAMERA
        return CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_BACK)
            .addCameraFilter(CameraFilter { infos -> infos.filter { idOf(it) == id } })
            .build()
    }

    fun scan(provider: ProcessCameraProvider): Result {
        val list = ArrayList<LensOpt>()
        var startIndex = 0
        try {
            val defInfo = provider.getCameraInfo(CameraSelector.DEFAULT_BACK_CAMERA)
            val defId = idOf(defInfo)
            val defEq = eqMmOf(defInfo)
            val cand = ArrayList<Pair<String?, Float>>()
            cand.add(Pair(defId, defEq))
            if (defEq > 0f) {
                for (info in provider.availableCameraInfos) {
                    if (!isBack(info)) continue
                    val id = idOf(info) ?: continue
                    if (id == defId) continue
                    val eq = eqMmOf(info)
                    if (eq <= 0f) continue
                    if (cand.any { it.second > 0f && abs(it.second - eq) / eq < 0.05f }) continue
                    cand.add(Pair(id, eq))
                }
            }
            for (c in cand) {
                val ratio = if (defEq > 0f && c.second > 0f) c.second / defEq else 1f
                list.add(LensOpt(c.first, 1f, c.second, fmtZoom(ratio)))
            }
            val minZ = defInfo.zoomState.value?.minZoomRatio ?: 1f
            if (defEq > 0f && minZ < 0.95f && cand.none { it.second < defEq * 0.9f }) {
                list.add(LensOpt(defId, minZ, defEq * minZ, fmtZoom(minZ)))
            }
            list.sortBy { it.eqMm }
            startIndex = list.indexOfFirst { it.cameraId == defId && it.zoom == 1f }
            if (startIndex < 0) startIndex = 0
        } catch (e: Exception) {
            list.clear()
            list.add(LensOpt(null, 1f, 0f, "1x"))
        }
        if (list.isEmpty()) list.add(LensOpt(null, 1f, 0f, "1x"))
        return Result(list, startIndex)
    }
}
