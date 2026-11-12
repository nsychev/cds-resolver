package org.icpclive.resolver

internal fun withMediaUnder(
    basePath: String,
    css: String,
): String {
    if (basePath.isEmpty()) return css
    return css.replace(MEDIA_URL) { "${it.groupValues[1]}$basePath/media/" }
}

/** `url(`, an optional quote, and the start of the path — the whole of what has to move. */
private val MEDIA_URL = Regex("""(url\(\s*["']?)/media/""", RegexOption.IGNORE_CASE)
