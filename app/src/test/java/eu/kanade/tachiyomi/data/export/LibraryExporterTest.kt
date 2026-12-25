package eu.kanade.tachiyomi.data.export

import android.net.Uri
import com.hippo.unifile.UniFile
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class LibraryExporterTest {

    private val uri = mockk<Uri>()
    private var completed = false

    @BeforeEach
    fun setUp() {
        mockkStatic(UniFile::class)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(UniFile::class)
    }

    @Test
    fun `a written export is reported as complete`() = runTest {
        every { UniFile.fromUri(any(), uri) } returns mockk {
            every { openOutputStream() } returns ByteArrayOutputStream()
        }

        export()

        completed shouldBe true
    }

    @Test
    fun `an export to a file that can't be written fails and isn't reported as complete`() = runTest {
        every { UniFile.fromUri(any(), uri) } returns mockk {
            every { openOutputStream() } throws IOException("refused")
        }

        shouldThrow<IOException> { export() }

        completed shouldBe false
    }

    @Test
    fun `an export to a file that can't be resolved fails and isn't reported as complete`() = runTest {
        every { UniFile.fromUri(any(), uri) } returns null

        shouldThrow<IOException> { export() }

        completed shouldBe false
    }

    private suspend fun export() = LibraryExporter.exportToCsv(
        context = mockk(),
        uri = uri,
        favorites = emptyList(),
        options = LibraryExporter.ExportOptions(includeTitle = true, includeAuthor = true, includeArtist = true),
        onExportComplete = { completed = true },
    )
}
