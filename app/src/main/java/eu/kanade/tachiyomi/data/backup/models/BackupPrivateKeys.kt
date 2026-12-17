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
 * A value that is already under the private key wins over the old ones, unless it's empty.
 *
 * @param keepLegacy false to drop the old values instead of moving them.
 */
fun List<BackupPreference>.withPrivateKeys(keepLegacy: Boolean = true): List<BackupPreference> {
    val (legacy, others) = partition { it.key in privateKeysByLegacyKey }
    if (!keepLegacy || legacy.isEmpty()) return others

    val legacyByKey = legacy.associateBy { it.key }
    val chosenByKey = privateKeysByLegacyKey.entries
        // The old keys of each private key stay in the order of the map, so that the newest of them wins
        .groupBy(keySelector = { it.value }, valueTransform = { it.key })
        .mapNotNull { (privateKey, legacyKeys) ->
            val candidates = others.filter { it.key == privateKey } +
                legacyKeys.mapNotNull { legacyByKey[it]?.copy(key = privateKey) }
            candidates.firstOrNull { !it.isEmpty() } ?: candidates.firstOrNull()
        }
        .associateByTo(mutableMapOf()) { it.key }
    return others.mapNotNull { pref -> if (pref.key in chosenByKey) chosenByKey.remove(pref.key) else pref } +
        chosenByKey.values
}

/** An empty value, like a password field that was confirmed while it looked empty, mustn't hide a filled one. */
private fun BackupPreference.isEmpty() = (value as? StringPreferenceValue)?.value?.isEmpty() == true
// ANK <--
