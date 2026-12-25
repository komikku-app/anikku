package exh.log

import com.elvishew.xlog.printer.file.naming.FileNameGenerator
import com.hippo.unifile.UniFile
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileOutputStream
import kotlin.time.Duration.Companion.seconds

class EnhancedFilePrinterTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `keeps the log of an earlier run of the same day`() {
        val log = File(dir, FILE_NAME).apply { writeText("earlier run\n") }

        printer(log).println(0, "tag", "this run")

        waitUntil { log.readLines().size >= 2 }
        log.readLines() shouldBe listOf("earlier run", "this run")
    }

    private fun printer(log: File): EnhancedFilePrinter {
        val file = mockk<UniFile> {
            every { name } returns FILE_NAME
            every { openOutputStream() } answers { FileOutputStream(log) }
            every { openOutputStream(any()) } answers { FileOutputStream(log, firstArg<Boolean>()) }
        }
        val folder = mockk<UniFile> {
            every { listFiles() } returns emptyArray()
            every { createFile(FILE_NAME) } returns file
        }
        return EnhancedFilePrinter.Builder(folder)
            .fileNameGenerator(
                object : FileNameGenerator {
                    override fun isFileNameChangeable() = true
                    override fun generateFileName(logLevel: Int, timestamp: Long) = FILE_NAME
                },
            )
            .backupStrategy(mockk())
            .flattener { _, _, _, message -> message }
            .build()
    }

    /** The printer writes from its own thread. */
    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5.seconds.inWholeNanoseconds
        while (!condition() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
    }

    private companion object {
        const val FILE_NAME = "2026-01-01-test.txt"
    }
}
