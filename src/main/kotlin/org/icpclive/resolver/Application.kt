package org.icpclive.resolver

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import org.icpclive.cds.adapters.addComputedData
import org.icpclive.cds.cli.CdsCommandLineOptions
import org.icpclive.cds.util.getLogger
import org.icpclive.resolver.visual.VisualConfigLoader
import java.util.concurrent.CountDownLatch
import kotlin.io.path.exists

object Application : CliktCommand("resolver") {
    override val printHelpOnEmptyArgs = true

    private val cdsSettings by CdsCommandLineOptions()
    private val resolverSettings by ResolverOptions()

    override fun run() {
        if (resolverSettings.local && resolverSettings.port != null) {
            throw UsageError("--local picks a free port itself, so it cannot be combined with --port")
        }

        val configDirectory = cdsSettings.configDirectory
        val mediaDirectory =
            resolverSettings.mediaDirectory
                ?: configDirectory.resolve("media").takeIf { it.exists() }

        val visual =
            VisualConfigLoader(
                path = resolverSettings.visualConfig ?: configDirectory.resolve("visual-config.json"),
                basePath = resolverSettings.basePath,
            )

        val cds = cdsSettings.toFlow().addComputedData { submissionResultsAfterFreeze = true }

        val service =
            ResolverService(
                cds = cds,
                group = resolverSettings.group,
            )

        val server =
            embeddedServer(
                Netty,
                configure = {
                    connector {
                        port = if (resolverSettings.local) 0 else resolverSettings.port ?: DEFAULT_PORT
                        if (resolverSettings.local) {
                            host = "127.0.0.1"
                        }
                    }
                    callGroupSize = parallelism * 2
                    runningLimit = parallelism * 16
                },
            ) {
                resolverModule(
                    service = service,
                    visual = visual,
                    hostPassword = resolverSettings.hostPassword,
                    viewPassword = resolverSettings.viewPassword,
                    awardTemplate = resolverSettings.awardTemplate,
                    configDirectory = configDirectory,
                    mediaDirectory = mediaDirectory,
                    basePath = resolverSettings.basePath,
                )
            }

        val stopped = CountDownLatch(1)
        server.monitor.subscribe(ApplicationStopped) { stopped.countDown() }
        server.start(wait = false)

        val port = runBlocking { server.engine.resolvedConnectors().first().port }
        val url = "http://localhost:$port${resolverSettings.basePath}"
        logger.info { "  Control the resolver: $url$HOST_PATH" }
        logger.info { "  Spectator view:       $url/" }
        if (resolverSettings.local) {
            Browser.open("$url$HOST_PATH")
        }

        stopped.await()
    }

    private const val HOST_PATH = "/host"

    private val logger by getLogger()
}

fun main(args: Array<String>) {
    Application.main(args)
}
