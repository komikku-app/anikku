package eu.kanade.tachiyomi.data.backup.models

import eu.kanade.tachiyomi.animesource.model.FetchType
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class BackupMangaTest {

    private val unused = BackupChapter(url = "/unused", name = "Unused")
    private val used = listOf(
        BackupChapter(url = "/seen", name = "Seen", seen = true),
        BackupChapter(url = "/started", name = "Started", lastSecondSeen = 1L),
        BackupChapter(url = "/bookmarked", name = "Bookmarked", bookmark = true),
        BackupChapter(url = "/history", name = "Seen before"),
    )
    private val backup = BackupManga(
        source = 1L,
        url = "/entry",
        episodes = used + unused,
        history = listOf(
            BackupHistory(url = "/history", lastRead = 1L),
            // Removed from the history, which keeps the watch time
            BackupHistory(url = "/unused", lastRead = 0L, readDuration = 1L),
        ),
    )

    @Test
    fun `an entry with episodes gets all of them back`() {
        backup.getEpisodesToRestore(FetchType.Episodes) shouldBe used + unused
    }

    @Test
    fun `an entry with seasons only gets its used episodes back`() {
        backup.getEpisodesToRestore(FetchType.Seasons) shouldBe used
    }
}
