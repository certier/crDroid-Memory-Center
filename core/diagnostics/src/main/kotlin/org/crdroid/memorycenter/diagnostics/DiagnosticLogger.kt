package org.crdroid.memorycenter.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

/** Severity of a Memory Center diagnostic event. */
@Serializable
enum class DiagnosticLevel {
    INFO,
    WARN,
    ERROR,
    AUDIT,
}

/** Single structured diagnostic or policy audit record. */
@Serializable
data class DiagnosticEvent(
    val timestampEpochMs: Long,
    val level: DiagnosticLevel,
    val component: String,
    val action: String,
    val message: String,
    val metadata: Map<String, String> = emptyMap(),
)

/**
 * Thread-safe bounded ring-buffer logger and report exporter for troubleshooting and auditability.
 */
class DiagnosticLogger(
    private val maxEntries: Int = 500,
    private val sink: ((DiagnosticEvent) -> Unit)? = null,
) {
    private val lock = Any()
    private val buffer = ArrayDeque<DiagnosticEvent>(maxEntries)
    private val _events = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val events: StateFlow<List<DiagnosticEvent>> = _events.asStateFlow()

    private val json =
        Json {
            prettyPrint = true
            encodeDefaults = true
        }

    fun log(
        level: DiagnosticLevel,
        component: String,
        action: String,
        message: String,
        metadata: Map<String, String> = emptyMap(),
        timestampEpochMs: Long = System.currentTimeMillis(),
    ) {
        val event =
            DiagnosticEvent(
                timestampEpochMs = timestampEpochMs,
                level = level,
                component = component,
                action = action,
                message = message,
                metadata = metadata,
            )
        synchronized(lock) {
            if (buffer.size >= maxEntries) {
                buffer.removeFirst()
            }
            buffer.addLast(event)
            _events.value = buffer.toList()
        }
        sink?.invoke(event)
    }

    fun info(
        component: String,
        action: String,
        message: String,
        metadata: Map<String, String> = emptyMap(),
    ) = log(DiagnosticLevel.INFO, component, action, message, metadata)

    fun warn(
        component: String,
        action: String,
        message: String,
        metadata: Map<String, String> = emptyMap(),
    ) = log(DiagnosticLevel.WARN, component, action, message, metadata)

    fun error(
        component: String,
        action: String,
        message: String,
        metadata: Map<String, String> = emptyMap(),
    ) = log(DiagnosticLevel.ERROR, component, action, message, metadata)

    fun audit(
        component: String,
        action: String,
        message: String,
        metadata: Map<String, String> = emptyMap(),
    ) = log(DiagnosticLevel.AUDIT, component, action, message, metadata)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _events.value = emptyList()
        }
    }

    /** Exports the current diagnostic log and optional header properties as JSON. */
    fun exportJson(deviceSummary: Map<String, String> = emptyMap()): String {
        val payload =
            DiagnosticExport(
                generatedAtIso = Instant.now().toString(),
                deviceSummary = deviceSummary,
                events = _events.value,
            )
        return json.encodeToString(payload)
    }
}

@Serializable
private data class DiagnosticExport(
    val generatedAtIso: String,
    val deviceSummary: Map<String, String>,
    val events: List<DiagnosticEvent>,
)
