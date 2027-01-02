package com.kanarek

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.kanarek.data.AppThemeMode
import com.kanarek.data.appendToFeedDraft
import com.kanarek.scanner.ScanTileToken
import com.kanarek.files.IncomingBenchFile
import com.kanarek.files.IncomingBenchFiles
import com.kanarek.files.ShareReplayGuard
import com.kanarek.player.PlayerActionAuth
import com.kanarek.player.PlayerService
import com.kanarek.data.NewsRepository
import com.kanarek.data.SettingsStore
import com.kanarek.ui.FilesLinks
import com.kanarek.ui.NowPlayingBar
import com.kanarek.ui.PlayerScreen
import com.kanarek.ui.rememberPlayerService
import com.kanarek.ui.ReaderScreen
import com.kanarek.ui.Bench
import com.kanarek.ui.FilesPage
import com.kanarek.ui.rememberBenchHost
import com.kanarek.ui.rememberFileOperations
import com.kanarek.ui.rememberFilesWorkspace
import com.kanarek.ui.theme.KanarekTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The app's one window: the news reader, radio/TV player and tools live as pages
 * of a [HorizontalPager] — swipe between them, tap the bottom navigation bar, or use the
 * navigation drawer (hamburger in either page's top bar), which also offers "close app".
 * Replaces the old three-activity setup (chooser -> MainActivity / PlayerActivity); the
 * player widget deep-links straight to the player page via [EXTRA_PAGE].
 */
class HomeActivity : ComponentActivity() {
    private val requestedPage = mutableIntStateOf(PAGE_READER)
    private var visiblePage = PAGE_READER

    // A repeated request for the same page (notification, widget) must steer the pager again.
    private val pageRequests = mutableIntStateOf(0)
    private val scanRequest = mutableIntStateOf(0)
    private val consumedScanRequest = mutableIntStateOf(0)
    private val inboundFile = mutableStateOf<IncomingBenchFile?>(null)
    private val queuedFiles = ArrayDeque<IncomingBenchFile>()
    private var parsingShares = 0
    private var shares = ShareReplayGuard(null)

    private fun receiveExternalFile(external: Intent?, fromLaunch: Boolean = false) {
        if (external?.action !in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) return
        // Content providers are untrusted and may be slow. Never query on the UI thread.
        val arrival = IncomingBenchFiles.reserveShareId()
        if (fromLaunch) shares.launched(arrival)
        parsingShares++
        lifecycleScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    IncomingBenchFiles.fromIntent(external, contentResolver, arrival)
                }
                if (parsed == null) {
                    shares.handled(arrival)
                    return@launch
                }
                // Main-thread queue updates only. A stalled provider must not block
                // unrelated shares; preserve arrival order among ready queued deliveries.
                if (inboundFile.value == null) {
                    inboundFile.value = parsed
                } else {
                    val index = queuedFiles.indexOfFirst { it.id > parsed.id }
                    if (index < 0) queuedFiles.addLast(parsed) else queuedFiles.add(index, parsed)
                }
                visiblePage = PAGE_FILES
                requestedPage.intValue = PAGE_FILES
            } finally {
                parsingShares--
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedPage.intValue = (savedInstanceState?.takeIf { it.containsKey(STATE_PAGE) }?.getInt(STATE_PAGE)
            ?: intent?.getIntExtra(EXTRA_PAGE, PAGE_READER) ?: PAGE_READER).coerceIn(PAGE_READER, PAGE_FILES)
        visiblePage = requestedPage.intValue
        if (savedInstanceState?.getBoolean(STATE_PENDING_SHARES) == true) {
            android.widget.Toast.makeText(this, R.string.files_pending_shares, android.widget.Toast.LENGTH_LONG).show()
        }
        if (ScanTileToken.consume(intent?.getStringExtra(EXTRA_SCAN_TOKEN))) {
            scanRequest.intValue++
        }
        shares = ShareReplayGuard(savedInstanceState)
        intent?.takeIf(shares::accepts)?.let { receiveExternalFile(it, fromLaunch = !shares.isLateDelivery(it)) }
        val settings = SettingsStore(applicationContext)
        val repository = NewsRepository()
        setContent {
            val themeMode by
                settings.appThemeMode.collectAsStateWithLifecycle(initialValue = AppThemeMode.SYSTEM)
            KanarekTheme(mode = themeMode) {
                HomeShell(
                    settings = settings,
                    repository = repository,
                    themeMode = themeMode,
                    requestedPage = requestedPage.intValue,
                    pageRequest = pageRequests.intValue,
                    onPageChanged = { visiblePage = it },
                    pendingScanRequest = scanRequest.intValue.takeIf { it > consumedScanRequest.intValue } ?: 0,
                    inboundFile = inboundFile.value,
                    onFileHandled = { id ->
                        if (inboundFile.value?.id == id) {
                            shares.handled(id)
                            inboundFile.value = if (queuedFiles.isEmpty()) null else queuedFiles.removeFirst()
                            // Drops the consumed intent for configuration changes; ShareReplayGuard
                            // covers the cases where the system brings the original one back.
                            if (inboundFile.value == null &&
                                intent?.action in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)
                            ) {
                                setIntent(Intent(this, HomeActivity::class.java).apply {
                                    action = Intent.ACTION_MAIN
                                })
                            }
                        }
                    },
                    onScanRequestConsumed = { id ->
                        if (id > consumedScanRequest.intValue) consumedScanRequest.intValue = id
                    },
                    onScanRequested = { scanRequest.intValue++ },
                    // Playback outlives the screens; "Close app" is the one exit that ends it.
                    onCloseApp = {
                        val close = Intent(this, PlayerService::class.java).setAction(PlayerService.ACTION_CLOSE)
                        startService(PlayerActionAuth.attach(this, close))
                        finishAffinity()
                    },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_PAGE, visiblePage)
        shares.save(outState)
        // Only the current Intent can be replayed; pending deliveries are session-owned.
        outState.putBoolean(STATE_PENDING_SHARES, queuedFiles.isNotEmpty() ||
            parsingShares > 0 || inboundFile.value != null)
        super.onSaveInstanceState(outState)
    }

    // singleTop: a player-widget tap while the app is already open lands here, not in onCreate.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedPage.intValue = intent.getIntExtra(EXTRA_PAGE, requestedPage.intValue).coerceIn(PAGE_READER, PAGE_FILES)
        if (intent.hasExtra(EXTRA_PAGE)) {
            visiblePage = requestedPage.intValue
            pageRequests.intValue++
        }
        if (ScanTileToken.consume(intent.getStringExtra(EXTRA_SCAN_TOKEN))) scanRequest.intValue++
        // Before parsing starts: the IO thread reads the same extras.
        shares.markLateDelivery(intent)
        receiveExternalFile(intent)
        setIntent(intent)
    }

    companion object {
        private const val STATE_PENDING_SHARES = "kanarek.pendingShares"
        private const val STATE_PAGE = "kanarek.visiblePage"
        const val EXTRA_PAGE = "com.kanarek.extra.PAGE"
        const val EXTRA_SCAN_TOKEN = "com.kanarek.extra.SCAN_TOKEN"
        const val PAGE_READER = 0
        const val PAGE_PLAYER = 1
        const val PAGE_FILES = 2
    }
}

private const val PAGE_COUNT = 3

@Composable
private fun HomeShell(
    settings: SettingsStore,
    repository: NewsRepository,
    themeMode: AppThemeMode,
    requestedPage: Int,
    pageRequest: Int,
    onPageChanged: (Int) -> Unit,
    pendingScanRequest: Int,
    onScanRequestConsumed: (Int) -> Unit,
    onScanRequested: () -> Unit,
    inboundFile: IncomingBenchFile?,
    onFileHandled: (Long) -> Unit,
    onCloseApp: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val pagerState = rememberPagerState(initialPage = requestedPage) { PAGE_COUNT }
    val workspace = rememberFilesWorkspace()
    val playerService = rememberPlayerService()
    val operations = rememberFileOperations(workspace)
    val feedDraft = rememberSaveable { mutableStateOf<String?>(null) }
    val benches = rememberBenchHost(pendingScanRequest, inboundFile, onFileHandled)
    val limitMessage = stringResource(R.string.files_limit)
    LaunchedEffect(pagerState.currentPage) { onPageChanged(pagerState.currentPage) }

    // External page requests (widget deep-link via onNewIntent) steer the pager.
    LaunchedEffect(requestedPage, pageRequest, inboundFile?.id) {
        if (pagerState.currentPage != requestedPage) pagerState.animateScrollToPage(requestedPage)
    }

    // A notification or widget asks for a page: uncover it. The scan tile asks for Files and
    // wants Codebench on top, so that request leaves an open Bench alone.
    LaunchedEffect(pageRequest) {
        if (pageRequest == 0 || requestedPage == HomeActivity.PAGE_FILES) return@LaunchedEffect
        if (benches.isOpen) benches.close()
        // A scan nobody picked up must not bring Codebench back over the page just asked for.
        if (pendingScanRequest > 0) onScanRequestConsumed(pendingScanRequest)
    }

    // Keyboard and D-pad must not reach what a Bench covers.
    val focusManager = LocalFocusManager.current
    LaunchedEffect(benches.isOpen) { if (benches.isOpen) focusManager.clearFocus() }

    fun goTo(page: Int) {
        scope.launch {
            drawerState.close()
            pagerState.animateScrollToPage(page)
        }
    }
    val openMenu: () -> Unit = { scope.launch { drawerState.open() } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        modifier = Modifier.focusProperties { onEnter = { if (benches.isOpen) cancelFocusChange() } }.focusGroup(),
        // Edge swipes belong to the pager; the drawer opens via the hamburger only
        // (and can still be swiped shut once open).
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 20.dp),
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Article, contentDescription = null) },
                    label = { Text(stringResource(R.string.home_news)) },
                    selected = pagerState.currentPage == HomeActivity.PAGE_READER,
                    onClick = { goTo(HomeActivity.PAGE_READER) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Radio, contentDescription = null) },
                    label = { Text(stringResource(R.string.player_title)) },
                    selected = pagerState.currentPage == HomeActivity.PAGE_PLAYER,
                    onClick = { goTo(HomeActivity.PAGE_PLAYER) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                    label = { Text(stringResource(R.string.files_title)) },
                    selected = pagerState.currentPage == HomeActivity.PAGE_FILES,
                    onClick = { goTo(HomeActivity.PAGE_FILES) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    text = stringResource(R.string.appearance),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                )
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = mode == themeMode,
                            onClick = { scope.launch { settings.setAppThemeMode(mode) } },
                            label = {
                                Text(
                                    stringResource(
                                        when (mode) {
                                            AppThemeMode.SYSTEM -> R.string.theme_system
                                            AppThemeMode.LIGHT -> R.string.theme_light
                                            AppThemeMode.DARK -> R.string.theme_dark
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Close, contentDescription = null) },
                    label = { Text(stringResource(R.string.close_app)) },
                    selected = false,
                    onClick = onCloseApp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        },
    ) {
        Scaffold(
            // The pages carry their own Scaffolds (their top bars handle the status bar) and
            // the NavigationBar below handles the system nav inset itself — so this outer
            // Scaffold must not add system-bar padding of its own.
            contentWindowInsets = WindowInsets(0.dp),
            bottomBar = {
                Column {
                    NowPlayingBar(
                        service = playerService,
                        visible = pagerState.currentPage != HomeActivity.PAGE_PLAYER,
                        onOpenPlayer = { goTo(HomeActivity.PAGE_PLAYER) },
                    )
                    NavigationBar {
                        NavigationBarItem(
                            selected = pagerState.currentPage == HomeActivity.PAGE_READER,
                            onClick = { goTo(HomeActivity.PAGE_READER) },
                            icon = { Icon(Icons.Filled.Article, contentDescription = null) },
                            label = { Text(stringResource(R.string.home_news)) },
                        )
                        NavigationBarItem(
                            selected = pagerState.currentPage == HomeActivity.PAGE_PLAYER,
                            onClick = { goTo(HomeActivity.PAGE_PLAYER) },
                            icon = { Icon(Icons.Filled.Radio, contentDescription = null) },
                            label = { Text(stringResource(R.string.player_title)) },
                        )
                        NavigationBarItem(
                            selected = pagerState.currentPage == HomeActivity.PAGE_FILES,
                            onClick = { goTo(HomeActivity.PAGE_FILES) },
                            icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                            label = { Text(stringResource(R.string.files_title)) },
                        )
                    }
                }
            },
        ) { padding ->
            HorizontalPager(
                state = pagerState,
                // Keep the neighbour page alive so the player's service binding (and the
                // reader's loaded stories) survive swiping away and back.
                beyondViewportPageCount = 1,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        // The NavigationBar already covers the system nav area; stop the
                        // inner Scaffolds from padding their bottoms for it a second time.
                        .consumeWindowInsets(WindowInsets.navigationBars),
            ) { page ->
                when (page) {
                    HomeActivity.PAGE_READER ->
                        ReaderScreen(
                            settings = settings,
                            repository = repository,
                            isActive = pagerState.currentPage == HomeActivity.PAGE_READER,
                            onMenu = openMenu,
                            feedDraft = feedDraft,
                        )
                    HomeActivity.PAGE_PLAYER ->
                        PlayerScreen(
                            settings = settings,
                            service = playerService,
                            isActive = pagerState.currentPage == HomeActivity.PAGE_PLAYER,
                            onMenu = openMenu,
                            onStreambench = { benches.open(Bench.STREAM) },
                        )
                    HomeActivity.PAGE_FILES ->
                        FilesPage(
                            workspace = workspace,
                            operations = operations,
                            isActive = pagerState.currentPage == HomeActivity.PAGE_FILES && !benches.isOpen,
                            onMenu = openMenu,
                            onCodebench = { benches.open(Bench.CODE) },
                            onScan = onScanRequested,
                            links = FilesLinks(
                                // A player with nothing loaded reads the stored list when it starts.
                                stationsChanged = { all ->
                                    playerService?.takeIf { it.uiState.value.stations.isNotEmpty() }
                                        ?.setPlaylist(all)
                                },
                                feedsAdded = { urls ->
                                    feedDraft.value = feedDraft.value?.let { appendToFeedDraft(it, urls) }
                                },
                                show = ::goTo,
                            ),
                        )
                }
            }
        }
    }

    // Composed after the pages, so its Back handling wins over theirs.
    benches.Layer(pendingScanRequest, onScanRequestConsumed)
    benches.Dialogs(
        showIncoming = pagerState.currentPage == HomeActivity.PAGE_FILES || benches.isOpen,
        inboundFile = inboundFile,
        onFileHandled = onFileHandled,
    ) { source ->
        if (workspace.add(source)) {
            if (benches.isOpen) benches.close()
            goTo(HomeActivity.PAGE_FILES)
        } else {
            benches.fail(limitMessage)
        }
        onFileHandled(source.id)
    }
}
