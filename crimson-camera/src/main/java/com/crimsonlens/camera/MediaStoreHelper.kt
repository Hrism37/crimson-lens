package com.crimsonlens.camera

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.content.ContentValues
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes photos/videos into the shared media collections under CrimsonLens folders.
 * API 29+ goes through MediaStore (no storage permission); API 26–28 writes to the public
 * Pictures/Movies directories and asks MediaScanner to index the file.
 */
internal object MediaStoreHelper {
    const val PHOTO_RELATIVE_PATH = "Pictures/CrimsonLens"
    const val VIDEO_RELATIVE_PATH = "Movies/CrimsonLens"

    data class VideoOutput(
        val uri: Uri,
        val pfd: ParcelFileDescriptor,
        val legacyFile: File?
    )

    @Throws(IOException::class)
    fun saveJpeg(context: Context, bitmap: Bitmap, quality: Int): Uri {
        val safeQuality = quality.coerceIn(1, 100)
        val name = "CRIMSON_${timestamp()}.jpg"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveJpegModern(context, bitmap, safeQuality, name)
        } else {
            saveJpegLegacy(context, bitmap, safeQuality, name)
        }
    }

    private fun saveJpegModern(context: Context, bitmap: Bitmap, quality: Int, name: String): Uri {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法创建相册记录")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("无法打开输出流")
            out.use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                    throw IOException("JPEG 编码失败")
                }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            if (e is IOException) throw e
            throw IOException(e.message ?: "保存照片失败", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun saveJpegLegacy(context: Context, bitmap: Bitmap, quality: Int, name: String): Uri {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "CrimsonLens")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建照片目录")
        val file = File(dir, name)
        FileOutputStream(file).use { stream ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                throw IOException("JPEG 编码失败")
            }
        }
        try {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                arrayOf(file.absolutePath),
                arrayOf("image/jpeg"),
                null
            )
        } catch (_: Exception) {
        }
        return Uri.fromFile(file)
    }

    @Throws(IOException::class)
    fun createVideoOutput(context: Context, displayName: String): VideoOutput {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            createVideoOutputModern(context, displayName)
        } else {
            createVideoOutputLegacy(displayName)
        }
    }

    private fun createVideoOutputModern(context: Context, displayName: String): VideoOutput {
        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, VIDEO_RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法创建视频相册记录")
        try {
            val pfd = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("无法打开视频文件")
            return VideoOutput(uri, pfd, null)
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            if (e is IOException) throw e
            throw IOException(e.message ?: "无法创建视频文件", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun createVideoOutputLegacy(displayName: String): VideoOutput {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "CrimsonLens")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建视频目录")
        val file = File(dir, displayName)
        val pfd = ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
        )
        return VideoOutput(Uri.fromFile(file), pfd, file)
    }

    /**
     * Finishes (or discards) a video output. Call after the file descriptor has been closed and
     * the recorder has been stopped/released.
     */
    fun finalizeVideoOutput(context: Context, output: VideoOutput, success: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            finalizeVideoModern(context, output, success)
        } else {
            val file = output.legacyFile
            if (success && file != null && file.exists()) {
                try {
                    MediaScannerConnection.scanFile(
                        context.applicationContext,
                        arrayOf(file.absolutePath),
                        arrayOf("video/mp4"),
                        null
                    )
                } catch (_: Exception) {
                }
            } else if (file != null) {
                try {
                    if (file.exists()) file.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun finalizeVideoModern(context: Context, output: VideoOutput, success: Boolean) {
        val resolver = context.contentResolver
        try {
            if (success) {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(output.uri, values, null, null)
            } else {
                resolver.delete(output.uri, null, null)
            }
        } catch (_: Exception) {
        }
    }

    /** Deletes a pending output without publishing it. */
    fun abortVideoOutput(context: Context, output: VideoOutput) {
        finalizeVideoOutput(context, output, success = false)
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
}
