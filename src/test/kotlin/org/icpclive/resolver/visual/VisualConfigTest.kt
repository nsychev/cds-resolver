package org.icpclive.resolver.visual

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class VisualConfigTest {
    @Test
    fun `a file only has to mention what it changes`() {
        val config =
            parse(
                """
                {
                  // Comments are allowed, this is a file people edit in a hurry.
                  "background": "#ffffff",
                  "cells": { "pending": "#ffd166" },
                }
                """.trimIndent(),
            )
        assertEquals("#ffffff", config.background)
        assertEquals("#ffd166", config.cells.pending)
        assertEquals(VisualConfig().cells.solved, config.cells.solved, "untouched fields keep the default")
        assertEquals(VisualConfig().rows, config.rows)
    }

    @Test
    fun `custom css is taken as a list of lines or as one string`() {
        // Writing an @font-face on one JSON line is miserable, so the file takes either.
        val lines =
            parse(
                """
                { "css": ["@font-face {", "  font-family: 'X';", "}"] }
                """.trimIndent(),
            )
        assertEquals(3, lines.css.size)
        assertEquals("@font-face {\n  font-family: 'X';\n}", lines.css.joinToString("\n"))

        val one = parse("""{ "css": "body { letter-spacing: 1px }" }""")
        assertEquals(listOf("body { letter-spacing: 1px }"), one.css)

        assertEquals(emptyList(), VisualConfig().css, "a contest that wants none has none")
    }

    @Test
    fun `nonsense is reported rather than drawn`() {
        assertTrue(VisualConfig(rowStripes = listOf("#111", "#222", "#333")).validate().isNotEmpty())
        assertTrue(VisualConfig(fontScale = 0.0).validate().isNotEmpty())
        assertTrue(VisualConfig(headerScale = 9.0).validate().isNotEmpty())
        assertTrue(VisualConfig().validate().isEmpty())
    }

    @Test
    fun `a broken file never replaces a working one`() =
        runBlocking {
            val directory = Files.createTempDirectory("resolver-visual")
            val path = directory.resolve("visual-config.json")
            path.writeText("""{"background": "#123456"}""")

            val loader = VisualConfigLoader(path)
            val job = launch { loader.launchIn(this) }

            try {
                val good =
                    withTimeoutOrNull(15.seconds) {
                        loader.state.first { it.config.background == "#123456" }
                    }
                assertNotNull(good, "the file should have been picked up")
                assertNull(good.error)

                path.writeText("""{"background": not json at all""")
                val broken = withTimeoutOrNull(15.seconds) { loader.state.first { it.error != null } }
                assertNotNull(broken, "a parse error should have been reported")
                assertEquals("#123456", broken.config.background, "the screens keep the last good look")
            } finally {
                job.cancel()
            }
            Unit
        }

    private fun parse(text: String): VisualConfig {
        val directory = Files.createTempDirectory("resolver-visual")
        val path = directory.resolve("visual-config.json")
        path.writeText(text)
        val loader = VisualConfigLoader(path)
        loader.readNow()
        return loader.current
    }
}
