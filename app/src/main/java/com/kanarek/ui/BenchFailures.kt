package com.kanarek.ui

import com.kanarek.files.BenchImportException
import kotlinx.coroutines.CancellationException

// External document providers can throw arbitrary Exceptions across IPC.
// Preserve cancellation and fatal errors; recover only at the operation boundary.
internal fun recoverBenchFailure(error: Throwable): Exception = when (error) {
    is CancellationException -> throw error
    is Exception -> error
    else -> throw error
}

internal fun benchImportErrorMessage(error: Throwable, failed: String, tooLarge: String): String {
    val failure = recoverBenchFailure(error)
    return if (failure is BenchImportException && failure.reason == BenchImportException.Reason.TOO_LARGE) {
        tooLarge
    } else failed
}

internal suspend fun attemptExport(block: suspend () -> Unit): Boolean =
    runCatching { block() }.fold(
        onSuccess = { true },
        onFailure = {
            recoverBenchFailure(it)
            false
        },
    )

