package org.icpclive.resolver.plan

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A problem column of the scoreboard. */
@Serializable
data class ProblemDto(
    val id: String,
    val letter: String,
    val name: String,
    val color: String?,
)

@Serializable
data class TeamDto(
    val id: String,
    val displayName: String,
    val fullName: String,
    val organization: String?,
    /** Ids of the awards shown on this team's diploma, in award declaration order. */
    val awards: List<String>,
    /**
     * True when the team goes on to the next stage of the competition. Such a team is called out
     * after the last diploma instead of being given one, which is why the award that says so is
     * not in [awards]. See `QUALIFIED_AWARD`.
     */
    val qualified: Boolean = false,
)

@Serializable
data class AwardDto(
    val id: String,
    val citation: String,
)

/** Result of a single team on a single problem. */
@Serializable
data class CellDto(
    /** Number of attempts before the accepted one (or in total, when unsolved). */
    val attempts: Int,
    /** Number of attempts hidden behind the freeze. */
    val pending: Int,
    val solved: Boolean,
    val firstToSolve: Boolean,
)

@Serializable
data class RowDto(
    val solved: Int,
    val penalty: Long,
    val cells: List<CellDto>,
)

/**
 * One atomic action of the resolving process.
 *
 * The client keeps the current standings and applies steps one by one, so every step describes
 * a minimal difference. Going backwards is done by replaying the plan from the start.
 */
@Serializable
sealed class StepDto {
    /** Leave the frozen standings view and put the cursor on the last place. */
    @Serializable
    @SerialName("start")
    data class Start(
        val cursor: Int,
    ) : StepDto()

    /**
     * Arm the next frozen cell of the team under the cursor: it starts blinking, but its result
     * is not shown yet. Resolving a cell always takes two presses, so the presenter can hold the
     * room on a cell for as long as they like before committing to it.
     */
    @Serializable
    @SerialName("focus")
    data class Focus(
        val team: String,
        val problem: Int,
    ) : StepDto()

    /** Reveal the armed cell. */
    @Serializable
    @SerialName("reveal")
    data class Reveal(
        val team: String,
        /** Index of the problem column being revealed. */
        val problem: Int,
        val accepted: Boolean,
        /** The team's row after the reveal. */
        val row: RowDto,
        /** Position of the team in the standings before the reveal. */
        val from: Int,
        /** Position of the team in the standings after the reveal. */
        val to: Int,
        /**
         * Ranks that change after moving the team from [from] to [to], as position -> rank.
         * Positions outside of `[to, from]` are never affected.
         */
        val rankPatch: Map<Int, Int> = emptyMap(),
        /** Set only if moving the team from [from] to [to] does not reproduce the new order. */
        val order: List<String>? = null,
        /** Set together with [order]. */
        val ranks: List<Int>? = null,
    ) : StepDto()

    /**
     * Show the award screen for the team under the cursor.
     *
     * A team that wins several things at once — a medal, the championship and a place — gets one
     * certificate naming all of them, not a screen each.
     */
    @Serializable
    @SerialName("award")
    data class Award(
        val team: String,
        val awards: List<String>,
    ) : StepDto()

    /** The team under the cursor is fully resolved, move the cursor one place up. */
    @Serializable
    @SerialName("cursorUp")
    data class CursorUp(
        val cursor: Int,
    ) : StepDto()

    /**
     * Call out the next team that qualified for the next stage of the competition.
     *
     * These steps come after the last diploma, over the final standings, and walk *down*: the
     * team under the cursor is the one being announced, and every team above it that has already
     * been called out stays highlighted.
     */
    @Serializable
    @SerialName("announce")
    data class Announce(
        /**
         * Position of the team being announced in the final standings, or -1 on the last step of
         * the ceremony, where nobody is singled out any more and every team that qualified is
         * highlighted.
         */
        val cursor: Int,
    ) : StepDto()

    /** Everything is resolved, show the final standings from the top. */
    @Serializable
    @SerialName("finish")
    data object Finish : StepDto()
}

@Serializable
data class ContestDto(
    val name: String,
    val freezeTimeMinutes: Int,
    val problems: List<ProblemDto>,
    val teams: List<TeamDto>,
    val awards: List<AwardDto>,
)

/**
 * The starting point of the resolving process.
 *
 * Steps are *not* part of it: a client only ever receives the steps that have already happened,
 * so the standings it has in memory never run ahead of what is on the screen.
 */
@Serializable
data class PlanDto(
    val contest: ContestDto,
    /** Standings as of the freeze, in the order they are first shown. */
    val order: List<String>,
    val ranks: List<Int>,
    val rows: Map<String, RowDto>,
    val totalSteps: Int,
)
