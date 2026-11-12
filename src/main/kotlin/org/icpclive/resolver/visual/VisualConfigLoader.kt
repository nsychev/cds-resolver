package org.icpclive.resolver.visual

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.icpclive.cds.util.fileContentFlow
import org.icpclive.cds.util.getLogger
import org.icpclive.resolver.withMediaUnder
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

class VisualConfigLoader(
    private val path: Path,
    /** `--base-path`, which the `@font-face` urls in the config have to be moved under. */
    private val basePath: String = "",
) {
    private val _state = MutableStateFlow(VisualConfigState(VisualConfig()))
    val state: StateFlow<VisualConfigState> = _state.asStateFlow()

    val current: VisualConfig get() = _state.value.config

    fun launchIn(scope: CoroutineScope) {
        // Read once up front so the first screen to connect is already styled, then keep watching.
        readNow()
        scope.launch {
            fileContentFlow(path, noData = null) { it.readBytes().decodeToString() }
                .collect(::apply)
        }
    }

    /** Reads the file synchronously, ignoring the watcher. */
    fun readNow() {
        apply(if (path.isRegularFile()) runCatching { path.readText() }.getOrNull() else null)
    }

    private fun apply(text: String?) {
        if (text == null) {
            logger.info { "No $path, using the built-in look" }
            _state.value = VisualConfigState(VisualConfig())
            return
        }

        val parsed =
            try {
                json.decodeFromString<VisualConfig>(text)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val message = e.message ?: e::class.simpleName ?: "cannot be read"
                logger.error { "Ignoring $path: $message" }
                _state.value = _state.value.copy(error = "${path.fileName}: $message")
                return
            }

        val problems = parsed.validate()
        if (problems.isNotEmpty()) {
            logger.error { "Ignoring $path: ${problems.joinToString("; ")}" }
            _state.value = _state.value.copy(error = "${path.fileName}: ${problems.joinToString("; ")}")
            return
        }

        logger.info { "Loaded $path" }
        _state.value = VisualConfigState(parsed.copy(css = parsed.css.map { withMediaUnder(basePath, it) }))
    }

    private companion object {
        val logger by getLogger()

        // Comments and trailing commas are allowed: this is a file people edit by hand, in a hurry.
        val json =
            Json {
                isLenient = true
                allowComments = true
                allowTrailingComma = true
                ignoreUnknownKeys = false
            }
    }
}
