package app.mekuri.extension.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// KMK -->
/**
 * Experimental data-only requests, encoded by the host rather than assembled from untrusted text.
 * Source IDs and references must still be associated with the correct installed package by the
 * source manager. Filters and media delivery are not implemented, so this is not a complete SDK.
 */
internal object SandboxRequest {
    private const val MAX_TEXT_CHARS = 2048
    private val json = Json {
        classDiscriminator = "type"
        encodeDefaults = true
    }

    fun encode(request: Request): Encoded {
        when (request) {
            is Sources -> Unit
            is Popular -> page(request.sourceId, request.page)
            is Latest -> page(request.sourceId, request.page)
            is Search -> {
                page(request.sourceId, request.page)
                text(request.query, allowEmpty = true)
            }
            is Details -> reference(request.sourceId, request.ref)
            is Chapters -> reference(request.sourceId, request.ref)
            is Pages -> reference(request.sourceId, request.ref)
        }
        val payload = json.encodeToString<Request>(request)
        require(payload.length <= MAX_REQUEST_CHARS) { "Extension request too large" }
        return Encoded(payload, request.responseKind)
    }

    private fun page(sourceId: Long, page: Int) {
        require(sourceId != 0L && page > 0) { "Invalid source or page" }
    }

    private fun reference(sourceId: Long, ref: String) {
        require(sourceId != 0L) { "Invalid source" }
        text(ref)
    }

    private fun text(value: String, allowEmpty: Boolean = false) {
        require(value.length <= MAX_TEXT_CHARS && (allowEmpty || value.isNotBlank()) && value.none(Char::isISOControl)) {
            "Invalid request text"
        }
    }

    data class Encoded(val payload: String, val responseKind: SandboxResponse.Kind)

    @Serializable
    sealed interface Request {
        val version: Int
        val responseKind: SandboxResponse.Kind
    }

    @Serializable
    @SerialName("sources")
    data object Sources : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.SOURCES
    }

    @Serializable
    @SerialName("popular")
    data class Popular(val sourceId: Long, val page: Int) : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.MANGA_PAGE
    }

    @Serializable
    @SerialName("latest")
    data class Latest(val sourceId: Long, val page: Int) : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.MANGA_PAGE
    }

    @Serializable
    @SerialName("search")
    data class Search(val sourceId: Long, val page: Int, val query: String) : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.MANGA_PAGE
    }

    @Serializable
    @SerialName("details")
    data class Details(val sourceId: Long, val ref: String) : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.DETAILS
    }

    @Serializable
    @SerialName("chapters")
    data class Chapters(val sourceId: Long, val ref: String) : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.CHAPTERS
    }

    @Serializable
    @SerialName("pages")
    data class Pages(val sourceId: Long, val ref: String) : Request {
        override val version: Int = 1
        override val responseKind get() = SandboxResponse.Kind.PAGES
    }

    private const val MAX_REQUEST_CHARS = 16 * 1024
}
// KMK <--
