package eu.kanade.domain.manga.interactor

import eu.kanade.domain.manga.model.hasCustomBackground
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.data.cache.BackgroundCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.SManga
import exh.log.xLogE
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZonedDateTime

class UpdateManga(
    private val mangaRepository: MangaRepository,
    private val fetchInterval: FetchInterval,
) {

    suspend fun await(mangaUpdate: MangaUpdate): Boolean {
        return mangaRepository.update(mangaUpdate)
    }

    suspend fun awaitAll(mangaUpdates: List<MangaUpdate>): Boolean {
        return mangaRepository.updateAll(mangaUpdates)
    }

    suspend fun awaitUpdateFromSource(
        localManga: Manga,
        remoteManga: SManga,
        manualFetch: Boolean,
        coverCache: CoverCache = Injekt.get(),
        // AY -->
        backgroundCache: BackgroundCache = Injekt.get(),
        // <-- AY
        libraryPreferences: LibraryPreferences = Injekt.get(),
        downloadManager: DownloadManager = Injekt.get(),
        // ANK -->
        chapterRepository: ChapterRepository = Injekt.get(),
        sourceManager: SourceManager = Injekt.get(),
        // ANK <--
    ): Boolean {
        val remoteTitle = try {
            remoteManga.title
        } catch (_: UninitializedPropertyAccessException) {
            ""
        }

        // if the manga isn't a favorite (or 'update titles' preference is enabled), set its title from source and update in db
        val title =
            if (remoteTitle.isNotEmpty() && (!localManga.favorite || libraryPreferences.updateMangaTitles().get())) {
                remoteTitle
            } else {
                null
            }

        val coverLastModified =
            when {
                // Never refresh covers if the url is empty to avoid "losing" existing covers
                remoteManga.thumbnail_url.isNullOrEmpty() -> null
                !manualFetch && localManga.thumbnailUrl == remoteManga.thumbnail_url -> null
                localManga.isLocal() -> Instant.now().toEpochMilli()
                localManga.hasCustomCover(coverCache) -> {
                    coverCache.deleteFromCache(localManga, false)
                    null
                }
                else -> {
                    coverCache.deleteFromCache(localManga, false)
                    Instant.now().toEpochMilli()
                }
            }

        // AY -->
        val backgroundLastModified =
            when {
                // Never refresh backgrounds if the url is empty to avoid "losing" existing backgrounds
                remoteManga.background_url.isNullOrEmpty() -> null
                !manualFetch && localManga.backgroundUrl == remoteManga.background_url -> null
                localManga.isLocal() -> Instant.now().toEpochMilli()
                localManga.hasCustomBackground(backgroundCache) -> {
                    backgroundCache.deleteFromCache(localManga, false)
                    null
                }
                else -> {
                    backgroundCache.deleteFromCache(localManga, false)
                    Instant.now().toEpochMilli()
                }
            }
        // <-- AY

        val thumbnailUrl = remoteManga.thumbnail_url?.takeIf { it.isNotEmpty() }

        // AY -->
        val backgroundUrl = remoteManga.background_url?.takeIf { it.isNotEmpty() }
        // <-- AY

        // ANK -->
        val newFetchType = getNewFetchType(localManga, remoteManga, sourceManager)
        // ANK <--

        val success = mangaRepository.update(
            MangaUpdate(
                id = localManga.id,
                title = title,
                coverLastModified = coverLastModified,
                // AY -->
                backgroundLastModified = backgroundLastModified,
                // <-- AY
                author = remoteManga.author,
                artist = remoteManga.artist,
                description = remoteManga.description,
                genre = remoteManga.getGenres(),
                thumbnailUrl = thumbnailUrl,
                // AY -->
                backgroundUrl = backgroundUrl,
                // <-- AY
                status = remoteManga.status.toLong(),
                updateStrategy = remoteManga.update_strategy,
                // ANK -->
                fetchType = newFetchType,
                // ANK <--
                initialized = true,
            ),
        )
        if (success && title != null) {
            downloadManager.renameManga(localManga, title)
        }
        // ANK -->
        if (success && newFetchType == FetchType.Seasons) {
            removeUnusedEpisodes(localManga, chapterRepository)
        }
        // ANK <--
        return success
    }

    // ANK -->
    /**
     * Some sources only find out that an entry has seasons when they parse its details, so take
     * [FetchType.Seasons] from there. [FetchType.Episodes] is also what a source which doesn't set the
     * type returns, so it never replaces [FetchType.Seasons].
     *
     * It doesn't change unless the source really has seasons for it.
     *
     * @return the type to change to, or null to keep the current one.
     */
    private suspend fun getNewFetchType(
        localManga: Manga,
        remoteManga: SManga,
        sourceManager: SourceManager,
    ): FetchType? {
        if (remoteManga.fetch_type != FetchType.Seasons || localManga.fetchType != FetchType.Episodes) return null
        // A season gets its type from the season list of its parent, and may share the parent's details.
        // Read it again: a library update may have just stored this one as a season of another entry
        if (localManga.parentId != null || mangaRepository.getMangaById(localManga.id).parentId != null) return null

        // Nothing changes the type back, so don't rely on the details alone
        val seasons = try {
            sourceManager.get(localManga.source)?.getSeasonList(localManga.toSManga()).orEmpty()
        } catch (e: Throwable) {
            // Only stop when this update is cancelled, not when a timeout of the extension throws the same exception
            currentCoroutineContext().ensureActive()
            xLogE("Failed to check the seasons of ${localManga.url}", e)
            emptyList()
        }
        // An entry listed among the seasons is one of them itself, and would end up as its own parent
        if (seasons.isEmpty() || seasons.any { it.url == localManga.url }) return null
        return FetchType.Seasons
    }

    /**
     * Remove the unused episodes of an entry which turned into one with seasons. It doesn't list its own episodes,
     * but the updates and the start button still would.
     */
    private suspend fun removeUnusedEpisodes(manga: Manga, chapterRepository: ChapterRepository) {
        val unusedIds = chapterRepository.getChapterByMangaId(manga.id).filterNot { it.isUsed() }.map { it.id }
        if (unusedIds.isNotEmpty()) chapterRepository.removeChaptersWithIds(unusedIds)
    }

    private fun Chapter.isUsed() = read || bookmark || lastPageRead > 0L
    // ANK <--

    suspend fun awaitUpdateFetchInterval(
        manga: Manga,
        dateTime: ZonedDateTime = ZonedDateTime.now(),
        window: Pair<Long, Long> = fetchInterval.getWindow(dateTime),
    ): Boolean {
        return mangaRepository.update(
            fetchInterval.toMangaUpdate(manga, dateTime, window),
        )
    }

    suspend fun awaitUpdateLastUpdate(mangaId: Long): Boolean {
        return mangaRepository.update(MangaUpdate(id = mangaId, lastUpdate = Instant.now().toEpochMilli()))
    }

    suspend fun awaitUpdateCoverLastModified(mangaId: Long): Boolean {
        return mangaRepository.update(MangaUpdate(id = mangaId, coverLastModified = Instant.now().toEpochMilli()))
    }

    // AY -->
    suspend fun awaitUpdateBackgroundLastModified(animeId: Long): Boolean {
        return mangaRepository.update(MangaUpdate(id = animeId, backgroundLastModified = Instant.now().toEpochMilli()))
    }
    // <-- AY

    suspend fun awaitUpdateFavorite(mangaId: Long, favorite: Boolean): Boolean {
        val dateAdded = when (favorite) {
            true -> Instant.now().toEpochMilli()
            false -> 0
        }
        return mangaRepository.update(
            MangaUpdate(id = mangaId, favorite = favorite, dateAdded = dateAdded),
        )
    }
}
