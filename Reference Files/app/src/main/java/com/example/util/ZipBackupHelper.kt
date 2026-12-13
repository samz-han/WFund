package com.example.util

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class StagedZipBackup(
    val jsonContent: String,
    val stagingDir: File,
    val documentCount: Int
)

object ZipBackupHelper {

    const val DOCUMENTS_DIR = DocumentStorageHelper.DOCUMENTS_DIR
    const val LOAN_DOCUMENTS_DIR = DocumentStorageHelper.LOAN_DOCUMENTS_DIR
    private const val STAGING_DOCS_DIR = "pending_restore_docs"
    private const val BACKUP_JSON_ENTRY = "backup.json"

    /**
     * Exports backup.json and all member & loan document scans into a zip stream.
     */
    fun exportBackupToZip(
        context: Context,
        backupJson: String,
        outputStream: OutputStream
    ) {
        ZipOutputStream(outputStream).use { zipOut ->
            // 1. Add backup.json entry
            val jsonBytes = backupJson.toByteArray(Charsets.UTF_8)
            val jsonEntry = ZipEntry(BACKUP_JSON_ENTRY)
            zipOut.putNextEntry(jsonEntry)
            zipOut.write(jsonBytes)
            zipOut.closeEntry()

            // 2. Add member document images
            val docDir = File(context.filesDir, DOCUMENTS_DIR)
            if (docDir.exists() && docDir.isDirectory) {
                val files = docDir.listFiles() ?: emptyArray()
                for (file in files) {
                    if (file.isFile) {
                        val entry = ZipEntry("documents/${file.name}")
                        zipOut.putNextEntry(entry)
                        file.inputStream().use { input ->
                            input.copyTo(zipOut)
                        }
                        zipOut.closeEntry()
                    }
                }
            }

            // 3. Add loan document images
            val loanDocDir = File(context.filesDir, LOAN_DOCUMENTS_DIR)
            if (loanDocDir.exists() && loanDocDir.isDirectory) {
                val files = loanDocDir.listFiles() ?: emptyArray()
                for (file in files) {
                    if (file.isFile) {
                        val entry = ZipEntry("loan_documents/${file.name}")
                        zipOut.putNextEntry(entry)
                        file.inputStream().use { input ->
                            input.copyTo(zipOut)
                        }
                        zipOut.closeEntry()
                    }
                }
            }
        }
    }

    /**
     * Safely inspects a backup ZIP into a temporary cache staging directory without touching
     * live filesDir/member_documents or filesDir/loan_documents. Returns null if the ZIP has no valid backup JSON or is corrupt.
     */
    fun stageBackupFromZip(
        context: Context,
        inputStream: InputStream
    ): StagedZipBackup? {
        val stagingDir = File(context.cacheDir, "${STAGING_DOCS_DIR}_${System.currentTimeMillis()}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val memberStageDir = File(stagingDir, "documents").apply { mkdirs() }
        val loanStageDir = File(stagingDir, "loan_documents").apply { mkdirs() }
        val canonicalMemberStage = memberStageDir.canonicalFile
        val canonicalLoanStage = loanStageDir.canonicalFile
        var jsonContent: String? = null
        var docCount = 0

        return try {
            ZipInputStream(inputStream).use { zipIn ->
                var entry = zipIn.nextEntry
                while (entry != null) {
                    val entryName = entry.name.replace("\\", "/")
                    val simpleName = entryName.substringAfterLast("/").trim()

                    if (!entry.isDirectory && (simpleName == BACKUP_JSON_ENTRY || entryName.endsWith(".json", ignoreCase = true))) {
                        val buffer = ByteArrayOutputStream()
                        zipIn.copyTo(buffer)
                        jsonContent = buffer.toString(Charsets.UTF_8.name())
                    } else if (!entry.isDirectory && simpleName.isNotEmpty() && !simpleName.contains("..")) {
                        val isLoanDoc = entryName.startsWith("loan_documents/") || simpleName.startsWith("doc_loan_")
                        val isMemberDoc = !isLoanDoc && (
                            entryName.startsWith("documents/") ||
                                simpleName.startsWith("doc_member_") ||
                                entryName.endsWith(".jpg", ignoreCase = true) ||
                                entryName.endsWith(".jpeg", ignoreCase = true) ||
                                entryName.endsWith(".png", ignoreCase = true)
                            )
                        if (isLoanDoc) {
                            val destFile = File(loanStageDir, simpleName).canonicalFile
                            if (destFile.parentFile == canonicalLoanStage) {
                                FileOutputStream(destFile).use { out ->
                                    zipIn.copyTo(out)
                                }
                                docCount++
                            }
                        } else if (isMemberDoc) {
                            val destFile = File(memberStageDir, simpleName).canonicalFile
                            if (destFile.parentFile == canonicalMemberStage) {
                                FileOutputStream(destFile).use { out ->
                                    zipIn.copyTo(out)
                                }
                                docCount++
                            }
                        }
                    }
                    zipIn.closeEntry()
                    entry = zipIn.nextEntry
                }
            }
            val parsedJson = jsonContent
            if (parsedJson.isNullOrBlank()) {
                stagingDir.deleteRecursively()
                null
            } else {
                StagedZipBackup(
                    jsonContent = parsedJson,
                    stagingDir = stagingDir,
                    documentCount = docCount
                )
            }
        } catch (_: Exception) {
            stagingDir.deleteRecursively()
            null
        }
    }

    /**
     * Moves staged member & loan documents into filesDir AFTER database restore succeeds.
     */
    fun commitStagedDocuments(context: Context, stagingDir: File?) {
        if (stagingDir == null || !stagingDir.exists()) return
        try {
            val memberDocDir = File(context.filesDir, DOCUMENTS_DIR).apply { if (!exists()) mkdirs() }
            val loanDocDir = File(context.filesDir, LOAN_DOCUMENTS_DIR).apply { if (!exists()) mkdirs() }

            fun copyAllFiles(srcDir: File, targetDir: File) {
                if (!srcDir.exists() || !srcDir.isDirectory) return
                srcDir.listFiles()?.forEach { staged ->
                    if (staged.isFile) {
                        val target = File(targetDir, staged.name)
                        staged.inputStream().use { input ->
                            FileOutputStream(target).use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
            }

            copyAllFiles(File(stagingDir, "documents"), memberDocDir)
            copyAllFiles(File(stagingDir, "loan_documents"), loanDocDir)

            // Also support any flat staged files created directly in stagingDir
            stagingDir.listFiles()?.forEach { staged ->
                if (staged.isFile) {
                    val targetDir = if (staged.name.startsWith("doc_loan_")) loanDocDir else memberDocDir
                    val target = File(targetDir, staged.name)
                    staged.inputStream().use { input ->
                        FileOutputStream(target).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    fun cleanupStagedDocuments(stagingDir: File?) {
        try {
            stagingDir?.deleteRecursively()
        } catch (_: Exception) {
        }
    }

    /**
     * Legacy convenience wrapper: stages first, then commits documents only if staging succeeded.
     */
    fun restoreBackupFromZip(
        context: Context,
        inputStream: InputStream
    ): String? {
        val staged = stageBackupFromZip(context, inputStream) ?: return null
        commitStagedDocuments(context, staged.stagingDir)
        return staged.jsonContent
    }
}
