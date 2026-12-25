// ANK -->
package mihon.core.migration.migrations

import eu.kanade.domain.sync.SyncPreferences
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Moves the WebDAV password and the SyncYomi API key to private preference keys so that they are left out of backups
 * and syncs without private settings. Leftovers from before 0.2.0, which a restored backup or a sync can have brought
 * back, are deleted.
 *
 * Has to run after [SyncPrefKeyMigration], which still writes the plain keys.
 */
class SyncCredentialsPrivateKeyMigration : Migration {
    override val version = 9f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val preferenceStore = migrationContext.get<PreferenceStore>() ?: return false

        var migrated = false
        SyncPreferences.privateKeysByLegacyKey.forEach { (legacyKey, privateKey) ->
            val oldPref = preferenceStore.getString(legacyKey, "")
            if (!oldPref.isSet()) return@forEach

            // The new key can be filled before this runs: by a preview build, which doesn't migrate while the version
            // code stays the same, or by a restore or sync. An empty value there, like a password field that was
            // confirmed while it looked empty, mustn't replace a filled one.
            val newPref = preferenceStore.getString(privateKey, "")
            if (newPref.get().isEmpty()) newPref.set(oldPref.get())
            oldPref.delete()
            migrated = true
        }
        SyncPreferences.obsoleteSecretKeys.forEach { key ->
            val obsoletePref = preferenceStore.getString(key, "")
            if (!obsoletePref.isSet()) return@forEach

            obsoletePref.delete()
            migrated = true
        }
        return migrated
    }
}
// ANK <--
