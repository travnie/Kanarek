package com.kanarek.files

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

internal data class RecentFile(val uri: Uri, val name: String?, val openedAt: Long)

/** Persisted read grants. Nothing else in the app may hold one: reconcile() releases strays. */
internal interface UriGrants {
    fun take(uri: Uri): Boolean
    fun release(uri: Uri)
    fun held(): Set<Uri>
}

private class ResolverGrants(private val resolver: ContentResolver) : UriGrants {
    override fun take(uri: Uri): Boolean = runCatching {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }.isSuccess

    override fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    override fun held(): Set<Uri> =
        resolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
}

/**
 * Files the user can reopen, newest first. One invariant: there is a persisted grant exactly for
 * each entry. All calls block; the app uses [post].
 */
internal class RecentFiles(
    storage: File,
    private val grants: UriGrants,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val store = AtomicFile(storage)
    private val published = MutableStateFlow<List<RecentFile>>(emptyList())
    val files: StateFlow<List<RecentFile>> get() = published
    private val settled = MutableStateFlow(false)

    /** False until a [reconcile] has run: an empty [files] does not mean no history yet. */
    val loaded: StateFlow<Boolean> get() = settled

    fun reconcile() {
        try {
            dropRevoked()
        } finally {
            settled.value = true
        }
    }

    @Synchronized
    private fun dropRevoked() {
        val held = grants.held()
        val heldKeys = held.map { it.grantKey() }.toSet()
        val stored = read()
        val kept = stored.filter { it.uri.grantKey() in heldKeys }
        // Nothing to drop: publish without writing, so a full disk cannot hide the list.
        if (kept.size == stored.size) published.value = kept else if (!save(kept)) return
        val keptKeys = kept.map { it.uri.grantKey() }.toSet()
        held.filterNot { it.grantKey() in keptKeys }.forEach(grants::release)
    }

    /**
     * Remembers the files whose sender or provider allows a persisted grant. When full, files
     * outside [keep] (the ones open right now) are forgotten first.
     */
    @Synchronized
    fun add(uris: List<Uri>, keep: Set<Uri> = emptySet()) {
        // Read first: a failing read must not leave freshly taken grants behind.
        val stored = read()
        val granted = uris.filter(NativeFiles::allowed).distinct().filter(grants::take)
        // Entries whose grant was revoked meanwhile go now, not at the next reconcile().
        val heldKeys = grants.held().map { it.grantKey() }.toSet()
        val old = stored.filter { it.uri.grantKey() in heldKeys }
        if (granted.isEmpty() && old.size == stored.size) return
        val names = stored.associate { it.uri to it.name }
        val time = now()
        val merged = granted.map { RecentFile(it, names[it], time) } + old.filterNot { it.uri in granted }
        val evicted = merged.asReversed().filterNot { it.uri in keep }
            .take((merged.size - MAX_ENTRIES).coerceAtLeast(0))
        if (save(merged - evicted.toSet())) {
            evicted.forEach { grants.release(it.uri) }
        } else {
            granted.filterNot { it in names }.forEach(grants::release)
        }
    }

    @Synchronized
    fun describe(uri: Uri, name: String) {
        val old = read()
        if (old.any { it.uri == uri && it.name != name }) {
            save(old.map { if (it.uri == uri) it.copy(name = name) else it })
        }
    }

    @Synchronized
    fun remove(uri: Uri) {
        if (save(read().filterNot { it.uri == uri })) grants.release(uri)
    }

    /** [keep]: files open right now, which would become unreadable without their grant. */
    @Synchronized
    fun clear(keep: Set<Uri> = emptySet()) {
        val (kept, dropped) = read().partition { it.uri in keep }
        if (!save(kept)) return
        // The stored URI keeps the profile id that releasing needs; held() covers strays.
        dropped.forEach { grants.release(it.uri) }
        val keptKeys = kept.map { it.uri.grantKey() }.toSet()
        grants.held().filterNot { it.grantKey() in keptKeys }.forEach(grants::release)
    }

    // A missing or damaged file is an empty list; reconcile() then releases what it named. Any
    // other read error aborts the call, so one bad read cannot wipe the history.
    private fun read(): List<RecentFile> {
        val bytes = try {
            store.readFully()
        } catch (_: FileNotFoundException) {
            return emptyList()
        }
        return runCatching { parse(bytes.decodeToString()) }.getOrDefault(emptyList())
    }

    private fun parse(json: String): List<RecentFile> {
        val array = JSONArray(json)
        return List(array.length()) { index ->
            val entry = array.getJSONObject(index)
            RecentFile(
                Uri.parse(entry.getString(KEY_URI)),
                entry.optString(KEY_NAME).ifEmpty { null },
                entry.getLong(KEY_TIME),
            )
        }.filter { NativeFiles.allowed(it.uri) }
    }

    // A picker URI from another profile reads "10@authority"; persisted grants drop the "10@".
    private fun Uri.grantKey(): String =
        buildUpon().encodedAuthority(encodedAuthority?.substringAfterLast('@')).build().toString()

    private fun save(entries: List<RecentFile>): Boolean = runCatching {
        val array = JSONArray()
        entries.forEach {
            array.put(
                JSONObject().put(KEY_URI, it.uri.toString()).put(KEY_NAME, it.name.orEmpty())
                    .put(KEY_TIME, it.openedAt),
            )
        }
        val output = store.startWrite()
        runCatching {
            output.write(array.toString().encodeToByteArray())
            // finishWrite() only logs a failed sync.
            output.fd.sync()
            store.finishWrite(output)
        }.onFailure { store.failWrite(output) }.getOrThrow()
        published.value = entries
    }.isSuccess

    companion object {
        const val MAX_ENTRIES = 64
        private const val KEY_URI = "uri"
        private const val KEY_NAME = "name"
        private const val KEY_TIME = "openedAt"

        // One thread keeps calls in the order the UI made them.
        private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
        private var shared: RecentFiles? = null

        // Outside datastore/, which the backup rules upload: file names must not leave the device.
        fun storage(context: Context): File = File(context.noBackupFilesDir, "recent-files.json")

        @Synchronized
        fun of(context: Context): RecentFiles = shared ?: context.applicationContext.let {
            RecentFiles(storage(it), ResolverGrants(it.contentResolver))
        }.also { shared = it }

        fun post(context: Context, action: RecentFiles.() -> Unit) {
            val recents = of(context)
            writer.launch { runCatching { recents.action() } }
        }
    }
}
