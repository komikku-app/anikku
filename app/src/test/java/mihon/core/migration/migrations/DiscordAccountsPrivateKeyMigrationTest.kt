// ANK -->
package mihon.core.migration.migrations

import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.tachiyomi.data.connections.discord.DiscordAccount
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mihon.core.migration.MigrationContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class DiscordAccountsPrivateKeyMigrationTest {

    private lateinit var oldPref: InMemoryPreference<String>
    private lateinit var newPref: InMemoryPreference<String>

    @BeforeEach
    fun setup() {
        oldPref = InMemoryPreference("discord_accounts", null, "")
        newPref = InMemoryPreference("__PRIVATE_discord_accounts", null, "")
        val preferenceStore = mockk<PreferenceStore> {
            every { getString("discord_accounts", any()) } returns oldPref
            every { getString("__PRIVATE_discord_accounts", any()) } returns newPref
        }

        // Singletons can't be replaced, so every test needs its own scope
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton<PreferenceStore>(preferenceStore)
        Injekt.addSingleton(ConnectionsPreferences(preferenceStore))
        Injekt.addSingleton<Json>(Json)
    }

    @Test
    fun `moves the accounts and deletes the old key`() = runTest {
        val accounts = listOf(account("a"), account("b", isActive = true))
        oldPref.set(Json.encodeToString(accounts))

        migrate() shouldBe true

        newAccounts() shouldBe accounts
        oldPref.isSet() shouldBe false
    }

    @Test
    fun `does nothing without saved accounts`() = runTest {
        migrate() shouldBe false

        newPref.isSet() shouldBe false
    }

    @Test
    fun `keeps the accounts of both keys when the new one is already filled`() = runTest {
        oldPref.set(Json.encodeToString(listOf(account("a", isActive = true), account("b", token = "old"))))
        newPref.set(Json.encodeToString(listOf(account("b", token = "new"), account("c", isActive = true))))

        migrate() shouldBe true

        newAccounts() shouldBe listOf(
            account("b", token = "new"),
            account("c", isActive = true),
            account("a", isActive = false),
        )
        oldPref.isSet() shouldBe false
    }

    @Test
    fun `an unreadable old list doesn't replace the new one`() = runTest {
        oldPref.set("not json")
        newPref.set(Json.encodeToString(listOf(account("a"))))

        migrate() shouldBe true

        newAccounts() shouldBe listOf(account("a"))
        oldPref.isSet() shouldBe false
    }

    private suspend fun migrate() = DiscordAccountsPrivateKeyMigration()(MigrationContext(dryrun = false))

    private fun newAccounts() = Json.decodeFromString<List<DiscordAccount>>(newPref.get())

    private fun account(id: String, token: String = "token-$id", isActive: Boolean = false) =
        DiscordAccount(id = id, username = id, token = token, isActive = isActive)
}
// ANK <--
