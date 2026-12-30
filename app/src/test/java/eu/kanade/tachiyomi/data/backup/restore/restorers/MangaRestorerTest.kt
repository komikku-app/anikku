package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.data.download.DownloadManager
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.interactor.GetMergedManga
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.CustomMangaRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingletonFactory

class MangaRestorerTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun before() {
            // Default arguments resolved through Injekt
            Injekt.addSingletonFactory<ChapterRepository> { mockk() }
            Injekt.addSingletonFactory<DownloadManager> { mockk() }
            Injekt.addSingletonFactory<GetMergedManga> { mockk() }
            Injekt.addSingletonFactory<GetHistory> { mockk() }
            // Manga reads custom info through Injekt
            Injekt.addSingletonFactory {
                GetCustomMangaInfo(
                    object : CustomMangaRepository {
                        override fun get(mangaId: Long) = null
                        override fun set(mangaInfo: CustomMangaInfo) = Unit
                    },
                )
            }
        }
    }

    private fun manga(favorite: Boolean, dateAdded: Long) = Manga.create().copy(
        favorite = favorite,
        dateAdded = dateAdded,
    )

    @Test
    fun `an entry the restore adds to the library takes its date added from the side that has it there`() {
        restoredDateAdded(
            base = manga(favorite = false, dateAdded = 0),
            newer = manga(favorite = true, dateAdded = 42_000),
        ) shouldBe 42_000
    }

    @Test
    fun `an entry already in the library keeps its date added when the other side doesn't have it there`() {
        restoredDateAdded(
            base = manga(favorite = true, dateAdded = 42_000),
            newer = manga(favorite = false, dateAdded = 0),
        ) shouldBe 42_000
    }

    @Test
    fun `an entry in the library on both sides keeps the base date added`() {
        restoredDateAdded(
            base = manga(favorite = true, dateAdded = 42_000),
            newer = manga(favorite = true, dateAdded = 7_000),
        ) shouldBe 42_000
    }

    @Test
    fun `an entry in the library on neither side keeps the base date added`() {
        restoredDateAdded(
            base = manga(favorite = false, dateAdded = 0),
            newer = manga(favorite = false, dateAdded = 0),
        ) shouldBe 0
    }

    private suspend fun restoredFetchType(
        updateManga: UpdateManga,
        local: FetchType,
        restored: FetchType,
        parentId: Long? = null,
    ): FetchType {
        val restorer = MangaRestorer(
            handler = mockk(),
            getCategories = mockk(),
            getMangaByUrlAndSourceId = mockk(),
            getChaptersByMangaId = mockk(),
            updateManga = updateManga,
            getTracks = mockk(),
            insertTrack = mockk(),
            fetchInterval = mockk { coEvery { getWindow(any()) } returns Pair(0L, 0L) },
            setCustomMangaInfo = mockk(),
        )
        val dbManga = Manga.create().copy(id = 1L, fetchType = local, parentId = parentId)
        return with(restorer) { dbManga.copy(fetchType = restored).checkFetchType(dbManga) }.fetchType
    }

    @Test
    fun `an entry with used episodes doesn't take the seasons type from a restore`() = runTest {
        val updateManga = mockk<UpdateManga> { coEvery { hasUsedEpisodes(any(), any(), any(), any(), any()) } returns true }
        restoredFetchType(updateManga, FetchType.Episodes, FetchType.Seasons) shouldBe FetchType.Episodes
        coVerify(exactly = 0) { updateManga.removeUnusedEpisodes(any(), any(), any()) }
    }

    @Test
    fun `an entry without used episodes takes the seasons type from a restore and loses the unused ones`() = runTest {
        val updateManga = mockk<UpdateManga> {
            coEvery { hasUsedEpisodes(any(), any(), any(), any(), any()) } returns false
            coEvery { removeUnusedEpisodes(any(), any(), any()) } returns Unit
        }
        restoredFetchType(updateManga, FetchType.Episodes, FetchType.Seasons) shouldBe FetchType.Seasons
        coVerify(exactly = 1) { updateManga.removeUnusedEpisodes(any(), any(), any()) }
    }

    @Test
    fun `a season doesn't take the seasons type from a restore`() = runTest {
        val updateManga = mockk<UpdateManga> { coEvery { hasUsedEpisodes(any(), any(), any(), any(), any()) } returns false }
        restoredFetchType(
            updateManga,
            local = FetchType.Episodes,
            restored = FetchType.Seasons,
            parentId = 2L,
        ) shouldBe FetchType.Episodes
        coVerify(exactly = 0) { updateManga.removeUnusedEpisodes(any(), any(), any()) }
    }

    @Test
    fun `a restore never turns an entry with seasons back into one with episodes`() = runTest {
        restoredFetchType(mockk(), FetchType.Seasons, FetchType.Episodes) shouldBe FetchType.Seasons
    }

    @Test
    fun `a restore which doesn't bring the seasons type leaves the episodes alone`() = runTest {
        val updateManga = mockk<UpdateManga>()
        restoredFetchType(updateManga, FetchType.Episodes, FetchType.Episodes) shouldBe FetchType.Episodes
        restoredFetchType(updateManga, FetchType.Seasons, FetchType.Seasons) shouldBe FetchType.Seasons
        coVerify(exactly = 0) { updateManga.hasUsedEpisodes(any(), any(), any(), any(), any()) }
    }
}
