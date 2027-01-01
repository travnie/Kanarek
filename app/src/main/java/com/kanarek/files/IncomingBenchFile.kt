package com.kanarek.files

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

enum class BenchFileTarget { CODE, DOC, STREAM }

data class IncomingBenchFile(
    val id: Long,
    val uri: Uri?,
    val filename: String,
    val mime: String,
    val size: Long?,
    val suggested: BenchFileTarget,
    val inlineText: String? = null,
    val attachmentUris: List<Uri> = listOfNotNull(uri),
)

data class PreparedBenchFile(
    val id: Long,
    val filename: String,
    val mime: String,
    val bytes: ByteArray,
    val target: BenchFileTarget,
)

// UI maps reason to localized text; no English message reaches the user.
class BenchImportException(val reason: Reason) : IOException(reason.name) {
    enum class Reason { TOO_LARGE, UNREADABLE }
}

object IncomingBenchFiles {
    // The hosted WebView handoff is intentionally small. Larger files can be
    // selected through Bench's own system file picker; bundled assets come later.
    const val MAX_PREVIEW_BYTES = 4 * 1024 * 1024
    private val nextId = AtomicLong(0)

    fun classify(filename: String, mime: String): BenchFileTarget {
        val name = filename.lowercase()
        val media = mime.lowercase().substringBefore(';')
        if (name.endsWith(".m3u") || name.endsWith(".m3u8") ||
            name.endsWith(".xmltv") ||
            media in setOf("application/vnd.apple.mpegurl", "application/x-mpegurl",
                "audio/x-mpegurl", "audio/mpegurl")
        ) return BenchFileTarget.STREAM
        if (name.endsWith(".png") || name.endsWith(".jpg") ||
            name.endsWith(".jpeg") || name.endsWith(".webp") ||
            name.endsWith(".gif") || name.endsWith(".svg") ||
            media.startsWith("image/")
        ) return BenchFileTarget.CODE
        return BenchFileTarget.DOC
    }

    fun destinations(source: IncomingBenchFile): List<BenchFileTarget> = if (source.attachmentUris.size > 1) emptyList() else when (source.suggested) {
        BenchFileTarget.CODE -> listOf(BenchFileTarget.CODE, BenchFileTarget.DOC)
        BenchFileTarget.STREAM -> listOf(BenchFileTarget.STREAM, BenchFileTarget.DOC)
        BenchFileTarget.DOC -> if (source.filename.endsWith(".xml", true) ||
            source.mime.equals("application/xml", true) ||
            source.mime.equals("text/xml", true)
        ) listOf(BenchFileTarget.DOC, BenchFileTarget.STREAM)
        else listOf(BenchFileTarget.DOC)
    }

    internal fun reserveShareId(): Long = nextId.incrementAndGet()

    fun fromIntent(intent: Intent?, resolver: ContentResolver, id: Long = reserveShareId()): IncomingBenchFile? {
        if (intent == null || intent.action !in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) return null
        val attachments = runCatching { collectAttachments(intent) }.getOrNull() ?: return null
        val uri = attachments.firstOrNull() ?: return sharedText(intent, id)
        return describeAttachment(intent, resolver, uri, attachments, id)
    }

    private fun collectAttachments(intent: Intent): List<Uri> = buildList {
        intent.data?.let { add(it) }
        addAll(streamAttachments(intent))
        intent.clipData?.let { clip ->
            require(clip.itemCount <= MAX_WORKSPACE_FILES)
            repeat(clip.itemCount) { index -> clip.getItemAt(index).uri?.let { add(it) } }
        }
    }.distinct().also { uris ->
        require(uris.size <= MAX_WORKSPACE_FILES && uris.all(NativeFiles::allowed))
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) require(uris.isNotEmpty())
    }

    @Suppress("DEPRECATION")
    private fun streamAttachments(intent: Intent): List<Uri> {
        if (!intent.hasExtra(Intent.EXTRA_STREAM)) return emptyList()
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val streams = requireNotNull(intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))
            require(streams.size <= MAX_WORKSPACE_FILES)
            return streams
        }
        // A null single-stream extra is absent, not a URI. A wrong typed non-null
        // extra is malformed and must not hide an invalid attachment.
        val rawStream = intent.extras?.get(Intent.EXTRA_STREAM)
        require(rawStream == null || rawStream is Uri)
        return listOfNotNull(rawStream as? Uri)
    }

    private fun sharedText(intent: Intent, id: Long): IncomingBenchFile? {
        if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return null
        val text = runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }
            .getOrNull()?.takeIf { it.isNotBlank() && it.length <= MAX_PREVIEW_BYTES } ?: return null
        val bytes = text.toByteArray(Charsets.UTF_8).size
        if (bytes > MAX_PREVIEW_BYTES) return null
        return IncomingBenchFile(
            id, null, "shared-text.txt", "text/plain",
            bytes.toLong(), BenchFileTarget.DOC, text,
        )
    }

    private fun describeAttachment(
        intent: Intent,
        resolver: ContentResolver,
        uri: Uri,
        attachments: List<Uri>,
        id: Long,
    ): IncomingBenchFile {
        // No file://, network URL, or arbitrary paths. The sender grants access
        // to the user-selected content:// URI only.
        var name: String? = null
        var size: Long? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex).takeIf { it >= 0 }
                }
            }
        }
        val safeName = (name ?: uri.lastPathSegment ?: "document")
            .substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
            .take(150).ifBlank { "document" }
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
            ?: intent.type ?: "application/octet-stream"
        return IncomingBenchFile(id, uri, safeName, mime, size, classify(safeName, mime), attachmentUris = attachments)
    }

    suspend fun prepare(context: Context, source: IncomingBenchFile, target: BenchFileTarget): PreparedBenchFile =
        withContext(Dispatchers.IO) {
            if (source.size != null && source.size > MAX_PREVIEW_BYTES) {
                throw BenchImportException(BenchImportException.Reason.TOO_LARGE)
            }
            val textBytes = source.inlineText?.toByteArray(Charsets.UTF_8)
            if (textBytes != null) {
                return@withContext PreparedBenchFile(
                    source.id, source.filename, source.mime, textBytes, target,
                )
            }
            val output = ByteArrayOutputStream()
            val uri = source.uri ?: throw BenchImportException(BenchImportException.Reason.UNREADABLE)
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw BenchImportException(BenchImportException.Reason.UNREADABLE)
            stream.use { input ->
                val chunk = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    if (output.size() + read > MAX_PREVIEW_BYTES) {
                        throw BenchImportException(BenchImportException.Reason.TOO_LARGE)
                    }
                    output.write(chunk, 0, read)
                }
            }
            PreparedBenchFile(source.id, source.filename, source.mime, output.toByteArray(), target)
        }

    // No URI, file path or JS native-command interface is exposed to the page.
    // All strings are JSON-quoted and the content is encoded as base64.
    fun importJavascript(payload: PreparedBenchFile, requireFilesIngress: Boolean = false): String {
        val inputId = when (payload.target) {
            BenchFileTarget.CODE -> "fileInput"
            BenchFileTarget.STREAM -> if (payload.filename.endsWith(".xmltv", true) ||
                payload.filename.endsWith(".xml", true) ||
                payload.mime.equals("application/xml", true) ||
                payload.mime.equals("text/xml", true)
            ) "epgFile" else "playlistFile"
            BenchFileTarget.DOC -> when {
                payload.filename.endsWith(".pdf", true) ||
                    payload.mime.equals("application/pdf", true) -> "pdf-input"
                payload.filename.endsWith(".docx", true) ||
                    payload.mime.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", true) ->
                    "docx-to-pdf-input"
                else -> "file-input"
            }
        }
        val extensionMime = if (payload.target == BenchFileTarget.CODE) {
            when (payload.filename.substringAfterLast('.', "").lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "svg" -> "image/svg+xml"
                else -> null
            }
        } else null
        val safeMime = (extensionMime ?: payload.mime).takeIf {
            it.length <= 100 && it.matches(Regex("[A-Za-z0-9.+_/-]+"))
        } ?: "application/octet-stream"
        val encoded = Base64.encodeToString(payload.bytes, Base64.NO_WRAP)
        return """
            (function () {
                const decoded = atob(${JSONObject.quote(encoded)});
                const bytes = new Uint8Array(decoded.length);
                for (let i = 0; i < decoded.length; i++) bytes[i] = decoded.charCodeAt(i);
                const file = new File([bytes], ${JSONObject.quote(payload.filename)}, {type: ${JSONObject.quote(safeMime)}});
                // Docbench v1 accepts a File in its canonical Files workspace.
                // Older pinned portable builds use the legacy input controls below.
                const docbench = window.DocBenchFiles;
                // Files-first builds must never fall back to a hidden legacy editor.
                if (${payload.target == BenchFileTarget.DOC} && (
                    ${requireFilesIngress} || docbench !== undefined ||
                    document.getElementById('files-workspace')
                )) {
                    if (docbench?.version !== 1 || typeof docbench.importFile !== 'function') return false;
                    try { return docbench.importFile(file)?.ok === true; }
                    catch (_) { return false; }
                }
                const input = document.getElementById(${JSONObject.quote(inputId)});
                if (!input || typeof DataTransfer === 'undefined') return false;
                const transfer = new DataTransfer();
                transfer.items.add(file);
                if (${JSONObject.quote(inputId)} === "fileInput") {
                    document.querySelector('[data-tab="scan"]')?.click();
                } else if (${JSONObject.quote(inputId)} === "file-input") {
                    document.getElementById("document-tab")?.click();
                } else if (${JSONObject.quote(inputId)} === "pdf-input" ||
                           ${JSONObject.quote(inputId)} === "docx-to-pdf-input") {
                    document.getElementById("pdf-tab")?.click();
                }
                input.files = transfer.files;
                input.dispatchEvent(new Event("change", {bubbles: true}));
                return true;
            })();
        """.trimIndent()
    }
}
