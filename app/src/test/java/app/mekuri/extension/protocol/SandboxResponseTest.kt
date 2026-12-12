package app.mekuri.extension.protocol

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class SandboxResponseTest {
    private fun decode(raw: String, kind: SandboxResponse.Kind) = SandboxResponse.decode(raw, kind)

    @Test
    fun `accepts bounded data-only source and manga responses`() {
        val sources = decode(
            """{"type":"sources","version":1,"sources":[{"id":123,"name":"Sample","lang":"en","supportsLatest":true}]}""",
            SandboxResponse.Kind.SOURCES,
        ) as SandboxResponse.Sources
        sources.sources.single().name shouldBe "Sample"
        val page = decode(
            """{"type":"manga_page","version":1,"manga":[{"ref":"manga-1","title":"Example"}],"hasNextPage":false}""",
            SandboxResponse.Kind.MANGA_PAGE,
        ) as SandboxResponse.MangaPage
        page.manga.single().ref shouldBe "manga-1"
    }

    @Test
    fun `rejects mismatched type version unknown fields and oversized responses`() {
        val valid = """{"type":"pages","version":1,"pages":["page-1"]}"""
        assertThrows(IllegalArgumentException::class.java) { decode(valid, SandboxResponse.Kind.DETAILS) }
        assertThrows(IllegalArgumentException::class.java) {
            decode(valid.replace("\"version\":1", "\"version\":2"), SandboxResponse.Kind.PAGES)
        }
        assertThrows(IllegalArgumentException::class.java) {
            decode(valid.replace("\"pages\":", "\"unknown\":1,\"pages\":"), SandboxResponse.Kind.PAGES)
        }
        assertThrows(IllegalArgumentException::class.java) { decode(" ".repeat(65537), SandboxResponse.Kind.PAGES) }
    }

    @Test
    fun `rejects duplicate identities empty titles and control characters`() {
        val duplicate = """{"type":"sources","version":1,"sources":[{"id":1,"name":"A","lang":"en","supportsLatest":false},{"id":1,"name":"B","lang":"en","supportsLatest":true}]}"""
        assertThrows(IllegalArgumentException::class.java) { decode(duplicate, SandboxResponse.Kind.SOURCES) }
        val emptyTitle = """{"type":"details","version":1,"manga":{"ref":"a","title":" "}}"""
        assertThrows(IllegalArgumentException::class.java) { decode(emptyTitle, SandboxResponse.Kind.DETAILS) }
        val control = """{"type":"pages","version":1,"pages":["abc\u0000def"]}"""
        assertThrows(IllegalArgumentException::class.java) { decode(control, SandboxResponse.Kind.PAGES) }
    }

    @Test
    fun `rejects excessive lists and preserves page order`() {
        val many = List(301) { "\"p$it\"" }.joinToString(",")
        assertThrows(IllegalArgumentException::class.java) {
            decode("""{"type":"pages","version":1,"pages":[$many]}""", SandboxResponse.Kind.PAGES)
        }
        val result = decode("""{"type":"pages","version":1,"pages":["p2","p1"]}""", SandboxResponse.Kind.PAGES)
            as SandboxResponse.Pages
        result.pages shouldBe listOf("p2", "p1")
    }
}
