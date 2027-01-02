package com.kanarek.screenshots

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.AdapterViewAnimator
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import androidx.work.Configuration
import androidx.work.WorkManager
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kanarek.HomeActivity
import com.kanarek.R
import com.kanarek.data.NewsItem
import com.kanarek.data.Station
import com.kanarek.data.StationKind
import com.kanarek.files.FileEntries
import com.kanarek.files.FileEntry
import com.kanarek.files.FileFilter
import com.kanarek.files.FileHandoff
import com.kanarek.files.FileListing
import com.kanarek.files.FileMetadata
import com.kanarek.files.FilePreviews
import com.kanarek.files.NativeFile
import com.kanarek.files.NativeInspection
import com.kanarek.files.RecentFile
import com.kanarek.player.PlayerUiState
import com.kanarek.ui.FileOffer
import com.kanarek.ui.FileScreen
import com.kanarek.ui.FileScreenActions
import com.kanarek.ui.FileScreenState
import com.kanarek.ui.FilesList
import com.kanarek.ui.FilesListScaffold
import com.kanarek.ui.NowPlayingCard
import com.kanarek.ui.theme.KanarekTheme
import com.kanarek.widget.KanarekWidgetProvider
import com.kanarek.widget.NewsRemoteViewsService
import com.kanarek.widget.NewsWidgetConfig
import com.kanarek.widget.NewsWidgetSnapshot
import com.kanarek.widget.NewsWidgetStore
import com.kanarek.widget.PlayerWidgetProvider
import com.kanarek.widget.PlayerWidgetState
import com.kanarek.widget.QuoteRemoteViewsService
import com.kanarek.widget.QuoteWidgetProvider
import com.kanarek.widget.WidgetSizeClass
import java.time.Duration
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * JVM screenshots of the app pages and launcher widgets, for reviewing UI changes without an
 * emulator. Record: `./gradlew :app:recordRoborazziPlayDebug --tests '*ScreenshotTest*'`;
 * PNGs land in app/build/outputs/roborazzi. Feeds load live when the network allows, so these
 * are for review, not golden-image verification.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun page(
        index: Int,
        name: String,
    ) {
        // Initialise native graphics' JNI class cache on the test thread. If a background thread
        // (player/Coil) gets there first, the JNI lookup of java.nio buffers fails and aborts.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.IntBuffer.allocate(1))
        ActivityScenario.launch(HomeActivity::class.java).use {
            idle()
            if (index != HomeActivity.PAGE_READER) {
                // Navigate like a user: under Robolectric a cold-start EXTRA_PAGE doesn't move the
                // pager (it does on a device; the emulator job checks that).
                // The bottom-bar tab; the closed drawer holds an off-screen twin.
                val title = if (index == HomeActivity.PAGE_PLAYER) R.string.player_title else R.string.files_title
                val tabs = compose.onAllNodes(hasText(app.getString(title)) and hasClickAction())
                val onScreen = tabs.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.left >= 0f }
                tabs[onScreen].performClick()
                idle()
                tabs[onScreen].assertIsSelected()
            }
            // Files shows its empty state only once the history has loaded off the main thread.
            if (index == HomeActivity.PAGE_FILES) {
                compose.waitUntil(5_000) {
                    idle()
                    compose.onAllNodes(hasText(app.getString(R.string.files_open))).fetchSemanticsNodes().isNotEmpty()
                }
            }
            captureScreenRoboImage("$OUT/$name.png")
        }
    }

    /** Draws one composable with made-up data, for screens that need files to show anything. */
    private fun draw(name: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.IntBuffer.allocate(1))
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { activity ->
            activity.get().setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    KanarekTheme(dynamicColor = false) { Surface { content() } }
                }
            }
            idle()
            captureScreenRoboImage("$OUT/$name.png")
        }
    }

    private val now = 1_798_884_000_000L

    private fun entry(name: String, size: Long, daysAgo: Int?): FileEntry {
        val uri = Uri.parse("content://example.test/file").buildUpon().appendPath(name).build()
        val saved = daysAgo?.let { RecentFile(uri, name, now - it * 86_400_000L, size) }
        return FileEntries.entry(NativeFile(uri), saved, FileListing(name, size))
    }

    private val sample = listOf(
        entry("Rozkład jazdy zima.pdf", 1_200_000, 0),
        entry("moje-stacje.m3u", 4_200, 0),
        entry("udostępnione.jpg", 380_000, null),
        entry("zdjecia-grudzien.zip", 48_000_000, 1),
        entry("notatki z zebrania.md", 6_000, 4),
    )

    private fun list(name: String, filter: FileFilter = FileFilter.ALL, fontScale: Float = 1f) =
        draw(name, fontScale) {
            FilesList(
                FileEntries.group(sample, filter, now, ZoneOffset.UTC), filter, {}, busy = false,
                onOpen = {}, onRemove = {}, onClear = {},
            )
        }

    private fun listPage(name: String, removed: Boolean) = draw(name) {
        val snackbar = remember { SnackbarHostState() }
        if (removed) {
            LaunchedEffect(Unit) {
                snackbar.showSnackbar("Usunięto z listy", "Cofnij", duration = SnackbarDuration.Indefinite)
            }
        }
        FilesListScaffold(canOpen = true, snackbar, onMenu = {}, onCodebench = {}, onOpen = {}) { padding ->
            FilesList(
                FileEntries.group(if (removed) sample.drop(1) else sample, FileFilter.ALL, now, ZoneOffset.UTC),
                FileFilter.ALL, {},
                busy = false, onOpen = {}, onRemove = {}, onClear = {},
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }

    @Test
    @Config(qualifiers = "+pl")
    fun filesPage() = listPage("files_page_pl", removed = false)

    @Test
    @Config(qualifiers = "+pl")
    fun filesPageRemoved() = listPage("files_page_removed_pl", removed = true)

    @Test
    @Config(qualifiers = "+pl-night")
    fun filesPageDark() = listPage("files_page_dark_pl", removed = false)

    private fun file(
        name: String,
        open: Boolean = false,
        failed: Boolean = false,
        row: Int = 0,
        offer: FileOffer? = null,
    ) = draw(name) {
        val info = NativeInspection(
            FileMetadata("Rozkład jazdy zima.pdf", "application/pdf", 1_200_000),
            FilePreviews.inspect(byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x34, 0x0A, 0), false),
        )
        FileScreen(
            FileScreenState(sample[row], info.takeUnless { failed }, failed = failed, offer = offer),
            FileScreenActions(),
            detailsInitiallyOpen = open,
        )
    }

    @Test
    @Config(qualifiers = "+pl")
    fun fileScreenPlaylist() = file(
        "file_screen_playlist", row = 1,
        offer = FileOffer(
            feeds = false,
            FileHandoff.Stations(List(12) { Station(id = "$it", name = "$it", streamUrl = "https://example.invalid/$it") }),
        ),
    )

    @Test
    @Config(qualifiers = "+pl-night")
    fun fileScreenFeedsPending() = file("file_screen_opml_pending", row = 1, offer = FileOffer(feeds = true, null))

    @Test fun filesListLight() = list("files_list_light")

    @Test
    @Config(qualifiers = "+night")
    fun filesListDark() = list("files_list_dark")

    @Test fun filesListLargeFont() = list("files_list_large_font", fontScale = 2f)

    @Test fun filesListFiltered() = list("files_list_media", FileFilter.MEDIA)

    @Test
    @Config(qualifiers = "+pl")
    fun filesListPolish() = list("files_list_pl")

    @Test
    @Config(qualifiers = "+pl")
    fun fileScreen() = file("file_screen")

    @Test
    @Config(qualifiers = "+pl")
    fun fileScreenDetails() = file("file_screen_details", open = true)

    @Test
    @Config(qualifiers = "+pl")
    fun fileScreenUnreadable() = file("file_screen_unreadable", failed = true)

    private fun nowPlayingBar(name: String, playing: Boolean) {
        val station = Station("1", "Radio ZET", "https://example.com/zet", kind = StationKind.RADIO)
        // Same JNI warm-up as page(): the station logo starts Coil.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.IntBuffer.allocate(1))
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { activity ->
            activity.get().setContent {
                KanarekTheme(dynamicColor = false) {
                    Surface {
                        NowPlayingCard(
                            PlayerUiState(listOf(station), currentIndex = 0, isPlaying = playing, hasPlayed = true),
                            onOpenPlayer = {},
                            onTogglePlayback = {},
                        )
                    }
                }
            }
            idle()
            captureScreenRoboImage("$OUT/$name.png")
        }
    }

    @Test fun nowPlayingLight() = nowPlayingBar("now_playing_light", playing = true)

    @Test
    @Config(qualifiers = "+night")
    fun nowPlayingPausedDark() = nowPlayingBar("now_playing_paused_dark", playing = false)

    private fun idle() {
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)) }
        compose.waitForIdle()
    }

    @Test fun readerLight() = page(0, "reader_light")

    @Test fun playerLight() = page(1, "player_light")

    @Test fun filesLight() = page(HomeActivity.PAGE_FILES, "files_light")

    @Test
    @Config(qualifiers = "+night")
    fun readerDark() = page(0, "reader_dark")

    @Test
    @Config(qualifiers = "+night")
    fun playerDark() = page(1, "player_dark")

    @Test
    @Config(qualifiers = "+night")
    fun filesDark() = page(HomeActivity.PAGE_FILES, "files_dark")

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun readerTablet() = page(0, "reader_tablet")

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun playerTablet() = page(1, "player_tablet")

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun filesTablet() = page(HomeActivity.PAGE_FILES, "files_tablet")

    private fun capture(
        views: RemoteViews,
        name: String,
        widthDp: Int,
        heightDp: Int,
        list: Triple<Int, Int, RemoteViewsService.RemoteViewsFactory>? = null,
    ) {
        val host = FrameLayout(app)
        views.apply(app, host).let(host::addView)
        // Robolectric binds no RemoteViewsService; feed the collection from its factory directly.
        list?.let { (id, emptyId, factory) ->
            host.findViewById<AdapterView<*>>(id).apply {
                emptyView = host.findViewById(emptyId)
                bind(factory)
                (this as? AdapterViewAnimator)?.displayedChild = 0 // flipper shows nothing until told
            }
        }
        val d = app.resources.displayMetrics.density
        // Two passes with the looper run in between: AdapterViewFlipper adds its child during
        // the first layout and fades it in from alpha 0.
        repeat(2) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            host.measure(
                View.MeasureSpec.makeMeasureSpec((widthDp * d).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((heightDp * d).toInt(), View.MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        }
        val bitmap = Bitmap.createBitmap(host.measuredWidth, host.measuredHeight, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(WALLPAPER) // widgets are translucent; show them over a launcher-ish backdrop
            host.draw(this)
        }
        bitmap.captureRoboImage("$OUT/$name.png")
    }

    @Suppress("UNCHECKED_CAST")
    private fun AdapterView<*>.bind(factory: RemoteViewsService.RemoteViewsFactory) {
        factory.onCreate()
        factory.onDataSetChanged()
        (this as AdapterView<BaseAdapter>).adapter =
            object : BaseAdapter() {
                override fun getCount() = factory.count

                override fun getItem(position: Int) = position

                override fun getItemId(position: Int) = factory.getItemId(position)

                override fun getView(
                    position: Int,
                    convertView: View?,
                    parent: ViewGroup,
                ): View = factory.getViewAt(position).apply(app, parent)
            }
    }

    private fun factory(
        service: Class<out RemoteViewsService>,
    ): RemoteViewsService.RemoteViewsFactory =
        Robolectric
            .setupService(service)
            .onGetViewFactory(Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ID))

    private fun size(sizeClass: WidgetSizeClass): Pair<Int, Int> =
        when (sizeClass.ordinal) {
            0 -> 180 to 110
            1 -> 320 to 180
            else -> 320 to 360
        }

    @Test
    fun widgets() {
        val station =
            Station(
                id = "radio",
                name = "Radio Example",
                streamUrl = "https://example.com/live",
                groupTitle = "Music",
                kind = StationKind.RADIO,
            )
        val config =
            NewsWidgetConfig(
                feeds = listOf("https://example.com/feed.xml"),
                headlines = false,
                intervalSeconds = 7,
            )
        // Bind the fixture id so Robolectric keeps the per-size options set below.
        shadowOf(AppWidgetManager.getInstance(app))
            .bindAppWidgetId(ID, ComponentName(app, QuoteWidgetProvider::class.java))
        // NewsRemoteViewsService reconciles refresh work on bind; the app disables auto-init.
        WorkManager.initialize(app, Configuration.Builder().build())
        NewsWidgetStore(app).apply {
            saveConfig(ID, config)
            saveSnapshot(ID, NewsWidgetSnapshot(FIXTURE_NEWS, lastUpdatedMillis = 1_700_000_000_000L))
        }
        WidgetSizeClass.entries.forEach { sizeClass ->
            val (w, h) = size(sizeClass)
            val tag = sizeClass.name.lowercase()
            // The collection factories size their rows from the widget's options, like on a launcher.
            AppWidgetManager.getInstance(app).updateAppWidgetOptions(
                ID,
                Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
                },
            )
            capture(
                PlayerWidgetProvider.buildViews(
                    context = app,
                    appWidgetId = ID,
                    state =
                        PlayerWidgetState(station = station, isPlaying = true, nowPlaying = "Artist — Track title"),
                    sizeClass = sizeClass,
                ),
                "widget_player_$tag",
                w,
                h,
            )
            capture(
                KanarekWidgetProvider().buildViews(
                    context = app,
                    appWidgetId = ID,
                    config = config,
                    lastUpdatedMillis = 1_700_000_000_000L,
                    sizeClass = sizeClass,
                ),
                "widget_news_$tag",
                w,
                h,
                Triple(R.id.news_flipper, R.id.widget_empty, factory(NewsRemoteViewsService::class.java)),
            )
            capture(
                RemoteViews(app.packageName, R.layout.quote_widget),
                "widget_quote_$tag",
                w,
                h,
                Triple(R.id.quote_list, R.id.quote_empty, factory(QuoteRemoteViewsService::class.java)),
            )
        }
    }

    private companion object {
        const val OUT = "build/outputs/roborazzi"
        const val ID = 42
        const val WALLPAPER = 0xFF3A5A78.toInt()
        val FIXTURE_NEWS =
            listOf(
                "Kanarek ships JVM screenshot tests" to "Roborazzi renders pages and widgets without an emulator.",
                "Second headline that is long enough to wrap onto another line" to "Short summary.",
                "Third item" to "Summary three.",
            ).mapIndexed { i, (title, summary) ->
                NewsItem(
                    title = title,
                    link = "https://example.com/$i",
                    summary = summary,
                    imageUrl = null,
                    source = "Example News",
                    publishedAtMillis = 1_700_000_000_000L - i * 600_000L,
                )
            }
    }
}
