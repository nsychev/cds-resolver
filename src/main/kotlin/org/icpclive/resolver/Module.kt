package org.icpclive.resolver

import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.content.CachingOptions
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.http.content.staticFiles
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.cachingheaders.CachingHeaders
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.condition
import io.ktor.server.plugins.compression.deflate
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.identity
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.uri
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.websocket.WebSocketDeflateExtension
import kotlinx.serialization.json.Json
import org.icpclive.cds.util.getLogger
import org.icpclive.resolver.api.resolverController
import org.icpclive.resolver.auth.ResolverAuth
import org.icpclive.resolver.auth.Role
import org.icpclive.resolver.award.AwardRenderer
import org.icpclive.resolver.visual.VisualConfigLoader
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

private val logger by getLogger()

fun Application.resolverModule(
    service: ResolverService,
    visual: VisualConfigLoader,
    hostPassword: String? = null,
    viewPassword: String? = null,
    awardTemplate: Path?,
    configDirectory: Path,
    mediaDirectory: Path?,
    basePath: String = "",
) {
    val auth = ResolverAuth(hostPassword = hostPassword, viewPassword = viewPassword)
    val awardRenderer =
        AwardRenderer(
            explicitTemplate = awardTemplate,
            configDirectory = configDirectory,
            visual = visual,
            basePath = basePath,
        )

    install(CallLogging)
    install(Compression) {
        // Worth compressing: the bundle and everything the api says. Everything else is either
        // already compressed (images, fonts) or too small to pay for a pass.
        gzip {
            condition { isCompressible(basePath, request.uri) }
        }
        deflate {
            condition { isCompressible(basePath, request.uri) }
        }
        identity()
    }

    install(ContentNegotiation) {
        json(Json { encodeDefaults = true })
    }

    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 15.seconds
        maxFrameSize = 64L * 1024 * 1024
        extensions {
            install(WebSocketDeflateExtension)
        }
    }

    if (!auth.passwordRequired(Role.HOST)) {
        logger.warning { "--host-password is not set, /host is open to everyone" }
    }

    service.launchIn(this)
    visual.launchIn(this)

    routing {
        route(basePath) {
            resolverController(service, awardRenderer, visual, auth)

            if (mediaDirectory != null && mediaDirectory.exists()) {
                logger.info { "Serving $mediaDirectory as $basePath/media" }
                route("/media") {
                    install(CachingHeaders) {
                        options { _, _ -> CachingOptions(CacheControl.MaxAge(maxAgeSeconds = 1.hours.inWholeSeconds.toInt())) }
                    }
                    staticFiles("", mediaDirectory.toFile())
                }
            }

            frontend(basePath)
        }
    }
}

/** Whether a response is worth compressing, named by the path it is served at. */
private fun isCompressible(
    basePath: String,
    uri: String,
): Boolean = uri.startsWith("$basePath/assets/") || uri.startsWith("$basePath/api/")

private fun Route.frontend(basePath: String) {
    val page = indexHtml(basePath)

    route("/assets") {
        install(CachingHeaders) {
            options { _, _ -> CachingOptions(CacheControl.MaxAge(maxAgeSeconds = 365.days.inWholeSeconds.toInt())) }
        }
        staticResources("", "frontend/assets")
    }

    if (page == null) {
        logger.info { "No frontend in this build; run the vite dev server and let it proxy here" }
    }

    get("{...}") {
        if (page == null) {
            call.respondText("No frontend in this build.", ContentType.Text.Plain)
            return@get
        }
        call.respondText(page, ContentType.Text.Html)
    }
}

private fun indexHtml(basePath: String): String? {
    val raw =
        object {}.javaClass.classLoader
            .getResourceAsStream("frontend/index.html")
            ?.use { it.readBytes().decodeToString() }
            ?: return null
    val tag = "<base href=\"$basePath/\">"
    if (!raw.contains("<head>")) {
        logger.error { "frontend/index.html has no <head>, serving it without $tag" }
        return raw
    }
    return raw.replaceFirst("<head>", "<head>\n    $tag")
}
