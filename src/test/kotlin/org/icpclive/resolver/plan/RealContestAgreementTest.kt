package org.icpclive.resolver.plan

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.icpclive.cds.ContestUpdate
import org.icpclive.cds.InfoUpdate
import org.icpclive.cds.RunUpdate
import org.icpclive.cds.adapters.addComputedData
import org.icpclive.cds.adapters.applyTuningRules
import org.icpclive.cds.adapters.contestState
import org.icpclive.cds.api.ContestInfo
import org.icpclive.cds.api.OptimismLevel
import org.icpclive.cds.api.RunInfo
import org.icpclive.cds.scoreboard.calculateScoreboard
import org.icpclive.cds.settings.CDSSettings
import org.icpclive.cds.settings.fromFile
import org.icpclive.cds.settings.toFlow
import org.icpclive.cds.tunning.TuningRule
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The same agreement check as [ScoreboardAgreementTest], against whatever contest is sitting in
 * `config/`.
 *
 * A hand-written fixture only covers the cases somebody thought of; a real contest brings hundreds
 * of teams, rejudges, compilation errors, ties and submissions on the stroke of the freeze. The
 * test skips itself when there is no config, so it costs nothing on a clean checkout and is there
 * the moment a contest is dropped in.
 */
class RealContestAgreementTest {
    private val configDirectory = Path("config")

    private fun source(): Flow<ContestUpdate> {
        val settings = CDSSettings.fromFile(configDirectory.resolve("settings.json")) { "" }
        val advanced = configDirectory.resolve("advanced.json")
        val rules =
            if (advanced.exists()) {
                advanced.inputStream().use { TuningRule.listFromInputStream(it) }
            } else {
                emptyList()
            }
        return settings.toFlow().applyTuningRules(flowOf(rules))
    }

    /** Flows replayed from a snapshot are finite, so the standings can simply be the last value. */
    private fun standings(flow: Flow<ContestUpdate>): Triple<List<String>, List<Int>, Map<String, RowDto>> =
        runBlocking {
            val state = flow.calculateScoreboard(OptimismLevel.NORMAL).last()
            val problems = state.state.infoAfterEvent!!.scoreboardProblems.size
            Triple(
                state.rankingAfter.order.map { it.value },
                state.rankingAfter.ranks,
                state.rankingAfter.order.associate { it.value to state.scoreboardRowAfter(it).toDto(problems) },
            )
        }

    private fun replay(
        info: ContestInfo,
        runs: List<RunInfo>,
    ): Flow<ContestUpdate> =
        buildList<ContestUpdate> {
            add(InfoUpdate(info))
            runs.forEach { add(RunUpdate(it)) }
        }.asFlow()

    @Test
    fun `a real contest resolves from the library's frozen standings to its final ones`() {
        assumeTrue(configDirectory.resolve("settings.json").exists(), "no contest in config/")

        // A contest system keeps re-reading the contest for as long as the resolver runs, so this
        // flow never ends on its own; it settles within a moment.
        val snapshot =
            runBlocking {
                var last: org.icpclive.cds.api.ContestState? = null
                withTimeoutOrNull(30.seconds) {
                    source().addComputedData { submissionResultsAfterFreeze = true }.contestState().collect { last = it }
                }
                requireNotNull(last) { "the contest in config/ produced nothing" }
            }
        val info = snapshot.infoAfterEvent!!
        val runs = snapshot.runsAfterEvent.values.toList()
        assertTrue(runs.size > 100, "expected a real contest, got ${runs.size} runs")

        val built = PlanBuilder.build(info, runs)
        val board = built.plan.board

        val freeze = info.freezeTime!!
        val blank = cellsWithNothingToReveal(runs, freeze)
        val counted = runs.filterNot { it.time > freeze && (it.teamId to it.problemId) in blank }
        val frozen = standings(replay(info, counted).addComputedData())
        assertEquals(frozen.first, board.order, "frozen order")
        assertEquals(frozen.second, board.ranks, "frozen ranks")
        for (team in frozen.first) {
            assertEquals(frozen.third.getValue(team), board.rows.getValue(team), "frozen row of $team")
        }

        val final = standings(replay(info, runs).addComputedData { submissionResultsAfterFreeze = true })
        val replayed = ReplayState(board)
        replayed.applyAll(built.plan.steps)
        assertEquals(final.first, replayed.order, "final order")
        assertEquals(final.second, replayed.ranks, "final ranks")
        for (team in final.first) {
            assertEquals(final.third.getValue(team), replayed.rows.getValue(team), "final row of $team")
        }
    }
}
