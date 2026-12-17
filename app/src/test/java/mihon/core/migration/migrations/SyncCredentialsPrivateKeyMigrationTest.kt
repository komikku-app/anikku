// ANK -->
package mihon.core.migration.migrations

import eu.kanade.domain.sync.SyncPreferences
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mihon.core.migration.MigrationContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class SyncCredentialsPrivateKeyMigrationTest {

    private val strings = mutableMapOf<String, InMemoryPreference<String>>()
    private val preferenceStore = mockk<PreferenceStore> {
        every { getString(any(), any()) } answers {
            strings.getOrPut(firstArg()) { InMemoryPreference(firstArg(), null, secondArg()) }
        }
    }
    private val syncPreferences = SyncPreferences(preferenceStore)

    @BeforeEach
    fun setup() {
        // Singletons can't be replaced, so every test needs its own scope
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton<PreferenceStore>(preferenceStore)
    }

    @Test
    fun `moves both secrets and deletes the old keys`() = runTest {
        store("connection_webdav_password", "password")
        store("connection_sync_client_api_key", "api key")

        migrate() shouldBe true

        stored() shouldBe mapOf(
            "__PRIVATE_connection_webdav_password" to "password",
            "__PRIVATE_connection_sync_client_api_key" to "api key",
        )
        syncPreferences.webDavPassword().get() shouldBe "password"
        syncPreferences.clientAPIKey().get() shouldBe "api key"
    }

    @Test
    fun `does nothing without old keys`() = runTest {
        migrate() shouldBe false

        stored().shouldBeEmpty()
    }

    @Test
    fun `keeps the new value when the new key is already filled`() = runTest {
        store("connection_webdav_password", "old")
        store("__PRIVATE_connection_webdav_password", "new")

        migrate() shouldBe true

        stored() shouldBe mapOf("__PRIVATE_connection_webdav_password" to "new")
    }

    @Test
    fun `replaces an empty new value`() = runTest {
        store("connection_sync_client_api_key", "api key")
        store("__PRIVATE_connection_sync_client_api_key", "")

        migrate() shouldBe true

        stored() shouldBe mapOf("__PRIVATE_connection_sync_client_api_key" to "api key")
    }

    @Test
    fun `cleans up the keys of an older backup that was restored after they were renamed`() = runTest {
        store("webdav_password", "older")
        store("connection_webdav_password", "newer")
        store("sync_client_api_key", "api key")

        migrate() shouldBe true

        stored() shouldBe mapOf(
            "__PRIVATE_connection_webdav_password" to "newer",
            "__PRIVATE_connection_sync_client_api_key" to "api key",
        )
    }

    @Test
    fun `runs after the migration that writes the plain keys`() {
        SyncCredentialsPrivateKeyMigration().version shouldBeGreaterThan SyncPrefKeyMigration().version
        migrations.count { it is SyncCredentialsPrivateKeyMigration } shouldBe 1
    }

    private fun store(key: String, value: String) = preferenceStore.getString(key, "").set(value)

    private fun stored() = strings.filterValues { it.isSet() }.mapValues { it.value.get() }

    private suspend fun migrate() = SyncCredentialsPrivateKeyMigration()(MigrationContext(dryrun = false))
}
// ANK <--
