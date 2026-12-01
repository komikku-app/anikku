package eu.kanade.tachiyomi.util.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import exh.log.xLogE
import kotlinx.coroutines.suspendCancellableCoroutine
import logcat.LogPriority
import okhttp3.Headers
import tachiyomi.core.common.util.system.logcat
import java.util.Locale
import kotlin.coroutines.resume

object WebViewUtil {
    private const val CHROME_PACKAGE = "com.android.chrome"

    const val MINIMUM_WEBVIEW_VERSION = 118

    private const val MINIMUM_USER_AGENT_CHROME_VERSION = 149

    fun getDefaultUserAgent(): String {
        val webViewVersion = try {
            WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toIntOrNull()
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e)
            null
        }
        val chromeVersion = maxOf(webViewVersion ?: 0, MINIMUM_USER_AGENT_CHROME_VERSION)
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$chromeVersion.0.0.0 Mobile Safari/537.36"
    }

    /**
     * Uses the WebView's user agent string to create something similar to what Chrome on Android
     * would return.
     *
     * Example of WebView user agent string:
     *   Mozilla/5.0 (Linux; Android 13; Pixel 7 Build/TQ3A.230901.001; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/116.0.0.0 Mobile Safari/537.36
     *
     * Example of Chrome on Android:
     *   Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.3
     */
    fun getInferredUserAgent(context: Context): String {
        return WebView(context)
            .getDefaultUserAgentString()
            .replace("; Android .*?\\)".toRegex(), "; Android 10; K)")
            .replace("Version/.* Chrome/".toRegex(), "Chrome/")
    }

    fun getVersion(context: Context): String {
        val webView = WebView.getCurrentWebViewPackage() ?: return "how did you get here?"
        val pm = context.packageManager
        val label = webView.applicationInfo!!.loadLabel(pm)
        val version = webView.versionName
        return "$label $version"
    }

    fun supportsWebView(context: Context): Boolean {
        try {
            // May throw android.webkit.WebViewFactory$MissingWebViewPackageException if WebView
            // is not installed
            CookieManager.getInstance()
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e)
            return false
        }

        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_WEBVIEW)
    }

    fun spoofedPackageName(context: Context): String? {
        return try {
            context.packageManager.getPackageInfo(CHROME_PACKAGE, PackageManager.GET_META_DATA)

            CHROME_PACKAGE
        } catch (_: PackageManager.NameNotFoundException) {
            // KMK -->
            context.defaultBrowserPackageName().takeUnless { it.isNullOrBlank() } ?: run {
                val packages = context.getAllInstalledPackages()
                packages.firstOrNull { it.contains("chrome") }
                    ?: packages.firstOrNull { it.contains("webview") }
                    ?: packages.firstOrNull { it.contains("android") && it.contains("setting") }
            }
            // KMK <--
        }
    }
}

fun WebView.isOutdated(): Boolean {
    return getWebViewMajorVersion() < WebViewUtil.MINIMUM_WEBVIEW_VERSION
}

suspend fun WebView.getHtml(): String = suspendCancellableCoroutine {
    evaluateJavascript("document.documentElement.outerHTML") { html -> it.resume(html) }
}

@SuppressLint("SetJavaScriptEnabled")
fun WebView.setDefaultSettings() {
    with(settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        cacheMode = WebSettings.LOAD_DEFAULT

        // Handle popups properly
        setSupportMultipleWindows(true)

        // Allow zooming
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
    }

    CookieManager.getInstance().acceptThirdPartyCookies(this)
}

/**
 * Sets the user agent along with the matching user agent metadata, which Chromium uses to populate
 * the `Sec-CH-UA` client hints. Without this the hints keep advertising the real WebView brand and
 * version, contradicting the spoofed user agent.
 */
fun WebView.setUserAgent(userAgent: String) {
    settings.userAgentString = userAgent

    if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return

    val versionMatch = CHROME_VERSION_REGEX.find(userAgent)
        // ANK -->
        ?: return setNonChromeClientHints(userAgent)
    // ANK <--
    val majorVersion = versionMatch.groupValues[1]
    val fullVersion = majorVersion + versionMatch.groupValues[2].ifEmpty { ".0.0.0" }

    try {
        val metadata = WebSettingsCompat.getUserAgentMetadata(settings)
        val brandVersionList = metadata.brandVersionList.map { brandVersion ->
            val brand = when (brandVersion.brand) {
                WEBVIEW_BRAND -> CHROME_BRAND
                CHROMIUM_BRAND -> CHROMIUM_BRAND
                else -> return@map brandVersion
            }

            UserAgentMetadata.BrandVersion.Builder()
                .setBrand(brand)
                .setMajorVersion(majorVersion)
                .setFullVersion(fullVersion)
                .build()
        }

        WebSettingsCompat.setUserAgentMetadata(
            settings,
            UserAgentMetadata.Builder(metadata)
                .setBrandVersionList(brandVersionList)
                .setFullVersion(fullVersion)
                // ANK -->
                .setDevice(userAgent)
                // ANK <--
                .build(),
        )
    } catch (e: Exception) {
        logcat(LogPriority.ERROR, e) { "Failed to set user agent metadata" }
    }
}

// ANK -->
/**
 * Firefox and Safari send no client hints, but a WebView can't be told to send none: an empty brand list brings its own
 * brands back. Keep only the meaningless GREASE brand it adds to them, so that the hints don't name Chromium.
 */
private fun WebView.setNonChromeClientHints(userAgent: String) {
    try {
        val metadata = WebSettingsCompat.getUserAgentMetadata(settings)
        val greaseBrands = metadata.brandVersionList.filter { it.brand != WEBVIEW_BRAND && it.brand != CHROMIUM_BRAND }
        val builder = UserAgentMetadata.Builder(metadata)
            .setDevice(userAgent)
            // Blank as without any metadata of ours, or a site could ask for the real ones
            .setPlatformVersion("")
            .setModel("")
            .setArchitecture("")
            .setBitness(UserAgentMetadata.BITNESS_DEFAULT)
        greaseBrands.firstOrNull()?.let {
            builder.setBrandVersionList(greaseBrands).setFullVersion(it.fullVersion)
        }
        WebSettingsCompat.setUserAgentMetadata(settings, builder.build())
    } catch (e: Exception) {
        xLogE("Failed to set user agent metadata", e)
    }
}

/** Sets the hints about the device, which are otherwise the real one's: an Android phone or tablet. */
private fun UserAgentMetadata.Builder.setDevice(userAgent: String): UserAgentMetadata.Builder {
    val device = ClientHintDevice.of(userAgent) ?: return this

    setMobile(device.isMobile)
    if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA_FORM_FACTORS)) {
        val formFactor = when {
            device.isMobile -> UserAgentMetadata.FORM_FACTOR_MOBILE
            device.isDesktop -> UserAgentMetadata.FORM_FACTOR_DESKTOP
            else -> UserAgentMetadata.FORM_FACTOR_TABLET
        }
        setFormFactors(listOf(formFactor))
    }
    // The real version and model fit any Android user agent, as Chrome's own hides both ("Android 10; K")
    if (device.platform == ClientHintDevice.ANDROID) return this

    return setPlatform(device.platform)
        .setPlatformVersion(device.platformVersion)
        .setModel("")
        .setArchitecture(if (device.isDesktop) "x86" else "")
        .setBitness(if (device.isDesktop) 64 else UserAgentMetadata.BITNESS_DEFAULT)
}

/** The device a user agent claims to be, with the platform names and versions Chrome uses in its client hints. */
internal data class ClientHintDevice(
    val platform: String,
    val platformVersion: String,
    val isMobile: Boolean,
) {
    val isDesktop get() = platform != ANDROID && platform != IOS

    companion object {
        const val ANDROID = "Android"
        const val IOS = "iOS"

        /** Returns null if [userAgent] names no platform. */
        fun of(userAgent: String): ClientHintDevice? {
            // The versions are the ones Chrome's user agent is frozen at on each platform
            val (platform, version) = when {
                // Also says Linux
                "Android" in userAgent -> ANDROID to ""
                // Also says "like Mac OS X"
                IOS_REGEX.containsMatchIn(userAgent) -> IOS to ""
                "Windows" in userAgent -> "Windows" to "10.0.0"
                "Macintosh" in userAgent -> "macOS" to "10.15.7"
                "CrOS" in userAgent -> "Chrome OS" to "14541.0.0"
                "Linux" in userAgent -> "Linux" to ""
                else -> return null
            }
            return ClientHintDevice(platform, version, isMobile = "Mobile" in userAgent)
        }

        private val IOS_REGEX = "iPhone|iPad|iPod".toRegex()
    }
}
// ANK <--

fun Headers.toWebViewHeaders(): Map<String, String> {
    return this
        // Keeping unsafe header makes webview throw [net::ERR_INVALID_ARGUMENT]
        .filter { (name, value) ->
            isRequestHeaderSafe(name, value)
        }
        // KMK -->
        // Header names are case-insensitive: merge the spellings of one name, as toMultimap() did
        .groupBy(keySelector = { (name, _) -> name.lowercase(Locale.ENGLISH) }) { (_, value) -> value }
        // KMK <--
        .mapValues { it.value.getOrNull(0).orEmpty() }
}

// Based on [IsRequestHeaderSafe] in
// https://source.chromium.org/chromium/chromium/src/+/main:services/network/public/cpp/header_util.cc
private fun isRequestHeaderSafe(_name: String, _value: String): Boolean {
    val name = _name.lowercase(Locale.ENGLISH)
    val value = _value.lowercase(Locale.ENGLISH)
    if (name in unsafeHeaderNames || name.startsWith("proxy-")) return false
    if (name == "connection" && value == "upgrade") return false
    return true
}
private val unsafeHeaderNames = listOf(
    "content-length", "host", "trailer", "te", "upgrade", "cookie2", "keep-alive", "transfer-encoding", "set-cookie",
    // Renderer is killed if it doesn't match the request initiator
    "origin",
)

private const val WEBVIEW_BRAND = "Android WebView"
private const val CHROMIUM_BRAND = "Chromium"
private const val CHROME_BRAND = "Google Chrome"
private val CHROME_VERSION_REGEX = """Chrome/(\d+)(\.[\d.]+)?""".toRegex()

private fun WebView.getWebViewMajorVersion(): Int {
    val uaRegexMatch = """.*Chrome/(\d+)\..*""".toRegex().matchEntire(getDefaultUserAgentString())
    return if (uaRegexMatch != null && uaRegexMatch.groupValues.size > 1) {
        uaRegexMatch.groupValues[1].toInt()
    } else {
        0
    }
}

// Based on https://stackoverflow.com/a/29218966
private fun WebView.getDefaultUserAgentString(): String {
    val originalUA: String = settings.userAgentString

    // Next call to getUserAgentString() will get us the default
    settings.userAgentString = null
    val defaultUserAgentString = settings.userAgentString

    // Revert to original UA string
    settings.userAgentString = originalUA

    return defaultUserAgentString
}
