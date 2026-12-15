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
