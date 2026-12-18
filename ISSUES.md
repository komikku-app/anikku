# Known issues

Problems found in Anikku's code that are known but not fixed yet, usually because they are rare, minor or need a bigger change than the work that found them. Each entry says where the problem is, how to hit it, what a fix looks like, and whether upstream (Komikku, Animiru, Mihon, Aniyomi) has fixed it.

When you fix an entry, delete it in the same commit. When you find a problem you won't fix now, add it here instead of leaving it in a review or a commit message. Keep each entry self-contained: name files and functions rather than line numbers, which go stale. Entries are grouped by area (WebView, app updates, extension errors): add a new one next to the entries it relates to, the same file or class first, and only at the end when it relates to none.

Severity: **race** = only under a thread-timing window, **minor** = small user impact, **leak** = resources kept longer than needed, **performance** = slow or unresponsive under load, **convention** = breaks a rule in `AGENTS.md` without a user-visible bug (such as Anikku code outside `// ANK` markers, `logcat` instead of `xLogE` in Anikku code, or an Anikku string outside `i18n-ank` / `AMR`).

---

## Other apps on the device can tunnel through the WebView proxy while it's on

- **Severity:** minor (only while a Cloudflare solve or the WebView screen is open, and the other app gains only Anikku's network identity)
- **Where:** `TunnelServer` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/WebViewProxy.kt`.
- **What happens:** while `WebViewProxy` is held, `TunnelServer` listens on a random port of `127.0.0.1` and accepts a `CONNECT` to any host and port off the device from any local client, with no authentication. Targets on the device (loopback, link-local and multicast addresses) are refused, so it can't be used to reach other apps' local servers. Another app on the device that finds the port can relay its own connections through Anikku. It needs the `INTERNET` permission to reach the port at all, so it can't do anything it couldn't do directly, except that its traffic leaves as Anikku's: per-app firewall, VPN or data-saver rules meant for it apply Anikku's instead.
- **How to hit it:** open a source's site in WebView, find the listening port (for example by trying the ports of `127.0.0.1`), and send it `CONNECT example.com:443`.
- **Fix:** no simple one. A `Proxy-Authorization` secret would need every WebView of the app, including ones extensions create, to answer the proxy's challenge. Accepting only `CONNECT` to port 443 would narrow what can be relayed, but would also break HTTPS sites on other ports in the WebView screen while the proxy is on.
- **Upstream:** not applicable; the proxy is Anikku's own (it keeps Cloudflare clearances working, see issue #375), and no upstream has one.

## Cookies removed with `AndroidCookieJar.remove` come back if the app is killed right after

- **Severity:** minor (only when the app is killed within moments of clearing cookies)
- **Where:** `remove` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/AndroidCookieJar.kt`, called by the WebView screen's and the extension details' "Clear cookies", by `DiscordLoginScreen` and by `CloudflareInterceptor`.
- **What happens:** `remove` expires the cookies in `CookieManager` but never calls `CookieManager.flush()`, so the change stays in memory until the WebView's cookie store writes to disk on its own schedule. If the app is killed before that, the next start reads the removed cookies back from disk.
- **How to hit it:** open a source's site in WebView, choose "Clear cookies", force-stop the app right away and open the site again: its cookies, `cf_clearance` included, are back.
- **Fix:** call `CookieManager.flush()` after removing. It blocks on disk I/O, and the WebView screen calls `remove` on the main thread, so flush from a background thread there.
- **Upstream:** not fixed; Mihon main, Komikku master and Animiru's `animiru-new-main` don't flush in `remove` either.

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
