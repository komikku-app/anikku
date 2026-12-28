// ANK -->
package eu.kanade.tachiyomi.data.backup.models

import eu.kanade.domain.connections.service.ConnectionsPreferences.Companion.LEGACY_DISCORD_ACCOUNTS_KEY
import eu.kanade.domain.sync.SyncPreferences
import tachiyomi.core.common.preference.Preference

/** Plain keys that older versions used for secrets, with the private key that replaced each of them. */
private val privateKeysByLegacyKey = SyncPreferences.privateKeysByLegacyKey +
    (LEGACY_DISCORD_ACCOUNTS_KEY to Preference.privateKey(LEGACY_DISCORD_ACCOUNTS_KEY))

/**
 * Moves secrets, like login tokens and passwords, from the plain keys used by older versions to the private ones.
 * A value that is already under the private key wins over the old one, unless it's empty.
 *
 * Secrets under [SyncPreferences.obsoleteSecretKeys] are always dropped.
 *
 * @param keepLegacy false to drop the old values instead of moving them.
 */
fun List<BackupPreference>.withPrivateKeys(keepLegacy: Boolean = true): List<BackupPreference> {
    val (legacy, others) = filterNot { it.key in SyncPreferences.obsoleteSecretKeys }
        .partition { it.key in privateKeysByLegacyKey }
    if (!keepLegacy) return others

    return legacy.fold(others) { preferences, old ->
        val moved = old.copy(key = privateKeysByLegacyKey.getValue(old.key))
        val current = preferences.find { it.key == moved.key }
        when {
            current == null -> preferences + moved
            current.isEmpty() -> preferences - current + moved
            else -> preferences
        }
    }
}

/** An empty value, like a password field that was confirmed while it looked empty, mustn't hide a filled one. */
private fun BackupPreference.isEmpty() = (value as? StringPreferenceValue)?.value?.isEmpty() == true
// ANK <--
