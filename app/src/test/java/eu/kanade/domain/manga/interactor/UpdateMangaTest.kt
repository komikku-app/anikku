package eu.kanade.domain.manga.interactor

import com.elvishew.xlog.LogLevel
import com.elvishew.xlog.XLog
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.model.SManga
import exh.source.MERGED_SOURCE_ID
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.History
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import java.util.Date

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
        episodesAfterSeasons: List<Chapter> = episodes,
        mayHaveDownloads: Boolean = false,
        queue: List<Download> = emptyList(),
        mergedEntries: List<Manga> = emptyList(),
        history: List<History> = emptyList(),
        seasonUrls: suspend () -> List<String> = { listOf("/season-1") },
        sourceEpisodes: suspend () -> List<SEpisode> = { listOf(SEpisode.create()) },
        removedIds: MutableList<Long> = mutableListOf(),
        cancelled: MutableList<Download> = mutableListOf(),
        newTitle: String? = null,
    ): FetchType? {
        val update = slot<MangaUpdate>()
        val mangaRepository = mockk<MangaRepository> {
            coEvery { update(capture(update)) } returns true
            coEvery { getMangaById(local.id) } returns stored
        }
        val chapterRepository = mockk<ChapterRepository> {
            coEvery { getChapterByMangaId(local.id, any()) } returns episodes andThen episodesAfterSeasons
            coEvery { removeChaptersWithIds(any()) } answers { removedIds += firstArg<List<Long>>() }
        }

        UpdateManga(mangaRepository, mockk()).awaitUpdateFromSource(
            localManga = local,
            remoteManga = SManga.create().apply {
                fetch_type = remote
                newTitle?.let { title = it }
            },
            manualFetch = false,
            coverCache = mockk(),
            backgroundCache = mockk(),
            libraryPreferences = mockk(),
            downloadManager = mockk {
                val queueFlow = MutableStateFlow(queue)
                var isRenamed = false
                every { mayHaveDownloads(any()) } answers { mayHaveDownloads && !isRenamed }
                every { queueState } returns queueFlow
                // It moves the downloads to the new title, and removes the queued ones
                coEvery { renameManga(any(), any()) } answers {
                    isRenamed = true
                    queueFlow.value = emptyList()
                }
                every { cancelQueuedDownloads(any()) } answers { cancelled += firstArg<List<Download>>() }
            },
            chapterRepository = chapterRepository,
            getMergedManga = mockk { coEvery { await() } returns mergedEntries },
            sourceManager = mockk {
                every { get(local.source) } returns mockk {
                    coEvery { getSeasonList(any()) } coAnswers {
                        seasonUrls().map { seasonUrl -> SManga.create().apply { url = seasonUrl } }
                    }
                    coEvery { getEpisodeList(any()) } coAnswers { sourceEpisodes() }
                }
            },
            getHistory = mockk { coEvery { await(local.id) } returns history },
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
    fun `an entry with watched, started or bookmarked episodes keeps its type and episodes`() = runTest {
        listOf(
            episode.copy(read = true),
            episode.copy(lastPageRead = 1L),
            episode.copy(bookmark = true),
        ).forEach { used ->
            val removedIds = mutableListOf<Long>()
            fetchTypeAfterDetails(
                local = manga(initialized = true),
                remote = FetchType.Seasons,
                episodes = listOf(episode, used),
                removedIds = removedIds,
            ) shouldBe null
            removedIds shouldBe emptyList()
        }
    }

    @Test
    fun `an entry with downloaded episodes keeps its type`() = runTest {
        fetchTypeAfterDetails(
            local = manga(initialized = true),
            remote = FetchType.Seasons,
            episodes = listOf(episode),
            mayHaveDownloads = true,
        ) shouldBe null
    }

    @Test
    fun `an entry without episodes turns into one with seasons even when the downloads can't be read`() = runTest {
        fetchTypeAfterDetails(
            local = manga(initialized = true),
            remote = FetchType.Seasons,
            mayHaveDownloads = true,
        ) shouldBe FetchType.Seasons
    }

    @Test
    fun `an entry with watch history of an episode marked as unseen again keeps its type and episodes`() = runTest {
        val removedIds = mutableListOf<Long>()
        fetchTypeAfterDetails(
            local = manga(initialized = true),
            remote = FetchType.Seasons,
            episodes = listOf(episode.copy(id = 1L)),
            history = listOf(History.create().copy(chapterId = 1L, readAt = Date(1L), readDuration = 0L)),
            removedIds = removedIds,
        ) shouldBe null
        removedIds shouldBe emptyList()
    }

    @Test
    fun `history which was removed doesn't keep the type`() = runTest {
        fetchTypeAfterDetails(
            local = manga(initialized = true),
            remote = FetchType.Seasons,
            episodes = listOf(episode.copy(id = 1L)),
            // Removing it keeps the watch time
            history = listOf(History.create().copy(chapterId = 1L, readAt = Date(0L), readDuration = 1L)),
        ) shouldBe FetchType.Seasons
    }

    @Test
    fun `an entry with queued downloads keeps its type`() = runTest {
        val local = manga(initialized = true)
        fetchTypeAfterDetails(
            local = local,
            remote = FetchType.Seasons,
            episodes = listOf(episode),
            queue = listOf(mockk { every { manga } returns local }),
        ) shouldBe null
    }

    @Test
    fun `an entry whose episodes are watched while the source sends the seasons keeps its type and episodes`() = runTest {
        val removedIds = mutableListOf<Long>()
        fetchTypeAfterDetails(
            local = manga(),
            remote = FetchType.Seasons,
            episodesAfterSeasons = listOf(episode, episode.copy(read = true)),
            removedIds = removedIds,
        ) shouldBe null
        removedIds shouldBe emptyList()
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
    fun `an entry which is part of a merged entry keeps its type`() = runTest {
        fetchTypeAfterDetails(manga(), FetchType.Seasons, mergedEntries = listOf(manga())) shouldBe null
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
    fun `a watched entry keeps its type after a source list reset its initialized state`() = runTest {
        fetchTypeAfterDetails(
            local = manga(initialized = false),
            remote = FetchType.Seasons,
            episodes = listOf(episode.copy(read = true)),
        ) shouldBe null
    }

    @Test
    fun `details which don't set the type keep an entry with seasons`() = runTest {
        fetchTypeAfterDetails(manga(fetchType = FetchType.Seasons), FetchType.Episodes) shouldBe null
    }

    @Test
    fun `a merged entry never turns into one with seasons`() = runTest {
        fetchTypeAfterDetails(manga(source = MERGED_SOURCE_ID), FetchType.Seasons) shouldBe null
    }

    @Test
    fun `merged entries and their parts always use their episodes`() = runTest {
        suspend fun hasUsedEpisodes(manga: Manga, mergedEntries: List<Manga>) =
            UpdateManga(mockk(), mockk()).hasUsedEpisodes(
                manga = manga,
                chapterRepository = mockk { coEvery { getChapterByMangaId(manga.id, any()) } returns emptyList() },
                downloadManager = mockk { every { queueState } returns MutableStateFlow(emptyList()) },
                getMergedManga = mockk { coEvery { await() } returns mergedEntries },
                getHistory = mockk { coEvery { await(manga.id) } returns emptyList() },
            )
        hasUsedEpisodes(manga(), mergedEntries = emptyList()) shouldBe false
        hasUsedEpisodes(manga(), mergedEntries = listOf(manga())) shouldBe true
        hasUsedEpisodes(manga(source = MERGED_SOURCE_ID), mergedEntries = emptyList()) shouldBe true
    }

    private val usedEpisodes = listOf(
        episode.copy(id = 1L, read = true),
        episode.copy(id = 2L, lastPageRead = 1L),
        episode.copy(id = 3L, bookmark = true),
        episode.copy(id = 4L),
        episode.copy(id = 5L),
    )
    private val historyOfEpisode4 = listOf(History.create().copy(chapterId = 4L, readAt = Date(1L), readDuration = 0L))

    @Test
    fun `an entry in use changes once its source lists no episodes, and keeps all of them stored`() = runTest {
        val removedIds = mutableListOf<Long>()
        fetchTypeAfterDetails(
            local = manga(initialized = true),
            remote = FetchType.Seasons,
            episodes = usedEpisodes,
            history = historyOfEpisode4,
            sourceEpisodes = { emptyList() },
            removedIds = removedIds,
        ) shouldBe FetchType.Seasons
        removedIds shouldBe emptyList()
    }

    @Test
    fun `downloads don't keep the type once the source lists no episodes, and queued ones are cancelled`() = runTest {
        val local = manga(initialized = true)
        val download = mockk<Download> { every { manga } returns local }
        val other = mockk<Download> { every { manga } returns local.copy(id = 2L) }
        val cancelled = mutableListOf<Download>()
        val removedIds = mutableListOf<Long>()
        fetchTypeAfterDetails(
            local = local,
            remote = FetchType.Seasons,
            episodes = listOf(episode),
            mayHaveDownloads = true,
            queue = listOf(download, other),
            sourceEpisodes = { emptyList() },
            cancelled = cancelled,
            removedIds = removedIds,
        ) shouldBe FetchType.Seasons
        cancelled shouldBe listOf(download)
        removedIds shouldBe emptyList()
    }

    @Test
    fun `downloaded or queued episodes stay stored when the entry is renamed at the same time`() = runTest {
        val local = manga(initialized = true)
        val removedIds = mutableListOf<Long>()
        listOf(
            true to emptyList(),
            false to listOf(mockk<Download> { every { manga } returns local }),
        ).forEach { (mayHaveDownloads, queue) ->
            fetchTypeAfterDetails(
                local = local,
                remote = FetchType.Seasons,
                episodes = listOf(episode),
                mayHaveDownloads = mayHaveDownloads,
                queue = queue,
                sourceEpisodes = { emptyList() },
                removedIds = removedIds,
                newTitle = "New title",
            ) shouldBe FetchType.Seasons
        }
        removedIds shouldBe emptyList()
    }

    @Test
    fun `an entry in use keeps its type when its episodes can't be checked or the source has no seasons`() = runTest {
        val removedIds = mutableListOf<Long>()
        val sources = listOf<Pair<suspend () -> List<SEpisode>, List<String>>>(
            Pair({ throw IllegalStateException() }, listOf("/season-1")),
            Pair({ withTimeout(1) { awaitCancellation() } }, listOf("/season-1")),
            Pair({ emptyList() }, emptyList()),
        )
        sources.forEach { (sourceEpisodes, seasonUrls) ->
            fetchTypeAfterDetails(
                local = manga(initialized = true),
                remote = FetchType.Seasons,
                episodes = usedEpisodes,
                sourceEpisodes = sourceEpisodes,
                seasonUrls = { seasonUrls },
                removedIds = removedIds,
            ) shouldBe null
        }
        removedIds shouldBe emptyList()
    }

    @Test
    fun `merged entries keep their type even when the source lists no episodes`() = runTest {
        fetchTypeAfterDetails(
            local = manga(),
            remote = FetchType.Seasons,
            mergedEntries = listOf(manga()),
            sourceEpisodes = { emptyList() },
        ) shouldBe null
    }

    @Test
    fun `episodes stored after the change are only removed when none is in use`() = runTest {
        listOf(
            listOf(episode.copy(id = 1L), episode.copy(id = 2L)) to listOf(1L, 2L),
            listOf(episode.copy(id = 1L), episode.copy(id = 2L, read = true)) to emptyList(),
        ).forEach { (episodes, expected) ->
            val removedIds = mutableListOf<Long>()
            UpdateManga(mockk(), mockk()).removeLateEpisodes(
                manga = manga(fetchType = FetchType.Seasons),
                chapterRepository = mockk {
                    coEvery { getChapterByMangaId(1L, any()) } returns episodes
                    coEvery { removeChaptersWithIds(any()) } answers { removedIds += firstArg<List<Long>>() }
                },
                downloadManager = mockk {
                    every { mayHaveDownloads(any()) } returns false
                    every { queueState } returns MutableStateFlow(emptyList())
                },
                getMergedManga = mockk { coEvery { await() } returns emptyList() },
                getHistory = mockk { coEvery { await(1L) } returns emptyList() },
            )
            removedIds shouldBe expected
        }
    }

    @Test
    fun `history alone only makes an episode a used one when asked for`() = runTest {
        val chapterRepository = mockk<ChapterRepository> {
            coEvery { getChapterByMangaId(1L, any()) } returns listOf(
                episode.copy(id = 1L),
                episode.copy(id = 2L, bookmark = true),
                episode.copy(id = 3L),
            )
        }
        val getHistory = mockk<GetHistory> {
            coEvery { await(1L) } returns listOf(
                History.create().copy(chapterId = 3L, readAt = Date(1L), readDuration = 0L),
            )
        }
        val updateManga = UpdateManga(mockk(), mockk())
        updateManga.getUsedEpisodeIds(manga(), true, chapterRepository, getHistory) shouldBe setOf(2L, 3L)
        updateManga.getUsedEpisodeIds(manga(), false, chapterRepository, getHistory) shouldBe setOf(2L)
    }

    companion object {

        @JvmStatic
        @BeforeAll
        fun disableLogs() = XLog.init(LogLevel.NONE)
    }
}
