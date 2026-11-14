package org.icpclive.resolver.visual

import kotlinx.serialization.Serializable
import org.icpclive.cds.util.ListOrSingleElementSerializer

@Serializable
data class VisualConfig(
    /** CSS font stack. See [css] for how to ship a font with the contest. */
    val fontFamily: String = "'Helvetica Neue', Helvetica, Arial, sans-serif",
    /**
     * Extra CSS for the standings. This is where an `@font-face` goes: drop the file in the media
     * directory, which is served at `/media`, and point at it from here.
     *
     * It is one string or a list of lines, because CSS on a single JSON line is miserable to read.
     * It styles the standings only — an award screen is a document of its own, so a template that
     * wants the same font declares it itself.
     */
    @Serializable(with = ListOrSingleElementSerializer::class)
    val css: List<String> = emptyList(),
    /** Multiplier on top of the automatically computed font size. */
    val fontScale: Double = 1.0,
    /** Minimum number of standings rows on the screen. Fewer rows means bigger text. */
    val rows: Int = 9,
    /** How many teams are shown above the team being resolved. */
    val cursorRow: Int = 3,
    /** Size of the problem letters line, relative to the computed font size. */
    val headerScale: Double = 0.72,
    /** Size of the team name, relative to the computed font size. */
    val teamNameScale: Double = 0.95,
    /** Size of the rank, cells, total and penalty, relative to the computed font size. */
    val resultsScale: Double = 0.85,
    /** Weight of the team name, as a CSS font weight. */
    val teamNameWeight: Int = 700,
    /**
     * Weight of everything that is about the problems: the letters in the header, the `+2` / `-3`
     * / `?2` marks, the rank and the solved count. The penalty stays lighter, it is the one number
     * meant to recede.
     */
    val problemsWeight: Int = 700,
    val background: String = "#05070d",
    /**
     * Background behind the award screen, which only shows when the template does not have the
     * same proportions as the screen.
     */
    val awardBackground: String? = null,
    val text: String = "#ffffff",
    val mutedText: String = "#8794ad",
    /** The rule under the problem letters. */
    val line: String = "#1c2437",
    /**
     * Row backgrounds. Four colors are
     * `[even score / even row, even score / odd row, odd score / even row, odd score / odd row]`,
     * so teams on the same score read as one block; two colors alternate by score only, one is
     * a flat background.
     */
    val rowStripes: List<String> = listOf("#090d16", "#141b2b", "#07151e", "#112530"),
    /** Background of the team currently being resolved. */
    val currentRow: String = "#33275c",
    /**
     * Background of a team that has been called out as going on to the next stage, which is what
     * the `qualified` award means. The team being announced right now wears [currentRow] instead,
     * the same as during the resolving.
     */
    val qualifiedRow: String = "#0f4a2a",
    val cells: CellColors = CellColors(),
    /** Accent down the left edge of a medalist in the final standings, by award id. */
    val medals: Map<String, String> =
        mapOf(
            "gold" to "#f2c74c",
            "silver" to "#c8cdd4",
            "bronze" to "#cd8c4a",
        ),
    /**
     * SVG template of the award screen, relative to the config directory.
     * `--award-template` wins over this.
     */
    val awardTemplate: String? = null,
) {
    /**
     * Text on top of a colored cell is picked automatically from the cell color, so one color per
     * state is all a config needs.
     */
    @Serializable
    data class CellColors(
        val solved: String = "#1f8f4d",
        val firstToSolve: String = "#0fae7a",
        val rejected: String = "#7d2a2a",
        val pending: String = "#d98018",
        val notAttempted: String = "rgba(255, 255, 255, 0.06)",
    )

    /** Problems the app can state plainly, rather than leaving a screen looking broken. */
    fun validate(): List<String> =
        buildList {
            if (rowStripes.size !in setOf(1, 2, 4)) {
                add("rowStripes needs 1, 2 or 4 colors, got ${rowStripes.size}")
            }
            if (rowStripes.any { it.isBlank() }) add("rowStripes has an empty color")
            if (fontScale !in 0.2..5.0) add("fontScale should be between 0.2 and 5.0")
            if (rows !in 3..60) add("rows should be between 3 and 60")
            if (cursorRow < 0) add("cursorRow cannot be negative")
            for ((name, value) in listOf("headerScale" to headerScale, "teamNameScale" to teamNameScale, "resultsScale" to resultsScale)) {
                if (value !in 0.1..3.0) add("$name should be between 0.1 and 3.0")
            }
        }
}

/** What the browser receives: the resolved config plus whatever was wrong with the file. */
@Serializable
data class VisualConfigState(
    val config: VisualConfig,
    /** Shown to the host so a broken config is noticed before the ceremony, not during it. */
    val error: String? = null,
)
