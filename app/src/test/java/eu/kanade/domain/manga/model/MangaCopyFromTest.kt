package eu.kanade.domain.manga.model

import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class MangaCopyFromTest {

    @Test
    fun `copying details from a source keeps the fetch type`() {
        FetchType.entries.forEach { local ->
            FetchType.entries.forEach { remote ->
                Manga.create().copy(fetchType = local)
                    .copyFrom(SManga.create().apply { fetch_type = remote })
                    .fetchType shouldBe local
            }
        }
    }
}
