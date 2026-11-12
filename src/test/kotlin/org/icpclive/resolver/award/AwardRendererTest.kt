package org.icpclive.resolver.award

import org.icpclive.cds.api.toTeamId
import org.icpclive.resolver.TeamResult
import org.icpclive.resolver.TestContest
import org.icpclive.resolver.plan.PlanBuilder
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AwardRendererTest {
    private val built = PlanBuilder.build(TestContest.info(), TestContest.runs)
    private val renderer = AwardRenderer()

    private fun result(team: String): TeamResult {
        val id = team.toTeamId()
        return TeamResult(
            info = built.info,
            team = built.info.teams.getValue(id),
            rank = built.finalRanks.getValue(id),
            row = built.finalRows.getValue(id),
            awards = built.awards,
        )
    }

    private fun render(
        team: String,
        award: String,
    ): String = renderer.render(result(team), listOf(award))

    /** What one placeholder resolves to, without a template in the way. */
    private fun value(
        team: String,
        placeholder: String,
    ): String = renderer.substitute(result(team), listOf("gold-medal"), placeholder)

    @Test
    fun `the built-in template renders well-formed svg`() {
        val svg = render("t2", "gold-medal")
        // A browser refuses to draw an SVG that is not well-formed XML, and says so on the big screen.
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(svg.byteInputStream())
    }

    @Test
    fun `team data replaces the placeholders`() {
        val svg = render("t2", "gold-medal")
        assertContains(svg, "Team 2")
        assertContains(svg, "Gold Medal")
        assertContains(svg, "Test Contest")
        assertFalse(svg.contains("{team."), "every known placeholder should have been replaced")
        assertFalse(svg.contains("{award."))
        assertFalse(svg.contains("{medalColor}"))
    }

    @Test
    fun `an unknown award still renders`() {
        val svg = render("t2", "something-nobody-declared")
        assertContains(svg, "something-nobody-declared")
    }

    @Test
    fun `a contest without organizations leaves no placeholders on the screen`() {
        val svg = render("t2", "gold-medal")
        assertFalse(svg.contains("{org."), "an unresolved {org.fullName} would be read as a bug by the room")
    }

    @Test
    fun `the team's people are listed, contestants first`() {
        // The fixture lists the coach first, the way an exported persons.json often does; a
        // diploma reads the contestants first and says who the other people are.
        assertEquals("Alex One\nSam Two\nRobin Coach, coach", value("t2", "{members}"))
        assertEquals("3", value("t2", "{memberCount}"))
        assertEquals("Alex One", value("t2", "{memberList.0.name}"))
        assertEquals("coach", value("t2", "{memberList.2.role}"))
    }

    @Test
    fun `a team nobody registered people for still renders`() {
        assertEquals("", value("t4", "{members}"))
        assertEquals("0", value("t4", "{memberCount}"))

        // The template keeps its own layout rather than collapsing around an empty block.
        assertTrue(value("t4", "{membersSize}").toInt() > 0)
    }

    @Test
    fun `a big squad is given a smaller font so it stays inside its box`() {
        // Three people fit at the size the template asks for; six have to be set smaller, rather
        // than running off the bottom of the block.
        val three = value("t2", "{membersSize}").toInt()
        val six = value("t1", "{membersSize}").toInt()
        assertEquals("6", value("t1", "{memberCount}"))
        assertTrue(six < three, "six people should be set smaller than three, was $six and $three")
        assertTrue(six * 6 * 1.2 <= 320, "six lines should still fit the block, was $six")
    }

    @Test
    fun `a team that won several things gets one certificate naming them all`() {
        // A champion is usually also a gold medalist and the first place; three screens in a row
        // saying so would be three times the same team standing on the stage.
        val awards = listOf("gold-medal", "something-nobody-declared")
        val citation = renderer.substitute(result("t2"), awards, "{award.citation}")
        assertEquals("Gold Medal\nsomething-nobody-declared", citation)
        assertEquals("2", renderer.substitute(result("t2"), awards, "{awardCount}"))

        // The medal accent follows the first award that is one, whatever order they come in.
        assertEquals("gold", renderer.substitute(result("t2"), awards, "{medal}"))
        assertEquals("gold", renderer.substitute(result("t2"), awards.reversed(), "{medal}"))

        val svg = renderer.render(result("t2"), awards)
        assertContains(svg, "Gold Medal")
        assertContains(svg, "something-nobody-declared")
    }

    @Test
    fun `a missing logo does not become a broken image`() {
        val svg = render("t2", "gold-medal")
        assertFalse(svg.contains("href=\"\""), "an empty href draws a broken image icon")
        assertTrue(svg.contains("data:image/gif;base64"), "a transparent pixel stands in for the missing logo")
    }
}
