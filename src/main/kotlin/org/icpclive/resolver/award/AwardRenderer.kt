package org.icpclive.resolver.award

import io.ktor.util.escapeHTML
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.icpclive.cds.api.MediaType
import org.icpclive.cds.api.PersonInfo
import org.icpclive.cds.tunning.TemplateSubstitutor
import org.icpclive.cds.tunning.buildTemplateSubstitutor
import org.icpclive.cds.util.getLogger
import org.icpclive.resolver.TeamResult
import org.icpclive.resolver.visual.VisualConfigLoader
import org.icpclive.resolver.withMediaUnder
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.encoding.Base64
import kotlin.io.path.Path
import kotlin.io.path.extension
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.io.path.readText

/**
 * Fills an SVG template with the data of the team that is receiving an award.
 *
 * `{some.key}` is replaced with the value and XML-escaped, `{!some.key}` is replaced as is.
 * Unknown keys are left untouched.
 *
 * Available keys, in addition to everything ICPC Live exposes for a team and an organization:
 *
 *  * `{award.citation}` — what the team won, one per line when it won several at once;
 *    `{award.id}` is the ids the same way, and `{awardCount}` how many there are
 *  * `{awardBackground}` — the colour from the visual config, for the template's own canvas
 *  * `{rank}`, `{solved}`, `{penalty}` — the team's final result
 *  * `{members}` — the team's people, one per line, contestants first, each with its role unless
 *    it is a contestant; `{memberCount}` and `{memberList.0.name}` for finer control. They come
 *    from `persons.json` in the config directory, matched to the team by `teamIds`
 *  * `{contest.name}`
 *  * `{logo}`, `{flag}` — the organization logo and the country flag, ready to be used as an
 *    `<image href>`: a url when the contest system gives one, the file inlined when the contest
 *    data is a local package, and a transparent pixel when there is no image at all
 *  * `{medal}` — `gold`, `silver`, `bronze` or `none`, guessed from the award id
 *  * `{medalColor}` — a color to match `{medal}`
 *  * `{media}` — where the media directory is served, for a template that names a file of its
 *    own: `{media}/logo.png`. An award screen is a document of its own, loaded from under
 *    `/api`, so a plain relative path in it would not point at the media directory, and a plain
 *    absolute one would miss `--base-path`
 */
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
class AwardRenderer(
    /** `--award-template`, which wins over everything else. */
    private val explicitTemplate: Path? = null,
    private val configDirectory: Path? = null,
    private val visual: VisualConfigLoader? = null,
    /** `--base-path`, which every url this renderer writes has to start with. */
    private val basePath: String = "",
) {
    private val inlined = ConcurrentHashMap<String, String>()

    @Volatile
    private var cached: Pair<Path?, Long>? = null

    @Volatile
    private var cachedTemplate: String = ""

    fun revision(): Long {
        val path = templatePath() ?: return 0L
        return runCatching { path.getLastModifiedTime().toMillis() }.getOrDefault(0L)
    }

    private fun template(): String {
        val path = templatePath()
        val stamp = path?.let { runCatching { it.getLastModifiedTime().toMillis() }.getOrDefault(0L) } ?: 0L
        if (cached == (path to stamp)) return cachedTemplate

        val text =
            if (path != null) {
                logger.info { "Using award template $path" }
                runCatching { path.readText() }.getOrElse {
                    logger.error { "Cannot read $path, falling back to the built-in award template" }
                    builtIn()
                }
            } else {
                logger.info { "Using the built-in award template" }
                builtIn()
            }
        cachedTemplate = withMediaUnder(basePath, text)
        cached = path to stamp
        return cachedTemplate
    }

    private fun templatePath(): Path? {
        explicitTemplate?.let { return it }
        val fromConfig = visual?.current?.awardTemplate
        if (fromConfig != null && configDirectory != null) {
            val path = configDirectory.resolve(fromConfig)
            if (path.isRegularFile()) return path
            logger.error { "visual-config.json points at $path, which does not exist" }
        }
        return configDirectory?.resolve("award.svg")?.takeIf { it.isRegularFile() }
    }

    private fun builtIn(): String = AwardRenderer::class.java.getResourceAsStream("/award.svg")!!.use { it.readBytes().decodeToString() }

    fun render(
        result: TeamResult,
        awardIds: List<String>,
    ): String = substitutorFor(result, awardIds).substitute(template()) { it.escapeHTML() }

    /** The same values, put into a template of the caller's choosing and left unescaped. */
    internal fun substitute(
        result: TeamResult,
        awardIds: List<String>,
        template: String,
    ): String = substitutorFor(result, awardIds).substitute(template) { it }

    private fun substitutorFor(
        result: TeamResult,
        awardIds: List<String>,
    ): TemplateSubstitutor {
        val awardId = awardIds.firstOrNull() ?: ""
        val citations = awardIds.map { result.awards[it]?.citation ?: it }
        val award = result.awards[awardId]
        val organization = result.info.organizations[result.team.organizationId]
        val medal = awardIds.map { medalOf(it) }.firstOrNull { it != "none" } ?: "none"

        val substitutor =
            buildTemplateSubstitutor {
                addTeam(result.team)
                if (organization != null) {
                    addOrganization(organization)
                } else {
                    // Contests without organizations would otherwise leave `{org.fullName}`
                    // standing on the screen, which the room reads as a bug.
                    addJson(
                        "org",
                        buildJsonObject {
                            for (field in EMPTY_ORGANIZATION_FIELDS) put(field, "")
                        },
                    )
                }
                addJson(
                    "award",
                    buildJsonObject {
                        put("id", awardIds.joinToString(" "))
                        put("citation", citations.joinToString("\n"))
                    },
                )
                addJson("awardCount", JsonPrimitive(awardIds.size))
                addJson("contest", buildJsonObject { put("name", result.info.name) })
                addJson("media", JsonPrimitive("$basePath/media"))
                addJson("rank", JsonPrimitive(result.rank))
                addJson("solved", JsonPrimitive(result.row.totalScore.toInt()))
                addJson("penalty", JsonPrimitive(result.row.penalty.inWholeMinutes))
                // The template paints its own canvas with this. An svg loaded as a document is given
                // an opaque white canvas by the browser, and the page around it cannot reach that, so
                // a template whose proportions differ from the screen would be letterboxed in white
                // however the page is styled.
                val config = visual?.current
                addJson("awardBackground", JsonPrimitive(config?.awardBackground ?: config?.background ?: "#05070d"))
                addJson("logo", JsonPrimitive(image(organization?.logo?.url())))
                addJson("flag", JsonPrimitive(image(organization?.countryFlag?.url())))
                val members = membersOf(result)
                addJson("members", JsonPrimitive(members.joinToString("\n") { it.second }))
                addJson("memberCount", JsonPrimitive(members.size))
                addJson(
                    "memberList",
                    buildJsonArray {
                        for ((person, label) in members) {
                            addJsonObject {
                                put("name", person.name)
                                put("role", person.role)
                                put("label", label)
                                put("title", person.title ?: "")
                            }
                        }
                    },
                )
                addJson("membersSize", JsonPrimitive(membersFontSize(members.map { it.second })))
                addJson("teamNameSize", JsonPrimitive(fontSizeFor(result.team.fullName, 132, 1610.0, 330.0)))
                addJson("citationSize", JsonPrimitive(citationFontSize(citations)))
                addJson("medal", JsonPrimitive(medal))
                addJson("medalColor", JsonPrimitive(MEDAL_COLORS.getValue(medal)))
            }

        return substitutor
    }

    private fun membersOf(result: TeamResult): List<Pair<PersonInfo, String>> =
        result.info.persons.values
            .filter { result.team.id in it.teamIds }
            .sortedBy { ROLE_ORDER.indexOf(it.role.lowercase()).takeIf { rank -> rank >= 0 } ?: ROLE_ORDER.size }
            .map { person ->
                val role = person.role.lowercase()
                val label =
                    if (role == "contestant" || role.isBlank()) {
                        person.name
                    } else {
                        "${person.name}, ${person.role.replace('_', ' ')}"
                    }
                person to label
            }

    private fun citationFontSize(citations: List<String>): Int {
        if (citations.isEmpty()) return CITATION_SIZE
        val longest = citations.maxOf { it.length }
        val byHeight = (CITATION_BOX_HEIGHT / (citations.size * CITATION_LINE_HEIGHT)).toInt()
        val byWidth = (CITATION_BOX_WIDTH / (longest * 0.5)).toInt()
        return minOf(CITATION_SIZE, byHeight, byWidth).coerceAtLeast(16)
    }

    private fun membersFontSize(labels: List<String>): Int {
        if (labels.isEmpty()) return MEMBERS_SIZE
        val longest = labels.maxOf { it.length }
        val byHeight = (MEMBERS_BOX_HEIGHT / (labels.size * MEMBERS_LINE_HEIGHT)).toInt()
        val byWidth = (MEMBERS_BOX_WIDTH / (longest * 0.5)).toInt()
        return minOf(MEMBERS_SIZE, byHeight, byWidth).coerceAtLeast(16)
    }

    private fun fontSizeFor(
        text: String,
        preferred: Int,
        width: Double,
        height: Double,
    ): Int {
        var size = preferred
        while (size > preferred / 3) {
            // Rough but stable estimate: a glyph of a bold sans-serif font is about 0.55em wide.
            val charsPerLine = (width / (size * 0.55)).toInt().coerceAtLeast(1)
            val lines = wrappedLines(text, charsPerLine)
            if (lines * size * 1.05 <= height) break
            size -= 2
        }
        return size
    }

    private fun wrappedLines(
        text: String,
        charsPerLine: Int,
    ): Int {
        var lines = 1
        var current = 0
        for (word in text.split(' ')) {
            val length = word.length
            when {
                current == 0 -> {
                    current = length
                }

                current + 1 + length <= charsPerLine -> {
                    current += 1 + length
                }

                else -> {
                    lines++
                    current = length
                }
            }
            while (current > charsPerLine) {
                lines++
                current -= charsPerLine
            }
        }
        return lines
    }

    private fun medalOf(awardId: String): String {
        val id = awardId.lowercase()
        if (CHAMPION_WORDS.any { it in id }) return "gold"
        return MEDAL_COLORS.keys.firstOrNull { it != "none" && it in id } ?: "none"
    }

    private fun image(url: String?): String {
        if (url.isNullOrBlank()) return TRANSPARENT_PIXEL
        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("data:")) return url
        // Served by this app, for example from the media directory.
        if (url.startsWith("/media/")) return basePath + url
        return inlined.getOrPut(url) { inline(url) }
    }

    private fun inline(url: String): String {
        val path =
            sequenceOf(Path(url), Path("/" + url.trimStart('/')))
                .firstOrNull { runCatching { it.isRegularFile() }.getOrDefault(false) }
        if (path == null) {
            logger.warning { "Cannot find the image `$url`, leaving it out of the award screen" }
            return TRANSPARENT_PIXEL
        }
        val bytes = runCatching { path.readBytes() }.getOrNull()
        if (bytes == null || bytes.size > MAX_INLINE_IMAGE) {
            logger.warning { "Cannot inline the image `$url` into the award screen" }
            return TRANSPARENT_PIXEL
        }
        val type =
            when (path.extension.lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "svg" -> "image/svg+xml"
                else -> "application/octet-stream"
            }
        return "data:$type;base64," + Base64.encode(bytes)
    }

    private companion object {
        val logger by getLogger()

        /** Used for a missing logo: a broken `href` makes browsers draw a broken image icon. */
        const val TRANSPARENT_PIXEL = "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"

        const val MAX_INLINE_IMAGE = 4 * 1024 * 1024

        val CHAMPION_WORDS = listOf("winner", "champion")

        val ROLE_ORDER = listOf("contestant", "contestant_coach", "coach")

        /** The block a template gives what the team won, and the line spacing it sets. */
        const val CITATION_SIZE = 79
        const val CITATION_BOX_WIDTH = 980.0
        const val CITATION_BOX_HEIGHT = 240.0
        const val CITATION_LINE_HEIGHT = 1.2

        /** The box a template gives the list of people, and the line spacing it sets. */
        const val MEMBERS_SIZE = 53
        const val MEMBERS_BOX_WIDTH = 980.0
        const val MEMBERS_BOX_HEIGHT = 320.0
        const val MEMBERS_LINE_HEIGHT = 1.22

        val EMPTY_ORGANIZATION_FIELDS = listOf("id", "displayName", "fullName", "country", "countrySubdivision")

        val MEDAL_COLORS =
            mapOf(
                "gold" to "#f2c74c",
                "silver" to "#c8cdd4",
                "bronze" to "#cd8c4a",
                "none" to "#4c83c3",
            )
    }
}

private fun List<MediaType>.url(): String? =
    firstNotNullOfOrNull {
        when (it) {
            is MediaType.Image -> it.url
            is MediaType.Object -> it.url
            else -> null
        }
    }
