package com.kanarek.files

import android.net.Uri
import android.os.CancellationSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

internal data class FileListing(val name: String?, val size: Long?, val mime: String? = null) {
    /** With both there is nothing left to ask; anything less is asked again on the next visit. */
    val complete get() = name != null && size != null
}

/** Names and sizes for list rows. A stalled provider delays others only until its timeout. */
internal object FileListings {
    private const val CONCURRENCY = 4
    private const val TIMEOUT_MS = 10_000L

    private data class Query(val signal: CancellationSignal, val result: Deferred<FileListing?>)

    // A provider may ignore cancellation and keep its thread. Queries run on their own capped
    // pool, one per URI, so they can neither pile up nor starve Dispatchers.IO.
    private val detached =
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(MAX_WORKSPACE_FILES))
    private val running = ConcurrentHashMap<Uri, Query>()

    /** Reports only answered queries; a failed or timed-out one is asked again by a later load. */
    suspend fun load(
        sources: List<NativeFile>,
        query: (Uri, CancellationSignal) -> FileListing,
        timeoutMs: Long = TIMEOUT_MS,
        onLoaded: (NativeFile, FileListing) -> Unit,
    ) = coroutineScope {
        val permits = Semaphore(CONCURRENCY)
        sources.forEach { source ->
            val uri = source.uri ?: return@forEach
            launch {
                permits.withPermit { await(uri, timeoutMs, query) }?.let { onLoaded(source, it) }
            }
        }
    }

    // Cancelling the caller leaves the query running for the next load to pick up.
    private suspend fun await(
        uri: Uri,
        timeoutMs: Long,
        query: (Uri, CancellationSignal) -> FileListing,
    ): FileListing? {
        val current = running.computeIfAbsent(uri) {
            val signal = CancellationSignal()
            val result = detached.async {
                // Given up while queued for a thread: finish at once, so a later load can ask again.
                if (signal.isCanceled) null else runCatching { query(uri, signal) }.getOrNull()
            }
            Query(signal, result)
        }
        current.result.invokeOnCompletion { running.remove(uri, current) }
        // Already given up on and still stuck: don't spend a permit on it again.
        if (current.signal.isCanceled && !current.result.isCompleted) return null
        val listing = withTimeoutOrNull(timeoutMs) { current.result.await() }
        if (!current.result.isCompleted) current.signal.cancel()
        return listing
    }
}
