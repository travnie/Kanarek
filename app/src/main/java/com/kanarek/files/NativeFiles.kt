package com.kanarek.files

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal const val MAX_WORKSPACE_FILES = 32

internal data class NativeFile(val uri: Uri?, val inlineText: String? = null, val inlineId: Long? = null)
internal data class FileMetadata(val name: String, val mime: String?, val size: Long?)
internal data class FileIdentity(val device: Long, val inode: Long)

internal data class NativeInspection(
    val metadata: FileMetadata,
    val preview: FilePreview,
)

internal object NativeFiles {
    /** [FileMetadata.name] when the provider gave none. */
    const val UNNAMED = "document"
    private const val BIDI_CONTROLS =
        "\u061C\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"
    private const val LOADING_POLL_MS = 250L
    private const val LOADING_TIMEOUT_NANOS = 8_000_000_000L

    fun allowed(uri: Uri): Boolean =
        uri.scheme == ContentResolver.SCHEME_CONTENT && !uri.authority.isNullOrBlank() &&
            uri.toString().length <= 4096

    suspend fun inspect(resolver: ContentResolver, source: NativeFile): NativeInspection =
        withContext(Dispatchers.IO) {
            // Bytes first: opening wakes a cloud provider, so the name query rarely has to wait.
            val prefix = open(resolver, source).use { readPrefix(it, FilePreviews.PREFIX_BYTES + 1) }
            // Interruptible: waiting for a loading provider must stop when the selection changes.
            val metadata = runInterruptible { metadata(resolver, source) }
            NativeInspection(
                metadata,
                FilePreviews.inspect(prefix.copyOf(minOf(prefix.size, FilePreviews.PREFIX_BYTES)),
                    prefix.size > FilePreviews.PREFIX_BYTES),
            )
        }

    private fun metadata(resolver: ContentResolver, source: NativeFile): FileMetadata {
        source.inlineText?.let { return FileMetadata("shared-text.txt", "text/plain", it.encodeToByteArray().size.toLong()) }
        val uri = requireNotNull(source.uri)
        require(allowed(uri))
        val listing = runCatching { openable(resolver, uri, null) }.getOrDefault(FileListing(null, null))
        return FileMetadata(
            listing.name ?: UNNAMED,
            runCatching { resolver.getType(uri) }.getOrNull()?.take(100), listing.size,
        )
    }

    /** Provider-reported name and size, null where it does not say. Throws when it does not answer. */
    fun openable(resolver: ContentResolver, uri: Uri, signal: CancellationSignal?): FileListing {
        require(allowed(uri))
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val deadline = System.nanoTime() + LOADING_TIMEOUT_NANOS
        while (true) {
            val answer = resolver.query(uri, columns, null, null, null, signal)
                ?: throw IOException("No answer from provider")
            answer.use(::listing)?.let { return it }
            if (System.nanoTime() >= deadline) throw IOException("Provider still loading")
            signal?.throwIfCanceled()
            Thread.sleep(LOADING_POLL_MS)
        }
    }

    // Null: cloud providers answer with no row and "still loading" until their session is up.
    private fun listing(cursor: Cursor): FileListing? {
        var name: String? = null
        var size: Long? = null
        if (cursor.moveToFirst()) {
            val n = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val s = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (n >= 0 && !cursor.isNull(n)) name = cursor.getString(n)
            if (s >= 0 && !cursor.isNull(s)) size = cursor.getLong(s).takeIf { it >= 0 }
        } else if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) {
            return null
        } else {
            // Offline, locked or gone: not an answer, so a later load asks again.
            throw IOException("Provider returned no row")
        }
        return FileListing(
            name?.substringAfterLast('/')?.substringAfterLast('\\')
                ?.let(::printable)?.take(150)?.ifBlank { null },
            size,
        )
    }

    /** The whole file as text, or null when it is longer than [limit] bytes. */
    suspend fun text(resolver: ContentResolver, source: NativeFile, limit: Int): String? =
        withContext(Dispatchers.IO) {
            val bytes = open(resolver, source).use { readPrefix(it, limit + 1) }
            bytes.takeIf { it.size <= limit }?.decodeToString()
        }

    /** For any name shown to the user: a direction override can fake another extension. */
    fun printable(name: String): String = name.filterNot { it.isISOControl() || it in BIDI_CONTROLS }

    private fun open(resolver: ContentResolver, source: NativeFile): InputStream {
        source.inlineText?.let { return ByteArrayInputStream(it.encodeToByteArray()) }
        val uri = requireNotNull(source.uri)
        require(allowed(uri))
        return resolver.openInputStream(uri) ?: throw IOException("Unreadable source")
    }

    suspend fun sha256(resolver: ContentResolver, source: NativeFile): String = withContext(Dispatchers.IO) {
        open(resolver, source).use { hash(it) }
    }

    internal suspend fun hash(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        consume(input) { bytes, count -> digest.update(bytes, 0, count) }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    suspend fun copy(resolver: ContentResolver, source: NativeFile, destination: Uri) =
        withContext(Dispatchers.IO) {
            require(allowed(destination))
            require(!sameDocument(source.uri, destination))
            // Non-truncating, regular, empty destination only. Some providers expose only
            // write-only or non-seekable outputs; refuse instead of risking source contents.
            val sourceUri = source.uri
            if (sourceUri != null) {
                val asset = resolver.openAssetFileDescriptor(sourceUri, "r")
                    ?: throw IOException("Unreadable source")
                asset.use {
                    val sourceStat = Os.fstat(it.parcelFileDescriptor.fileDescriptor)
                    it.createInputStream().use { input -> copyToNewDocument(resolver, destination, input, sourceStat) }
                }
            } else {
                open(resolver, source).use { copyToNewDocument(resolver, destination, it, null) }
            }
        }

    private suspend fun copyToNewDocument(
        resolver: ContentResolver,
        destination: Uri,
        input: InputStream,
        sourceStat: StructStat?,
    ) {
        val descriptor = resolver.openFileDescriptor(destination, "rw")
            ?: throw IOException("Unwritable destination")
        descriptor.use {
            val stat = Os.fstat(it.fileDescriptor)
            val sourceIdentity = sourceStat?.takeIf { value -> OsConstants.S_ISREG(value.st_mode) }
                ?.let { value -> FileIdentity(value.st_dev, value.st_ino) }
            require(isNewDestination(
                OsConstants.S_ISREG(stat.st_mode), stat.st_size, sourceIdentity,
                FileIdentity(stat.st_dev, stat.st_ino),
            ))
            ParcelFileDescriptor.AutoCloseOutputStream(it).use { output -> copyStream(input, output) }
        }
    }

    internal fun isNewDestination(
        regular: Boolean,
        size: Long,
        source: FileIdentity?,
        destination: FileIdentity,
    ): Boolean = regular && size == 0L && source != destination

    internal fun sameDocument(source: Uri?, destination: Uri): Boolean {
        if (source == null) return false
        if (source == destination) return true
        if (source.authority != destination.authority) return false
        return runCatching { DocumentsContract.getDocumentId(source) == DocumentsContract.getDocumentId(destination) }
            .getOrDefault(false)
    }

    internal suspend fun copyStream(input: InputStream, output: OutputStream) =
        consume(input) { bytes, count -> output.write(bytes, 0, count) }

    private const val CHUNK_TIMEOUT_MS = 30_000L

    private suspend fun consume(input: InputStream, accept: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = withTimeout(CHUNK_TIMEOUT_MS) { runInterruptible { input.read(buffer) } }
            if (count < 0) return
            if (count == 0) throw IOException("No stream progress")
            currentCoroutineContext().ensureActive()
            withTimeout(CHUNK_TIMEOUT_MS) { runInterruptible { accept(buffer, count) } }
        }
    }

    internal suspend fun readPrefix(input: InputStream, limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var used = 0
        while (used < limit) {
            currentCoroutineContext().ensureActive()
            val count = withTimeout(CHUNK_TIMEOUT_MS) { runInterruptible { input.read(buffer, used, limit - used) } }
            if (count < 0) break
            if (count == 0) throw IOException("No stream progress")
            used += count
        }
        return buffer.copyOf(used)
    }
}
