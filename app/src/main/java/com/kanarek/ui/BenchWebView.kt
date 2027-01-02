package com.kanarek.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog as AndroidAlertDialog
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kanarek.R
import com.kanarek.data.ScanPayload
import com.kanarek.data.ScanPayloadParser
import com.kanarek.files.IncomingBenchFiles
import com.kanarek.files.PreparedBenchFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// One native hub. Bench code remains owned by travnie/twojstar.
// Observe Codebench's visible scan history, not third-party pages or page data.
// Result only opens an Android confirmation UI; this bridge has no native actions.
private val codeScanObserver = """
(() => {
  if (window.__kanarekScanObserver) return;
  window.__kanarekScanObserver = true;
  const install = () => {
    const history = document.getElementById('scanHist');
    if (!history) return;
    new MutationObserver(records => {
      if (!records.some(record => [...record.addedNodes].some(node =>
          node.nodeType === 1 && node.classList.contains('item')))) return;
      const value = document.getElementById('resVal')?.textContent || '';
      const format = document.getElementById('resFmt')?.textContent || '';
      if (!value || value.length > 16384) return;
      const stop = document.getElementById('camStop');
      if (stop && !stop.disabled) stop.click();
      window.KanarekScan?.postMessage(JSON.stringify({v: 1, text: value, format}));
    }).observe(history, {childList: true});
  };
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', install, {once: true});
  } else install();
})();
""".trimIndent()

private fun isTrustedOrigin(target: Uri, trusted: Uri): Boolean =
    target.scheme == "https" &&
        target.host?.equals(trusted.host, ignoreCase = true) == true &&
        (if (target.port == -1) 443 else target.port) ==
        (if (trusted.port == -1) 443 else trusted.port)

internal class BenchPage(
    val bench: Bench,
    val offline: Boolean,
    val url: String,
    val assetLoader: WebViewAssetLoader?,
) {
    val origin: Uri = Uri.parse(if (offline) OfflineBenches.url(bench.kind) else bench.url)

    fun trusts(target: Uri): Boolean =
        if (offline) OfflineBenches.isTrustedPage(target, bench.kind)
        else isTrustedOrigin(target, origin)

    fun trusts(url: String?): Boolean = url?.let { trusts(Uri.parse(it)) } == true

    fun supportsScan(): Boolean =
        bench == Bench.CODE && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    fun supportsExport(): Boolean =
        offline && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
}

private class BenchDelivery {
    private var startedScanRequest by mutableIntStateOf(0)
    private var dispatchedFileId by mutableStateOf<Long?>(null)

    fun scan(view: WebView?, page: BenchPage, requested: Int, consume: (Int) -> Unit) {
        if (page.bench != Bench.CODE || view == null ||
            requested == 0 || requested <= startedScanRequest || view.progress < 100
        ) return
        if (!page.trusts(view.url)) return
        startedScanRequest = requested
        consume(requested)
        view.evaluateJavascript(
            "(function(){const start=document.getElementById('camStart');if(start&&!start.disabled)start.click();})();",
            null,
        )
    }

    fun deliver(
        view: WebView?,
        incoming: PreparedBenchFile?,
        page: BenchPage,
        scope: CoroutineScope,
        isCurrent: (Long) -> Boolean,
        finished: (Boolean) -> Unit,
    ) {
        if (incoming == null || view == null || view.progress < 100 ||
            incoming.target.name != page.bench.name || dispatchedFileId == incoming.id
        ) return
        if (!page.trusts(view.url)) return
        // Guard before launch; both progress and page-finished callbacks may request delivery.
        dispatchedFileId = incoming.id
        scope.launch {
            val script = withContext(Dispatchers.Default) {
                IncomingBenchFiles.importJavascript(incoming)
            }
            if (!isCurrent(incoming.id)) return@launch
            if (!page.trusts(view.url) || view.progress < 100) {
                finished(false)
                return@launch
            }
            view.evaluateJavascript(script) { result ->
                if (isCurrent(incoming.id)) finished(result?.trim() == "true")
            }
        }
    }
}

internal class BenchExportState(tokenState: MutableState<String?>) {
    private var pendingToken by tokenState
    private var staging by mutableStateOf(false)
    var failed by mutableStateOf(false)
    private val receiver = BenchExportReceiver()

    fun resetReceiver() = receiver.reset()

    fun finishPicker(context: Context, scope: CoroutineScope, result: ActivityResult) {
        val token = pendingToken
        pendingToken = null
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null || token == null) {
            if (token != null) scope.launch(Dispatchers.IO) { BenchExportStore.discard(context, token) }
            if (result.resultCode == Activity.RESULT_OK) failed = true
            return
        }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    attemptExport { BenchExportStore.writeTo(context, token, uri) }
                } finally {
                    BenchExportStore.discard(context, token)
                }
            }
            if (!saved) failed = true
        }
    }

    fun receive(context: Context, scope: CoroutineScope, data: String, launchPicker: (Intent) -> Unit) {
        runCatching {
            if (JSONObject(data).optString("type") == "error") {
                resetReceiver()
                failed = true
            } else {
                receiver.accept(data)?.let { stage(context, scope, it, launchPicker) }
            }
        }.onFailure {
            resetReceiver()
            failed = true
        }
    }

    private fun stage(context: Context, scope: CoroutineScope, payload: BenchExport, launchPicker: (Intent) -> Unit) {
        if (pendingToken != null || staging) {
            failed = true
            return
        }
        staging = true
        scope.launch {
            var token: String? = null
            try {
                val launched = attemptExport {
                    token = withContext(Dispatchers.IO) { BenchExportStore.stage(context, payload) }
                    pendingToken = token
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = payload.mime
                        putExtra(Intent.EXTRA_TITLE, payload.name)
                    }
                    launchPicker(intent)
                }
                if (!launched) {
                    token?.let { BenchExportStore.discard(context, it) }
                    pendingToken = null
                    failed = true
                }
            } catch (cancelled: CancellationException) {
                token?.let { BenchExportStore.discard(context, it) }
                pendingToken = null
                throw cancelled
            } finally {
                staging = false
            }
        }
    }
}

internal fun validBenchPickerUris(uris: Array<Uri>?): Array<Uri>? =
    uris?.takeIf { selected ->
        selected.isNotEmpty() && selected.all {
            it.scheme == ContentResolver.SCHEME_CONTENT && !it.authority.isNullOrBlank()
        }
    }

private class BenchChromeState {
    private var fileCallback by mutableStateOf<ValueCallback<Array<Uri>>?>(null)
    private var cameraRequest by mutableStateOf<PermissionRequest?>(null)
    private var androidPermissionRequest by mutableStateOf<PermissionRequest?>(null)
    private var cameraDialog by mutableStateOf<AndroidAlertDialog?>(null)

    fun finishFilePicker(result: ActivityResult) {
        fileCallback?.onReceiveValue(
            validBenchPickerUris(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)),
        )
        fileCallback = null
    }

    fun chooseFile(
        page: BenchPage,
        view: WebView?,
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?,
        launchPicker: (Intent) -> Unit,
    ): Boolean {
        if (callback == null) return false
        if (fileCallback != null || !page.trusts(view?.url)) {
            callback.onReceiveValue(null)
            return true
        }
        fileCallback = callback
        val chooser = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        runCatching { launchPicker(chooser) }.onFailure { cancelFilePicker() }
        return true
    }

    private fun cancelFilePicker() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
    }

    fun finishCameraPermission(allowed: Boolean) {
        val request = androidPermissionRequest
        androidPermissionRequest = null
        if (request != null && request === cameraRequest) {
            if (allowed) request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else request.deny()
            cameraRequest = null
        }
    }

    fun requestCamera(
        context: Context,
        page: BenchPage,
        request: PermissionRequest,
        launchPermission: (String) -> Unit,
    ) {
        if (page.bench != Bench.CODE || !isTrustedOrigin(request.origin, page.origin) ||
            request.resources.toSet() != setOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE) ||
            androidPermissionRequest != null
        ) {
            request.deny()
            return
        }
        // OS permission is not consent for page scripts. Ask on every request.
        cameraRequest?.deny()
        cameraDialog?.dismiss()
        cameraRequest = request
        val dialog = AndroidAlertDialog.Builder(context)
            .setTitle(R.string.tools_camera_permission_title)
            .setMessage(R.string.tools_camera_permission_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                approveCamera(context, request, launchPermission)
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> denyCamera(request) }
            .setOnCancelListener { denyCamera(request) }
            .create()
        cameraDialog = dialog
        dialog.show()
    }

    private fun approveCamera(context: Context, request: PermissionRequest, launchPermission: (String) -> Unit) {
        if (cameraRequest !== request) return
        cameraDialog?.dismiss()
        cameraDialog = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            cameraRequest = null
        } else {
            androidPermissionRequest = request
            launchPermission(Manifest.permission.CAMERA)
        }
    }

    private fun denyCamera(request: PermissionRequest) {
        if (cameraRequest === request) {
            request.deny()
            cameraRequest = null
        }
        cameraDialog = null
    }

    fun cameraCanceled(request: PermissionRequest) {
        if (cameraRequest !== request) return
        cameraRequest = null
        if (androidPermissionRequest === request) androidPermissionRequest = null
        cameraDialog?.dismiss()
        cameraDialog = null
    }

    fun release() {
        cancelFilePicker()
        cameraRequest?.deny()
        cameraRequest = null
        androidPermissionRequest = null
        cameraDialog?.dismiss()
        cameraDialog = null
    }
}

internal fun WebView.configureBenchSettings(page: BenchPage) {
    val settings = this.settings
    // Disable direct file/content access before attaching clients or loading pages.
    settings.allowContentAccess = false
    settings.allowFileAccess = false
    settings.javaScriptEnabled = page.trusts(page.url)
    settings.javaScriptCanOpenWindowsAutomatically = false
    settings.domStorageEnabled = true
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.mediaPlaybackRequiresUserGesture = true
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
}

private fun WebView.installExportBridge(page: BenchPage, receive: (String) -> Unit) {
    if (!page.supportsExport()) return
    val origins = setOf(OfflineBenches.origin(page.bench.kind))
    WebViewCompat.addWebMessageListener(this, "KanarekExport", origins) { view, message, origin, isMainFrame, _ ->
        if (isMainFrame && isTrustedOrigin(origin, page.origin) && page.trusts(view.url)) {
            view.post { receive(message.data.orEmpty()) }
        }
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        WebViewCompat.addDocumentStartJavaScript(this, benchExportJavaScript, origins)
    }
}

private fun parseScan(data: String): ScanPayload? = runCatching {
    val json = JSONObject(data)
    val value = json.optString("text")
    if (json.optInt("v") != 1 || value.isBlank() || value.length > 16384) null
    else ScanPayloadParser.parse(value)
}.getOrNull()

// Scan bridge reports text only; no native action interface.
private fun WebView.installScanBridge(page: BenchPage, onScan: (ScanPayload) -> Unit) {
    if (!page.supportsScan()) return
    val origins = setOf(if (page.offline) OfflineBenches.origin(page.bench.kind) else Bench.CODE.url)
    WebViewCompat.addWebMessageListener(this, "KanarekScan", origins) { _, message, origin, isMainFrame, _ ->
        if (isMainFrame && isTrustedOrigin(origin, page.origin)) {
            parseScan(message.data.orEmpty())?.let(onScan)
        }
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        WebViewCompat.addDocumentStartJavaScript(this, codeScanObserver, origins)
    }
}

private class BenchNavigationClient(
    private val context: Context,
    private val page: BenchPage,
    private val onHostedLoaded: () -> Unit,
    private val onHostedFailed: () -> Unit,
    private val onScanReady: (WebView?) -> Unit,
    private val onFileReady: (WebView?) -> Unit,
) : WebViewClient() {
    private var mainFrameFailed = false

    private fun hostedFailed(view: WebView?) {
        if (mainFrameFailed) return
        mainFrameFailed = true
        view?.post(onHostedFailed)
    }

    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        if (!page.offline && request?.isForMainFrame == true) hostedFailed(view)
    }

    override fun onReceivedHttpError(
        view: WebView?,
        request: WebResourceRequest?,
        errorResponse: WebResourceResponse?,
    ) {
        if (!page.offline && request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
            hostedFailed(view)
        }
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        val loader = page.assetLoader ?: return null
        return request?.let { OfflineBenches.intercept(loader, it.url, page.bench.kind) }
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val target = request?.url ?: return true
        if (page.trusts(target)) return false
        if (request.isForMainFrame && target.scheme == "https") {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, target)) }
        }
        return true
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        if (!page.trusts(url)) return
        if (!page.offline && !mainFrameFailed) onHostedLoaded()
        if (view != null && page.offline && page.bench == Bench.CODE &&
            (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        ) {
            // Emulator smoke: UIAutomator does not consistently expose WebView DOM nodes.
            // Fixed readiness probe only, no document data or user content.
            view.evaluateJavascript(
                "Boolean(document.getElementById('camStart') && document.getElementById('fileInput'))",
            ) { ready ->
                if (ready == "true" && page.trusts(view.url)) {
                    Log.d("BenchSmoke", "Offline Codebench DOM ready")
                }
            }
        }
        if (page.supportsExport() && needsFallbackScript()) view?.evaluateJavascript(benchExportJavaScript, null)
        onScanReady(view)
        onFileReady(view)
        if (page.supportsScan() && needsFallbackScript()) view?.evaluateJavascript(codeScanObserver, null)
    }

    private fun needsFallbackScript(): Boolean =
        !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    // POST navigation may skip shouldOverrideUrlLoading.
    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        mainFrameFailed = false
        if (!page.trusts(url)) view?.stopLoading()
    }
}

private class BenchChromeClient(
    private val context: Context,
    private val page: BenchPage,
    private val state: BenchChromeState,
    private val launchFile: (Intent) -> Unit,
    private val launchCamera: (String) -> Unit,
    private val onFileReady: (WebView?) -> Unit,
) : WebChromeClient() {
    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        if (newProgress == 100) onFileReady(view)
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?,
    ): Boolean = state.chooseFile(page, webView, filePathCallback, fileChooserParams, launchFile)

    override fun onPermissionRequest(request: PermissionRequest) =
        state.requestCamera(context, page, request, launchCamera)

    override fun onPermissionRequestCanceled(request: PermissionRequest) = state.cameraCanceled(request)
}

@Composable
internal fun BenchWebView(
    bench: Bench,
    useHosted: Boolean,
    pendingScanRequest: Int,
    onScanRequestConsumed: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onExit: () -> Unit,
    onScan: (ScanPayload) -> Unit,
    onHostedLoaded: () -> Unit,
    onHostedFailed: () -> Unit,
    incomingFile: PreparedBenchFile?,
    onFileImported: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val page = remember(bench, context, useHosted) {
        val offline = !useHosted && OfflineBenches.isBundled(context, bench.kind)
        BenchPage(
            bench, offline, OfflineBenches.destination(offline, bench.kind, bench.url),
            if (offline) OfflineBenches.loader(context, bench.kind) else null,
        )
    }
    val chrome = remember(page) { BenchChromeState() }
    // Saveable token, bytes remain in private cache.
    val tokenState = rememberSaveable(bench) { mutableStateOf<String?>(null) }
    val export = remember(bench, tokenState) { BenchExportState(tokenState) }
    val delivery = remember(bench) { BenchDelivery() }
    val currentPage by rememberUpdatedState(page)
    val currentScanRequest by rememberUpdatedState(pendingScanRequest)
    val currentConsume by rememberUpdatedState(onScanRequestConsumed)
    val currentFile by rememberUpdatedState(incomingFile)
    val currentImportFinished by rememberUpdatedState(onFileImported)
    val currentScan by rememberUpdatedState(onScan)
    val currentHostedLoaded by rememberUpdatedState(onHostedLoaded)
    val currentHostedFailed by rememberUpdatedState(onHostedFailed)
    val onScanReady: (WebView?) -> Unit = {
        if (page === currentPage) delivery.scan(it, page, currentScanRequest, currentConsume)
    }
    val onFileReady: (WebView?) -> Unit = {
        if (page === currentPage) {
            delivery.deliver(it, currentFile, page, scope, { id ->
                page === currentPage && currentFile?.id == id
            }) { imported -> currentImportFinished(imported) }
        }
    }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        export.finishPicker(context, scope, it)
    }
    val filePicker = key(page) {
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            chrome.finishFilePicker(it)
        }
    }
    val cameraPermission = key(page) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            chrome.finishCameraPermission(it)
        }
    }
    val webView = remember(page) {
        require(page.trusts(page.url)) { "Untrusted Bench destination" }
        val view = WebView(context)
        view.configureBenchSettings(page)
        view.installExportBridge(page) { data ->
            if (page === currentPage) export.receive(context, scope, data) { exportPicker.launch(it) }
        }
        view.installScanBridge(page) { if (page === currentPage) currentScan(it) }
        view.webViewClient = BenchNavigationClient(
            context, page,
            { if (page === currentPage) currentHostedLoaded() },
            { if (page === currentPage) currentHostedFailed() },
            onScanReady, onFileReady,
        )
        view.webChromeClient = BenchChromeClient(
            context, page, chrome, { filePicker.launch(it) }, { cameraPermission.launch(it) }, onFileReady,
        )
        view.loadUrl(page.url)
        view
    }
    // Keep content access disabled on the retained Compose instance, too.
    webView.settings.allowContentAccess = false

    BackHandler { if (webView.canGoBack()) webView.goBack() else onExit() }
    LaunchedEffect(pendingScanRequest, webView) { onScanReady(webView) }
    LaunchedEffect(incomingFile?.id, webView) { onFileReady(webView) }
    ObserveBenchLifecycle(webView, chrome, export)
    if (export.failed) BenchExportError { export.failed = false }
    key(webView) {
        AndroidView(
            factory = { webView },
            modifier = modifier,
            onReset = null,
            onRelease = { released ->
                released.stopLoading()
                released.destroy()
            },
        )
    }
}

@Composable
private fun ObserveBenchLifecycle(webView: WebView, chrome: BenchChromeState, export: BenchExportState) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(webView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView.onPause()
            chrome.release()
            export.resetReceiver()
            // Rotation may dispose the WebView while the Android save picker is open.
        }
    }
}

@Composable
private fun BenchExportError(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tools_export_failed_title)) },
        text = { Text(stringResource(R.string.tools_export_failed)) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}
