package com.cammc.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File

object Saver {
    fun orientationDegrees(path: String): Int {
        PostFx.srcPath = path
        return try {
            when (ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
    }

    fun rawPoint(u: Float, v: Float, deg: Int): Pair<Float, Float> = when (deg) {
        90 -> Pair(v, 1f - u)
        180 -> Pair(1f - u, 1f - v)
        270 -> Pair(1f - v, u)
        else -> Pair(u, v)
    }

    private fun galleryValues(name: String, folder: String): ContentValues =
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            }
        }

    private fun writeOrientation(ctx: Context, uri: Uri, deg: Int) {
        try {
            ctx.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val ex = ExifInterface(pfd.fileDescriptor)
                val v = when (deg) {
                    90 -> ExifInterface.ORIENTATION_ROTATE_90
                    180 -> ExifInterface.ORIENTATION_ROTATE_180
                    270 -> ExifInterface.ORIENTATION_ROTATE_270
                    else -> ExifInterface.ORIENTATION_NORMAL
                }
                ex.setAttribute(ExifInterface.TAG_ORIENTATION, v.toString())
                ex.saveAttributes()
            }
        } catch (e: Throwable) {
        }
    }

    fun saveFinal(ctx: Context, bmp: Bitmap, deg: Int, name: String, folder: String): Boolean {
        var work = bmp
        try {
            work = PostFx.applyWb(work)
        } catch (e: Throwable) {
            work = bmp
        }
        var rotated = deg == 0
        if (deg != 0) {
            try {
                val m = Matrix()
                m.postRotate(deg.toFloat())
                val r = Bitmap.createBitmap(work, 0, 0, work.width, work.height, m, true)
                if (r !== work) work.recycle()
                work = r
                rotated = true
            } catch (e: Throwable) {
            }
        }
        if (rotated) {
            try {
                val wm = PostFx.watermark(ctx, work, PostFx.srcPath)
                if (wm !== work) work.recycle()
                work = wm
            } catch (e: Throwable) {
            }
        }
        val uri = ctx.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, galleryValues(name, folder)
        ) ?: return false
        val ok = ctx.contentResolver.openOutputStream(uri)?.use {
            work.compress(Bitmap.CompressFormat.JPEG, 100, it)
        } ?: false
        if (ok && !rotated) writeOrientation(ctx, uri, deg)
        return ok
    }

    fun copyFileToGallery(ctx: Context, f: File, name: String, folder: String) {
        val uri = ctx.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, galleryValues(name, folder)
        ) ?: return
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            f.inputStream().use { it.copyTo(out) }
        }
    }
}
