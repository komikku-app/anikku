package tachiyomi.source.local.image

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.animesource.model.SAnime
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

class LocalBackgroundManagerTest {

    @TempDir
    lateinit var folder: File

    private val background get() = File(folder, "background.jpg")

    private val anime = SAnime.create().apply {
        url = "anime"
        title = "anime"
    }

    private val backgroundFile = mockk<UniFile> {
        every { uri } returns mockk(relaxed = true)
        // Opening a file to write it empties it
        every { openOutputStream() } answers { background.outputStream() }
    }

    private val directory = mockk<UniFile> {
        every { exists() } returns true
        every { findFile(".nomedia") } returns mockk()
        every { createFile("background.jpg") } answers {
            background.createNewFile()
            backgroundFile
        }
    }

    private val fileSystem = mockk<LocalSourceFileSystem> {
        every { getMangaDirectory(anime.url) } returns directory
        // Telling whether a listed file is an image needs Android, createFile() returns the existing background instead
        every { getFilesInMangaDirectory(anime.url) } returns emptyList()
    }

    @Test
    fun `picking the background itself as the new background keeps it`() {
        background.writeText("image")

        update(background.inputStream())

        background.readText() shouldBe "image"
    }

    @Test
    fun `an image that can't be read leaves no empty background`() {
        val unreadable = object : InputStream() {
            override fun read(): Int = throw IOException("unreadable")
        }

        shouldThrow<IOException> { update(unreadable) }

        verify(exactly = 0) { directory.createFile(any()) }
        background.exists() shouldBe false
    }

    private fun update(image: InputStream) {
        LocalBackgroundManager(mockk(), fileSystem).update(anime, image)
    }
}
