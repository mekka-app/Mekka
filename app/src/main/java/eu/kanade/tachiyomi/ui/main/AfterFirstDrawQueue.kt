package eu.kanade.tachiyomi.ui.main

// KMK -->
/** Main-thread queue for startup work that should not run before the first frame. */
internal class AfterFirstDrawQueue {
    private var drawn = false
    private val tasks = ArrayDeque<() -> Unit>()

    fun enqueue(task: () -> Unit) {
        if (drawn) {
            task()
        } else {
            tasks.addLast(task)
        }
    }

    fun onFirstDraw() {
        if (drawn) return
        drawn = true
        while (tasks.isNotEmpty()) tasks.removeFirst().invoke()
    }
}
// KMK <--
