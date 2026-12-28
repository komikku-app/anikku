package eu.kanade.domain.manga.interactor

import com.elvishew.xlog.LogLevel
import com.elvishew.xlog.XLog
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository

class UpdateMangaTest {

    private val episode = Chapter.create()

    private fun manga(
        fetchType: FetchType = FetchType.Episodes,
        initialized: Boolean = false,
        source: Long = 1L,
    ) = Manga.create().copy(id = 1L, url = "/entry", source = source, fetchType = fetchType, initialized = initialized)

    private suspend fun fetchTypeAfterDetails(
        local: Manga,
        remote: FetchType,
        stored: Manga = local,
        episodes: List<Chapter> = emptyList(),
        seasonUrls: suspend () -> List<String> = { listOf("/season-1") },
        removedIds: MutableList<Long> = mutableListOf(),
    ): FetchType? {
        val update = slot<MangaUpdate>()
        val mangaRepository = mockk<MangaRepository> {
            coEvery { update(capture(update)) } returns true
            coEvery { getMangaById(local.id) } returns stored
        }
        val chapterRepository = mockk<ChapterRepository> {
            coEvery { getChapterByMangaId(local.id, any()) } returns episodes
            coEvery { removeChaptersWithIds(any()) } answers { removedIds += firstArg<List<Long>>() }
        }

        UpdateManga(mangaRepository, mockk()).awaitUpdateFromSource(
            localManga = local,
            remoteManga = SManga.create().apply { fetch_type = remote },
            manualFetch = false,
            coverCache = mockk(),
            backgroundCache = mockk(),
            libraryPreferences = mockk(),
            downloadManager = mockk(),
            chapterRepository = chapterRepository,
            sourceManager = mockk {
                every { get(local.source) } returns mockk {
                    coEvery { getSeasonList(any()) } coAnswers {
                        seasonUrls().map { seasonUrl -> SManga.create().apply { url = seasonUrl } }
                    }
                }
            },
        )

        return update.captured.fetchType
    }

    @Test
    fun `the first details fetch can turn an entry into one with seasons`() = runTest {
        fetchTypeAfterDetails(manga(), FetchType.Seasons) shouldBe FetchType.Seasons
    }

    @Test
    fun `an initialized entry without episodes can still turn into one with seasons`() = runTest {
        fetchTypeAfterDetails(manga(initialized = true), FetchType.Seasons) shouldBe FetchType.Seasons
    }

    @Test
    fun `an entry with only unused episodes turns into one with seasons and loses them`() = runTest {
        val removedIds = mutableListOf<Long>()
        fetchTypeAfterDetails(
            local = manga(initialized = true),
            remote = FetchType.Seasons,
            episodes = listOf(episode.copy(id = 1L), episode.copy(id = 2L)),
            removedIds = removedIds,
        ) shouldBe FetchType.Seasons
        removedIds shouldBe listOf(1L, 2L)
    }

    @Test
    fun `a season never turns into an entry with seasons`() = runTest {
        fetchTypeAfterDetails(manga().copy(parentId = 2L), FetchType.Seasons) shouldBe null
    }

    @Test
    fun `an entry which was just stored as a season keeps its type and episodes`() = runTest {
        val removedIds = mutableListOf<Long>()
        fetchTypeAfterDetails(
            local = manga(),
            remote = FetchType.Seasons,
            stored = manga().copy(parentId = 2L),
            episodes = listOf(episode),
            removedIds = removedIds,
        ) shouldBe null
        removedIds shouldBe emptyList()
    }

    @Test
    fun `an entry keeps its type and episodes when the source has no seasons for it`() = runTest {
        val removedIds = mutableListOf<Long>()
        listOf<suspend () -> List<String>>(
            { emptyList() },
            { throw UnsupportedOperationException() },
            { withTimeout(1) { awaitCancellation() } },
        ).forEach { seasonUrls ->
            fetchTypeAfterDetails(
                local = manga(),
                remote = FetchType.Seasons,
                episodes = listOf(episode),
                seasonUrls = seasonUrls,
                removedIds = removedIds,
            ) shouldBe null
        }
        removedIds shouldBe emptyList()
    }

    @Test
    fun `an entry which is one of its own seasons keeps its type`() = runTest {
        fetchTypeAfterDetails(
            local = manga(),
            remote = FetchType.Seasons,
            seasonUrls = { listOf("/entry", "/season-2") },
        ) shouldBe null
    }

    @Test
    fun `details which don't set the type keep an entry with seasons`() = runTest {
        fetchTypeAfterDetails(manga(fetchType = FetchType.Seasons), FetchType.Episodes) shouldBe null
    }

    companion object {

        @JvmStatic
        @BeforeAll
        fun disableLogs() = XLog.init(LogLevel.NONE)
    }
}
