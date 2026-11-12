package org.icpclive.resolver.plan

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.icpclive.cds.ContestUpdate
import org.icpclive.cds.InfoUpdate
import org.icpclive.cds.RunUpdate
import org.icpclive.cds.adapters.addComputedData
import org.icpclive.cds.adapters.contestState
import org.icpclive.cds.api.ContestInfo
import org.icpclive.cds.api.OptimismLevel
import org.icpclive.cds.api.RunInfo
import org.icpclive.cds.scoreboard.calculateScoreboard
import org.icpclive.resolver.TestContest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The resolver must not have an opinion of its own about the standings.
 *
 * It computes the frozen board, walks it to the final one, and both ends have to be exactly what
 * the cds library would have produced on its own — otherwise the ceremony would end on a
 * scoreboard that disagrees with the one the contest is judged by. The library is used for the
 * arithmetic, but the resolver decides which runs it sees and when, so this checks the two ends
 * against an independent run of the library over the same data.
 */
class ScoreboardAgreementTest {
    private val contest = TestContest.info()
    private val submissions = TestContest.runs

    private fun cds(runs: List<RunInfo> = submissions): Flow<ContestUpdate> =
        buildList {
            add(InfoUpdate(contest))
            runs.forEach { add(RunUpdate(it)) }
        }.asFlow()

    /** The data the resolver itself consumes: real results, freeze and all. */
    private fun unfrozen(runs: List<RunInfo> = submissions) = cds(runs).addComputedData { submissionResultsAfterFreeze = true }

    private fun collect(flow: Flow<ContestUpdate>): Pair<ContestInfo, List<RunInfo>> =
        runBlocking {
            val state = flow.contestState().last()
            state.infoAfterEvent!! to state.runsAfterEvent.values.toList()
        }

    /** What the cds library says the standings are, ordered and ranked. */
    private fun library(flow: Flow<ContestUpdate>): Triple<List<String>, List<Int>, Map<String, RowDto>> =
        runBlocking {
            val state = flow.calculateScoreboard(OptimismLevel.NORMAL).last()
            val problems = state.state.infoAfterEvent!!.scoreboardProblems.size
            Triple(
                state.rankingAfter.order.map { it.value },
                state.rankingAfter.ranks,
                state.rankingAfter.order.associate { it.value to state.scoreboardRowAfter(it).toDto(problems) },
            )
        }

    private val built by lazy {
        val (info, runs) = collect(unfrozen())
        PlanBuilder.build(info, runs)
    }

    @Test
    fun `the frozen standings are the ones the library freezes`() {
        val (info, runs) = collect(unfrozen())
        // The resolver leaves a cell unfrozen when nothing would come of revealing it, so the
        // library is handed the same picture; everything else about the freeze — which runs are
        // hidden, where the boundary falls — is left to its own adapter to decide.
        val freeze = info.freezeTime!!
        val blank = cellsWithNothingToReveal(runs, freeze)
        val counted = runs.filterNot { it.time > freeze && (it.teamId to it.problemId) in blank }
        val (order, ranks, rows) = library(cds(counted).addComputedData())

        val board = PlanBuilder.build(info, runs).plan.board
        assertEquals(order, board.order, "frozen order")
        assertEquals(ranks, board.ranks, "frozen ranks")
        for (team in order) {
            assertEquals(rows.getValue(team), board.rows.getValue(team), "frozen row of $team")
        }
    }

    @Test
    fun `resolving ends on the standings the library computes`() {
        val (order, ranks, rows) = library(unfrozen())

        val state = ReplayState(built.plan.board)
        state.applyAll(built.plan.steps)

        assertEquals(order, state.order, "final order")
        assertEquals(ranks, state.ranks, "final ranks")
        for (team in order) {
            assertEquals(rows.getValue(team), state.rows.getValue(team), "final row of $team")
        }
    }

    @Test
    fun `the only cells the resolver leaves unfrozen are the ones nothing happens on`() {
        val (info, runs) = collect(unfrozen())
        val freeze = info.freezeTime!!
        val blank = cellsWithNothingToReveal(runs, freeze)
        assertTrue(blank.isNotEmpty(), "the fixture should exercise this")

        // Whatever is left unfrozen has to be invisible to the library as well: feeding it those
        // runs or not must give the same standings.
        val whole = library(cds(runs).addComputedData { submissionResultsAfterFreeze = true })
        val trimmed =
            library(
                cds(runs.filterNot { it.time > freeze && (it.teamId to it.problemId) in blank })
                    .addComputedData { submissionResultsAfterFreeze = true },
            )
        assertEquals(whole.first, trimmed.first, "order")
        assertEquals(whole.second, trimmed.second, "ranks")
        assertEquals(whole.third, trimmed.third, "rows")
    }
}
