// ANK -->
package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class WebDavSyncServiceTest {

    private val notifier = mockk<SyncNotifier>(relaxed = true)

    /** SyncManager reports success when it gets the local data back, so nothing may be returned here. */
    @ParameterizedTest
    @CsvSource(
        "https://example.org, user, ''",
        "https://example.org, '', password",
        "'', user, password",
    )
    fun `sync with incomplete settings fails with one error`(url: String, username: String, password: String) =
        runTest {
            val service = WebDavSyncService(mockk(), Json, preferences(url, username, password), notifier, ProtoBuf)

            service.doSync(SyncData(backup = Backup())) shouldBe null

            verify(exactly = 1) { notifier.showSyncError(any()) }
        }

    private fun preferences(url: String, username: String, password: String) = mockk<SyncPreferences> {
        every { webDavUrl().get() } returns url
        every { webDavFolder().get() } returns "anikku"
        every { webDavUsername().get() } returns username
        every { webDavPassword().get() } returns password
    }
}
// ANK <--
