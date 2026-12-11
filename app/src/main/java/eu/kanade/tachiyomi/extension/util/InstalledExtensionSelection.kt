package eu.kanade.tachiyomi.extension.util

// KMK -->
/** Resolve each private APK once while retaining shared-first ordering and duplicate behavior. */
internal fun <T> selectInstalledExtensions(
    shared: Sequence<T>,
    private: Sequence<T>,
    packageName: (T) -> String,
    select: (T, T?) -> T?,
): List<T> {
    val privatePackages = private.toList()
    val privateByName = privatePackages.groupBy(packageName)
    return (shared + privatePackages.asSequence())
        .distinctBy(packageName)
        .mapNotNull { candidate ->
            select(candidate, privateByName[packageName(candidate)]?.singleOrNull())
        }
        .toList()
}
// KMK <--
