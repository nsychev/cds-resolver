package org.icpclive.resolver

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.icpclive.cds.ContestUpdate
import org.icpclive.cds.InfoUpdate
import org.icpclive.cds.RunUpdate
import org.icpclive.resolver.api.ClientMessage
import org.icpclive.resolver.api.NavAction
import org.icpclive.resolver.api.ServerMessage
import org.icpclive.resolver.api.TokenDto
import org.icpclive.resolver.visual.VisualConfigLoader
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val HOST_PASSWORD = "let-me-in"
private const val VIEW_PASSWORD = "let-me-watch"

private val json = Json { ignoreUnknownKeys = true }

private fun contestFlow(): Flow<ContestUpdate> =
    buildList {
        add(InfoUpdate(TestContest.info()))
        TestContest.runs.forEach { add(RunUpdate(it)) }
    }.asFlow()

private fun ApplicationTestBuilder.install(
    hostPassword: String? = HOST_PASSWORD,
    viewPassword: String? = null,
    basePath: String = "",
) {
    application {
        resolverModule(
            service = ResolverService(contestFlow(), settleTime = 10.milliseconds),
            visual = VisualConfigLoader(Path("no-such-visual-config.json")),
            hostPassword = hostPassword,
            viewPassword = viewPassword,
            awardTemplate = null,
            configDirectory = Path("."),
            mediaDirectory = null,
            basePath = basePath,
        )
    }
}

private suspend fun io.ktor.client.HttpClient.signIn(
    role: String,
    password: String? = null,
    basePath: String = "",
): HttpResponse =
    post("$basePath/api/$role/token") {
        contentType(ContentType.Application.Json)
        setBody(if (password == null) "{}" else """{"password":"$password"}""")
    }

/** The token out of a sign-in response, or null when it was refused. */
private suspend fun io.ktor.client.HttpClient.tokenOrNull(
    role: String,
    password: String? = null,
    basePath: String = "",
): String? {
    val response = signIn(role, password, basePath)
    if (response.status == HttpStatusCode.Unauthorized) return null
    assertEquals(HttpStatusCode.OK, response.status)
    return json.decodeFromString<TokenDto>(response.bodyAsText()).token
}

private suspend fun io.ktor.client.HttpClient.token(
    role: String,
    password: String? = null,
    basePath: String = "",
): String = assertNotNull(tokenOrNull(role, password, basePath), "expected $role to be let in")

/** An award screen exists only once the plan is built, which takes a moment after startup. */
private suspend fun io.ktor.client.HttpClient.awaitAward(url: String): HttpStatusCode {
    repeat(100) {
        val status = get(url).status
        if (status != HttpStatusCode.NotFound) return status
        delay(50.milliseconds)
    }
    return HttpStatusCode.NotFound
}

class ApiTest {
    @Test
    fun `info says which passwords are needed`() =
        testApplication {
            install(viewPassword = VIEW_PASSWORD)
            val body = client.get("/api/info").bodyAsText()
            assertTrue(body.contains("\"hostPasswordRequired\":true"), body)
            assertTrue(body.contains("\"viewPasswordRequired\":true"), body)
        }

    @Test
    fun `a token is handed out for a role with no password`() =
        testApplication {
            install(hostPassword = null)
            assertNotNull(client.tokenOrNull("host"))
            assertNotNull(client.tokenOrNull("view"))
        }

    @Test
    fun `the host token needs the host password`() =
        testApplication {
            install()
            assertNull(client.tokenOrNull("host"))
            assertNull(client.tokenOrNull("host", "nope"))
            assertNotNull(client.tokenOrNull("host", HOST_PASSWORD))
        }

    @Test
    fun `the view token needs the view password, and the host password opens it too`() =
        testApplication {
            install(viewPassword = VIEW_PASSWORD)
            assertNull(client.tokenOrNull("view"))
            assertNull(client.tokenOrNull("view", "nope"))
            assertNotNull(client.tokenOrNull("view", VIEW_PASSWORD))
            assertNotNull(client.tokenOrNull("view", HOST_PASSWORD))
        }

    @Test
    fun `a viewer gets the standings but cannot drive them`() =
        testApplication {
            install()
            val client = createClient { install(WebSockets) }
            client.webSocket("/api/resolver") {
                val hello = receiveMessage<ServerMessage.Hello>()
                assertFalse(hello.host)

                val position = awaitPosition()
                assertEquals(0, position.index)
                assertTrue(position.total > 0)

                sendText(json.encodeToString<ClientMessage>(ClientMessage.Nav(NavAction.NEXT)))
                // The command is ignored, so no new position ever arrives.
                assertFalse(hasAnotherPosition())
            }
        }

    @Test
    fun `the host drives the standings and steps arrive one by one`() =
        testApplication {
            install()
            val client = createClient { install(WebSockets) }
            val token = client.token("host", HOST_PASSWORD)

            client.webSocket("/api/resolver?token=$token") {
                val hello = receiveMessage<ServerMessage.Hello>()
                assertTrue(hello.host)

                val plan = receiveMessage<ServerMessage.Plan>()
                assertEquals(listOf("t2", "t1", "t3", "t4"), plan.plan.order)
                assertTrue(plan.plan.totalSteps > 0)

                assertEquals(0, awaitPosition().index)

                sendText(json.encodeToString<ClientMessage>(ClientMessage.Nav(NavAction.NEXT)))
                val steps = receiveMessage<ServerMessage.Steps>()
                assertEquals(0, steps.from)
                assertEquals(1, steps.steps.size)
                assertEquals(1, awaitPosition().index)

                sendText(json.encodeToString<ClientMessage>(ClientMessage.Nav(NavAction.END)))
                val rest = receiveMessage<ServerMessage.Steps>()
                assertEquals(1, rest.from)
                val end = awaitPosition()
                assertEquals(plan.plan.totalSteps, end.index)
            }
        }

    @Test
    fun `a view password keeps a screen without a token out of the standings`() =
        testApplication {
            install(viewPassword = VIEW_PASSWORD)
            val client = createClient { install(WebSockets) }

            client.webSocket("/api/resolver") {
                // Refused after the upgrade, with a code the page can tell from a dead network.
                val reason = closeReason.await()
                assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, reason?.code)
            }
            client.webSocket("/api/resolver?token=not-a-token") {
                assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, closeReason.await()?.code)
            }

            val token = client.token("view", VIEW_PASSWORD)
            client.webSocket("/api/resolver?token=$token") {
                val hello = receiveMessage<ServerMessage.Hello>()
                assertFalse(hello.host)
                assertTrue(awaitPosition().total > 0)
            }
        }

    @Test
    fun `an award screen is a spoiler too, so it needs a token when the view is closed`() =
        testApplication {
            install(viewPassword = VIEW_PASSWORD)
            val award = "/api/award.svg?team=t2&award=gold-medal"
            assertEquals(HttpStatusCode.Unauthorized, client.get(award).status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("$award&token=not-a-token").status)

            val token = client.token("view", VIEW_PASSWORD)
            assertEquals(HttpStatusCode.OK, client.awaitAward("$award&token=$token"))
        }

    @Test
    fun `an open view serves the award screens to anybody`() =
        testApplication {
            install()
            assertEquals(HttpStatusCode.OK, client.awaitAward("/api/award.svg?team=t2&award=gold-medal"))
        }

    @Test
    fun `a base path moves the whole app under it`() =
        testApplication {
            install(basePath = "/resolver")

            assertEquals(HttpStatusCode.OK, client.get("/resolver/api/info").status)
            assertEquals(HttpStatusCode.OK, client.awaitAward("/resolver/api/award.svg?team=t2&award=gold-medal"))
            assertNotNull(client.tokenOrNull("host", HOST_PASSWORD, basePath = "/resolver"))

            val client = createClient { install(WebSockets) }
            val token = client.token("host", HOST_PASSWORD, basePath = "/resolver")
            client.webSocket("/resolver/api/resolver?token=$token") {
                assertTrue(receiveMessage<ServerMessage.Hello>().host)
            }
        }

    @Test
    fun `nothing of the app is left at the root when it is mounted on a prefix`() =
        testApplication {
            install(basePath = "/resolver")
            // The proxy is expected to pass the prefix through, so a request without it is not
            // this app's: answering it would hide a misconfigured proxy behind a working page.
            assertEquals(HttpStatusCode.NotFound, client.get("/api/info").status)
            assertEquals(HttpStatusCode.NotFound, client.post("/api/host/token").status)
        }

    @Test
    fun `every screen is served the page, pointed at the base path`() =
        testApplication {
            install(basePath = "/resolver")
            for (path in listOf("/resolver", "/resolver/", "/resolver/host", "/resolver/anything")) {
                val body = client.get(path).bodyAsText()
                assertContains(body, "<base href=\"/resolver/\">", message = "the page at $path")
                assertContains(body, "./assets/", message = "the page at $path")
            }
        }

    @Test
    fun `at the root the page points at the root`() =
        testApplication {
            install()
            assertContains(client.get("/host").bodyAsText(), "<base href=\"/\">")
        }
}

private suspend fun io.ktor.websocket.WebSocketSession.sendText(text: String) = send(Frame.Text(text))

private suspend inline fun <reified T : ServerMessage> io.ktor.websocket.WebSocketSession.receiveMessage(): T =
    withTimeout(10.seconds) {
        while (true) {
            val frame = incoming.receive()
            if (frame !is Frame.Text) continue
            val message = json.decodeFromString<ServerMessage>(frame.readText())
            if (message is T) return@withTimeout message
        }
        error("unreachable")
    }

private suspend fun io.ktor.websocket.WebSocketSession.awaitPosition(): ServerMessage.Position = receiveMessage<ServerMessage.Position>()

private suspend fun io.ktor.websocket.WebSocketSession.hasAnotherPosition(): Boolean =
    try {
        withTimeout(500.milliseconds) {
            while (true) {
                val frame = incoming.receive()
                if (frame !is Frame.Text) continue
                if (json.decodeFromString<ServerMessage>(frame.readText()) is ServerMessage.Position) {
                    return@withTimeout true
                }
            }
            false
        }
    } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
        false
    }
