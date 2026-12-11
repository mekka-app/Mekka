package eu.kanade.tachiyomi.ui.main

// KMK -->
// Give a ready screen a brief transition, but show its loading state rather than a long splash.
internal fun shouldKeepSplash(elapsedMillis: Long, ready: Boolean): Boolean =
    elapsedMillis < SPLASH_MIN_DURATION || (!ready && elapsedMillis < SPLASH_MAX_DURATION)

private const val SPLASH_MIN_DURATION = 150L
private const val SPLASH_MAX_DURATION = 1500L
// KMK <--
