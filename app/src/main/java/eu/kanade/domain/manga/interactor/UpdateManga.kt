package eu.kanade.domain.manga.interactor

import eu.kanade.domain.manga.model.hasCustomBackground
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.data.cache.BackgroundCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import exh.log.xLogE
import exh.source.MERGED_SOURCE_ID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.History
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetMergedManga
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
        getMergedManga: GetMergedManga = Injekt.get(),
        sourceManager: SourceManager = Injekt.get(),
        getHistory: GetHistory = Injekt.get(),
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
        val newFetchType = getNewFetchType(
            localManga,
            remoteManga,
            chapterRepository,
            downloadManager,
            getMergedManga,
            sourceManager,
            getHistory,
        )
        // Check it now: renaming the entry below moves its downloads and empties its queue
        val isInUse = newFetchType == FetchType.Seasons &&
            hasUsedEpisodes(localManga, chapterRepository, downloadManager, getMergedManga, getHistory)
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
            cleanUpEpisodes(localManga, isInUse, chapterRepository, downloadManager, getHistory)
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
     * It doesn't change for an entry whose episodes are in use, see [hasUsedEpisodes], as they would no longer show.
     * That only holds while the source still lists episodes for it. Once it lists none, the entry would get no new
     * ones anymore, and its seasons can't be reached without it, so it changes whatever was used. All its episodes stay
     * stored then, and with them their history and downloads.
     *
     * Don't rely on [Manga.initialized] for any of this: it is reset for entries outside the library when a source
     * lists them. It also doesn't change unless the source really has seasons for it.
     *
     * @return the type to change to, or null to keep the current one.
     */
    private suspend fun getNewFetchType(
        localManga: Manga,
        remoteManga: SManga,
        chapterRepository: ChapterRepository,
        downloadManager: DownloadManager,
        getMergedManga: GetMergedManga,
        sourceManager: SourceManager,
        getHistory: GetHistory,
    ): FetchType? {
        if (remoteManga.fetch_type != FetchType.Seasons || localManga.fetchType != FetchType.Episodes) return null
        // A season gets its type from the season list of its parent, and may share the parent's details.
        // Read it again: a library update may have just stored this one as a season of another entry
        if (localManga.parentId != null || mangaRepository.getMangaById(localManga.id).parentId != null) return null
        if (isMerged(localManga, getMergedManga)) return null

        val source = sourceManager.get(localManga.source) ?: return null
        var listsEpisodes: Boolean? = null
        suspend fun mustKeepEpisodes(): Boolean {
            if (!hasUsedEpisodes(localManga, chapterRepository, downloadManager, getMergedManga, getHistory)) return false
            return listsEpisodes ?: source.listsEpisodes(localManga).also { listsEpisodes = it }
        }
        if (mustKeepEpisodes()) return null

        // Nothing changes the type back, so don't rely on the details alone
        val seasons = try {
            source.getSeasonList(localManga.toSManga())
        } catch (e: Throwable) {
            // Only stop when this update is cancelled, not when a timeout of the extension throws the same exception
            currentCoroutineContext().ensureActive()
            xLogE("Failed to check the seasons of ${localManga.url}", e)
            emptyList()
        }
        // An entry listed among the seasons is one of them itself, and would end up as its own parent
        if (seasons.isEmpty() || seasons.any { it.url == localManga.url }) return null
        // Its episodes may have been stored, and then queued or watched, while the source sent the seasons
        return FetchType.Seasons.takeUnless { mustKeepEpisodes() }
    }

    /**
     * Clean up after an entry turned into one with seasons, which no longer lists its episodes.
     *
     * @param isInUse whether any of its episodes was in use before the change, see [hasUsedEpisodes].
     */
    private suspend fun cleanUpEpisodes(
        manga: Manga,
        isInUse: Boolean,
        chapterRepository: ChapterRepository,
        downloadManager: DownloadManager,
        getHistory: GetHistory,
    ) {
        // With an episode in use, keep all: a player may go on to the next ones, which couldn't save its progress
        // without them, and "Clean up downloaded episodes" deletes the files of those which aren't stored
        if (!isInUse) removeUnusedEpisodes(manga, chapterRepository, getHistory)
        // Don't go on downloading them unnoticed
        val queued = downloadManager.queueState.value.filter { it.manga.id == manga.id }
        if (queued.isNotEmpty()) downloadManager.cancelQueuedDownloads(queued)
    }

    /** Whether the source has episodes for an entry. A failed request may be a temporary error, so it counts as yes. */
    private suspend fun Source.listsEpisodes(manga: Manga): Boolean {
        return try {
            getEpisodeList(manga.toSManga()).isNotEmpty()
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            xLogE("Failed to check the episodes of ${manga.url}", e)
            true
        }
    }

    /** Merged entries, which take their details from one of their entries, and those entries only use episodes */
    private suspend fun isMerged(manga: Manga, getMergedManga: GetMergedManga): Boolean {
        return manga.source == MERGED_SOURCE_ID || getMergedManga.await().any { it.id == manga.id }
    }

    /**
     * Whether an entry has episodes which must not disappear by turning it into one with seasons: any that was
     * watched, started, bookmarked, downloaded or queued, or has watch history. While the storage can't be read, any
     * stored episode may be a downloaded one.
     *
     * Check this wherever [Manga.fetchType] can change to [FetchType.Seasons]: here for the details from the source,
     * and in MangaRestorer for a backup or another device.
     */
    suspend fun hasUsedEpisodes(
        manga: Manga,
        chapterRepository: ChapterRepository = Injekt.get(),
        downloadManager: DownloadManager = Injekt.get(),
        getMergedManga: GetMergedManga = Injekt.get(),
        getHistory: GetHistory = Injekt.get(),
    ): Boolean {
        if (isMerged(manga, getMergedManga)) return true

        val episodes = chapterRepository.getChapterByMangaId(manga.id)
        return episodes.any { it.isUsed() } ||
            // An episode keeps its history when it is marked as unseen again
            getHistory.await(manga.id).any { it.isUsed() } ||
            (episodes.isNotEmpty() && downloadManager.mayHaveDownloads(manga)) ||
            downloadManager.queueState.value.any { it.manga.id == manga.id }
    }

    /**
     * Remove the episodes of an entry which turned into one with seasons while they were being stored, so after its
     * unused ones were removed. With an episode in use, all stay stored.
     */
    suspend fun removeLateEpisodes(
        manga: Manga,
        chapterRepository: ChapterRepository = Injekt.get(),
        downloadManager: DownloadManager = Injekt.get(),
        getMergedManga: GetMergedManga = Injekt.get(),
        getHistory: GetHistory = Injekt.get(),
    ) {
        if (hasUsedEpisodes(manga, chapterRepository, downloadManager, getMergedManga, getHistory)) return
        removeUnusedEpisodes(manga, chapterRepository, getHistory)
    }

    /**
     * Remove the unused episodes of an entry which turned into one with seasons. It doesn't list its own episodes,
     * but the updates still would.
     */
    suspend fun removeUnusedEpisodes(
        manga: Manga,
        chapterRepository: ChapterRepository = Injekt.get(),
        getHistory: GetHistory = Injekt.get(),
    ) {
        val ids = chapterRepository.getChapterByMangaId(manga.id).map { it.id }
        val unusedIds = ids - getUsedEpisodeIds(manga, chapterRepository = chapterRepository, getHistory = getHistory)
        if (unusedIds.isNotEmpty()) chapterRepository.removeChaptersWithIds(unusedIds)
    }

    /**
     * The episodes of an entry which were watched, started or bookmarked, or have watch history.
     *
     * @param includeHistory whether watch history alone makes an episode a used one.
     */
    suspend fun getUsedEpisodeIds(
        manga: Manga,
        includeHistory: Boolean = true,
        chapterRepository: ChapterRepository = Injekt.get(),
        getHistory: GetHistory = Injekt.get(),
    ): Set<Long> {
        val idsWithHistory = if (includeHistory) {
            getHistory.await(manga.id).filter { it.isUsed() }.map { it.chapterId }.toSet()
        } else {
            emptySet()
        }
        return chapterRepository.getChapterByMangaId(manga.id)
            .filter { it.isUsed() || it.id in idsWithHistory }
            .map { it.id }
            .toSet()
    }

    private fun Chapter.isUsed() = read || bookmark || lastPageRead > 0L

    /** Removing an episode from the history only resets the date, so a watch time may be left */
    private fun History.isUsed() = (readAt?.time ?: 0L) > 0L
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
