# Known issues

Problems found in Anikku's code that are known but not fixed yet, usually because they are rare, minor or need a bigger change than the work that found them. Each entry says where the problem is, how to hit it, what a fix looks like, and whether upstream (Komikku, Animiru, Mihon, Aniyomi) has fixed it.

When you fix an entry, delete it in the same commit. When you find a problem you won't fix now, add it here instead of leaving it in a review or a commit message. Keep each entry self-contained: name files and functions rather than line numbers, which go stale. Entries are grouped by area (WebView, app updates, extension errors): add a new one next to the entries it relates to, the same file or class first, and only at the end when it relates to none.

Severity: **race** = only under a thread-timing window, **minor** = small user impact, **leak** = resources kept longer than needed, **performance** = slow or unresponsive under load, **convention** = breaks a rule in `AGENTS.md` without a user-visible bug (such as Anikku code outside `// ANK` markers, `logcat` instead of `xLogE` in Anikku code, or an Anikku string outside `i18n-ank` / `AMR`).

---

## The WebView screen never destroys its WebViews

- **Severity:** leak (pre-existing, from Mihon)
- **Where:** the `WebView` `onDispose` and the `windowStack` in `app/src/main/java/eu/kanade/presentation/webview/WebViewScreenContent.kt`.
- **What happens:** the page and every window it opens with `window.open` (`onCreateWindow`) each get their own `WebView`, kept in `WebViewWindow.webView` so it can be shown again after going back. Only the WebView currently composed gets `onDispose`, and it is destroyed only when its window is no longer in `windowStack`. The first window is never popped (`popState` only pops while the stack has more than one), so when the screen closes, the current window is always still on the stack and no WebView is destroyed, with or without popups. They keep their page, clients and renderer resources until they are garbage collected. A page that navigates itself meanwhile can also show its "Leave site?" dialog (`onJsBeforeUnload`) over another screen.
- **How to hit it:** open a source's site in WebView and close the screen. With popups open, their WebViews are kept too.
- **Fix:** when the composable leaves composition (a `DisposableEffect` over the screen), destroy every window's `webView`.
- **Upstream:** not fixed; Mihon main, Komikku master and Animiru's `animiru-new-main` have the same dispose logic. Aniyomi main has no multi-window WebView.

## A Cloudflare challenge asks for a tick in the WebView screen with a desktop user agent

- **Severity:** minor (only sources or settings with a desktop, iPhone or Firefox user agent)
- **Where:** the WebView screen, with the user agent `WebView.setUserAgent` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/util/system/WebViewUtil.kt` sets. `CloudflareInterceptor` solves such a challenge with an Android user agent instead, but tries the source's own first.
- **What happens:** Cloudflare asks the user to tick its box, where the default Android user agent passes by itself within 10 seconds. A background solve usually passes, but right after the refused try Cloudflare sometimes asks the Android user agent too (3 of 15 solves on one of two sites tested, none of 7 with the Android user agent alone). That request then fails; the next one worked in the two cases where one was made. A source that sets its user agent in an interceptor of its own gets no Android attempt, as that interceptor would put its own back. Neither does a solve that runs out of its 30 seconds without Cloudflare reporting that it wants the tick, which a WebView without `JS_INJECTION_IN_FRAME_AND_WORLD` can miss when the page is slow to load (not seen in testing).
- **How to hit it:** use a source whose headers set a desktop user agent, or set one as the default user agent in the advanced settings, and open a site with a Cloudflare challenge in the WebView screen.
- **Fix:** none without pretending to be another browser in JavaScript too (`navigator.platform` is `Linux aarch64`). A source can avoid it by keeping an Android user agent. Trying the Android user agent first in the background would avoid the failed solves, but would change the user agent of sites that accept the source's.
- **Upstream:** not tested there; Komikku, Mihon and Animiru set the user agent the same way and have no fallback.

## What's new from the just-updated dialog is lost if the activity is recreated during the lookup

- **Severity:** minor (only while the release notes are being fetched, usually under a second)
- **Where:** `onOpenWhatsNew` of the `WhatsNewDialog` in `MainActivity.onCreate` (`app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt`), which calls `AboutScreen.getReleaseNotes`.
- **What happens:** the lookup runs on `Migrator.scope`, an app-wide `CoroutineScope`, not the activity, and its result pushes `WhatsNewScreen` with `navigator?.push`, the field of the activity that started it. If the activity is recreated (rotation, theme change) before the lookup ends, the screen goes to the old activity's navigator and never shows. `isCheckingWhatsNew` is only remembered, so the new activity also forgets that the lookup ran.
- **How to hit it:** update the app, tap "What's new" in the just-updated dialog and rotate the device before the screen opens.
- **Fix:** run the lookup in the composition (`rememberCoroutineScope`) or keep its result in saved state, and push `WhatsNewScreen` from the current navigator. Making only `isCheckingWhatsNew` `rememberSaveable` doesn't help: the old lookup's `onFinish` clears the old composition's copy, not the restored one, and the screen still goes to the old navigator.
- **Upstream:** not fixed in Komikku master, where this flow comes from (its `ISSUES.md` has the same entry). Not applicable to Animiru, Aniyomi or Mihon, which have no such flow.

## A leftover `update.apk` from an earlier update is resumed into the next one

- **Severity:** minor (needs an earlier update downloaded in the app, then a larger APK for the next one)
- **Where:** `downloadApk` in `app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateDownloadJob.kt` and `downloadFileWithResume` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/NetworkHelper.kt`; nothing in `AppUpdateBroadcast` deletes the file.
- **What happens:** the APK is always downloaded to `update.apk` in the external cache, and the download resumes from that file's length with `Range: bytes=<length>-`. Nothing deletes the file after an install, and nothing records which URL it came from. The next update's download asks for the new APK starting at the old APK's size, so when the new one is larger the file becomes the old APK's start plus the new one's end, and the install fails with "Could not install update". When the new APK is smaller the server answers 416, the file is deleted and the download starts over, which only wastes the first request.
- **How to hit it:** update the app through the in-app updater, then download the next release (or a preview from What's coming) the same way once its APK is larger.
- **Fix:** port Komikku's `82d21b542f` ("Delete the downloaded update APK once the app is replaced"): delete `update.apk` on `ACTION_MY_PACKAGE_REPLACED` in `AppUpdateBroadcast`, and only resume when the file came from the same URL (Komikku records it in `update.apk.url` through `UpdateApkFile`).
- **Upstream:** fixed in Komikku master by `82d21b542f`. Not applicable to Animiru, Aniyomi or Mihon, which have no resume download.

## A replaced or cancelled app update download keeps writing to `update.apk`

- **Severity:** race (needs a download replaced while it runs, then a network error in the old one)
- **Where:** `downloadFileWithResume` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/NetworkHelper.kt`, called from `downloadApk` in `app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateDownloadJob.kt`.
- **What happens:** the function is blocking code: it never checks whether its worker was cancelled, never cancels the OkHttp call, and `exponentialBackoff` sleeps the thread. When WorkManager cancels the worker (`AppUpdateDownloadJob.stop`, or `start` replacing it with `ExistingWorkPolicy.REPLACE`), the old download keeps running until its stream ends or it runs out of retries. Each retry reopens `outputFile` by path and resumes from its length, so it can append bytes of the old release to the APK the new worker is downloading, and the install fails as an invalid package. A replacement of the same URL writes the same bytes at the same offsets, which is harmless.
- **How to hit it:** while an auto-download of a stable release runs, tap Download in What's coming (a preview APK). Lose the network briefly so the old download fails and retries before the new one finishes.
- **Fix:** make the loop cancellable: pass the worker's `isStopped` (or make the function `suspend` and use `ensureActive`), check it between reads and before each retry, and cancel the call when it is set. Or download each URL to its own temporary file and rename it to `update.apk` when complete.
- **Upstream:** not fixed in Komikku master, where this resume download comes from. Not applicable to Animiru, Aniyomi or Mihon, which download the update without it.

## A resumed app update download is corrupted when the server ignores `Range`

- **Severity:** minor (GitHub's release downloads honor `Range`; needs a server or proxy that doesn't)
- **Where:** `downloadFileWithResume` and `saveResponseToFile` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/NetworkHelper.kt`.
- **What happens:** a resumed request sends `Range: bytes=<length>-`, and any successful response is written from that offset. A server that ignores the header answers 200 with the whole file, which is then written after the bytes already there: the APK grows by the part already downloaded and fails to install.
- **How to hit it:** interrupt an app update download, then resume it through a proxy or mirror that strips `Range` or answers 200.
- **Fix:** write from the offset only for a 206. For a 200 with `downloadedBytes > 0`, truncate the file (`setLength(0)`) and write from 0. This belongs with the cancellation fix above, in the same shared helper.
- **Upstream:** not fixed in Komikku master, where this resume download comes from. Not applicable to Animiru, Aniyomi or Mihon.

## A cold start loads every installed extension on the main thread

- **Severity:** performance (grows with the number of installed extensions; Komikku, whose code is the same, took 36 s from process start to the first frame with 272 of them on a Galaxy Note 10+, about 30 s of it loading them twice)
- **Where:** `init` and `initExtensions` in `app/src/main/java/eu/kanade/tachiyomi/extension/ExtensionManager.kt`, `loadExtensions` in `app/src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionLoader.kt`, and `checkForUpdates` in `app/src/main/java/eu/kanade/tachiyomi/extension/api/ExtensionApi.kt`, called from the "Extensions updates" `LaunchedEffect` in `MainActivity`.
- **What happens:** `ExtensionManager`'s `init` calls `initExtensions()`, so the thread that first asks Injekt for it, the main thread on a normal start, runs `ExtensionLoader.loadExtensions`. That function is `runBlocking { extPkgs.map { async { loadExtension(...) } }.awaitAll() }`: `async` without a dispatcher runs on the blocked thread, so the extensions load one after another (class loader, sources, icon). Then `MainActivity` calls `ExtensionApi().checkForUpdates(context)` on the main dispatcher, and only its `findExtensions()` moves to IO: its own `ExtensionLoader.loadExtensions(context)` loads everything again on the main thread. That second pass runs at most once a day (`last_ext_check`). Any process death in the background (a crash, a trim) therefore shows as a freeze when the app is reopened.
- **How to hit it:** install a few hundred extensions, force-stop the app and open it. `adb logcat` shows a long `Displayed .../MainActivity` time and `Davey!` lines. Not measured in Anikku; read from the code.
- **Fix:** take Komikku's pick of mihon `5fa5f7e159` once it has one (below). For the second pass, take the installed extensions from `ExtensionManager.installedExtensionsFlow` in `checkForUpdates` instead of loading them again, or at least wrap the call in `withIOContext`.
- **Upstream:** not fixed in Komikku, which logs the same problem. Mihon `5fa5f7e159` "Load extensions off the main thread (mihonapp/mihon#3788)" fixes the first pass, and its follow-up `270b78ba95` "Wait for extensions to load before the list is propagated (mihonapp/mihon#3841)" goes with it. Mihon `fdc2d40a1d` "Reload extensions when relevant settings are updated (mihonapp/mihon#3954)" removes the second pass, but builds on commits Komikku hasn't picked. Animiru has all three, only inside its large "Merge from mihon" commits (`42656e3411`, `3ac7eac0fb`).

## An extension's own `CancellationException` silently stops migration, merging, merged updates and downloads

- **Severity:** minor (needs an extension that throws a `CancellationException` itself, such as its own `withTimeout` firing)
- **Where:** the catches that rethrow every `CancellationException` around extension calls: `migrateMangas` in `app/src/main/java/mihon/feature/migration/list/MigrationListScreenModel.kt`, `mergeWithAnother` in `app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreen.kt`, `fetchChaptersAndSync` in `app/src/main/java/eu/kanade/tachiyomi/source/online/all/MergedSource.kt`, and the catches in `launchDownloadJob`, `downloadEpisode` and `getOrDownloadVideoFile` in `app/src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt`.
- **What happens:** `if (e is CancellationException) throw e` can't tell the coroutine's own cancellation from a `CancellationException` the extension throws, so the extension's one ends the coroutine it runs in as if the user had cancelled it, without an error: the migration stops and closes its dialog, the merge does nothing, a merged entry's episode update ends, and a download's job ends while the episode stays marked as downloading, so the downloader waits on it and starts no other episode of that source until the queue changes.
- **How to hit it:** use an extension whose `getEpisodeList` wraps its request in `withTimeout`, or whose `getVideoList` does, and let it time out during a migration, a merged entry's update or a download.
- **Fix:** replace the rethrow with `ensureActive()` (or `currentCoroutineContext().ensureActive()` in a plain `suspend fun`), so only the coroutine's own cancellation is rethrown and the extension's one is handled as a failure. Check for each catch what a failure there should do.
- **Upstream:** not fixed; Mihon main's and Animiru's `Downloader` and Aniyomi main's `AnimeDownloader` rethrow the same way, and Komikku master logs the same problem for its migration, merge, `MergedSource` and `Downloader`.

## Other apps on the device can tunnel through the WebView proxy while it's on

- **Severity:** minor (only while a Cloudflare solve or the WebView screen is open, and the other app gains only Anikku's network identity)
- **Where:** `TunnelServer` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/WebViewProxy.kt`.
- **What happens:** while `WebViewProxy` is held, `TunnelServer` listens on a random port of `127.0.0.1` and accepts a `CONNECT` to nearly any host and port from any local client, with no authentication. Loopback, link-local and multicast targets are refused, and at most 128 connections are open at a time, so it can't use up Anikku's threads and file descriptors. Another app on the device that finds the port can relay its own connections through Anikku, to the internet, to servers on the local network and to servers on the device's own network address. Its traffic then leaves as Anikku's: per-app firewall, VPN or data-saver rules meant for it apply Anikku's instead.
- **How to hit it:** open a source's site in WebView, find the listening port (for example by trying the ports of `127.0.0.1`), and send it `CONNECT example.com:443`.
- **Why it isn't fixed:** decided in Komikku, which has the same proxy, on 2026-12-21 and again on 2026-12-26 (review of komikku-app/komikku#2127). An app needs the `INTERNET` permission to reach the port at all, so it can already make every one of these connections directly and gains only Anikku's network identity. Each way to close it breaks something users need, while the proxy is on:
  - Refusing local addresses, the device's own included: self-hosted servers there stop loading in the WebView screen.
  - Accepting only `CONNECT` to port 443: HTTPS sites on other ports stop loading in the WebView screen.
  - Asking for a `Proxy-Authorization` secret: every WebView of the app has to answer the proxy's challenge, and ones that extensions create don't, so their HTTPS pages fail.
- **Fix:** none planned, for the reasons above. The connection limit stays: it stops another app from crashing Anikku, and normal use stays well below it.
- **Upstream:** not fixed; Komikku ported the proxy from Anikku (komikku-app/anikku#376, for komikku-app/anikku#375) and keeps it open for the same reasons. Mihon, Animiru and Aniyomi have no such proxy.

## Cookies removed with `AndroidCookieJar.remove` come back if the app is killed right after

- **Severity:** minor (only when the app is killed within moments of clearing cookies)
- **Where:** `remove` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/AndroidCookieJar.kt`, called by the WebView screen's and the extension details' "Clear cookies", by `DiscordLoginScreen` and by `CloudflareInterceptor`.
- **What happens:** `remove` expires the cookies in `CookieManager` but never calls `CookieManager.flush()`, so the change stays in memory until the WebView's cookie store writes to disk on its own schedule. If the app is killed before that, the next start reads the removed cookies back from disk.
- **How to hit it:** open a source's site in WebView, choose "Clear cookies", force-stop the app right away and open the site again: its cookies, `cf_clearance` included, are back.
- **Fix:** call `CookieManager.flush()` after removing. It blocks on disk I/O, and the WebView screen calls `remove` on the main thread, so flush from a background thread there.
- **Upstream:** not fixed; Mihon main, Komikku master and Animiru's `animiru-new-main` don't flush in `remove` either.

## A clearance earned in the WebView screen is lost if a background solve's challenge fails meanwhile

- **Severity:** race (only when the site is solved by hand during the up to 30 s of a background solve whose own challenge then reports a failure)
- **Where:** the end of `resolveWithWebView` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/interceptor/CloudflareInterceptor.kt`.
- **What happens:** when a background solve gives up, a new `cf_clearance` is kept and tried, as the WebView screen may have earned it. When Cloudflare reports the background challenge as failed (`challengeFailed`), any clearance is removed instead, whoever earned it, so the source stays blocked although the user just solved it.
- **How to hit it:** let a source on a challenged site load in the background, solve the challenge by hand in the WebView screen meanwhile, and have the background challenge fail after that.
- **Fix:** send the request with the new clearance first, and only remove it if the site challenges it again. That has to happen after the host's write lock is released, or a source's interceptor waiting for its own request can hang (see `intercept`), the Android user agent attempt then has to compare with the new clearance instead of the old one, and requests that wait for the solve must not each solve it again when the clearance turns out to be bad.
- **Upstream:** not fixed; Komikku has the same code and the same entry, and Animiru's `animiru-new-main` removes the clearance after any failed solve.

## The player gets every pause and unpause from mpv twice

- **Severity:** minor (one extra Rich Presence update per pause or unpause)
- **Where:** `observedProps` in `app/src/main/java/eu/kanade/tachiyomi/ui/player/AniyomiMPVView.kt` and `paused = mpv.propFlow("pause")` in `PlayerViewModel.kt`; the duplicate calls arrive in `onObserverEvent(property: String, value: Boolean)` in `PlayerActivity.kt`.
- **What happens:** a debugger trace shows each change of mpv's `pause` reaching `onObserverEvent` twice, both through `PlayerObserver.eventProperty`. The likely cause, read from the code and not confirmed inside the mpv library, is that `pause` is observed twice, by `observedProps` and by `propFlow`, and the library sends every observation's event to every observer. So `updateDiscordRPC` runs twice and the keep-screen-on flag is set twice. Since `DiscordThumbnailCache` keeps the cover's Discord address, the second call only costs one more presence update on the Discord gateway, sent moments after the first.
- **How to hit it:** with Rich Presence on, pause an episode and watch the gateway: two identical updates are sent.
- **Fix:** in `onObserverEvent`, skip `updateDiscordRPC` when the `pause` value equals the last one handled, or drop `pause` from `observedProps` and react to `paused` instead.
- **Why not fixed:** with the cover cached, the duplicate only sends one more presence update showing the same thing. That isn't worth changing the player's pause handling, which also sets keep-screen-on, while the cause inside the mpv library isn't confirmed.
- **Upstream:** not fixed in a comparable way; Aniyomi's `main` observes `pause` only in `observedProps`, and Animiru's `animiru-new-main` only through `propFlow`, sending Rich Presence updates from a view-model event, so neither gets it twice.

## A waiting Discord request keeps the closed player in memory

- **Severity:** leak (one closed `PlayerActivity` for up to about 30 s, only while Discord is slow to answer)
- **Where:** `updateDiscordRPC` in `app/src/main/java/eu/kanade/tachiyomi/ui/player/PlayerActivity.kt`, which passes `this@PlayerActivity` as `context` to `DiscordRPCService.setPlayerActivity` and `setScreen`.
- **What happens:** `setPlayerActivity` holds the context while it waits for the cover's Discord address in `discordScope`, which isn't tied to the activity, and the request in `RPCExternalAsset.getDiscordUri` can't be cancelled. If the player is closed meanwhile, it stays in memory until the request ends, at most OkHttp's 30 s read timeout. `DiscordThumbnailCache` makes this rarer, since a cover already known isn't asked for again.
- **How to hit it:** with Rich Presence on and a slow connection to Discord, open an episode of an anime not opened before in this run of the app and close the player right away; a heap dump within 30 s still has the `PlayerActivity`.
- **Fix:** not simply `applicationContext`: the context is used for the presence texts, and on Android 12 and older the app's own language (`AppCompatDelegate.setApplicationLocales`) only applies to activities, so the texts would fall back to the system language. Resolve the texts with the activity before launching, or pass a context made with `createConfigurationContext` for the app's locales. The service's own context, used after a start or restart, has the same language problem on those versions.
- **Why not fixed:** the hold is short and, with the cover cached, rare, while a fix that keeps the app's language means building the presence texts differently across the Rich Presence code. That is better done in its own change, together with the service's own language problem.
- **Upstream:** not fixed; Animiru's `animiru-new-main` also passes the activity to `setPlayerActivity`, but uses `applicationContext` for `setScreen` in `ExternalIntents`.

## The last closed player stays in memory

- **Severity:** leak (one player screen at a time, freed when another player is closed)
- **Where:** unknown holder of `PlayerActivity` in `app/src/main/java/eu/kanade/tachiyomi/ui/player/PlayerActivity.kt`.
- **What happens:** after leaving the player, its `PlayerActivity` is still in memory, even after a forced garbage collection and about 40 s later with no Discord request waiting. Only the last closed one stays: after opening and leaving the player twice, the app holds the main screen and one player.
- **How to hit it:** open an episode and leave the player, twice, then run `adb shell dumpsys meminfo app.anikku.dev` after forcing a garbage collection: `Activities` stays at 2 instead of 1. Seen on master with and without komikku-app/anikku#386, Android 14 emulator.
- **Fix:** take a heap dump after leaving the player and follow the path to the `PlayerActivity` to find what keeps it (a static field, a listener that isn't removed, or a scope that outlives it).
- **Upstream:** not checked.

## Sync can take an entry's library state from a stale time after migration 46

- **Severity:** minor (needs conflicting changes made on two devices before they updated, with one of them not synced before then)
- **Where:** `data/src/main/sqldelight/tachiyomi/migrations/46.sqm`, and the merge in `mergeMangaLists` in `app/src/main/java/eu/kanade/tachiyomi/data/sync/service/SyncService.kt`, which takes the library state from the side with the newer `favoriteModifiedAt`.
- **What happens:** migration 46 can't recover every real library time from the stored data, so the first sync after updating can settle three cases the wrong way:
  - **Migrated entries:** migration 46 replaces the refresh-stamped times of library entries with their `date_added`, but `MigrateMangaUseCase` keeps the old entry's `dateAdded` when migrating with replace. So the new entry's time is the date it was first added on the old source, not the migration time, and a removal made on the other device in between wins and drops the entry from this device's library once that removal has reached the sync file (migration 46 clears one that hasn't, see the next case).
  - **Removals made before updating:** migration 46 clears the time on every entry outside the library, seasons included, since before it opening a page stamped one there too, and those stamps can't be told apart from removals. Sync doesn't send an entry without a time, so a removal not synced before updating comes back from a device that still has the entry in its library. This also stops syncing the watching progress of entries outside the library until they're added or removed again.
  - **Page opens already synced:** the clear only reaches this device's database. The sync file keeps every entry a past sync wrote to it, stale times included, and the merge keeps entries that only the file has, so a page-open stamp that a sync uploaded before updating, or that a device not updated yet still sends, can still be newer than this device's add time (from `date_added`, see migrated entries) and drop the entry from its library. With sync running on app start or library update, most stamps made before updating are already in the file.
- **How to hit it:**
  - Migrated entries: on device 1, migrate an entry to X with replace and don't sync. On device 2, remove X after its original add date but before the migration, and sync. Update device 1 and sync: X leaves its library.
  - Removals: on device 1, remove X and don't sync, while device 2 still has X in its library. Update both and sync: X is back in device 1's library.
  - Page opens: on device 1, add X and don't sync. On device 2, still on v0.2.0, open X's page without adding it, then sync. Update device 1 and sync: X leaves its library.
- **Fix:** none from stored data, which doesn't record the migration time or tell a page open from a removal, and the sync file doesn't record which build wrote a time either. Only times stamped before migration 46 runs on every syncing device are affected: since then the trigger stamps the time of each add and removal, a migration included.
- **Upstream:** not fixed; Komikku logs the same problem for its migration 49 (`069a7e98ae` (fix(sync): Reset library times that a library refresh stamped before migration 48), updated by `0429094e74` (fix(sync): Clear the library time on entries outside the library in migration 49)).

## The tracker search doesn't preselect a Shikimori entry tracked before the move to `shikimori.io`

- **Severity:** minor (one extra tap; old links still redirect to the new domain in a browser)
- **Where:** `trackingSearch` of `TrackerSearchScreen` in `app/src/main/java/eu/kanade/tachiyomi/ui/manga/track/TrackInfoDialog.kt`, which preselects the result whose `tracking_url` equals the stored `remoteUrl`.
- **What happens:** Komikku's `7e0b9f1d90` (Fix Shikimori URL), picked here, changed `ShikimoriApi.BASE_URL` from `shikimori.one` to `shikimori.io`, so search results now carry the new domain, while a track added earlier, or restored from an older backup, keeps the old one: `Shikimori.refresh` doesn't update `tracking_url`. The two URLs never match, so the tracked entry isn't selected in the results. "Copy link" and "Open in browser" also keep giving the old address for that track.
- **How to hit it:** track an anime on Shikimori with v0.2.0, update, and tap the track's title to search again: nothing is selected.
- **Fix:** compare the tracker's remote ID instead of the URL (pass the track's `remoteId` to `TrackerSearchScreen`), and set `tracking_url` from the remote track in `Shikimori.refresh` so stored links move to the new domain. Selecting the entry again also fixes that one track.
- **Upstream:** not fixed; Komikku master and Animiru's `animiru-new-main` compare `tracking_url` the same way after the same domain change.

## Refreshing an entry with seasons downloads the seasons' new episodes under the entry itself

- **Severity:** minor (needs an option that is off by default, together with auto-download)
- **Where:** `updateEpisodesFromSource` in `app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt`, called for each season by `fetchEpisodesFromSeasons`, and the `downloadNewChapters` and `downloadChapters` it leads to.
- **What happens:** on a manual refresh, `updateEpisodesFromSource` passes a season's new episodes to `downloadNewChapters`, which takes the entry from `successState`. That is the entry on screen, the parent, and not the season the episodes belong to. The episodes are queued and saved in the parent's folder, so the season doesn't show them as downloaded. Seasons share that folder, so an episode with the same name and scanlator as one of another season is skipped as already downloaded, or written to the same place. "Skip downloading duplicate seen episodes" also checks the parent's episodes, of which it has none. Refreshing seasons by hand did nothing before [#361](https://github.com/komikku-app/anikku/pull/361), so this couldn't be reached.
- **How to hit it:** turn on "Update seasons with episodes on refresh" and "Download new episodes", add an entry with seasons to the library in a category that auto-downloads, and pull to refresh it when one of its seasons has new episodes.
- **Fix:** either don't auto-download from `fetchEpisodesFromSeasons`, as upstream does, or pass the season down to `downloadManager.downloadChapters` and to the read check in `FilterChaptersForDownload`. The favorite and category check has to stay on the parent, as seasons usually aren't in the library themselves.
- **Upstream:** not affected; Aniyomi main and Animiru's `animiru-new-main` don't download the new episodes in `fetchEpisodesFromSeasons`. Komikku and Mihon have no seasons.
