package com.kanarek.files

import android.net.Uri
import android.os.CancellationSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

internal data class FileListing(val name: String?, val size: Long?)

/** Names and sizes for list rows. A stalled provider delays others only until its timeout. */
internal object FileListings {
    private const val CONCURRENCY = 4
    private const val TIMEOUT_MS = 10_000L

    // A provider may ignore cancellation and keep its thread. Such queries are abandoned on
    // their own capped pool, so they can neither hold a permit nor starve Dispatchers.IO.
    private val detached =
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(MAX_WORKSPACE_FILES))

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
                permits.withPermit { abandonable(timeoutMs) { query(uri, it) } }
                    ?.let { onLoaded(source, it) }
            }
        }
    }

    private suspend fun abandonable(timeoutMs: Long, query: (CancellationSignal) -> FileListing): FileListing? {
        val signal = CancellationSignal()
        val result = detached.async { runCatching { query(signal) }.getOrNull() }
        try {
            return withTimeoutOrNull(timeoutMs) { result.await() }
        } finally {
            if (!result.isCompleted) {
                signal.cancel()
                result.cancel()
            }
        }
    }
}
