package org.icpclive.resolver

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel.Factory.UNLIMITED
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.icpclive.cds.ContestUpdate
import org.icpclive.cds.InfoUpdate
import org.icpclive.cds.RunUpdate
import org.icpclive.cds.api.Award
import org.icpclive.cds.api.ContestInfo
import org.icpclive.cds.api.RunId
import org.icpclive.cds.api.RunInfo
import org.icpclive.cds.api.ScoreboardRow
import org.icpclive.cds.api.TeamInfo
import org.icpclive.cds.api.toTeamId
import org.icpclive.cds.util.getLogger
import org.icpclive.resolver.api.LoadingState
import org.icpclive.resolver.api.NavAction
import org.icpclive.resolver.plan.BuildResult
import org.icpclive.resolver.plan.PlanBuilder
import org.icpclive.resolver.plan.ResolverPlan
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What every connected client sees. Conflated: a client that lags behind just skips ahead. */
data class ResolverState(
    val loading: LoadingState,
    val message: String?,
    val stale: Boolean,
    val planVersion: Long,
    /** Goes up only when the host asks for the data to be reloaded, never on its own. */
    val reloadEpoch: Long,
    val plan: ResolverPlan?,
    val index: Int,
    val animate: Boolean,
)

/** Everything the award screen needs about one team. */
class TeamResult(
    val info: ContestInfo,
    val team: TeamInfo,
    val rank: Int,
    val row: ScoreboardRow,
    val awards: Map<String, Award>,
)

/**
 * Consumes the contest data, builds the resolving plan and keeps the position the host is at.
 */
class ResolverService(
    private val cds: Flow<ContestUpdate>,
    private val group: String? = null,
    private val settleTime: Duration = 2.seconds,
) {
    private val mutex = Mutex()

    private var info: ContestInfo? = null
    private val runs = mutableMapOf<RunId, RunInfo>()
    private var dataVersion = 0L
    private var lastDataChange = TimeSource.Monotonic.markNow()

    private var built: BuildResult? = null
    private var planDataVersion = -1L
    private var planVersion = 0L
    private var reloadEpoch = 0L

    private val _state =
        MutableStateFlow(
            ResolverState(
                loading = LoadingState.LOADING,
                message = "Waiting for the contest data",
                stale = false,
                planVersion = 0,
                reloadEpoch = 0,
                plan = null,
                index = 0,
                animate = false,
            ),
        )
    val state: StateFlow<ResolverState> = _state.asStateFlow()

    /**
     * How much quicker than its slowest setting the fast-forward animation runs. Kept here, next
     * to the position, because every screen animates on its own and they have to agree on the
     * tempo or the hall and the host drift apart.
     */
    private val _speed = MutableStateFlow(DEFAULT_SPEED)
    val speed: StateFlow<Double> = _speed.asStateFlow()

    /** The steps a client offers are its own business; anything inside the range is accepted. */
    fun setSpeed(value: Double) {
        if (!value.isFinite()) return
        _speed.value = value.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    fun teamResult(teamId: String): TeamResult? {
        val result = built ?: return null
        val id = teamId.toTeamId()
        val team = result.info.teams[id] ?: return null
        return TeamResult(
            info = result.info,
            team = team,
            rank = result.finalRanks[id] ?: 0,
            row = result.finalRows[id] ?: return null,
            awards = result.awards,
        )
    }

    fun launchIn(scope: CoroutineScope) {
        scope.launch { consumeCds() }
        scope.launch { buildWhenSettled() }
    }

    private suspend fun consumeCds() {
        try {
            cds.buffer(capacity = UNLIMITED).collect { update ->
                mutex.withLock {
                    when (update) {
                        is InfoUpdate -> info = update.newInfo
                        is RunUpdate -> runs[update.newInfo.id] = update.newInfo
                        else -> return@withLock
                    }
                    dataVersion++
                    lastDataChange = TimeSource.Monotonic.markNow()
                }
            }
            // A contest system is supposed to keep the feed open for as long as the resolver runs.
            // One that closes it has said everything it is going to say, which is only a problem
            // if it never said enough to build a plan.
            logger.info { "The contest data source closed the feed" }
            mutex.withLock { failIfNothingArrived() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Without this the loader would simply stop and every screen would sit on "waiting for
            // the contest data" with nothing in the log to say why.
            logger.error(e) { "Cannot read the contest data" }
            mutex.withLock {
                _state.value =
                    _state.value.copy(
                        loading = LoadingState.ERROR,
                        message = "Cannot read the contest data: ${e.message ?: e::class.simpleName}",
                    )
            }
        }
    }

    /** Must be called while holding [mutex]. */
    private fun failIfNothingArrived() {
        if (info != null) return
        _state.value =
            _state.value.copy(
                loading = LoadingState.ERROR,
                message = "The contest data source gave nothing to resolve. Check settings.json and the log.",
            )
    }

    private suspend fun buildWhenSettled() {
        while (true) {
            delay(POLL_INTERVAL)
            mutex.withLock {
                val currentInfo = info ?: return@withLock
                if (dataVersion == planDataVersion) return@withLock
                if (lastDataChange.elapsedNow() < settleTime) return@withLock

                // While the host has not started resolving there is nothing to disturb, so the plan
                // is simply rebuilt. This also means a plan built from a half-loaded contest (a long
                // event feed can have gaps in it) fixes itself as the rest of the data arrives.
                if (built == null || _state.value.index == 0) {
                    rebuildLocked(currentInfo, resetPosition = true)
                } else if (!_state.value.stale) {
                    logger.info { "Contest data changed after the plan was built, marking it stale" }
                    _state.value = _state.value.copy(stale = true)
                    planDataVersion = dataVersion
                }
            }
        }
    }

    /** Must be called while holding [mutex]. */
    private fun rebuildLocked(
        currentInfo: ContestInfo,
        resetPosition: Boolean,
    ) {
        planDataVersion = dataVersion
        val result =
            try {
                PlanBuilder.build(currentInfo, runs.values.toList(), group)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logger.error(e) { "Cannot build a resolving plan" }
                _state.value =
                    _state.value.copy(
                        loading = LoadingState.ERROR,
                        message = e.message ?: e::class.simpleName ?: "Cannot build a resolving plan",
                        stale = false,
                    )
                return
            }

        built = result
        planVersion++
        _state.value =
            ResolverState(
                loading = LoadingState.READY,
                message = null,
                stale = false,
                planVersion = planVersion,
                reloadEpoch = reloadEpoch,
                plan = result.plan,
                index = if (resetPosition) 0 else result.plan.clamp(_state.value.index),
                animate = false,
            )
    }

    suspend fun navigate(
        action: NavAction,
        animate: Boolean,
        index: Int?,
    ) {
        mutex.withLock {
            val current = _state.value
            val plan = current.plan ?: return@withLock
            // A fast forward says where it was pressed. If the standings have moved on since, the
            // press was made on a screen that had not caught up yet, and is dropped.
            if (action == NavAction.NEXT_GROUP && index != null && index != current.index) return@withLock
            val newIndex =
                when (action) {
                    NavAction.NEXT -> plan.next(current.index)
                    NavAction.NEXT_REVEAL -> plan.nextReveal(current.index)
                    NavAction.PREV -> plan.prev(current.index)
                    NavAction.NEXT_GROUP -> plan.nextGroup(current.index)
                    NavAction.PREV_GROUP -> plan.prevGroup(current.index)
                    NavAction.GOTO -> plan.clamp(index ?: current.index)
                    NavAction.RESET -> 0
                    NavAction.END -> plan.finalIndex
                }
            if (newIndex != current.index || animate != current.animate) {
                _state.value = current.copy(index = newIndex, animate = animate)
            }
        }
    }

    suspend fun reload() {
        mutex.withLock {
            val currentInfo = info ?: return@withLock
            reloadEpoch++
            rebuildLocked(currentInfo, resetPosition = true)
        }
    }

    companion object {
        private val logger by getLogger()
        private val POLL_INTERVAL = 300.milliseconds

        const val DEFAULT_SPEED = 2.0
        const val MIN_SPEED = 1.0
        const val MAX_SPEED = 3.0
    }
}
