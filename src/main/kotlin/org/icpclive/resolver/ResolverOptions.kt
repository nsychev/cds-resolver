package org.icpclive.resolver

import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import java.nio.file.Path

const val DEFAULT_PORT = 8002

class ResolverOptions : OptionGroup("Resolver options") {
    val port: Int? by option("-p", "--port")
        .int()
        .help("Port to run web app on. Default: $DEFAULT_PORT.")

    val local: Boolean by option("--local")
        .flag()
        .help(
            "Run in local mode and open the browser. Cannot be combined with --port.",
        )

    val hostPassword: String? by option("--host-password")
        .help("Password for the presenter, allows managing the resolver.")

    val viewPassword: String? by option("--view-password")
        .help("Password for spectators.")

    val visualConfig: Path? by option("--visual-config")
        .path(mustExist = true, canBeFile = true, canBeDir = false)
        .help("Appearance of the screens. Default: `visual-config.json` in the config directory.")

    val awardTemplate: Path? by option("--award-template")
        .path(mustExist = true, canBeFile = true, canBeDir = false)
        .help(
            "SVG template of the award screen. Default: `award.svg` in the config directory, or built-in.",
        )

    val mediaDirectory: Path? by option("--media-directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .help("Directory served as `/media`. Default: `media` in the config directory.")

    val group: String? by option("--group")
        .help("Resolve only teams of this group. Default: every team of the contest.")

    val basePath: String by option("--base-path")
        .convert { normalizeBasePath(it) ?: fail("a base path is a plain url path, like `/resolver`") }
        .default("")
        .help(
            "Serve the app under specified path.",
        )
}

internal fun normalizeBasePath(value: String): String? {
    val trimmed = value.trim().trim('/')
    if (trimmed.isEmpty()) return ""
    val segments = trimmed.split('/')
    if (!segments.all { it.isNotEmpty() && it !in RELATIVE_SEGMENTS && it.all(::isPathCharacter) }) return null
    return "/" + trimmed
}

private val RELATIVE_SEGMENTS = setOf(".", "..")

private fun isPathCharacter(c: Char): Boolean = c.isLetterOrDigit() || c in "-._~"
