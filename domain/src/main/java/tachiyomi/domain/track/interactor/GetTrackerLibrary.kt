package tachiyomi.domain.track.interactor

import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import tachiyomi.domain.track.model.Track

/**
 * Represents a single entry from a tracker service, enriched with display info.
 */
data class TrackerLibraryEntry(
    val remoteId: Long,
    val title: String,
    val coverUrl: String?,
    val progress: Double,
    val totalEpisodes: Long,
    val status: Long,
    val score: Double,
    val trackerId: Long,
    val trackerName: String,
)

class GetTrackerLibrary(
    private val trackerManager: TrackerManager,
) {

    suspend fun await(): List<TrackerLibraryEntry> = coroutineScope {
        trackerManager.loggedInTrackers()
            .map { tracker ->
                async {
                    try {
                        tracker.getLibrary().map { track ->
                            TrackerLibraryEntry(
                                remoteId = track.remoteId,
                                title = track.title,
                                coverUrl = track.coverUrl,
                                progress = track.lastChapterRead,
                                totalEpisodes = track.totalEpisodes,
                                status = track.status,
                                score = track.score,
                                trackerId = track.trackerId,
                                trackerName = tracker.name,
                            )
                        }
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
            }
            .map { it.await() }
            .flatten()
            .distinctBy { it.remoteId }
    }
}
