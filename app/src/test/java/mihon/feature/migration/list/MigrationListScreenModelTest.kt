package mihon.feature.migration.list

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mihon.feature.migration.list.models.MigratingManga.SearchResult
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.CustomMangaRepository
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingletonFactory

class MigrationListScreenModelTest {

    private val current = Manga.create().copy(id = 1L, url = "/current", ogTitle = "Entry", source = 1L, fetchType = FetchType.Seasons)
    private val found = current.copy(id = 2L, url = "/found", source = 2L, fetchType = FetchType.Episodes)

    private val preferences = mockk<SourcePreferences>(relaxed = true) {
        every { migrationSources().get() } returns listOf(2L)
        every { enabledLanguages().get() } returns setOf("en")
        every { migrationHideUnmatched().get() } returns false
        every { migrationHideWithoutUpdates().get() } returns false
        every { migrationPrioritizeByChapters().get() } returns false
        every { migrationDeepSearchMode().get() } returns false
    }

    @BeforeEach
    fun before() {
        Dispatchers.setMain(Dispatchers.Default)
        Injekt.addSingletonFactory { preferences }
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

    @AfterEach
    fun after() = Dispatchers.resetMain()

    private var detailsRequested = false

    /** What an extension does when its own request takes too long */
    private suspend fun timeOut(): Nothing = withTimeout(1) { awaitCancellation() }

    private fun searchResult(
        source: CatalogueSource,
        current: Manga = this.current,
        foundAfterDetails: Manga = found,
        episodes: List<Chapter> = emptyList(),
    ): SearchResult? = runBlocking {
        every { source.id } returns 2L
        every { source.name } returns "Source"
        every { source.lang } returns "en"
        // The source list says that it has episodes
        val foundInList = foundAfterDetails.copy(fetchType = FetchType.Episodes)
        val sourceManager = mockk<SourceManager>()
        every { sourceManager.get(any()) } returns source
        every { sourceManager.getOrStub(any()) } returns source
        val model = MigrationListScreenModel(
            mangaIds = listOf(current.id),
            extraSearchQuery = null,
            preferences = preferences,
            sourceManager = sourceManager,
            getManga = mockk {
                coEvery { await(current.id) } returns current
                coEvery { await(found.id) } answers { if (detailsRequested) foundAfterDetails else foundInList }
            },
            networkToLocalManga = mockk { coEvery { this@mockk.invoke(any<Manga>(), any()) } returns foundInList },
            updateManga = mockk(relaxed = true),
            syncChaptersWithSource = mockk(),
            syncSeasonsWithSource = mockk(),
            getChaptersByMangaId = mockk { coEvery { await(any(), any()) } returns episodes },
            migrateManga = mockk(),
        )
        val item = model.state.first { it.items.isNotEmpty() }.items.single()
        withTimeoutOrNull(5_000) { item.searchResult.first { it != SearchResult.Searching } }
            .also { model.onDispose() }
    }

    private fun results() = AnimesPage(
        listOf(
            SManga.create().apply {
                url = "/found"
                title = "Entry"
            },
        ),
        false,
    )

    @Test
    fun `a match whose details time out is still shown`() {
        val source = mockk<CatalogueSource>(relaxed = true) {
            coEvery { getSearchAnime(any(), any(), any()) } returns results()
            coEvery { getAnimeDetails(any()) } coAnswers { timeOut() }
        }
        (searchResult(source) as? SearchResult.MismatchedFetchType)?.anime shouldBe found
    }

    @Test
    fun `a search which times out finds nothing`() {
        val source = mockk<CatalogueSource>(relaxed = true) {
            coEvery { getSearchAnime(any(), any(), any()) } coAnswers { timeOut() }
        }
        searchResult(source) shouldBe SearchResult.NotFound
    }

    private val currentWithEpisodes = current.copy(fetchType = FetchType.Episodes)

    @Test
    fun `a match without episodes whose details have seasons doesn't take an entry with episodes`() {
        val source = mockk<CatalogueSource>(relaxed = true) {
            coEvery { getSearchAnime(any(), any(), any()) } returns results()
            coEvery { getEpisodeList(any()) } throws IllegalStateException()
            coEvery { getAnimeDetails(any()) } answers {
                detailsRequested = true
                SManga.create()
            }
        }
        // With a cover, as the details of a match without one are requested anyway
        val withSeasons = found.copy(fetchType = FetchType.Seasons, ogThumbnailUrl = "/cover")
        val result = searchResult(source, currentWithEpisodes, foundAfterDetails = withSeasons)
        (result as? SearchResult.MismatchedFetchType)?.anime shouldBe withSeasons
    }

    @Test
    fun `a match with episodes is used without asking for its details`() {
        val source = mockk<CatalogueSource>(relaxed = true) {
            coEvery { getSearchAnime(any(), any(), any()) } returns results()
            coEvery { getEpisodeList(any()) } returns emptyList()
        }
        val withCover = found.copy(ogThumbnailUrl = "/cover")
        val result = searchResult(source, currentWithEpisodes, withCover, episodes = listOf(Chapter.create()))
        (result as? SearchResult.Success)?.manga shouldBe withCover
        coVerify(exactly = 0) { source.getAnimeDetails(any()) }
    }
}
