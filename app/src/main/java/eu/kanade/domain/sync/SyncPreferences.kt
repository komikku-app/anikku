package eu.kanade.domain.sync

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.models.SyncTriggerOptions
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.util.UUID

class SyncPreferences(
    private val preferenceStore: PreferenceStore,
) {
    fun clientHost() = preferenceStore.getString("connection_sync_client_host", "https://sync.tachiyomi.org")

    // ANK -->
    fun clientAPIKey() = preferenceStore.getString(Preference.privateKey(CLIENT_API_KEY), "")
    // ANK <--

    fun lastSyncTimestamp() = preferenceStore.getLong(Preference.appStateKey("last_sync_timestamp"), 0L)

    fun lastSyncEtag() = preferenceStore.getString("sync_etag", "")

    fun syncInterval() = preferenceStore.getInt("sync_interval", 0)
    fun syncService() = preferenceStore.getInt("sync_service", 0)

    // KMK -->
    fun webDavUrl() = preferenceStore.getString("connection_webdav_url", "")
    fun webDavUsername() = preferenceStore.getString("connection_webdav_username", "")

    // ANK -->
    fun webDavPassword() = preferenceStore.getString(Preference.privateKey(WEBDAV_PASSWORD), "")
    // ANK <--

    fun webDavFolder() = preferenceStore.getString("connection_webdav_folder", "anikku")
    // KMK <--

    fun googleDriveAccessToken() = preferenceStore.getString(
        Preference.appStateKey("connection_google_drive_access_token"),
        "",
    )

    fun googleDriveRefreshToken() = preferenceStore.getString(
        Preference.appStateKey("connection_google_drive_refresh_token"),
        "",
    )

    fun uniqueDeviceID(): String {
        val uniqueIDPreference = preferenceStore.getString(Preference.appStateKey("unique_device_id"), "")

        // Retrieve the current value of the preference
        var uniqueID = uniqueIDPreference.get()
        if (uniqueID.isBlank()) {
            uniqueID = UUID.randomUUID().toString()
            uniqueIDPreference.set(uniqueID)
        }

        return uniqueID
    }

    fun isSyncEnabled(): Boolean {
        return syncService().get() != SyncManager.SyncService.NONE.value
    }

    fun getSyncSettings(): SyncSettings {
        return SyncSettings(
            libraryEntries = preferenceStore.getBoolean("sync_anime_lib_entries", true).get(),
            categories = preferenceStore.getBoolean("sync_anime_categories", true).get(),
            episodes = preferenceStore.getBoolean("sync_episodes", true).get(),
            tracking = preferenceStore.getBoolean("sync_anime_tracking", true).get(),
            history = preferenceStore.getBoolean("sync_anime_history", true).get(),
            appSettings = preferenceStore.getBoolean("sync_appSettings", true).get(),
            extensionRepoSettings = preferenceStore.getBoolean("sync_extensionRepoSettings", true).get(),
            sourceSettings = preferenceStore.getBoolean("sync_sourceSettings", true).get(),
            privateSettings = preferenceStore.getBoolean("sync_privateSettings", true).get(),

            // SY -->
            customInfo = preferenceStore.getBoolean("sync_customInfo", true).get(),
            seenEntries = preferenceStore.getBoolean("sync_seenEntries", true).get(),
            savedSearchesFeeds = preferenceStore.getBoolean("sync_savedSearchesFeeds", true).get(),
            // SY <--

            // ANK -->
            seasons = preferenceStore.getBoolean("sync_seasons", true).get(),
            // ANK <--
        )
    }

    fun setSyncSettings(syncSettings: SyncSettings) {
        preferenceStore.getBoolean("sync_anime_lib_entries", true).set(syncSettings.libraryEntries)
        preferenceStore.getBoolean("sync_anime_categories", true).set(syncSettings.categories)
        preferenceStore.getBoolean("sync_episodes", true).set(syncSettings.episodes)
        preferenceStore.getBoolean("sync_anime_tracking", true).set(syncSettings.tracking)
        preferenceStore.getBoolean("sync_anime_history", true).set(syncSettings.history)
        preferenceStore.getBoolean("sync_appSettings", true).set(syncSettings.appSettings)
        preferenceStore.getBoolean("sync_extensionRepoSettings", true).set(syncSettings.extensionRepoSettings)
        preferenceStore.getBoolean("sync_sourceSettings", true).set(syncSettings.sourceSettings)
        preferenceStore.getBoolean("sync_privateSettings", true).set(syncSettings.privateSettings)

        // SY -->
        preferenceStore.getBoolean("sync_customInfo", true).set(syncSettings.customInfo)
        preferenceStore.getBoolean("sync_seenEntries", true).set(syncSettings.seenEntries)
        preferenceStore.getBoolean("sync_savedSearchesFeeds", true).set(syncSettings.savedSearchesFeeds)
        // SY <--

        // ANK -->
        preferenceStore.getBoolean("sync_seasons", true).set(syncSettings.seasons)
        // ANK <--
    }

    fun getSyncTriggerOptions(): SyncTriggerOptions {
        return SyncTriggerOptions(
            syncOnEpisodeSeen = preferenceStore.getBoolean("sync_on_episode_seen", false).get(),
            syncOnEpisodeOpen = preferenceStore.getBoolean("sync_on_episode_open", false).get(),
            syncOnAppStart = preferenceStore.getBoolean("sync_on_app_start", false).get(),
            syncOnAppResume = preferenceStore.getBoolean("sync_on_app_resume", false).get(),
        )
    }

    fun setSyncTriggerOptions(syncTriggerOptions: SyncTriggerOptions) {
        preferenceStore.getBoolean("sync_on_episode_seen", false)
            .set(syncTriggerOptions.syncOnEpisodeSeen)
        preferenceStore.getBoolean("sync_on_episode_open", false)
            .set(syncTriggerOptions.syncOnEpisodeOpen)
        preferenceStore.getBoolean("sync_on_app_start", false)
            .set(syncTriggerOptions.syncOnAppStart)
        preferenceStore.getBoolean("sync_on_app_resume", false)
            .set(syncTriggerOptions.syncOnAppResume)
    }

    // KMK -->
    fun showSyncingProgressBanner() = preferenceStore.getBoolean(
        Preference.appStateKey("pref_show_syncing_progress_banner_key"),
        true,
    )
    // KMK <--

    // ANK -->
    /** Every saved secret with the settings that decide which server and account it's used for. */
    fun serverSettingsBySecret() = mapOf(
        clientAPIKey() to listOf(clientHost()),
        webDavPassword() to listOf(webDavUrl(), webDavUsername()),
    )

    companion object {
        private const val CLIENT_API_KEY = "connection_sync_client_api_key"
        private const val WEBDAV_PASSWORD = "connection_webdav_password"

        /**
         * Keys of [clientAPIKey] and [webDavPassword] before they became private, with the key that replaced each of
         * them. Older installs, backups and sync data still have them.
         */
        val privateKeysByLegacyKey = mapOf(
            CLIENT_API_KEY to Preference.privateKey(CLIENT_API_KEY),
            WEBDAV_PASSWORD to Preference.privateKey(WEBDAV_PASSWORD),
        )

        /**
         * Keys of the same secrets before 0.2.0, which backups and sync data can still have. They are dropped instead
         * of moved: the server address and username from that time aren't read anymore, so the secret would be sent to
         * whichever server is set now, or to the default one.
         */
        val obsoleteSecretKeys = setOf("sync_client_api_key", "webdav_password")
    }
    // ANK <--
}
