package com.kanarek.files

import android.content.ContentResolver
import android.content.Context
import com.kanarek.data.SettingsStore
import com.kanarek.data.Station
import com.kanarek.data.StationLogos
import com.kanarek.widget.KanarekWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** What an import did: [added] new entries, [present] already on the list. */
internal data class Imported(val feeds: Boolean, val added: Int, val present: Int)

/** Hands an opened playlist or OPML file to Radio & TV or News. */
internal object FileImports {
    private const val MAX_BYTES = 8 * 1024 * 1024

    /** Null when the file offers nothing, is too long or cannot be read again. */
    suspend fun read(resolver: ContentResolver, source: NativeFile, type: FileType): FileHandoff? {
        val text = try {
            NativeFiles.text(resolver, source, MAX_BYTES)
        } catch (_: TimeoutCancellationException) {
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        return text?.let { withContext(Dispatchers.Default) { FileHandoffs.of(type, it) } }
    }

    /**
     * Adds to the stored lists. [stationsChanged] gets the whole station list and [feedsAdded] the
     * offered feeds, so that what is already on screen or playing can catch up.
     */
    suspend fun add(
        context: Context,
        offer: FileHandoff,
        stationsChanged: (List<Station>) -> Unit,
        feedsAdded: (List<String>) -> Unit,
    ): Imported {
        val settings = SettingsStore(context.applicationContext)
        return when (offer) {
            is FileHandoff.Stations -> {
                // Network work, so before the transaction and only for what the file brings.
                val stations = StationLogos().enrich(offer.stations, settings.backendUrl.first())
                val merged = settings.addStations(stations)
                if (merged.added > 0) stationsChanged(merged.all)
                Imported(feeds = false, merged.added, offer.stations.size - merged.added)
            }

            is FileHandoff.Feeds -> {
                val merged = settings.addFeeds(offer.urls)
                feedsAdded(offer.urls)
                if (merged.added > 0) KanarekWidgetProvider.refreshAll(context.applicationContext)
                Imported(feeds = true, merged.added, offer.urls.size - merged.added)
            }
        }
    }
}
