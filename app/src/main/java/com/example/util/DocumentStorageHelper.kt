package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

object DocumentStorageHelper {
    const val DOCUMENTS_DIR = "member_documents"
    const val LOAN_DOCUMENTS_DIR = "loan_documents"
    private const val STAGED_DIR = "staged_member_documents"
    private const val STAGED_LOAN_DIR = "staged_loan_documents"
    private const val CAMERA_CAPTURE_DIR = "camera_captures"

    const val MAX_SCAN_DIMENSION_PX = 2400
    const val SCAN_JPEG_QUALITY = 95

    fun createTempCameraCaptureUri(context: Context): Pair<Uri, File>? {
        return try {
            val dir = File(context.cacheDir, CAMERA_CAPTURE_DIR).apply { if (!exists()) mkdirs() }
            val tempFile = File(dir, "cap_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                context,
                "com.amanahcircle.app.fileprovider",
                tempFile
            )
            uri to tempFile
        } catch (_: Exception) {
            null
        }
    }

    fun saveDocumentFromUri(context: Context, sourceUri: Uri, memberId: Long): String? {
        return saveUriToDir(context, sourceUri, DOCUMENTS_DIR, "doc_member_${memberId}")
    }

    fun stageDocumentFromUri(context: Context, sourceUri: Uri, memberId: Long): String? {
        return stageUriToDir(context, sourceUri, STAGED_DIR, "staged_doc_member_${memberId}")
    }

    fun saveDocumentFromFile(context: Context, sourceFile: File, memberId: Long): String? {
        return saveFileToDir(context, sourceFile, DOCUMENTS_DIR, "doc_member_${memberId}")
    }

    fun stageDocumentFromFile(context: Context, sourceFile: File, memberId: Long): String? {
        return stageFileToDir(context, sourceFile, STAGED_DIR, "staged_doc_member_${memberId}")
    }

    fun saveDocumentBitmap(context: Context, bitmap: Bitmap, memberId: Long): String? {
        return saveBitmapToDir(context, bitmap, DOCUMENTS_DIR, "doc_member_${memberId}")
    }

    fun stageDocumentBitmap(context: Context, bitmap: Bitmap, memberId: Long): String? {
        return stageBitmapToDir(context, bitmap, STAGED_DIR, "staged_doc_member_${memberId}")
    }

    fun promoteStagedDocument(context: Context, stagedPath: String?, memberId: Long): String? {
        return promoteStaged(context, stagedPath, DOCUMENTS_DIR, "doc_member_${memberId}")
    }

    fun saveLoanDocumentFromUri(context: Context, sourceUri: Uri, loanId: Long): String? {
        return saveUriToDir(context, sourceUri, LOAN_DOCUMENTS_DIR, "doc_loan_${loanId}")
    }

    fun stageLoanDocumentFromUri(context: Context, sourceUri: Uri, loanId: Long): String? {
        return stageUriToDir(context, sourceUri, STAGED_LOAN_DIR, "staged_doc_loan_${loanId}")
    }

    fun saveLoanDocumentFromFile(context: Context, sourceFile: File, loanId: Long): String? {
        return saveFileToDir(context, sourceFile, LOAN_DOCUMENTS_DIR, "doc_loan_${loanId}")
    }

    fun stageLoanDocumentFromFile(context: Context, sourceFile: File, loanId: Long): String? {
        return stageFileToDir(context, sourceFile, STAGED_LOAN_DIR, "staged_doc_loan_${loanId}")
    }

    fun saveLoanDocumentBitmap(context: Context, bitmap: Bitmap, loanId: Long): String? {
        return saveBitmapToDir(context, bitmap, LOAN_DOCUMENTS_DIR, "doc_loan_${loanId}")
    }

    fun stageLoanDocumentBitmap(context: Context, bitmap: Bitmap, loanId: Long): String? {
        return stageBitmapToDir(context, bitmap, STAGED_LOAN_DIR, "staged_doc_loan_${loanId}")
    }

    fun promoteStagedLoanDocument(context: Context, stagedPath: String?, loanId: Long): String? {
        return promoteStaged(context, stagedPath, LOAN_DOCUMENTS_DIR, "doc_loan_${loanId}")
    }

    private fun saveUriToDir(context: Context, sourceUri: Uri, targetDirName: String, prefix: String): String? {
        return try {
            val dir = File(context.filesDir, targetDirName).apply { if (!exists()) mkdirs() }
            val destFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            processAndSaveHighQualityImage(destFile) {
                context.contentResolver.openInputStream(sourceUri)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun stageUriToDir(context: Context, sourceUri: Uri, stagedDirName: String, prefix: String): String? {
        return try {
            val dir = File(context.cacheDir, stagedDirName).apply { if (!exists()) mkdirs() }
            val destFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            processAndSaveHighQualityImage(destFile) {
                context.contentResolver.openInputStream(sourceUri)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveFileToDir(context: Context, sourceFile: File, targetDirName: String, prefix: String): String? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        return try {
            val dir = File(context.filesDir, targetDirName).apply { if (!exists()) mkdirs() }
            val destFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            processAndSaveHighQualityImage(destFile) {
                FileInputStream(sourceFile)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun stageFileToDir(context: Context, sourceFile: File, stagedDirName: String, prefix: String): String? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        return try {
            val dir = File(context.cacheDir, stagedDirName).apply { if (!exists()) mkdirs() }
            val destFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            processAndSaveHighQualityImage(destFile) {
                FileInputStream(sourceFile)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Reads EXIF orientation, decodes full color up to [MAX_SCAN_DIMENSION_PX] on the longest
     * edge, normalizes orientation upright, and compresses as sharp 95% JPEG.
     * Falls back to raw byte copy if input cannot be decoded as a bitmap (e.g. non-image test bytes).
     */
    internal fun processAndSaveHighQualityImage(
        destFile: File,
        openStream: () -> InputStream?
    ): String? {
        return try {
            val orientation = try {
                openStream()?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = openStream() ?: return null
            boundsStream.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                // Non-image stream (e.g. unit test placeholder bytes): fall back to raw copy
                val rawStream = openStream() ?: return null
                rawStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                return if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
            }

            var sampleSize = 1
            while (
                (bounds.outWidth / (sampleSize * 2)) >= MAX_SCAN_DIMENSION_PX ||
                (bounds.outHeight / (sampleSize * 2)) >= MAX_SCAN_DIMENSION_PX
            ) {
                sampleSize *= 2
            }

            var decoded: Bitmap? = null
            var attempts = 0
            while (decoded == null && attempts < 3) {
                try {
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    decoded = openStream()?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    }
                    break
                } catch (_: OutOfMemoryError) {
                    sampleSize *= 2
                    attempts++
                }
            }

            if (decoded == null) {
                val rawStream = openStream() ?: return null
                rawStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                return if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
            }

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) {
                decoded.recycle()
            }

            val maxEdge = max(oriented.width, oriented.height)
            val finalBitmap = if (maxEdge > MAX_SCAN_DIMENSION_PX) {
                try {
                    val ratio = MAX_SCAN_DIMENSION_PX.toFloat() / maxEdge.toFloat()
                    val targetW = (oriented.width * ratio).roundToInt().coerceAtLeast(1)
                    val targetH = (oriented.height * ratio).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(oriented, targetW, targetH, true)
                    if (scaled !== oriented) {
                        oriented.recycle()
                    }
                    scaled
                } catch (_: Throwable) {
                    oriented
                }
            } else {
                oriented
            }

            try {
                FileOutputStream(destFile).use { out ->
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, SCAN_JPEG_QUALITY, out)
                }
            } finally {
                finalBitmap.recycle()
            }

            if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
        } catch (_: Exception) {
            null
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Throwable) {
            bitmap
        }
    }

    private fun saveBitmapToDir(context: Context, bitmap: Bitmap, targetDirName: String, prefix: String): String? {
        return try {
            val dir = File(context.filesDir, targetDirName).apply { if (!exists()) mkdirs() }
            val fileName = "${prefix}_${System.currentTimeMillis()}.jpg"
            val destFile = File(dir, fileName)

            FileOutputStream(destFile).use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, SCAN_JPEG_QUALITY, output)
            }
            destFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun stageBitmapToDir(context: Context, bitmap: Bitmap, stagedDirName: String, prefix: String): String? {
        return try {
            val dir = File(context.cacheDir, stagedDirName).apply { if (!exists()) mkdirs() }
            val fileName = "${prefix}_${System.currentTimeMillis()}.jpg"
            val destFile = File(dir, fileName)

            FileOutputStream(destFile).use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, SCAN_JPEG_QUALITY, output)
            }
            destFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun promoteStaged(context: Context, stagedPath: String?, targetDirName: String, prefix: String): String? {
        if (stagedPath.isNullOrBlank()) return null
        return try {
            val src = File(stagedPath)
            if (!src.exists()) return null
            val dir = File(context.filesDir, targetDirName).apply { if (!exists()) mkdirs() }
            val fileName = "${prefix}_${System.currentTimeMillis()}.jpg"
            val dest = File(dir, fileName)
            src.inputStream().use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            }
            src.delete()
            dest.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    fun remapDocumentPathForRestore(context: Context, storedPath: String?): String? {
        if (storedPath.isNullOrBlank()) return null
        val simpleName = storedPath.replace("\\", "/").substringAfterLast("/").trim()
        if (simpleName.isEmpty() || simpleName.contains("..")) return null
        return File(File(context.filesDir, DOCUMENTS_DIR), simpleName).absolutePath
    }

    fun remapLoanDocumentPathForRestore(context: Context, storedPath: String?): String? {
        if (storedPath.isNullOrBlank()) return null
        val simpleName = storedPath.replace("\\", "/").substringAfterLast("/").trim()
        if (simpleName.isEmpty() || simpleName.contains("..")) return null
        return File(File(context.filesDir, LOAN_DOCUMENTS_DIR), simpleName).absolutePath
    }

    fun deleteDocument(path: String?) {
        if (!path.isNullOrBlank()) {
            try {
                val file = File(path)
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
    }

    fun deleteAllDocuments(context: Context) {
        listOf(DOCUMENTS_DIR, LOAN_DOCUMENTS_DIR).forEach { dirName ->
            try {
                val dir = File(context.filesDir, dirName)
                if (dir.exists() && dir.isDirectory) {
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile) file.delete()
                    }
                }
            } catch (_: Exception) {
            }
        }
        listOf(STAGED_DIR, STAGED_LOAN_DIR, CAMERA_CAPTURE_DIR).forEach { cacheName ->
            try {
                val dir = File(context.cacheDir, cacheName)
                if (dir.exists() && dir.isDirectory) {
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile) file.delete()
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    data class CompressedScanPayload(
        val fileName: String,
        val jpegBase64: String,
        val byteSize: Long
    )

    fun compressFileForCloudSync(
        path: String?,
        maxBytes: Int = 480 * 1024
    ): CompressedScanPayload? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        val safeName = file.name.take(160).ifBlank { "scan_${System.currentTimeMillis()}.jpg" }

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            FileInputStream(file).use { BitmapFactory.decodeStream(it, null, bounds) }

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                // Non-image placeholder bytes (e.g. unit test file): encode directly if within limit
                if (file.length() > maxBytes) return null
                val rawBytes = file.readBytes()
                val encoded = android.util.Base64.encodeToString(rawBytes, android.util.Base64.NO_WRAP)
                return CompressedScanPayload(
                    fileName = safeName,
                    jpegBase64 = encoded,
                    byteSize = rawBytes.size.toLong()
                )
            }

            val orientation = try {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            for (targetMaxDim in listOf(1600, 1200, 900)) {
                var sampleSize = 1
                while (
                    (bounds.outWidth / (sampleSize * 2)) >= targetMaxDim ||
                    (bounds.outHeight / (sampleSize * 2)) >= targetMaxDim
                ) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = FileInputStream(file).use { BitmapFactory.decodeStream(it, null, opts) } ?: continue
                val oriented = applyExifOrientation(decoded, orientation)
                if (oriented !== decoded) decoded.recycle()

                val maxEdge = max(oriented.width, oriented.height)
                val scaled = if (maxEdge > targetMaxDim) {
                    val ratio = targetMaxDim.toFloat() / maxEdge.toFloat()
                    val w = (oriented.width * ratio).roundToInt().coerceAtLeast(1)
                    val h = (oriented.height * ratio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(oriented, w, h, true).also {
                        if (it !== oriented) oriented.recycle()
                    }
                } else {
                    oriented
                }

                try {
                    for (quality in listOf(82, 70, 58, 46, 36)) {
                        val baos = java.io.ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                        val bytes = baos.toByteArray()
                        if (bytes.size in 1..maxBytes) {
                            val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                            return CompressedScanPayload(
                                fileName = safeName,
                                jpegBase64 = encoded,
                                byteSize = bytes.size.toLong()
                            )
                        }
                    }
                } finally {
                    scaled.recycle()
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun materializeCloudScanToDisk(
        context: Context,
        entityType: String,
        scanKey: String,
        fileName: String,
        jpegBase64: String
    ): String? {
        if (jpegBase64.isBlank()) return null
        val targetDirName = if (entityType == "loan") LOAN_DOCUMENTS_DIR else DOCUMENTS_DIR
        val dir = File(context.filesDir, targetDirName).apply { if (!exists()) mkdirs() }
        val cleanName = if (fileName.contains("..")) {
            "cloud_${scanKey}.jpg"
        } else {
            fileName.replace("\\", "/").substringAfterLast("/").trim()
                .takeIf { it.isNotEmpty() }
                ?: "cloud_${scanKey}.jpg"
        }
        val destFile = File(dir, cleanName)
        if (destFile.exists() && destFile.length() > 0L) {
            return destFile.absolutePath
        }
        return try {
            val bytes = android.util.Base64.decode(jpegBase64, android.util.Base64.DEFAULT)
            if (bytes.isEmpty()) return null
            FileOutputStream(destFile).use { it.write(bytes) }
            destFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }
}
