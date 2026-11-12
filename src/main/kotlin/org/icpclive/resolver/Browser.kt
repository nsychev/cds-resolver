package org.icpclive.resolver

import org.icpclive.cds.util.getLogger
import java.awt.Desktop
import java.net.URI

object Browser {
    private val logger by getLogger()

    fun open(url: String): Boolean {
        if (openWithDesktop(url) || openWithCommand(url)) {
            return true
        }
        logger.warning { "Could not open a browser, go to $url yourself" }
        return false
    }

    private fun openWithDesktop(url: String): Boolean =
        runCatching {
            if (!Desktop.isDesktopSupported()) return false
            val desktop = Desktop.getDesktop()
            if (!desktop.isSupported(Desktop.Action.BROWSE)) return false
            desktop.browse(URI(url))
            true
        }.getOrDefault(false)

    private fun openWithCommand(url: String): Boolean {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val command =
            when {
                os.contains("mac") -> listOf("open", url)
                os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
                else -> listOf("xdg-open", url)
            }
        return runCatching { ProcessBuilder(command).start() }.isSuccess
    }
}
