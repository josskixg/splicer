package dev.splicer.josjis.domain

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets

data class ImportedScriptPayload(
    val suggestedName: String,
    val targetPackage: String,
    val code: String,
    val byteSize: Int
)

data class ScriptImportSummary(
    val imported: List<SavedScriptItem>,
    val skipped: List<String>
)

/**
 * Storage Access Framework (SAF) & stream validation for importing/exporting `.js` scripts
 * and staging external `.so` ELF binaries without requiring legacy broad storage permissions.
 */
object ScriptStorageIo {

    const val MAX_SCRIPT_BYTES: Int = 1024 * 1024 // 1 MiB
    const val MAX_ELF_IMPORT_BYTES: Long = 128L * 1024L * 1024L // 128 MiB
    private const val MAX_FOLDER_FILES = 100

    fun validateAndNormalizeJsPayload(
        displayName: String,
        rawBytes: ByteArray,
        defaultTarget: String = ""
    ): Result<ImportedScriptPayload> {
        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("File is empty"))
        }
        if (rawBytes.size > MAX_SCRIPT_BYTES) {
            return Result.failure(IllegalArgumentException("File exceeds 1 MiB script limit"))
        }
        val probeLen = minOf(rawBytes.size, 4096)
        for (i in 0 until probeLen) {
            if (rawBytes[i] == 0.toByte()) {
                return Result.failure(IllegalArgumentException("Binary file rejected — select a UTF-8 .js script"))
            }
        }

        val hasBom = rawBytes.size >= 3 &&
            rawBytes[0] == 0xEF.toByte() &&
            rawBytes[1] == 0xBB.toByte() &&
            rawBytes[2] == 0xBF.toByte()
        val offset = if (hasBom) 3 else 0
        val decoded = String(rawBytes, offset, rawBytes.size - offset, StandardCharsets.UTF_8)
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val cleanName = displayName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "imported_script" }
        val lines = decoded.lines()
        val firstLine = lines.firstOrNull().orEmpty()
        val (targetPkg, body) = if (firstLine.startsWith("// @target ")) {
            firstLine.removePrefix("// @target ").trim() to lines.drop(1).joinToString("\n")
        } else {
            defaultTarget.trim() to decoded
        }

        return Result.success(
            ImportedScriptPayload(
                suggestedName = cleanName,
                targetPackage = targetPkg,
                code = body,
                byteSize = rawBytes.size
            )
        )
    }

    fun importScriptsFromUris(
        context: Context,
        rawUris: List<String>,
        repo: ScriptRepository,
        defaultTarget: String = ""
    ): ScriptImportSummary {
        val imported = mutableListOf<SavedScriptItem>()
        val skipped = mutableListOf<String>()

        rawUris.forEach { raw ->
            val uri = runCatching { Uri.parse(raw) }.getOrNull()
            if (uri == null) {
                skipped += "$raw: invalid URI"
                return@forEach
            }
            val displayName = resolveDisplayName(context, uri, fallback = "imported_script.js")
            val bytes = readBoundedBytes(context, uri, MAX_SCRIPT_BYTES + 1)
            if (bytes == null) {
                skipped += "$displayName: unreadable stream"
                return@forEach
            }
            validateAndNormalizeJsPayload(displayName, bytes, defaultTarget).fold(
                onSuccess = { payload ->
                    imported += repo.saveScript(payload.suggestedName, payload.targetPackage, payload.code)
                },
                onFailure = { err ->
                    skipped += "$displayName: ${err.message ?: "invalid script"}"
                }
            )
        }
        return ScriptImportSummary(imported = imported, skipped = skipped)
    }

    fun importScriptsFromFolderTree(
        context: Context,
        rawTreeUri: String,
        repo: ScriptRepository
    ): ScriptImportSummary {
        val treeUri = runCatching { Uri.parse(rawTreeUri) }.getOrNull()
            ?: return ScriptImportSummary(emptyList(), listOf("Invalid folder URI"))
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return ScriptImportSummary(emptyList(), listOf("Unsupported folder provider"))

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val uris = mutableListOf<String>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext() && uris.size < MAX_FOLDER_FILES) {
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (name.endsWith(".js", ignoreCase = true) || name.endsWith(".mjs", ignoreCase = true)) {
                        uris += DocumentsContract.buildDocumentUriUsingTree(treeUri, childId).toString()
                    }
                }
            }
        }
        if (uris.isEmpty()) {
            return ScriptImportSummary(emptyList(), listOf("No .js or .mjs files found in selected folder"))
        }
        return importScriptsFromUris(context, uris, repo)
    }

    fun exportTextToUri(context: Context, rawTargetUri: String, content: String): Result<Int> {
        return runCatching {
            val uri = Uri.parse(rawTargetUri)
            val bytes = content.toByteArray(StandardCharsets.UTF_8)
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri)
                ?: error("Cannot open output stream for $rawTargetUri")
            out.use { it.write(bytes) }
            bytes.size
        }
    }

    fun stageExternalElfToCache(context: Context, rawUri: String): Result<Pair<File, String>> {
        return runCatching {
            val uri = Uri.parse(rawUri)
            val displayName = resolveDisplayName(context, uri, fallback = "imported_binary.so")
            val stageDir = File(context.cacheDir, "imported_elf").apply { if (!exists()) mkdirs() }
            val safeName = displayName.substringAfterLast('/')
                .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
                .ifBlank { "imported.so" }
            val outFile = File(stageDir, safeName)

            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Cannot read selected file")
            stream.use { input ->
                val magic = ByteArray(4)
                val headRead = input.read(magic)
                val isElf = headRead == 4 &&
                    magic[0] == 0x7F.toByte() &&
                    magic[1] == 'E'.code.toByte() &&
                    magic[2] == 'L'.code.toByte() &&
                    magic[3] == 'F'.code.toByte()
                require(isElf) { "$displayName is not a valid ELF binary" }

                var total = 4L
                outFile.outputStream().use { out ->
                    out.write(magic)
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        require(total <= MAX_ELF_IMPORT_BYTES) { "$displayName exceeds 128 MiB ELF staging limit" }
                        out.write(buf, 0, n)
                    }
                }
            }
            outFile to displayName
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri, fallback: String): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { fallback } ?: fallback
    }

    private fun readBoundedBytes(context: Context, uri: Uri, maxBytes: Int): ByteArray? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { readUpTo(it, maxBytes) }
        }.getOrNull()
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
