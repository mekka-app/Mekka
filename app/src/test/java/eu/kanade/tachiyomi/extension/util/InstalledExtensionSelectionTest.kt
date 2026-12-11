package eu.kanade.tachiyomi.extension.util

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InstalledExtensionSelectionTest {
    private data class Package(val name: String, val version: Int, val shared: Boolean)

    @Test
    fun `private packages are read once and highest version wins with shared preferred on ties`() {
        val shared = listOf(Package("a", 1, true), Package("b", 2, true), Package("c", 2, true))
        val private = listOf(Package("a", 2, false), Package("b", 2, false), Package("d", 1, false))
        var reads = 0
        val selected = selectInstalledExtensions(
            shared = shared.asSequence(),
            private = private.asSequence().onEach { reads++ },
            packageName = { it.name },
            select = { first, other -> if (other != null && other.version > first.version) other else first },
        )
        reads shouldBe private.size
        selected shouldBe listOf(private[0], shared[1], shared[2], private[2])
    }

    @Test
    fun `duplicate private package names keep the original single-or-null behavior`() {
        val shared = Package("a", 1, true)
        val private = listOf(Package("a", 2, false), Package("a", 3, false), Package("b", 1, false), Package("b", 2, false))
        val selected = selectInstalledExtensions(
            shared = sequenceOf(shared),
            private = private.asSequence(),
            packageName = { it.name },
            select = { first, other -> if (other != null && other.version > first.version) other else first },
        )
        selected shouldBe listOf(shared, private[2])
    }
}
