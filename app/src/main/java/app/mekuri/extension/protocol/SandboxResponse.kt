package app.mekuri.extension.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// KMK -->
/**
 * Experimental, bounded data-only response format. This is not yet connected to a source adapter.
 * Refs are opaque extension-owned identifiers; they must not be fetched as URLs by the host.
 */
internal object SandboxResponse {
    private const val MAX_RESPONSE_CHARS = 64 * 1024
    private val json = Json { classDiscriminator = "type" }

    fun decode(raw: String, expected: Kind): Result {
        require(raw.length <= MAX_RESPONSE_CHARS) { "Extension response too large" }
        val result = json.decodeFromString<Result>(raw)
        require(result.version == 1 && result.kind == expected) { "Unexpected extension response" }
        when (result) {
            is Sources -> {
                require(result.sources.size <= 32 && result.sources.map { it.id }.distinct().size == result.sources.size)
                result.sources.forEach { source ->
                    require(source.id != 0L)
                    text(source.name, 120)
                    require(source.lang.matches(Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})?|all|other")))
                }
            }
            is MangaPage -> {
                require(result.manga.size <= 100 && result.manga.map { it.ref }.distinct().size == result.manga.size)
                result.manga.forEach(::manga)
            }
            is Details -> manga(result.manga)
            is Chapters -> {
                require(result.chapters.size <= 500 && result.chapters.map { it.ref }.distinct().size == result.chapters.size)
                result.chapters.forEach { chapter ->
                    text(chapter.ref, 2048)
                    text(chapter.name, 300)
                    optionalText(chapter.scanlator, 300)
                    require(chapter.number == null || chapter.number.isFinite())
                }
            }
            is Pages -> {
                require(result.pages.size <= 300)
                result.pages.forEach { text(it, 2048) }
            }
        }
        return result
    }

    private fun manga(value: Manga) {
        text(value.ref, 2048)
        text(value.title, 300)
        optionalText(value.coverRef, 2048)
        optionalText(value.description, 12000, multiline = true)
        optionalText(value.author, 300)
        optionalText(value.artist, 300)
    }

    private fun optionalText(value: String?, limit: Int, multiline: Boolean = false) {
        if (value != null) text(value, limit, multiline)
    }

    private fun text(value: String, limit: Int, multiline: Boolean = false) {
        require(value.isNotBlank() && value.length <= limit && value.none { it.isISOControl() && !(multiline && it == '\n') }) {
            "Invalid extension response text"
        }
    }

    enum class Kind { SOURCES, MANGA_PAGE, DETAILS, CHAPTERS, PAGES }

    @Serializable
    sealed interface Result {
        val version: Int
        val kind: Kind
    }

    @Serializable
    @SerialName("sources")
    data class Sources(override val version: Int, val sources: List<Source>) : Result {
        override val kind get() = Kind.SOURCES
    }

    @Serializable
    @SerialName("manga_page")
    data class MangaPage(override val version: Int, val manga: List<Manga>, val hasNextPage: Boolean) : Result {
        override val kind get() = Kind.MANGA_PAGE
    }

    @Serializable
    @SerialName("details")
    data class Details(override val version: Int, val manga: Manga) : Result {
        override val kind get() = Kind.DETAILS
    }

    @Serializable
    @SerialName("chapters")
    data class Chapters(override val version: Int, val chapters: List<Chapter>) : Result {
        override val kind get() = Kind.CHAPTERS
    }

    @Serializable
    @SerialName("pages")
    data class Pages(override val version: Int, val pages: List<String>) : Result {
        override val kind get() = Kind.PAGES
    }

    @Serializable
    data class Source(val id: Long, val name: String, val lang: String, val supportsLatest: Boolean)

    @Serializable
    data class Manga(
        val ref: String,
        val title: String,
        val coverRef: String? = null,
        val description: String? = null,
        val author: String? = null,
        val artist: String? = null,
    )

    @Serializable
    data class Chapter(val ref: String, val name: String, val number: Double? = null, val scanlator: String? = null)
}
// KMK <--
