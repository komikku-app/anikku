package tachiyomi.source.local.image

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.source.local.io.LocalSourceFileSystem
import java.io.File
import java.io.IOException
import java.io.InputStream

class LocalImageManagerTest {

    @TempDir
    lateinit var dir: File

    private val anime = SManga.create().apply {
        url = "anime"
        title = "anime"
    }

    @Test
    fun `picking the cover itself as the new cover keeps it`() {
        val cover = File(dir, "cover.jpg").apply { writeText("image") }

        LocalCoverManager(mockk(), fileSystemWith(directoryWith(cover))).update(anime, cover.inputStream())

        cover.readText() shouldBe "image"
    }

    @Test
    fun `picking the background itself as the new background keeps it`() {
        val background = File(dir, "background.jpg").apply { writeText("image") }

        LocalBackgroundManager(mockk(), fileSystemWith(directoryWith(background))).update(anime, background.inputStream())

        background.readText() shouldBe "image"
    }

    @Test
    fun `a new cover that can't be read leaves no empty cover behind`() {
        val directory = directoryWith(File(dir, "cover.jpg"))

        shouldThrow<IOException> {
            LocalCoverManager(mockk(), fileSystemWith(directory)).update(anime, unreadableStream())
        }

        verify(exactly = 0) { directory.createFile(any()) }
    }

    @Test
    fun `a new background that can't be read leaves no empty background behind`() {
        val directory = directoryWith(File(dir, "background.jpg"))

        shouldThrow<IOException> {
            LocalBackgroundManager(mockk(), fileSystemWith(directory)).update(anime, unreadableStream())
        }

        verify(exactly = 0) { directory.createFile(any()) }
    }

    private fun unreadableStream() = object : InputStream() {
        override fun read(): Int = throw IOException("unreadable")
    }

    private fun directoryWith(image: File): UniFile {
        val imageFile = mockk<UniFile> {
            every { uri } returns mockk(relaxed = true)
            // Opening a file to write it empties it
            every { openOutputStream() } answers { image.outputStream() }
        }
        return mockk {
            every { exists() } returns true
            every { isDirectory } returns true
            every { findFile(".nomedia") } returns mockk()
            every { createFile(image.name) } returns imageFile
        }
    }

    private fun fileSystemWith(directory: UniFile): LocalSourceFileSystem {
        return mockk {
            every { getMangaDirectory(anime.url) } returns directory
            // Telling whether a listed file is an image needs Android, createFile() returns the existing file instead
            every { getFilesInMangaDirectory(anime.url) } returns emptyList()
        }
    }
}
