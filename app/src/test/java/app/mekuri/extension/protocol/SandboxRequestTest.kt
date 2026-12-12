package app.mekuri.extension.protocol

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class SandboxRequestTest {
    @Test
    fun `encodes typed requests and escapes untrusted search text`() {
        val query = "name \"with quotes\" \\\\ example"
        val encoded = SandboxRequest.encode(SandboxRequest.Search(42, 2, query))
        encoded.responseKind shouldBe SandboxResponse.Kind.MANGA_PAGE
        val decoded = Json.parseToJsonElement(encoded.payload).jsonObject
        decoded.getValue("type").jsonPrimitive.content shouldBe "search"
        decoded.getValue("version").jsonPrimitive.content shouldBe "1"
        decoded.getValue("sourceId").jsonPrimitive.content shouldBe "42"
        decoded.getValue("page").jsonPrimitive.content shouldBe "2"
        decoded.getValue("query").jsonPrimitive.content shouldBe query
        decoded.keys shouldBe setOf("type", "version", "sourceId", "page", "query")
    }

    @Test
    fun `encodes each operation with the matching response type`() {
        val operations = listOf(
            SandboxRequest.Sources() to SandboxResponse.Kind.SOURCES,
            SandboxRequest.Popular(1, 1) to SandboxResponse.Kind.MANGA_PAGE,
            SandboxRequest.Latest(1, 1) to SandboxResponse.Kind.MANGA_PAGE,
            SandboxRequest.Search(1, 1, "") to SandboxResponse.Kind.MANGA_PAGE,
            SandboxRequest.Details(1, "manga") to SandboxResponse.Kind.DETAILS,
            SandboxRequest.Chapters(1, "manga") to SandboxResponse.Kind.CHAPTERS,
            SandboxRequest.Pages(1, "chapter") to SandboxResponse.Kind.PAGES,
        )
        operations.forEach { (request, kind) ->
            val encoded = SandboxRequest.encode(request)
            encoded.responseKind shouldBe kind
            Json.parseToJsonElement(encoded.payload).jsonObject.getValue("version").jsonPrimitive.content shouldBe "1"
        }
    }

    @Test
    fun `rejects invalid source identifiers page numbers and opaque references`() {
        listOf(
            SandboxRequest.Search(0, 1, "query"),
            SandboxRequest.Popular(1, 0),
            SandboxRequest.Latest(1, -1),
            SandboxRequest.Search(1, 1, "x".repeat(2049)),
            SandboxRequest.Search(1, 1, "query\u0000"),
            SandboxRequest.Details(0, "manga"),
            SandboxRequest.Chapters(1, " "),
            SandboxRequest.Pages(1, "bad\nreference"),
            SandboxRequest.Pages(1, "x".repeat(2049)),
        ).forEach { request ->
            assertThrows(IllegalArgumentException::class.java) { SandboxRequest.encode(request) }
        }
    }
}
