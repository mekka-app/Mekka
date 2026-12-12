package eu.kanade.tachiyomi.ui.browse.extension

// KMK -->
/** Keeps saved positions for missing extensions and appends newly discovered packages. */
internal fun orderedExtensionPackages(saved: List<String>, available: List<String>): List<String> {
    val visible = available.toSet()
    return (saved.filter { it in visible } + available).distinct()
}

internal fun moveExtensionPackage(order: List<String>, from: Int, to: Int): List<String> {
    if (from !in order.indices || to !in order.indices || from == to) return order
    return order.toMutableList().apply { add(to, removeAt(from)) }
}
// KMK <--
