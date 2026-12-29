package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.Source
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.storage.service.StorageManager

class DownloadProviderTest {

    private val manga = Manga.create().copy(ogTitle = "Entry")
    private val source = mockk<Source> {
        every { id } returns 1L
        every { this@mockk.toString() } returns "Source (EN)"
    }

    private fun directory(vararg children: UniFile, isAccessible: () -> Boolean = { true }) = mockk<UniFile> {
        every { exists() } answers { isAccessible() }
        every { isDirectory } answers { isAccessible() }
        every { canRead() } answers { isAccessible() }
        every { canWrite() } answers { isAccessible() }
        every { listFiles() } returns arrayOf(*children)
        every { findFile(any()) } answers { children.find { it.name == firstArg<String>() } }
    }

    private fun named(name: String, file: UniFile = mockk()) = file.also { every { it.name } returns name }

    private fun mayHaveDownloads(downloadsDir: UniFile?): Boolean {
        val storageManager = mockk<StorageManager> { every { getDownloadsDirectory() } returns downloadsDir }
        return DownloadProvider(mockk(), storageManager, mockk()).mayHaveDownloads(manga, source)
    }

    private fun downloadsWith(vararg files: String) = directory(
        named("Source (EN)", directory(named("Entry", directory(*files.map { named(it) }.toTypedArray())))),
    )

    @Test
    fun `an entry with a downloaded episode has downloads`() {
        mayHaveDownloads(downloadsWith("Episode 1")) shouldBe true
    }

    @Test
    fun `an entry without downloaded episodes has no downloads`() {
        mayHaveDownloads(directory()) shouldBe false
        mayHaveDownloads(downloadsWith()) shouldBe false
        mayHaveDownloads(downloadsWith(".nomedia", "Episode 1${Downloader.TMP_DIR_SUFFIX}")) shouldBe false
    }

    @Test
    fun `an entry may have downloads when the storage folder can't be reached`() {
        mayHaveDownloads(null) shouldBe true
        mayHaveDownloads(directory(isAccessible = { false })) shouldBe true
    }

    @Test
    fun `an entry may have downloads when the storage goes away while looking for them`() {
        var isAccessible = true
        val downloadsDir = directory(isAccessible = { isAccessible })
        every { downloadsDir.findFile(any()) } answers {
            isAccessible = false
            null
        }
        mayHaveDownloads(downloadsDir) shouldBe true
    }
}
