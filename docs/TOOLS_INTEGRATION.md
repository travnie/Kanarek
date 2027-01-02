# Tools and Benches

Native Files is a top-level destination. Codebench (scanner icon in Files) and Streambench (Radio & TV menu) are embedded and open over the current page; upstream web products and their Workers stay in [travnie/twojstar/benches](https://github.com/travnie/twojstar/tree/main/benches). Implementation guide, not an unmerged-PR plan.

## Native direction

[Native Files research and implementation plan](NATIVE_FILES_PLAN.md) and [Device/API integration plan](DEVICE_API_PLAN.md) describe the proposed Android-owned workshop. Files P1 is implemented. [Docbench](https://docbench.travny.workers.dev) remains an independent web application, not a Kanarek destination. PDF/DOCX conversion and editing are not available in Files yet.

## What works

| Tool | Purpose | Native integration |
| --- | --- | --- |
| Files | Native, read-only file workspace | SAF multiple document picker, MIME/header hint, bounded UTF-8/hex, SHA-256, save copy/share |
| Codebench | QR/barcode generation and scanning | Camera permission; scan result preview; Quick Settings Scan tile |
| Streambench | M3U inspection, XMLTV and stream diagnostics | Open/share playlists; provider/relay operations remain online |

Benches sit above the existing Compose navigation. Playback stays in Kanarek's `PlayerService`, stations remain Kanarek-owned; Streambench is a workshop, **not** another player or station database.

## Offline and online

`.github/scripts/stage-benches.sh` builds verified Codebench and Streambench single-file portable assets from **one pinned twojstar commit**; Android CI/release pipelines stage them before APK packaging. Assets stay out of Git. Local staging needs Node 26, npm, git, Bash 4+ and `sha256sum`; without the assets, Kanarek opens the hosted Bench pages directly (no offline/hosted switch).

- Each bundled Bench has its own HTTPS-like `WebViewAssetLoader` origin, e.g. `https://codebench.appassets.androidplatform.net/bench/portable.html`; embedded content has restricted navigation and network requests.
- The user may explicitly switch to hosted mode when bundled; without bundled assets there is no switch or confirmation.
- Hosted pages are network-dependent, without the same local-only privacy boundary. Streambench online provider/relay uses its existing constrained Worker.

## Files and exports

- Android `ACTION_VIEW` / `ACTION_SEND` / `ACTION_SEND_MULTIPLE` imports use temporary URI grants and a native chooser. Files is always available; general documents, shared text and multiple attachments have no WebView destination. Images may also use Codebench; M3U/XMLTV/XML may use Streambench. All attachment locations checked; any non-content URI rejected; text-only fallback only with no attachments. Null single-stream extras permit ClipData fallback; malformed non-null extras fail closed. A handled share is not redelivered after activity recreation or process death. An unhandled launch share returns when saved state is restored, not when Recents relaunches without it. Provider metadata queries are independent; ready queued shares retain arrival order, but a stalled provider cannot block other deliveries.
- Kanarek-routed Codebench/Streambench handoffs are read-only and limited to **4 MiB**; the Bench page’s own picker is separate. Native Files stream operations bypass that cap; inline text shares remain bounded.
- After the user selects a destination, a bounded import script is injected via `evaluateJavascript` only into that Bench's trusted bundled or hosted HTTPS origin. Hosted pages may make their own network requests; this does not guarantee local-only handling.
- Bundled Blob exports use a chunked receiver with a **32 MiB** limit and `ACTION_CREATE_DOCUMENT`. The user picks where to save; the source URI is not silently overwritten.
- The scanner interprets common QR payloads (URLs, Wi-Fi, contacts, calendar events, calls/messages, location and text). External actions need an explicit tap. Sensitive Wi-Fi passwords are masked in the preview.
- The Scan Quick Settings tile uses a one-use token before automatic camera opening. No QR content is silently stored or sent to a Worker.

Native Files (P1 foundation):

- Open up to 32 content URIs; the working list lasts for the session as saved-instance URI strings; no durable jobs. Recheck access on inspect; expired grants require reopening. List names and sizes load per file, waiting on 4 at a time for up to 10 s each, and are kept in memory only, except names of Recent entries; a provider that ignores cancellation keeps one background query per file. A row keeps its fallback label while metadata is pending or unavailable. Shared text (4 MiB aggregate) stays in memory across pager navigation and is lost on recreation; warn if pending shares might be lost. No broad storage permissions, network requests by Files, or WebView.
- Provider MIME/size vs bounded header/UTF-8 hint (not validation); text 16 KiB, hex 512 bytes. SHA-256 and copy stream with 64 KiB buffers, independent of Bench's import cap; cancellation between chunks, 30 s per read/write chunk; interrupt blocking stream calls where supported. Providers that ignore thread interruption or block IPC can still delay cancellation; no hard wall-clock guarantee.
- Save copy through CreateDocument; reject the source URI/document ID and matching regular-file device/inode; only accept a new empty regular-file descriptor opened without truncation. Refuse write-only or nonseekable destinations; fail closed if source descriptor stat fails. Pending picker source key survives recreation for URI handles; text content and interrupted copy jobs do not. Interrupted or failed export may leave a partial/empty destination; user must check/remove it. Share explicitly with read grant. No overwrite, conversion, repair, background jobs or format-specific viewer yet.
- Recent files: up to 64 entries (URI, name, time), only where a persisted read grant can be taken; a share qualifies only if its sender allows it. A persisted grant exists exactly for each entry: removal, eviction and Clear recent release it, and entering Files reconciles the two. Stored under `noBackupFilesDir`, outside cloud backup, device transfer and the in-app export.
- Android CI covers both flavors, JVM and shared tests and emulator launch, including a share across process death. Checked by hand on an API 36 emulator (preview APK, MediaStore, Downloads and external storage providers): grants match Recent, Clear recent, reboot, deleted source, single and multi-file share and a 1.5 GB copy across process death (source SHA-256 unchanged, partial copy left and reported as unconfirmed). A grant taken seconds before a reboot was lost (Recent dropped the entry on next entry); after 25 s it survived. Physical devices, cloud and offline providers remain validation targets.

The native WebView bridge is deliberately constrained:

- `KanarekExport` is bundled-main-frame-only; Codebench's `KanarekScan` accepts its bundled or exact hosted origin.
- JavaScript enabled only for pinned Bench destinations. Direct file/content URL loading disabled; picker results restricted to content URIs.
- No general-purpose JS interface, broad filesystem permissions or unbounded downloads. The bundled path follows AndroidX's `WebViewAssetLoader` HTTPS-origin model.

## Constraints and follow-up validation

**Export or save before leaving a Bench.** Closing a Bench, including by a notification or widget tap that asks for another page, destroys its WebView and discards unsaved in-memory edits.

- Bundled tools can work offline; remote stream playback, Streambench providers/relay and hosted mode require connectivity.
- Keep upstream Bench source, deployment and test ownership in `twojstar`. Update the single staging pin and both hashes together, never the generated HTML by hand.
- Import is not an implicit merge into Kanarek's stations. Preserve original playlist directives; Kanarek's M3U codec is not a lossless Streambench replacement.
- Real-device checks are still needed for QR camera, native file provider access/export, playlist fidelity, WebView memory, back navigation, sharing and both release flavors.
- A shortcut/widget for opening Files or documents, and richer cross-Bench handoffs, are future work; not advertised as shipped features.
- CI's `kanarek-preview-apk` artifact is `com.kanarek.preview` and can be installed beside the signed release. The ordinary `kanarek-debug-apk` cannot update a differently signed release.

Relevant code: `HomeActivity.kt`, `ToolsScreen.kt`, `BenchWebView.kt`, `OfflineBenches.kt`, `IncomingBenchFile.kt`, `BenchExports.kt`, `ScanTileService.kt` and `.github/scripts/stage-benches.sh`. See [Architecture](ARCHITECTURE.md) and [Development](DEVELOPMENT.md).
