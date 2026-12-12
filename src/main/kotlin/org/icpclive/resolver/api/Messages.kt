package org.icpclive.resolver.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.icpclive.resolver.plan.PlanDto
import org.icpclive.resolver.plan.StepDto
import org.icpclive.resolver.visual.VisualConfigState

@Serializable
enum class LoadingState {
    @SerialName("loading")
    LOADING,

    @SerialName("ready")
    READY,

    @SerialName("error")
    ERROR,
}

@Serializable
sealed class ServerMessage {
    /** Sent once right after the connection is established. */
    @Serializable
    @SerialName("hello")
    data class Hello(
        val host: Boolean,
    ) : ServerMessage()

    /** The look of the screens, re-sent whenever `visual-config.json` changes on disk. */
    @Serializable
    @SerialName("visual")
    data class Visual(
        val visual: VisualConfigState,
    ) : ServerMessage()

    /**
     * Sent on a timer so that a screen can tell a quiet connection from a dead one.
     *
     * A connection that is dropped without being closed — by a tunnel or a wifi access point that
     * simply forgets it — leaves the browser believing it is still open. Nothing arrives, nothing
     * is reported, and what the host sends goes nowhere. Hearing from the server on a timer is the
     * only way a screen can notice, so a silence longer than a few of these means reconnect.
     */
    @Serializable
    @SerialName("tick")
    data object Tick : ServerMessage()

    /** Sent when the plan is built, and again every time it is rebuilt. */
    @Serializable
    @SerialName("plan")
    data class Plan(
        val version: Long,
        /** Changes when the award template does; clients put it in the award screen url. */
        val awardRevision: Long,
        val plan: PlanDto,
    ) : ServerMessage()

    /**
     * Steps `[from, from + steps.size)` of the plan.
     *
     * Only steps that have already been resolved are sent, so a client cannot show (or leak
     * through its developer tools) anything the audience has not seen yet.
     */
    @Serializable
    @SerialName("steps")
    data class Steps(
        val version: Long,
        val from: Int,
        val steps: List<StepDto>,
    ) : ServerMessage()

    @Serializable
    @SerialName("position")
    data class Position(
        val version: Long,
        val index: Int,
        val total: Int,
        val animate: Boolean,
    ) : ServerMessage()

    /**
     * The tempo of the fast-forward animation, shared by every screen so that the hall and the
     * host see the same thing. Sent on connect and on every change.
     */
    @Serializable
    @SerialName("speed")
    data class Speed(
        val speed: Double,
    ) : ServerMessage()

    @Serializable
    @SerialName("status")
    data class Status(
        val state: LoadingState,
        val message: String? = null,
        /** The contest data changed after the plan was built, the host may want to reload. */
        val stale: Boolean = false,
        /**
         * Counts the times the host has reloaded the data. A screen that sees this go up reloads
         * itself, so that one press brings the whole hall back in step — and picks up a new build
         * of this app, which is the other reason a contest reloads in the first place.
         */
        val reloadEpoch: Long = 0,
    ) : ServerMessage()
}

@Serializable
enum class NavAction {
    @SerialName("next")
    NEXT,

    @SerialName("prev")
    PREV,

    @SerialName("nextReveal")
    NEXT_REVEAL,

    @SerialName("nextGroup")
    NEXT_GROUP,

    @SerialName("prevGroup")
    PREV_GROUP,

    @SerialName("goto")
    GOTO,

    @SerialName("reset")
    RESET,

    @SerialName("end")
    END,
}

@Serializable
sealed class ClientMessage {
    @Serializable
    @SerialName("nav")
    data class Nav(
        val action: NavAction,
        val animate: Boolean = true,
        /** For `goto`, where to go. For `nextGroup`, where it was pressed: a stale press is ignored. */
        val index: Int? = null,
    ) : ClientMessage()

    /** Rebuild the plan from the current contest data and jump back to the frozen standings. */
    @Serializable
    @SerialName("reload")
    data object Reload : ClientMessage()

    /** Set the fast-forward tempo on every screen at once. */
    @Serializable
    @SerialName("speed")
    data class SetSpeed(
        val speed: Double,
    ) : ClientMessage()
}

@Serializable
data class InfoDto(
    val hostPasswordRequired: Boolean,
    val viewPasswordRequired: Boolean,
)

/** What a page posts to one of the token endpoints. */
@Serializable
data class SignInDto(
    val password: String? = null,
)

@Serializable
data class TokenDto(
    val token: String,
)
