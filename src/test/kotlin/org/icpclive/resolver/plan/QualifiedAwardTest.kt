package org.icpclive.resolver.plan

import org.icpclive.resolver.TestContest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `qualified` award: the teams that go on to the next stage of the competition.
 *
 * It is not a diploma. Nothing is printed for it, and once the standings are final the teams that
 * have it are called out from the top down, one press each.
 *
 * The final standings of [TestContest] are `t2`, `t1`, `t3`, `t4`, and `t2` also wins the gold
 * medal.
 */
class QualifiedAwardTest {
    /** The winner qualifies, and so does the team in third place: the walk has to skip over `t1`. */
    private val built = build("t2", "t3")
    private val plan = built.plan
    private val board = plan.board

    private fun build(vararg qualified: String) = PlanBuilder.build(TestContest.qualifying(*qualified), TestContest.runs)

    private fun cursorsOf(plan: ResolverPlan) = plan.steps.filterIsInstance<StepDto.Announce>().map { it.cursor }

    @Test
    fun `the award is never shown on a diploma`() {
        val diplomas = plan.steps.filterIsInstance<StepDto.Award>()
        assertTrue(diplomas.none { QUALIFIED_AWARD in it.awards }, "it is announced, not printed: $diplomas")
        // t2 qualified and has a medal, so it still gets its screen, naming the medal only. t3
        // qualified and has nothing else, so it gets no screen at all.
        assertEquals(listOf("t2" to listOf("gold-medal")), diplomas.map { it.team to it.awards })
    }

    @Test
    fun `a team that only qualified gets no diploma screen`() {
        val t3 = board.contest.teams.single { it.id == "t3" }
        assertTrue(t3.qualified)
        assertEquals(emptyList(), t3.awards, "nothing to print, so nothing to show")

        val t2 = board.contest.teams.single { it.id == "t2" }
        assertTrue(t2.qualified)
        assertEquals(listOf("gold-medal"), t2.awards)

        assertFalse(board.contest.teams.single { it.id == "t1" }.qualified)
    }

    @Test
    fun `the teams that qualified are called out after the last diploma`() {
        val finish = plan.steps.indexOfFirst { it is StepDto.Finish }
        val firstAnnounce = plan.steps.indexOfFirst { it is StepDto.Announce }
        assertTrue(finish in 0 until firstAnnounce, "the announcements come once the standings are final")
        assertTrue(
            plan.steps.drop(firstAnnounce).all { it is StepDto.Announce },
            "nothing else happens after the first announcement",
        )

        // `t2` is the team the whole room has just watched win, so the first press moves on to
        // `t3` in third place; the last step singles out nobody.
        assertContentEquals(listOf(2, -1), cursorsOf(plan))
    }

    @Test
    fun `a team that is not first is called out in its own step`() {
        // Nobody steals the first announcement here, so both teams get a step of their own.
        assertContentEquals(listOf(1, 2, -1), cursorsOf(build("t1", "t3").plan))
    }

    @Test
    fun `every team called out stays highlighted to the end`() {
        val state = ReplayState(board)
        val announcements = plan.steps.indexOfFirst { it is StepDto.Announce }

        state.applyAll(plan.steps.subList(0, announcements))
        assertEquals(emptySet(), state.announced, "nothing is lit up before the announcements start")

        state.apply(plan.steps[announcements])
        assertEquals("t3", state.order[state.cursor], "the team being announced")
        assertEquals(setOf("t2"), state.announced, "the winner was called out by the resolving itself")

        state.apply(plan.steps[announcements + 1])
        assertEquals(-1, state.cursor, "the ceremony ends with nobody singled out")
        assertEquals(setOf("t2", "t3"), state.announced)
        assertEquals(listOf("t2", "t1", "t3", "t4"), state.order, "the standings are final and stay put")
        assertNull(state.award)
    }

    @Test
    fun `end lands on the final standings, before the announcements`() {
        val finish = plan.steps.indexOfFirst { it is StepDto.Finish }
        assertEquals(finish + 1, plan.finalIndex)
        assertTrue(plan.finalIndex < plan.lastIndex, "there is more to come after the final standings")

        val state = ReplayState(board)
        state.applyAll(plan.steps.subList(0, plan.finalIndex))
        assertTrue(state.finished)
        assertEquals(emptySet(), state.announced, "jumping to the end must not give the announcement away")
    }

    @Test
    fun `the announcements are one press each, forwards and back`() {
        var index = plan.finalIndex
        val cursors = mutableListOf<Int>()
        while (index < plan.lastIndex) {
            // Both a plain press and a fast forward take exactly one team.
            assertEquals(index + 1, plan.nextGroup(index), "fast forward should stop at every team")
            index = plan.next(index)
            cursors.add((plan.steps[index - 1] as StepDto.Announce).cursor)
        }
        assertContentEquals(cursorsOf(plan), cursors)

        while (index > plan.finalIndex) {
            val back = plan.prev(index)
            assertEquals(index - 1, back, "stepping back takes one announcement at a time")
            assertEquals(back, plan.prevGroup(index), "and so does going back a group")
            index = back
        }
        assertEquals(plan.finalIndex, index)
    }

    @Test
    fun `a contest where nobody qualifies is resolved as before`() {
        val plain = PlanBuilder.build(TestContest.info(), TestContest.runs).plan
        assertTrue(plain.steps.none { it is StepDto.Announce })
        assertEquals(plain.lastIndex, plain.finalIndex, "`end` is still the end of everything")
        assertTrue(plain.board.contest.teams.none { it.qualified })
    }

    @Test
    fun `a contest where the award is the only one still resolves`() {
        val onlyQualified =
            PlanBuilder.build(
                TestContest.qualifying("t2", "t3", awards = emptyList()),
                TestContest.runs,
            ).plan
        assertTrue(onlyQualified.steps.none { it is StepDto.Award }, "there is nothing to print for anyone")
        assertContentEquals(listOf(2, -1), cursorsOf(onlyQualified))

        val state = ReplayState(onlyQualified.board)
        state.applyAll(onlyQualified.steps)
        assertEquals(setOf("t2", "t3"), state.announced)
    }
}
