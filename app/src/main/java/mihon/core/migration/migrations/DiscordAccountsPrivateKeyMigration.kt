// ANK -->
package mihon.core.migration.migrations

import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.connections.service.ConnectionsPreferences.Companion.LEGACY_DISCORD_ACCOUNTS_KEY
import eu.kanade.tachiyomi.data.connections.discord.DiscordAccount
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Moves the saved Discord accounts, which contain login tokens, to a private preference key so that they are left out
 * of backups and syncs without private settings.
 */
class DiscordAccountsPrivateKeyMigration : Migration {
    override val version = 9f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val preferenceStore = migrationContext.get<PreferenceStore>() ?: return false
        val connectionsPreferences = migrationContext.get<ConnectionsPreferences>() ?: return false
        val json = migrationContext.get<Json>() ?: return false

        val oldPref = preferenceStore.getString(LEGACY_DISCORD_ACCOUNTS_KEY, "")
        if (!oldPref.isSet()) return false

        val newPref = connectionsPreferences.discordAccounts()
        // The new key can be filled before this runs: by a preview build, which doesn't migrate while the version code
        // stays the same, or by a restore or sync
        newPref.set(if (newPref.isSet()) json.merge(newPref.get(), oldPref.get()) else oldPref.get())
        oldPref.delete()

        return true
    }

    /** Adds the accounts that are only in [old] to [new], keeping a single active account. */
    private fun Json.merge(new: String, old: String): String {
        val newAccounts = decodeAccounts(new)
        val hasActive = newAccounts.any { it.isActive }
        val missingAccounts = decodeAccounts(old)
            .filter { account -> newAccounts.none { it.id == account.id } }
            .map { it.copy(isActive = it.isActive && !hasActive) }
        return encodeToString(newAccounts + missingAccounts)
    }

    private fun Json.decodeAccounts(accounts: String): List<DiscordAccount> {
        return try {
            decodeFromString(accounts)
        } catch (_: SerializationException) {
            emptyList()
        }
    }
}
// ANK <--
