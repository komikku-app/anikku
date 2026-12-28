package eu.kanade.tachiyomi.network

import eu.kanade.tachiyomi.util.system.WebViewUtil
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class NetworkPreferences(
    private val preferenceStore: PreferenceStore,
    private val verboseLogging: Boolean = false,
) {

    fun verboseLogging(): Preference<Boolean> {
        return preferenceStore.getBoolean("verbose_logging", verboseLogging)
    }

    fun dohProvider(): Preference<Int> {
        return preferenceStore.getInt("doh_provider", -1)
    }

    // ANK -->
    // Upstream reads it once, for a property. The function below runs for every request, and asking Android for the
    // WebView's version can be a call to another process.
    private val defaultUserAgentValue by lazy { WebViewUtil.getDefaultUserAgent() }
    // ANK <--

    fun defaultUserAgent(): Preference<String> {
        return preferenceStore.getString(
            "default_user_agent",
            /* ANK --> */ defaultUserAgentValue /* ANK <-- */,
        )
    }
}
