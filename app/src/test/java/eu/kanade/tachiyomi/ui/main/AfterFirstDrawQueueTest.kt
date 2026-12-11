package eu.kanade.tachiyomi.ui.main

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AfterFirstDrawQueueTest {
    @Test
    fun `queued tasks run once after first draw in order`() {
        val queue = AfterFirstDrawQueue()
        val calls = mutableListOf<Int>()
        queue.enqueue { calls += 1 }
        queue.enqueue { calls += 2 }
        calls shouldBe emptyList()

        queue.onFirstDraw()
        queue.onFirstDraw()
        calls shouldBe listOf(1, 2)

        queue.enqueue { calls += 3 }
        calls shouldBe listOf(1, 2, 3)
    }

    @Test
    fun `a task added during draining is not lost`() {
        val queue = AfterFirstDrawQueue()
        val calls = mutableListOf<Int>()
        queue.enqueue {
            calls += 1
            queue.enqueue { calls += 2 }
        }
        queue.onFirstDraw()
        calls shouldBe listOf(1, 2)
    }
}
