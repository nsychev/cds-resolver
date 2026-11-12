package org.icpclive.resolver.plan

import org.icpclive.cds.api.InefficientContestInfoApi
import org.icpclive.cds.api.toTeamId
import org.icpclive.resolver.TestContest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(InefficientContestInfoApi::class)
class PlanBuilderTest {
    private val built = PlanBuilder.build(TestContest.info(), TestContest.runs)
    private val plan = built.plan
    private val board = plan.board

    @Test
    fun `frozen standings hide what happened during the freeze`() {
        assertEquals(listOf("t2", "t1", "t3", "t4"), board.order)
        // Team 3 and Team 4 have not solved anything yet, so they share a place.
        assertEquals(listOf(1, 2, 3, 3), board.ranks)

        val t1 = board.rows.getValue("t1")
        assertEquals(1, t1.solved)
        assertEquals(10, t1.penalty)
        assertTrue(t1.cells[0].solved, "A was solved before the freeze")
        assertEquals(2, t1.cells[1].pending, "both B submissions are behind the freeze")
        assertEquals(1, t1.cells[2].pending, "C is behind the freeze")
        assertFalse(t1.cells[1].solved)

        val t3 = board.rows.getValue("t3")
        assertEquals(0, t3.solved)
        assertEquals(1, t3.cells[0].pending)
    }

    @Test
    fun `a cell with nothing to reveal is not frozen`() {
        // Team 2's only frozen submission on C is a compilation error: it costs nothing and solves
        // nothing, so the cell would open into exactly what it already shows. It must not tease a
        // `?` that turns into an empty cell.
        val cell = board.rows.getValue("t2").cells[2]
        assertEquals(0, cell.pending, "a compilation error should not look like a pending result")
        assertEquals(0, cell.attempts)
        assertFalse(cell.solved)
        assertTrue(
            plan.steps.none { it is StepDto.Reveal && it.team == "t2" },
            "there is nothing to reveal for a team whose only frozen run changes nothing",
        )
    }

    @Test
    fun `a cell with something to reveal is frozen whole`() {
        // Team 1 sent B twice behind the freeze: one accepted, one after it was already solved.
        // Something does happen there, so the cell is frozen the way the cds library freezes it,
        // pending count and all.
        val cell = board.rows.getValue("t1").cells[1]
        assertEquals(2, cell.pending, "both frozen submissions are hidden, as the library hides them")
        assertTrue(plan.steps.any { it is StepDto.Reveal && it.team == "t1" && it.problem == 1 })
    }

    @Test
    fun `every frozen cell is revealed exactly once`() {
        val frozenCells = board.order.sumOf { team -> board.rows.getValue(team).cells.count { it.pending > 0 } }
        val reveals = plan.steps.filterIsInstance<StepDto.Reveal>()
        assertEquals(frozenCells, reveals.size)
        assertEquals(reveals.size, reveals.map { it.team to it.problem }.distinct().size)
    }

    @Test
    fun `replaying the plan ends at the final standings`() {
        val state = ReplayState(board)
        state.applyAll(plan.steps)

        assertEquals(0, state.usedFullOrder, "the move-one-team shortcut should always be enough")
        assertTrue(state.finished)
        assertEquals(-1, state.cursor)

        val expectedOrder = built.finalRanking.order.map { it.value }
        assertEquals(expectedOrder, state.order)
        assertEquals(built.finalRanking.ranks, state.ranks)

        for ((teamId, row) in built.finalRows) {
            val replayed = state.rows[teamId.value] ?: continue
            if (teamId.value !in state.order) continue
            assertEquals(row.totalScore.toInt(), replayed.solved, "solved count of ${teamId.value}")
            assertEquals(row.penalty.inWholeMinutes, replayed.penalty, "penalty of ${teamId.value}")
        }
    }

    @Test
    fun `teams only ever move up`() {
        for (step in plan.steps.filterIsInstance<StepDto.Reveal>()) {
            assertTrue(step.to <= step.from, "revealing a cell must never push a team down")
            if (step.to < step.from) {
                assertTrue(step.accepted, "a team can only gain a place by solving something")
            }
        }
    }

    @Test
    fun `a team that solves but stays put keeps the cursor`() {
        // Team 1 solves B during the freeze, which takes it from the top of the one-solved group
        // to the bottom of the two-solved group: same score as Team 2, worse penalty, same place.
        val index = plan.steps.indexOfFirst { it is StepDto.Reveal && it.team == "t1" && it.problem == 1 }
        val reveal = plan.steps[index] as StepDto.Reveal
        assertTrue(reveal.accepted)
        assertEquals(reveal.from, reveal.to, "the team gained a problem but not a place")
        assertTrue(reveal.rankPatch.isEmpty() || reveal.rankPatch.keys.all { it <= reveal.from })

        val state = ReplayState(board)
        state.applyAll(plan.steps.subList(0, index + 1))
        assertEquals("t1", state.order[state.cursor], "the cursor is still on the same team")

        // It still has C to reveal, so the next step arms it rather than moving the cursor on.
        val next = plan.steps[index + 1]
        assertTrue(next is StepDto.Focus && next.team == "t1", "expected another cell of the same team, got $next")
    }

    @Test
    fun `a team gets its award once it can no longer move`() {
        val awards = plan.steps.filterIsInstance<StepDto.Award>()
        assertEquals(listOf("t2" to listOf("gold-medal")), awards.map { it.team to it.awards })

        val awardIndex = plan.steps.indexOfFirst { it is StepDto.Award }
        val lastReveal = plan.steps.indexOfLast { it is StepDto.Reveal }
        assertTrue(awardIndex > lastReveal, "the winner is only announced after everyone is resolved")

        val state = ReplayState(board)
        state.applyAll(plan.steps.subList(0, awardIndex + 1))
        assertEquals("t2" to listOf("gold-medal"), state.award)
        assertEquals("t2", state.order[state.cursor])
    }

    @Test
    fun `every reveal is armed by a focus step first`() {
        val reveals = plan.steps.withIndex().filter { it.value is StepDto.Reveal }
        assertTrue(reveals.isNotEmpty())
        for ((index, step) in reveals) {
            val before = plan.steps.getOrNull(index - 1)
            assertTrue(before is StepDto.Focus, "step $index should be preceded by a focus step")
            assertEquals((step as StepDto.Reveal).team, before.team)
            assertEquals(step.problem, before.problem)
        }
    }

    @Test
    fun `shift right opens a problem in one press`() {
        // Position 1 puts the cursor on the last team; walk to the first cell there is to reveal.
        var index = 0
        while (index < plan.lastIndex && plan.steps[index] !is StepDto.Focus) index++
        val afterOnePress = plan.nextReveal(index)
        assertTrue(plan.steps[afterOnePress - 1] is StepDto.Reveal, "one press should land past the reveal")
        assertEquals(index + 2, afterOnePress, "a focus and its reveal are one press together")
    }

    @Test
    fun `fast forward stops when the number of solved problems changes`() {
        // Position 1 puts the cursor on the last team, which has solved nothing.
        val afterGroup = plan.nextGroup(1)
        assertTrue(afterGroup > 1)

        val state = ReplayState(board)
        state.applyAll(plan.steps.subList(0, afterGroup))
        val cursorTeam = state.order[state.cursor]
        assertTrue(
            state.rows.getValue(cursorTeam).solved > 0,
            "fast forward should have left the group of teams with no solved problems",
        )

        // Going back lands on a position where the cursor team is worse off again.
        val backAgain = plan.prevGroup(afterGroup)
        assertTrue(backAgain < afterGroup)
        val backState = ReplayState(board)
        backState.applyAll(plan.steps.subList(0, backAgain))
        assertEquals(0, backState.rows.getValue(backState.order[backState.cursor]).solved)

        assertEquals(0, plan.prevGroup(0))
        assertEquals(plan.lastIndex, plan.nextGroup(plan.lastIndex))
    }

    @Test
    fun `stepping back never stops half way through a problem or on a diploma`() {
        // Walk the whole plan backwards and check every place the host can land on.
        var index = plan.lastIndex
        val visited = mutableListOf(index)
        while (index > 0) {
            index = plan.prev(index)
            visited.add(index)
            val last = plan.steps.getOrNull(index - 1)
            assertFalse(last is StepDto.Focus, "stepping back stopped on an armed cell at $index")
            assertFalse(last is StepDto.Award, "stepping back put a diploma back on the screen at $index")
        }
        assertEquals(0, visited.last())
        assertTrue(visited.size < plan.lastIndex, "stepping back should take fewer presses than there are steps")
    }

    @Test
    fun `one press back undoes one problem`() {
        // Two cells of the same team in a row: focus, reveal, focus, reveal.
        val first =
            plan.steps.indices.first { i ->
                val here = plan.steps[i]
                val next = plan.steps.getOrNull(i + 2)
                here is StepDto.Reveal && next is StepDto.Reveal && here.team == next.team
            }
        // Standing just after the second reveal, one press back lands just after the first,
        // skipping the step that armed it.
        assertEquals(first + 1, plan.prev(first + 3))
    }

    @Test
    fun `fast forward stops before an award screen`() {
        val awardIndex = plan.steps.indexOfFirst { it is StepDto.Award }
        assertEquals(awardIndex, plan.nextGroup(awardIndex - 1))
    }

    @Test
    fun `a contest without awards still resolves`() {
        val withoutAwards = PlanBuilder.build(TestContest.info(awards = emptyList()), TestContest.runs)
        assertTrue(withoutAwards.plan.steps.none { it is StepDto.Award })
        val state = ReplayState(withoutAwards.plan.board)
        state.applyAll(withoutAwards.plan.steps)
        assertEquals(withoutAwards.finalRanking.order.map { it.value }, state.order)
    }

    @Test
    fun `a team the contest hides stays off the standings`() {
        // Without --group every team of the contest resolves, so isHidden is the only thing left
        // between the contest data and the screen; `--group` itself works by setting it.
        val info = TestContest.info()
        val hidden = info.copy(teamList = info.teamList.map { if (it.id == "t3".toTeamId()) it.copy(isHidden = true) else it })

        val board = PlanBuilder.build(hidden, TestContest.runs).plan.board
        assertEquals(listOf("t2", "t1", "t4"), board.order)
        assertFalse(board.rows.containsKey("t3"))
        assertTrue(board.contest.teams.none { it.id == "t3" })
        assertTrue(
            plan.steps.size > PlanBuilder.build(hidden, TestContest.runs).plan.steps.size,
            "a hidden team is not resolved either",
        )
    }

    @Test
    fun `a contest without a known freeze time is refused with an actionable message`() {
        val info = TestContest.info().copy(freezeTime = null)
        val error = assertFailsWith<IllegalArgumentException> { PlanBuilder.build(info, TestContest.runs) }
        assertContains(error.message.orEmpty(), "overrideContestSettings")
    }

    @Test
    fun `a hidden cell counts every attempt spent on the problem`() {
        // Team 1 has two attempts on B and one on C, all behind the freeze.
        val t1 = board.rows.getValue("t1")
        assertEquals(0, t1.cells[1].attempts)
        assertEquals(2, t1.cells[1].pending)
        // And one solved attempt on A before it.
        assertEquals(0, t1.cells[0].attempts)
        assertTrue(t1.cells[0].solved)
    }

    @Test
    fun `moving a team keeps everyone else in order`() {
        assertEquals(listOf("a", "d", "b", "c", "e"), PlanBuilder.moved(listOf("a", "b", "c", "d", "e"), 3, 1))
        assertEquals(listOf("a", "b", "c"), PlanBuilder.moved(listOf("a", "b", "c"), 2, 2))
    }
}
