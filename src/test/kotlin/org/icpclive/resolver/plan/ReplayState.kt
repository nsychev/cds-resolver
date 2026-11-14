package org.icpclive.resolver.plan

/**
 * Applies the steps of a plan the same way the browser does.
 *
 * It exists so the tests check the protocol the frontend actually speaks — in particular that a
 * reveal can be applied by moving one team from [StepDto.Reveal.from] to [StepDto.Reveal.to] and
 * patching a handful of ranks, rather than by re-sorting the standings.
 */
class ReplayState(
    board: PlanDto,
) {
    private val qualified: Set<String> =
        board.contest.teams.filter { it.qualified }.map { it.id }.toSet()
    val order: MutableList<String> = board.order.toMutableList()
    val ranks: MutableList<Int> = board.ranks.toMutableList()
    val rows: MutableMap<String, RowDto> = board.rows.toMutableMap()
    var cursor: Int = -1
        private set

    /** Teams already called out as having qualified; the one under [cursor] is not. */
    var announced: Set<String> = emptySet()
        private set
    var award: Pair<String, List<String>>? = null
        private set
    var armed: Pair<String, Int>? = null
        private set
    var finished: Boolean = false
        private set
    var usedFullOrder: Int = 0
        private set

    fun apply(step: StepDto) {
        award = null
        when (step) {
            is StepDto.Start -> {
                cursor = step.cursor
            }

            is StepDto.CursorUp -> {
                cursor = step.cursor
            }

            is StepDto.Focus -> {
                armed = step.team to step.problem
            }

            is StepDto.Award -> {
                award = step.team to step.awards
            }

            is StepDto.Finish -> {
                cursor = -1
                finished = true
            }

            is StepDto.Announce -> {
                cursor = step.cursor
                val until = if (step.cursor < 0) order.size else step.cursor
                announced = order.take(until).filter { it in qualified }.toSet()
            }

            is StepDto.Reveal -> {
                check(armed == step.team to step.problem) {
                    "a reveal must be armed by a focus step first"
                }
                armed = null
                check(order[step.from] == step.team) {
                    "step says ${step.team} is at ${step.from}, but ${order[step.from]} is there"
                }
                val fullOrder = step.order
                val fullRanks = step.ranks
                if (fullOrder != null && fullRanks != null) {
                    usedFullOrder++
                    order.clear()
                    order.addAll(fullOrder)
                    ranks.clear()
                    ranks.addAll(fullRanks)
                } else {
                    order.add(step.to, order.removeAt(step.from))
                    ranks.add(step.to, ranks.removeAt(step.from))
                    for ((position, rank) in step.rankPatch) {
                        ranks[position] = rank
                    }
                }
                rows[step.team] = step.row
            }
        }
    }

    fun applyAll(steps: List<StepDto>) = steps.forEach(::apply)
}
