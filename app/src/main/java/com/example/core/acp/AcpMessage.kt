package com.example.core.acp

import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolError
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** ACP JSON-RPC 2.0 frame. Ids stay raw primitives so replies echo them unchanged. */
sealed interface AcpMessage {
    data class Notification(val method: String, val params: JsonObject? = null) : AcpMessage

    data class Request(val id: JsonPrimitive, val method: String, val params: JsonObject? = null) : AcpMessage

    data class Response(val id: JsonPrimitive?, val result: JsonObject?) : AcpMessage

    data class Failure(val id: JsonPrimitive?, val code: Int, val message: String) : AcpMessage
}

/** Pure newline-delimited JSON-RPC 2.0 codec: one frame per line, no IO. */
object AcpCodec {
    private const val VERSION = "2.0"
    private const val SNIPPET_CHARS = 80
    private const val INTERNAL_ERROR = -32603

    fun decode(line: String): Outcome<AcpMessage, ProtocolError> = try {
        val obj = Json.parseToJsonElement(line) as? JsonObject
        val message = obj?.takeIf { it.text("jsonrpc") == VERSION }?.let(::toMessage)
        if (message != null) Outcome.Ok(message) else malformed("Not a JSON-RPC 2.0 message", line)
    } catch (e: SerializationException) {
        malformed(e.message ?: "Invalid JSON", line)
    }

    /** Single-line JSON without the trailing newline; the transport appends it. */
    fun encode(message: AcpMessage): String = buildJsonObject {
        put("jsonrpc", VERSION)
        when (message) {
            is AcpMessage.Notification -> {
                put("method", message.method)
                message.params?.let { put("params", it) }
            }
            is AcpMessage.Request -> {
                put("id", message.id)
                put("method", message.method)
                message.params?.let { put("params", it) }
            }
            is AcpMessage.Response -> {
                put("id", message.id ?: JsonNull)
                put("result", message.result ?: JsonObject(emptyMap()))
            }
            is AcpMessage.Failure -> {
                put("id", message.id ?: JsonNull)
                put(
                    "error",
                    buildJsonObject {
                        put("code", message.code)
                        put("message", message.message)
                    },
                )
            }
        }
    }.toString()

    private fun toMessage(obj: JsonObject): AcpMessage? {
        val id = (obj["id"] as? JsonPrimitive)?.takeUnless { it is JsonNull }
        val method = obj.text("method")
        val params = obj["params"] as? JsonObject
        val error = obj["error"] as? JsonObject
        return when {
            method != null && id != null -> AcpMessage.Request(id, method, params)
            method != null -> AcpMessage.Notification(method, params)
            error != null -> AcpMessage.Failure(
                id,
                error.text("code")?.toIntOrNull() ?: INTERNAL_ERROR,
                error.text("message").orEmpty(),
            )
            "result" in obj -> AcpMessage.Response(id, obj["result"] as? JsonObject)
            else -> null
        }
    }

    private fun malformed(reason: String, line: String): Outcome<Nothing, ProtocolError> =
        Outcome.Err(ProtocolError.MalformedFrame(reason, line.take(SNIPPET_CHARS)))
}

/** Client-to-agent frames. */
object AcpRequests {
    private const val PROTOCOL_VERSION = 1

    fun initialize(id: Int): AcpMessage.Request = AcpMessage.Request(
        JsonPrimitive(id),
        "initialize",
        buildJsonObject {
            put("protocolVersion", PROTOCOL_VERSION)
            put("clientCapabilities", JsonObject(emptyMap()))
        },
    )

    fun newSession(id: Int, cwd: String): AcpMessage.Request = AcpMessage.Request(
        JsonPrimitive(id),
        "session/new",
        buildJsonObject {
            put("cwd", cwd)
            put("mcpServers", buildJsonArray {})
        },
    )

    fun cancel(sessionId: String): AcpMessage.Notification =
        AcpMessage.Notification("session/cancel", buildJsonObject { put("sessionId", sessionId) })

    fun prompt(id: Int, sessionId: String, text: String): AcpMessage.Request = AcpMessage.Request(
        JsonPrimitive(id),
        "session/prompt",
        buildJsonObject {
            put("sessionId", sessionId)
            put(
                "prompt",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", text)
                        },
                    )
                },
            )
        },
    )
}

internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
