package mihon.core.migration.migrations

import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MergedMangaMapper
import tachiyomi.domain.manga.interactor.UpdateMergedSettings
import tachiyomi.domain.manga.model.MergeMangaSettingsUpdate

class MergedMangaDedupeModeMigration : Migration {
    // ANK -->
    // Komikku ran this at its versionCode 77; Anikku's enum shift shipped in 0.1.6 (versionCode 6).
    // 77f never ran here. 6f runs it only for users upgrading from <=0.1.5, whose values are all old-style.
    override val version: Float = 6f
    // ANK <--

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        val handler = migrationContext.get<DatabaseHandler>() ?: return@withIOContext false
        val updateMergedSettings = migrationContext.get<UpdateMergedSettings>() ?: return@withIOContext false

        // Get merged manga references from db
        val dbMergedMangaReferences = handler.awaitList {
            mergedQueries.selectAll(MergedMangaMapper::map)
        }

        dbMergedMangaReferences.map {
            MergeMangaSettingsUpdate(
                id = it.id,
                chapterSortMode = (it.chapterSortMode - 1).coerceAtLeast(0),
                isInfoManga = null,
                getChapterUpdates = null,
                chapterPriority = null,
                downloadChapters = null,
            )
        }.let { updateMergedSettings.awaitAll(it) }
        return@withIOContext true
    }
}
