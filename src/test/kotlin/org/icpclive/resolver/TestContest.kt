package org.icpclive.resolver

import org.icpclive.cds.api.AwardChain
import org.icpclive.cds.api.ContestInfo
import org.icpclive.cds.api.ContestResultType
import org.icpclive.cds.api.ContestStatus
import org.icpclive.cds.api.GroupInfo
import org.icpclive.cds.api.InefficientContestInfoApi
import org.icpclive.cds.api.PenaltyRoundingMode
import org.icpclive.cds.api.PersonInfo
import org.icpclive.cds.api.ProblemInfo
import org.icpclive.cds.api.RankBasedAward
import org.icpclive.cds.api.RunInfo
import org.icpclive.cds.api.RunResult
import org.icpclive.cds.api.TeamInfo
import org.icpclive.cds.api.Verdict
import org.icpclive.cds.api.toGroupId
import org.icpclive.cds.api.toPersonId
import org.icpclive.cds.api.toProblemId
import org.icpclive.cds.api.toRunId
import org.icpclive.cds.api.toTeamId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * A contest small enough to reason about by hand, with every situation the resolver has to get
 * right: a team that gains a place, a team that gains nothing, a team that solves nothing at all
 * and an award at the very top.
 *
 * | team | before the freeze | behind the freeze      |
 * |------|-------------------|------------------------|
 * | t1   | A at 10           | B at 70 ok, C at 80 no |
 * | t2   | A at 20, B at 30  | -                      |
 * | t3   | -                 | A at 65 ok             |
 * | t4   | -                 | -                      |
 */
object TestContest {
    val problems =
        listOf("A", "B", "C").mapIndexed { index, letter ->
            ProblemInfo(
                id = letter.lowercase().toProblemId(),
                displayName = letter,
                fullName = "Problem $letter",
                ordinal = index,
            )
        }

    val teams =
        (1..4).map { index ->
            TeamInfo(
                id = "t$index".toTeamId(),
                fullName = "Team $index",
                displayName = "Team $index",
                groups = emptyList(),
                hashTag = null,
                medias = emptyMap(),
                isHidden = false,
                isOutOfContest = false,
                organizationId = null,
            )
        }

    val runs =
        listOf(
            run("r1", "t1", "a", 10, ok = true),
            run("r2", "t2", "a", 20, ok = true),
            run("r3", "t2", "b", 30, ok = true),
            // Everything below happens while the scoreboard is frozen.
            run("r4", "t3", "a", 65, ok = true),
            run("r5", "t1", "b", 70, ok = true),
            run("r6", "t1", "c", 80, ok = false),
            // Costs nothing and solves nothing: it should be as if it never happened.
            run("r7", "t2", "c", 75, ok = false, verdict = Verdict.CompilationError),
            // Sent after B was already solved, so the scoreboard ignores it too.
            run("r8", "t1", "b", 85, ok = false, afterFirstOk = true),
        )

    private fun person(
        id: String,
        name: String,
        role: String,
        team: String,
    ) = PersonInfo(id = id.toPersonId(), name = name, role = role, teamIds = listOf(team.toTeamId()))

    /**
     * t2 has an ordinary squad, listed the way an export happens to list it, with the coach first.
     * t1 carries everybody a registration system will let a team carry, which a diploma has to fit
     * into the same block. t4 has nobody.
     */
    val people =
        listOf(
            person("p0", "Robin Coach", "coach", "t2"),
            person("p1", "Alex One", "contestant", "t2"),
            person("p2", "Sam Two", "contestant", "t2"),
            person("p3", "Jo Three", "contestant", "t1"),
            person("p4", "Kim Four", "contestant", "t1"),
            person("p5", "Lee Five", "contestant", "t1"),
            person("p6", "Max Six", "coach", "t1"),
            person("p7", "Nel Seven", "coach", "t1"),
            person("p8", "Ola Eight", "contestant_coach", "t1"),
        )

    @OptIn(InefficientContestInfoApi::class)
    fun info(awards: List<AwardChain> = goldMedal): ContestInfo =
        ContestInfo(
            name = "Test Contest",
            status =
                ContestStatus.OVER(
                    startedAt = Instant.fromEpochMilliseconds(0),
                    finishedAt = Instant.fromEpochMilliseconds(90.minutes.inWholeMilliseconds),
                    frozenAt = Instant.fromEpochMilliseconds(60.minutes.inWholeMilliseconds),
                ),
            resultType = ContestResultType.ICPC,
            contestLength = 90.minutes,
            freezeTime = 60.minutes,
            problemList = problems,
            teamList = teams,
            groupList = emptyList(),
            organizationList = emptyList(),
            languagesList = emptyList(),
            penaltyRoundingMode = PenaltyRoundingMode.EACH_SUBMISSION_DOWN_TO_MINUTE,
            penaltyPerWrongAttempt = 20.minutes,
            awardsSettings = awards,
            personsList = people,
        )

    val goldMedal =
        listOf(
            AwardChain(listOf(RankBasedAward(id = "gold-medal", citation = "Gold Medal", maxRank = 1))),
        )

    /**
     * The contest with the `qualified` award on the named teams.
     *
     * Only the teams of one group can win it, which is how a real contest ends up with the award
     * scattered down the standings instead of sitting on a prefix of it: when one team per
     * organization goes on, or when the next stage is open to some of the teams only.
     */
    @OptIn(InefficientContestInfoApi::class)
    fun qualifying(
        vararg teams: String,
        awards: List<AwardChain> = goldMedal,
    ): ContestInfo {
        val group = "next-stage".toGroupId()
        val base = info(awards = awards)
        val eligible = teams.toSet()
        return base.copy(
            groupList =
                base.groupList +
                    GroupInfo(id = group, displayName = "Next stage", isHidden = false, isOutOfContest = false),
            teamList = base.teamList.map { if (it.id.value in eligible) it.copy(groups = it.groups + group) else it },
            awardsSettings =
                base.awardsSettings +
                    AwardChain(
                        awards =
                            listOf(
                                RankBasedAward(
                                    id = "qualified",
                                    citation = "Qualified to the next stage",
                                    maxRank = base.teamList.size,
                                ),
                            ),
                        groups = listOf(group),
                    ),
        )
    }

    private fun run(
        id: String,
        team: String,
        problem: String,
        minute: Int,
        ok: Boolean,
        verdict: Verdict = if (ok) Verdict.Accepted else Verdict.WrongAnswer,
        afterFirstOk: Boolean = false,
    ) = RunInfo(
        id = id.toRunId(),
        result = RunResult.ICPC(verdict, isAfterFirstOk = afterFirstOk),
        problemId = problem.toProblemId(),
        teamId = team.toTeamId(),
        time = minute.minutes,
        languageId = null,
    )
}

fun minutes(value: Int): Duration = value.minutes
