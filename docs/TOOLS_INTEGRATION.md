# Tools and Benches

**Tools** destination embeds Codebench, Docbench and Streambench; upstream web products and their Workers stay in [travnie/twojstar/benches](https://github.com/travnie/twojstar/tree/main/benches). Implementation guide, not an unmerged-PR plan.

## Planned native direction

[Native Files research and implementation plan](NATIVE_FILES_PLAN.md) and [Device/API integration plan](DEVICE_API_PLAN.md) describe the proposed Android-owned workshop. Those plans do not change current behavior or Bench ownership; this document continues to describe the shipped integration.

## What works

| Tool | Purpose | Native integration |
| --- | --- | --- |
| Files | Native, read-only file workspace | SAF multiple document picker, MIME/header hint, bounded UTF-8/hex, SHA-256, save copy/share |
| Codebench | QR/barcode generation and scanning | Camera permission; scan result preview; Quick Settings Scan tile |
| Docbench | PDF/DOCX and text/config editing or conversion | Open/share document and export using Android picker |
| Streambench | M3U inspection, XMLTV and stream diagnostics | Open/share playlists; provider/relay operations remain online |

Third page sits in the existing Compose navigation. Playback stays in Kanarek's `PlayerService`, stations remain Kanarek-owned; Streambench is a workshop, **not** another player or station database.

## Offline and online

`.github/scripts/stage-benches.sh` builds verified single-file portable assets from **one pinned twojstar commit**; Android CI/release pipelines stage them before APK packaging. Assets stay out of Git. Local staging needs Node 26, npm, git, Bash 4+ and `sha256sum`; without the assets, Kanarek opens the hosted Bench pages directly (no offline/hosted switch).

- Each bundled Bench has its own HTTPS-like `WebViewAssetLoader` origin, e.g. `https://codebench.appassets.androidplatform.net/bench/portable.html`; embedded content has restricted navigation and network requests.
- The user may explicitly switch to hosted mode when bundled; without bundled assets there is no switch or confirmation.
- Hosted pages are network-dependent, without the same local-only privacy boundary. Streambench online provider/relay uses its existing constrained Worker.

## Files and exports

- Android `ACTION_VIEW` / `ACTION_SEND` / `ACTION_SEND_MULTIPLE` imports use temporary URI grants and a native chooser. Files is available alongside existing Bench destinations; multiple attachments route to Files only. All attachment locations checked; any non-content URI rejected; text-only fallback only with no attachments. Null single-stream extras permit ClipData fallback; malformed non-null extras fail closed. Provider metadata queries are independent; ready queued shares retain arrival order, but a stalled provider cannot block other deliveries.
- Bench imports are read-only and limited to **4 MiB**; plain-text shares are accepted. File types route to the corresponding Bench, with a user choice for ambiguous files such as M3U or XML.
- After the user selects a destination, a bounded import script is injected via `evaluateJavascript` only into that Bench's trusted bundled or hosted HTTPS origin. Hosted pages may make their own network requests; this does not guarantee local-only handling.
- Bundled Blob exports use a chunked receiver with a **32 MiB** limit and `ACTION_CREATE_DOCUMENT`. The user picks where to save; the source URI is not silently overwritten.
- The scanner interprets common QR payloads (URLs, Wi-Fi, contacts, calendar events, calls/messages, location and text). External actions need an explicit tap. Sensitive Wi-Fi passwords are masked in the preview.
- The Scan Quick Settings tile uses a one-use token before automatic camera opening. No QR content is silently stored or sent to a Worker.

Native Files (P1 foundation):

- Open up to 32 content URIs; session-only list, saved-instance URI strings, no persisted URI permissions or durable jobs. Recheck access on inspect; expired grants require reopening. Shared text (4 MiB aggregate) stays in memory across pager navigation and is lost on recreation; warn if pending shares might be lost. No broad storage permissions, network requests by Files, or WebView.
- Provider MIME/size vs bounded header/UTF-8 hint (not validation); text 16 KiB, hex 512 bytes. SHA-256 and copy stream with 64 KiB buffers, independent of Bench's import cap; cancellation between chunks, 30 s per read/write chunk; interrupt blocking stream calls where supported. Providers that ignore thread interruption or block IPC can still delay cancellation; no hard wall-clock guarantee.
- Save copy through CreateDocument; reject the source URI/document ID and matching regular-file device/inode; only accept a new empty regular-file descriptor opened without truncation. Refuse write-only or nonseekable destinations; fail closed if source descriptor stat fails. Pending picker source key survives recreation for URI handles; text content and interrupted copy jobs do not. Interrupted or failed export may leave a partial/empty destination; user must check/remove it. Share explicitly with read grant. No overwrite, conversion, repair, persistent recents, background jobs or format-specific viewer yet.
- Android CI and device tests required before release; scripted corpus, real provider/grant revocation, process recreation and copy interruption remain validation targets.

First-party native imports:

- Docbench v1 ([travnie/twojstar#460](https://github.com/travnie/twojstar/pull/460)) exposes `DocBenchFiles.importFile(File)`: a synchronous acceptance result `{ ok, id? }` that opens the canonical Files workspace.
- The import is browser-local and does not select an editor or silently overwrite existing content.
- Older pinned portable builds use their legacy input IDs, with the Documents/PDF tab activated before dispatch.
- The staging script checks the pinned portable HTML against this compatibility boundary on each build.
- A Files-first portable update without the v1 contract must not ship.
- Hosted Docbench additionally requires a ready v1 API, failing closed instead of silently dispatching to a hidden editor.
- Image shares remain Codebench-first; Docbench Files offered only in online mode while the pinned offline version is still the legacy editor. A separate online option makes the upload boundary explicit when choosing an otherwise bundled Docbench.

The native WebView bridge is deliberately constrained:

- `KanarekExport` is bundled-main-frame-only; Codebench's `KanarekScan` accepts its bundled or exact hosted origin.
- JavaScript enabled only for pinned Bench destinations. Direct file/content URL loading disabled; picker results restricted to content URIs.
- No general-purpose JS interface, broad filesystem permissions or unbounded downloads. The bundled path follows AndroidX's `WebViewAssetLoader` HTTPS-origin model.

## Constraints and follow-up validation

**Export or save before leaving a Bench.** Switching to News or Radio & TV, or returning to the Tools hub, destroys the Bench WebView and discards unsaved in-memory edits.

- Bundled tools can work offline; remote stream playback, Streambench providers/relay and hosted mode require connectivity.
- Keep upstream Bench source, deployment and test ownership in `twojstar`. Update the single staging pin and all hashes together, never the generated HTML by hand.
- Import is not an implicit merge into Kanarek's stations. Preserve original playlist directives; Kanarek's M3U codec is not a lossless Streambench replacement.
- Real-device checks are still needed for QR camera, PDF/DOCX export, playlist fidelity, WebView memory, back navigation, sharing and both release flavors.
- A shortcut/widget for opening Tools or documents, and richer cross-Bench handoffs, are future work; not advertised as shipped features.
- CI's `kanarek-preview-apk` artifact is `com.kanarek.preview` and can be installed beside the signed release. The ordinary `kanarek-debug-apk` cannot update a differently signed release.

Relevant code: `HomeActivity.kt`, `ToolsScreen.kt`, `BenchWebView.kt`, `OfflineBenches.kt`, `IncomingBenchFile.kt`, `BenchExports.kt`, `ScanTileService.kt` and `.github/scripts/stage-benches.sh`. See [Architecture](ARCHITECTURE.md) and [Development](DEVELOPMENT.md).
