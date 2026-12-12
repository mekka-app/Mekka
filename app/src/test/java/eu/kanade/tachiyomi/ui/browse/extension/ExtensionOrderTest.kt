package eu.kanade.tachiyomi.ui.browse.extension

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ExtensionOrderTest {
    @Test
    fun `saved packages come first and new packages are appended`() {
        orderedExtensionPackages(listOf("b", "missing", "b", "a"), listOf("a", "b", "c")) shouldBe
            listOf("b", "a", "c")
    }

    @Test
    fun `moving packages keeps every item and ignores invalid indices`() {
        val original = listOf("a", "b", "c")
        moveExtensionPackage(original, 2, 0) shouldBe listOf("c", "a", "b")
        moveExtensionPackage(original, 0, 3) shouldBe original
    }
}
