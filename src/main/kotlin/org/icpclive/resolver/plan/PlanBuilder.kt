package org.icpclive.resolver.plan

import org.icpclive.cds.api.Award
import org.icpclive.cds.api.ContestInfo
import org.icpclive.cds.api.ContestResultType
import org.icpclive.cds.api.ICPCProblemResult
import org.icpclive.cds.api.InefficientContestInfoApi
import org.icpclive.cds.api.OptimismLevel
import org.icpclive.cds.api.ProblemId
import org.icpclive.cds.api.RunInfo
import org.icpclive.cds.api.RunResult
import org.icpclive.cds.api.ScoreboardRow
import org.icpclive.cds.api.TeamId
import org.icpclive.cds.api.toGroupId
import org.icpclive.cds.scoreboard.Ranking
import org.icpclive.cds.scoreboard.getScoreboardCalculator
import org.icpclive.cds.util.getLogger
import kotlin.time.Duration

/**
 * The award that says a team goes on to the next stage of the competition. The id is the one
 * ICPC Live configs have always used for it, so a contest that already declares it needs no
 * change here.
 *
 * It is not a diploma: it is never printed on an award screen, and a team that won nothing else
 * is not shown one at all. Instead every team that has it is called out from the top down once
 * the standings are final — see [StepDto.Announce].
 */
const val QUALIFIED_AWARD = "qualified"

/** What goes on a team's diploma: everything it won, except the award that is only announced. */
private fun diplomaAwards(won: List<String>): List<String> = won.filter { it != QUALIFIED_AWARD }

class ResolverPlan(
    /** The frozen standings every client starts from. */
    val board: PlanDto,
    val steps: List<StepDto>,
    /**
     * Number of problems solved by the team under the cursor, for every reachable position
     * (`0..steps.size`). Used to fast-forward over a whole group of teams with the same result.
     */
    private val cursorSolved: IntArray,
    /**
     * Steps a fast forward has to stop before: a diploma, and every team called out at the end of
     * the ceremony.
     */
    private val stepIsStop: BooleanArray,
) {
    val lastIndex: Int get() = steps.size

    /**
     * The position where the standings are final and nothing has been announced yet, which is
     * where `end` lands: jumping to the end of the resolving must not skip over the teams that go
     * on to the next stage.
     */
    val finalIndex: Int =
        steps.indexOfFirst { it is StepDto.Finish }.let { if (it < 0) steps.size else it + 1 }

    fun clamp(index: Int): Int = index.coerceIn(0, lastIndex)

    /**
     * Where `shift + right` lands: the next step that is not just arming a cell, so one press
     * always opens one problem.
     */
    fun nextReveal(from: Int): Int {
        var i = clamp(from + 1)
        while (i < lastIndex && steps[i - 1] is StepDto.Focus) i++
        return i
    }

    /** One step forward. */
    fun next(from: Int): Int = clamp(from + 1)

    /** A valid position for back button. */
    private fun isRestingPlace(index: Int): Boolean =
        index <= 0 ||
            when (steps[index - 1]) {
                is StepDto.Focus, is StepDto.Award -> false
                else -> true
            }

    /** One step back, past anything that is not worth stopping at. */
    fun prev(from: Int): Int {
        var i = clamp(from) - 1
        while (i > 0 && !isRestingPlace(i)) i--
        return i.coerceAtLeast(0)
    }

    /**
     * Forward until the team under the cursor has more problems solved than it has now,
     * stopping before an award screen.
     */
    fun nextGroup(from: Int): Int {
        if (from >= lastIndex) return lastIndex
        val startSolved = cursorSolved[from]
        var i = from + 1
        while (i < lastIndex) {
            if (stepIsStop[i]) break
            if (cursorSolved[i] > startSolved) break
            i++
        }
        return i
    }

    /** Back until the team under the cursor has fewer problems solved than it has now. */
    fun prevGroup(from: Int): Int {
        if (from <= 0) return 0
        val startSolved = cursorSolved[from]
        var i = from - 1
        while (i > 0) {
            // The teams that qualified are announced one at a time, backwards as well as forwards.
            if (steps[i] is StepDto.Announce) break
            if (cursorSolved[i] < startSolved) break
            i--
        }
        while (i > 0 && !isRestingPlace(i)) i--
        return i
    }
}

/** The plan plus the final standings, which the award screen needs. */
class BuildResult(
    val plan: ResolverPlan,
    /** The contest info the plan was built from, with teams outside the resolved group hidden. */
    val info: ContestInfo,
    val finalRanking: Ranking,
    val finalRows: Map<TeamId, ScoreboardRow>,
    val awards: Map<String, Award>,
) {
    val finalRanks: Map<TeamId, Int> =
        finalRanking.order.withIndex().associate { (index, id) -> id to finalRanking.ranks[index] }
}

object PlanBuilder {
    private val logger by getLogger()

    /**
     * Moves [from] to [to] keeping the relative order of the rest, the same way the frontend does
     * when a team jumps up the standings.
     */
    fun <T> moved(
        list: List<T>,
        from: Int,
        to: Int,
    ): List<T> {
        if (from == to) return list
        val result = list.toMutableList()
        result.add(to, result.removeAt(from))
        return result
    }

    @OptIn(InefficientContestInfoApi::class)
    fun build(
        info: ContestInfo,
        runs: List<RunInfo>,
        group: String? = null,
    ): BuildResult {
        require(info.resultType == ContestResultType.ICPC) {
            "Resolving is only supported for ICPC-style contests, got ${info.resultType}"
        }

        val effectiveInfo = info.limitedToGroup(group)
        val freezeTime = effectiveInfo.freezeTime
        requireNotNull(freezeTime) {
            "This contest does not say when its scoreboard was frozen, so there is nothing to resolve. " +
                "Set it in advanced.json: { \"type\": \"overrideContestSettings\", \"freezeTimeSeconds\": 10800 }"
        }
        require(freezeTime < effectiveInfo.contestLength) {
            "The freeze time ($freezeTime) is not inside the contest (${effectiveInfo.contestLength})"
        }
        val problems = effectiveInfo.scoreboardProblems
        val calculator = getScoreboardCalculator(effectiveInfo, OptimismLevel.NORMAL)

        val unjudged = runs.count { it.result is RunResult.InProgress }
        if (unjudged > 0) {
            logger.warning {
                "$unjudged submission(s) are still not judged and will be ignored. " +
                    "The final standings may differ from the official ones."
            }
        }

        val judged = runs.filter { it.result !is RunResult.InProgress }
        val nothingToReveal = cellsWithNothingToReveal(judged, freezeTime)
        val runsByTeam =
            judged
                .sortedWith(compareBy({ it.time }, { it.id.value }))
                .groupBy { it.teamId }

        // A cell stays hidden until it is revealed by the host.
        val revealed = mutableMapOf<TeamId, MutableSet<ProblemId>>()

        fun visibleRuns(team: TeamId): List<RunInfo> {
            val hidden = revealed[team]
            return runsByTeam[team].orEmpty().map { run ->
                // Strictly greater, which is what removeFrozenSubmissionsResults in the cds
                // library does: a run submitted at the very instant of the freeze is still shown.
                if (run.time > freezeTime &&
                    (team to run.problemId) !in nothingToReveal &&
                    hidden?.contains(run.problemId) != true
                ) {
                    run.copy(result = RunResult.InProgress(0.0))
                } else {
                    run
                }
            }
        }

        fun rowOf(team: TeamId): ScoreboardRow = calculator.getScoreboardRow(effectiveInfo, visibleRuns(team))

        // Final standings: the same computation with nothing hidden.
        val finalRows =
            effectiveInfo.teamList.associate {
                it.id to calculator.getScoreboardRow(effectiveInfo, runsByTeam[it.id].orEmpty())
            }
        val finalRanking = calculator.getRanking(effectiveInfo, finalRows)
        val awardsByTeam =
            buildMap<TeamId, MutableList<String>> {
                for (award in finalRanking.awards) {
                    for (team in award.teams) {
                        getOrPut(team) { mutableListOf() }.add(award.id)
                    }
                }
            }

        val rows = effectiveInfo.teamList.associateTo(mutableMapOf()) { it.id to rowOf(it.id) }
        var ranking = calculator.getRanking(effectiveInfo, rows)

        val steps = mutableListOf<StepDto>()
        val cursorSolvedList = mutableListOf<Int>()

        var cursor = ranking.order.size - 1

        fun solvedAtCursor(): Int =
            ranking.order.getOrNull(cursor)
                ?.let { (rows[it]?.totalScore ?: 0.0).toInt() }
                ?: Int.MAX_VALUE

        /** Keeps [cursorSolvedList] indexed by position, that is, by the number of steps applied. */
        fun addStep(step: StepDto) {
            steps.add(step)
            cursorSolvedList.add(solvedAtCursor())
        }

        // Position 0: the frozen standings, shown from the top, no cursor yet.
        cursorSolvedList.add(solvedAtCursor())
        addStep(StepDto.Start(cursor))

        val frozenOrder = ranking.order
        val frozenRanks = ranking.ranks
        val frozenRows = ranking.order.associate { it.value to rows.getValue(it).toDto(problems.size) }

        var guard = 0
        val guardLimit = 10 * (runs.size + effectiveInfo.teamList.size + 10)

        while (cursor >= 0) {
            require(guard++ < guardLimit) { "Resolving does not terminate, this is a bug" }
            val team = ranking.order[cursor]
            val row = rows.getValue(team)
            val pendingColumn = row.problemResults.indexOfFirst { (it as ICPCProblemResult).pendingAttempts > 0 }

            if (pendingColumn >= 0) {
                val problemId = problems[pendingColumn].id
                addStep(StepDto.Focus(team.value, pendingColumn))
                revealed.getOrPut(team) { mutableSetOf() }.add(problemId)
                val newRow = rowOf(team)
                rows[team] = newRow
                val newRanking = calculator.getRanking(effectiveInfo, rows)
                val from = cursor
                val to = newRanking.order.indexOf(team)
                require(to >= 0) { "Team ${team.value} disappeared from the standings after a reveal" }

                val movedOrder = moved(ranking.order, from, to)
                val movedRanks = moved(ranking.ranks, from, to)
                val consistent = movedOrder == newRanking.order
                if (!consistent) {
                    logger.warning { "Unexpected standings reshuffle after revealing ${team.value}, sending the full order" }
                }

                val step =
                    StepDto.Reveal(
                        team = team.value,
                        problem = pendingColumn,
                        accepted = newRow.totalScore > row.totalScore,
                        row = newRow.toDto(problems.size),
                        from = from,
                        to = to,
                        rankPatch = if (consistent) rankPatch(movedRanks, newRanking.ranks) else emptyMap(),
                        order = if (consistent) null else newRanking.order.map { it.value },
                        ranks = if (consistent) null else newRanking.ranks,
                    )
                // The standings have to be up to date before the step is recorded, otherwise the
                // position it is recorded at would describe the team that just moved away.
                ranking = newRanking
                addStep(step)
            } else {
                val won = diplomaAwards(awardsByTeam[team].orEmpty())
                if (won.isNotEmpty()) {
                    addStep(StepDto.Award(team.value, won))
                }
                cursor--
                addStep(StepDto.CursorUp(cursor))
            }
        }

        addStep(StepDto.Finish)

        // The teams that qualified for the next stage, called out from the top down over the
        // final standings. The team in first place, if it is one of them, has just been resolved
        // with the whole room watching, so the first press moves on to the one below it instead
        // of lighting it up again.
        val qualified =
            finalRanking.order.indices.filter { QUALIFIED_AWARD in awardsByTeam[finalRanking.order[it]].orEmpty() }
        if (qualified.isNotEmpty()) {
            for (position in qualified) {
                if (position > 0) addStep(StepDto.Announce(position))
            }
            // The last step of all: nobody is singled out, every team that qualified stays lit.
            addStep(StepDto.Announce(-1))
        }

        check(cursorSolvedList.size == steps.size + 1) {
            "every position must know the result of the team under the cursor"
        }

        val board =
            PlanDto(
                contest =
                    ContestDto(
                        name = effectiveInfo.name,
                        freezeTimeMinutes = freezeTime.inWholeMinutes.toInt(),
                        problems = problems.map { ProblemDto(it.id.value, it.displayName, it.fullName, it.color?.value) },
                        teams =
                            frozenOrder.map { id ->
                                val team = effectiveInfo.teams.getValue(id)
                                TeamDto(
                                    id = id.value,
                                    displayName = team.displayName,
                                    fullName = team.fullName,
                                    organization = effectiveInfo.organizations[team.organizationId]?.displayName,
                                    awards = diplomaAwards(awardsByTeam[id].orEmpty()),
                                    qualified = QUALIFIED_AWARD in awardsByTeam[id].orEmpty(),
                                )
                            },
                        awards = finalRanking.awards.map { AwardDto(it.id, it.citation) },
                    ),
                order = frozenOrder.map { it.value },
                ranks = frozenRanks,
                rows = frozenRows,
                totalSteps = steps.size,
            )

        if (steps.none { it is StepDto.Reveal }) {
            logger.warning {
                "Nothing is hidden behind the freeze at $freezeTime. Either the contest system does not " +
                    "report the results of the frozen submissions to this account, or the freeze time is wrong."
            }
        }

        logger.info {
            "Built a resolving plan: ${frozenOrder.size} teams, ${problems.size} problems, " +
                "${steps.count { it is StepDto.Reveal }} cells to reveal, " +
                "${steps.count { it is StepDto.Award }} awards, ${steps.size} steps in total"
        }

        if (qualified.isNotEmpty()) {
            logger.info {
                "${qualified.size} team(s) have the `$QUALIFIED_AWARD` award and are called out " +
                    "after the last diploma instead of being given one"
            }
        }

        return BuildResult(
            plan =
                ResolverPlan(
                    board = board,
                    steps = steps,
                    cursorSolved = cursorSolvedList.toIntArray(),
                    stepIsStop = BooleanArray(steps.size) { steps[it] is StepDto.Award || steps[it] is StepDto.Announce },
                ),
            info = effectiveInfo,
            finalRanking = finalRanking,
            finalRows = finalRows,
            awards = finalRanking.awards.associateBy { it.id },
        )
    }

    private fun rankPatch(
        before: List<Int>,
        after: List<Int>,
    ): Map<Int, Int> = after.indices.filter { before.getOrNull(it) != after[it] }.associateWith { after[it] }
}

/**
 * A submission the scoreboard does not count: a compilation error or an ignored run, which costs
 * nothing and solves nothing, or anything sent once the problem was already solved.
 *
 * These are the verdicts `ICPCScoreboardCalculator` steps over — it counts only the runs before
 * the first accepted one, and among those only the ones whose verdict adds penalty.
 */
internal fun RunInfo.changesNothingOnTheScoreboard(): Boolean {
    val icpc = result as? RunResult.ICPC ?: return false
    if (icpc.isAfterFirstOk) return true
    return !icpc.verdict.isAccepted && !icpc.verdict.isAddingPenalty
}

/**
 * Cells whose frozen submissions all count for nothing, and which would therefore open into
 * exactly what they already show.
 *
 * Such a cell is not frozen at all. Left as a `?`, it promises the room a result that never
 * arrives — a lone compilation error behind the freeze turns into an empty cell, which reads as
 * the resolver losing a result. Every other cell is frozen exactly as the cds library freezes it,
 * including ones where only some of the submissions end up counting.
 */
internal fun cellsWithNothingToReveal(
    runs: List<RunInfo>,
    freezeTime: Duration,
): Set<Pair<TeamId, ProblemId>> =
    runs
        .filter { it.time > freezeTime }
        .groupBy { it.teamId to it.problemId }
        .filterValues { cell -> cell.all { it.changesNothingOnTheScoreboard() } }
        .keys

@OptIn(InefficientContestInfoApi::class)
internal fun ContestInfo.limitedToGroup(group: String?): ContestInfo {
    if (group == null) return this
    val groupId = group.toGroupId()
    require(groups.containsKey(groupId)) { "There is no group `$group` in the contest" }
    return copy(teamList = teamList.map { if (groupId in it.groups) it else it.copy(isHidden = true) })
}

internal fun ScoreboardRow.toDto(problemCount: Int): RowDto =
    RowDto(
        solved = totalScore.toInt(),
        penalty = penalty.inWholeMinutes,
        cells =
            List(problemCount) { index ->
                val cell = problemResults[index] as ICPCProblemResult
                CellDto(
                    attempts = cell.wrongAttempts,
                    pending = cell.pendingAttempts,
                    solved = cell.isSolved,
                    firstToSolve = cell.isFirstToSolve,
                )
            },
    )
