package org.icpclive.resolver.api

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.icpclive.cds.util.getLogger
import org.icpclive.resolver.ResolverService
import org.icpclive.resolver.auth.ResolverAuth
import org.icpclive.resolver.auth.Role
import org.icpclive.resolver.award.AwardRenderer
import org.icpclive.resolver.visual.VisualConfigLoader
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

private val logger by getLogger()
private val jsonSerializer = Json { encodeDefaults = true }

fun Route.resolverController(
    service: ResolverService,
    awardRenderer: AwardRenderer,
    visual: VisualConfigLoader,
    auth: ResolverAuth,
) {
    get("/api/info") {
        call.respond(
            InfoDto(
                hostPasswordRequired = auth.passwordRequired(Role.HOST),
                viewPasswordRequired = auth.passwordRequired(Role.VIEWER),
            ),
        )
    }

    signIn("/api/host/token", Role.HOST, auth)
    signIn("/api/view/token", Role.VIEWER, auth)

    get("/api/award.svg") {
        if (auth.roleOf(call.request.queryParameters["token"]) == null) {
            call.respond(HttpStatusCode.Unauthorized, "sign in to see the award screens")
            return@get
        }
        val teamId = call.request.queryParameters["team"]

        val awardIds = call.request.queryParameters.getAll("award").orEmpty()
        if (teamId == null || awardIds.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, "`team` and at least one `award` are required")
            return@get
        }
        val result = service.teamResult(teamId)
        if (result == null) {
            call.respond(HttpStatusCode.NotFound, "unknown team `$teamId`")
            return@get
        }

        call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
        call.respondText(awardRenderer.render(result, awardIds), ContentType.Image.SVG)
    }

    webSocket("/api/resolver") {
        val role = auth.roleOf(call.request.queryParameters["token"])
        if (role == null) {
            logger.info { "Refusing a screen from ${call.request.local.remoteAddress}: no valid token" }
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "sign in again"))
            return@webSocket
        }
        val isHost = role == Role.HOST

        val pen = Mutex()

        suspend fun post(message: ServerMessage) = pen.withLock { sendMessage(message) }

        val who = if (isHost) "host" else "viewer"
        val from = call.request.local.remoteAddress
        val agent = call.request.headers[HttpHeaders.UserAgent] ?: "an unnamed client"
        logger.info { "A $who screen connected from $from: $agent" }

        post(ServerMessage.Hello(host = isHost))

        val heartbeat =
            launch {
                while (true) {
                    delay(HEARTBEAT)
                    post(ServerMessage.Tick)
                }
            }

        val styler =
            launch {
                visual.state.collect { post(ServerMessage.Visual(it)) }
            }

        val pacer =
            launch {
                service.speed.collect { post(ServerMessage.Speed(it)) }
            }

        val sender =
            launch {
                var sentPlanVersion = -1L
                var sentSteps = 0
                var sentStatus: ServerMessage.Status? = null
                service.state.collect { state ->
                    val status =
                        ServerMessage.Status(state.loading, state.message, state.stale, state.reloadEpoch)
                    if (status != sentStatus) {
                        sentStatus = status
                        post(status)
                    }
                    val plan = state.plan ?: return@collect
                    if (state.planVersion != sentPlanVersion) {
                        sentPlanVersion = state.planVersion
                        sentSteps = 0
                        post(ServerMessage.Plan(state.planVersion, awardRenderer.revision(), plan.board))
                    }
                    if (state.index > sentSteps) {
                        post(
                            ServerMessage.Steps(
                                version = state.planVersion,
                                from = sentSteps,
                                steps = plan.steps.subList(sentSteps, state.index),
                            ),
                        )
                        sentSteps = state.index
                    }
                    post(
                        ServerMessage.Position(
                            version = state.planVersion,
                            index = state.index,
                            total = plan.lastIndex,
                            animate = state.animate,
                        ),
                    )
                }
            }

        try {
            incoming.consumeEach { frame ->
                if (frame !is Frame.Text) return@consumeEach
                if (!isHost) {
                    logger.warning { "Ignoring a command from a viewer" }
                    return@consumeEach
                }
                when (val message = jsonSerializer.decodeFromString<ClientMessage>(frame.readText())) {
                    is ClientMessage.Nav -> service.navigate(message.action, message.animate, message.index)
                    is ClientMessage.Reload -> service.reload()
                    is ClientMessage.SetSpeed -> service.setSpeed(message.speed)
                }
            }
        } catch (_: ClosedReceiveChannelException) {
        } catch (_: CancellationException) {
        } catch (exc: IOException) {
            logger.info { "WebSocket closed: ${exc.message}" }
            cancel()
        } catch (exc: SerializationException) {
            logger.warning { "Bad command: ${exc.message}" }
        } finally {
            logger.info { "The $who screen from $from went away" }
            sender.cancel()
            pacer.cancel()
            styler.cancel()
            heartbeat.cancel()
        }
    }
}

private fun Route.signIn(
    path: String,
    role: Role,
    auth: ResolverAuth,
) {
    post(path) {
        val password =
            runCatching { jsonSerializer.decodeFromString<SignInDto>(call.receiveText()).password }.getOrNull()
        val token = auth.signIn(role, password)
        if (token == null) {
            call.respond(HttpStatusCode.Unauthorized, "wrong password")
            return@post
        }
        call.respond(TokenDto(token))
    }
}

private val HEARTBEAT = 5.seconds

private suspend fun io.ktor.server.websocket.DefaultWebSocketServerSession.sendMessage(message: ServerMessage) {
    send(jsonSerializer.encodeToString(message))
}
