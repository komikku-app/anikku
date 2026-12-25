// ANK -->
package eu.kanade.tachiyomi.data.backup

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.sync.service.SyncData
import eu.kanade.tachiyomi.data.sync.service.SyncService
import eu.kanade.tachiyomi.data.updater.AppUpdateJob
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments.arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.core.common.preference.PreferenceStore

/** Secrets that older versions stored under plain keys may only be kept under the private ones. */
class PrivateKeysBackupTest {

    private val other = preference("other", "value")

    @AfterEach
    fun tearDown() = unmockkAll()

    @ParameterizedTest
    @MethodSource("keys")
    fun `backup without private settings leaves the secret out`(legacyKey: String, privateKey: String) {
        createBackup(listOf(preference(privateKey, "private"), other), includePrivate = false) shouldBe listOf(other)
        // Not migrated yet
        createBackup(listOf(preference(legacyKey, "legacy"), other), includePrivate = false) shouldBe listOf(other)
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `backup with private settings has the secret under the private key`(legacyKey: String, privateKey: String) {
        createBackup(listOf(preference(privateKey, "private"), other), includePrivate = true)
            .shouldContainExactlyInAnyOrder(preference(privateKey, "private"), other)
        createBackup(listOf(preference(legacyKey, "legacy"), other), includePrivate = true)
            .shouldContainExactlyInAnyOrder(preference(privateKey, "legacy"), other)
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `restoring an old backup stores the secret under the private key`(
        legacyKey: String,
        privateKey: String,
    ) = runTest {
        restoreBackup(listOf(preference(legacyKey, "legacy"), other)) shouldBe
            mapOf(privateKey to "legacy", "other" to "value")
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `restoring a backup with both keys keeps the private one`(legacyKey: String, privateKey: String) = runTest {
        restoreBackup(listOf(preference(legacyKey, "legacy"), preference(privateKey, "private"))) shouldBe
            mapOf(privateKey to "private")
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `an empty private value doesn't hide the old one`(legacyKey: String, privateKey: String) = runTest {
        restoreBackup(listOf(preference(privateKey, ""), preference(legacyKey, "legacy"))) shouldBe
            mapOf(privateKey to "legacy")
        createBackup(listOf(preference(privateKey, ""), preference(legacyKey, "legacy"), other), includePrivate = true)
            .shouldContainExactlyInAnyOrder(preference(privateKey, "legacy"), other)
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `an empty old value doesn't replace the private one`(legacyKey: String, privateKey: String) = runTest {
        restoreBackup(listOf(preference(privateKey, "private"), preference(legacyKey, ""))) shouldBe
            mapOf(privateKey to "private")
    }

    /** The server address from that time isn't restored, so the secret would go to another server. */
    @ParameterizedTest
    @ValueSource(strings = ["sync_client_api_key", "webdav_password"])
    fun `secrets from before 0_2_0 are dropped`(obsoleteKey: String) = runTest {
        val obsolete = preference(obsoleteKey, "obsolete")

        restoreBackup(listOf(obsolete, other)) shouldBe mapOf("other" to "value")
        createBackup(listOf(obsolete, other), includePrivate = true) shouldBe listOf(other)
        sync(local = listOf(other), remote = listOf(obsolete), includePrivate = true) shouldBe listOf(other)
        sync(local = listOf(other), remote = listOf(obsolete), includePrivate = false) shouldBe listOf(other)
    }

    @ParameterizedTest
    @MethodSource("serverSettings")
    fun `restoring another server without its secret clears the current one`(setting: String, secret: String) =
        runTest {
            restoreBackup(listOf(preference(setting, "new")), mapOf(setting to "current", secret to "secret")) shouldBe
                mapOf(setting to "new")
        }

    @ParameterizedTest
    @MethodSource("serverSettings")
    fun `restoring another server with its secret replaces the current one`(setting: String, secret: String) =
        runTest {
            val current = mapOf(setting to "current", secret to "secret")
            val restored = mapOf(setting to "new", secret to "new secret")

            restoreBackup(listOf(preference(setting, "new"), preference(secret, "new secret")), current) shouldBe
                restored
            // From before the secret became private
            val legacyKey = secret.removePrefix("__PRIVATE_")
            restoreBackup(listOf(preference(setting, "new"), preference(legacyKey, "new secret")), current) shouldBe
                restored
        }

    @ParameterizedTest
    @MethodSource("serverSettings")
    fun `restoring the same server or none keeps the current secret`(setting: String, secret: String) = runTest {
        val current = mapOf(setting to "current", secret to "secret")

        restoreBackup(listOf(preference(setting, "current")), current) shouldBe current
        restoreBackup(listOf(other), current) shouldBe current + ("other" to "value")
    }

    @Test
    fun `restoring the default SyncYomi server explicitly keeps the API key`() = runTest {
        val host = "connection_sync_client_host" to "https://sync.tachiyomi.org"
        val apiKey = "__PRIVATE_connection_sync_client_api_key" to "api key"

        restoreBackup(listOf(preference(host.first, host.second)), mapOf(apiKey)) shouldBe mapOf(host, apiKey)
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `sync moves the remote secret to the private key`(legacyKey: String, privateKey: String) {
        sync(local = listOf(other), remote = listOf(preference(legacyKey, "legacy")), includePrivate = true)
            .shouldContainExactlyInAnyOrder(other, preference(privateKey, "legacy"))
    }

    @ParameterizedTest
    @MethodSource("keys")
    fun `sync without private settings removes the old remote secret`(legacyKey: String) {
        sync(local = listOf(other), remote = listOf(preference(legacyKey, "legacy")), includePrivate = false) shouldBe
            listOf(other)
    }

    private fun createBackup(preferences: List<BackupPreference>, includePrivate: Boolean): List<BackupPreference> {
        val preferenceStore = mockk<PreferenceStore> {
            every { getAll() } returns preferences.associate { it.key to (it.value as StringPreferenceValue).value }
        }
        return PreferenceBackupCreator(mockk(), preferenceStore).createApp(includePrivate)
    }

    private suspend fun restoreBackup(
        preferences: List<BackupPreference>,
        current: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        mockkObject(LibraryUpdateJob.Companion, BackupCreateJob.Companion, AppUpdateJob.Companion)
        every { LibraryUpdateJob.setupTask(any(), any()) } just runs
        every { BackupCreateJob.setupTask(any(), any()) } just runs
        every { AppUpdateJob.setupTask(any()) } just runs

        val strings = mutableMapOf<String, InMemoryPreference<String>>()
        val preferenceStore = mockk<PreferenceStore> {
            every { getAll() } returns current
            every { getString(any(), any()) } answers {
                strings.getOrPut(firstArg()) { InMemoryPreference(firstArg(), current[firstArg()], secondArg()) }
            }
        }
        PreferenceRestorer(mockk(), mockk(), preferenceStore).restoreApp(preferences, null)
        return current - strings.keys + strings.filterValues { it.isSet() }.mapValues { it.value.get() }
    }

    private fun sync(
        local: List<BackupPreference>,
        remote: List<BackupPreference>,
        includePrivate: Boolean,
    ): List<BackupPreference> {
        val syncPreferences = mockk<SyncPreferences> {
            every { getSyncSettings() } returns SyncSettings(privateSettings = includePrivate)
            every { uniqueDeviceID() } returns "device"
        }
        return TestSyncService(mockk(), syncPreferences).merge(local, remote)
    }

    private fun preference(key: String, value: String) = BackupPreference(key, StringPreferenceValue(value))

    private class TestSyncService(
        context: Context,
        syncPreferences: SyncPreferences,
    ) : SyncService(context, Json, syncPreferences) {
        override suspend fun doSync(syncData: SyncData): Backup? = null

        fun merge(local: List<BackupPreference>, remote: List<BackupPreference>): List<BackupPreference> {
            return mergeSyncData(
                SyncData(backup = Backup(backupManga = emptyList(), backupPreferences = local)),
                SyncData(backup = Backup(backupManga = emptyList(), backupPreferences = remote)),
            ).backup!!.backupPreferences
        }
    }

    companion object {
        @JvmStatic
        fun serverSettings() = listOf(
            arguments("connection_sync_client_host", "__PRIVATE_connection_sync_client_api_key"),
            arguments("connection_webdav_url", "__PRIVATE_connection_webdav_password"),
            arguments("connection_webdav_username", "__PRIVATE_connection_webdav_password"),
        )

        @JvmStatic
        fun keys() = listOf(
            arguments("discord_accounts", "__PRIVATE_discord_accounts"),
            arguments("connection_sync_client_api_key", "__PRIVATE_connection_sync_client_api_key"),
            arguments("connection_webdav_password", "__PRIVATE_connection_webdav_password"),
        )
    }
}
// ANK <--
