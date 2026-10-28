package com.example.data.ssh

import java.net.URI
import java.util.UUID

enum class PortForwardDirection(val flag: String, val label: String) {
    LOCAL("-L", "Local (-L)"),
    REMOTE("-R", "Remote (-R)")
}

data class PortForwardRule(
    val id: String = UUID.randomUUID().toString(),
    val direction: PortForwardDirection = PortForwardDirection.LOCAL,
    val bindHost: String = "127.0.0.1",
    val bindPort: Int,
    val targetHost: String = "127.0.0.1",
    val targetPort: Int,
    val label: String = "",
    val active: Boolean = true,
    val assignedPort: Int = bindPort
) {
    fun toCliSpec(): String = "${direction.flag} $bindHost:$assignedPort:$targetHost:$targetPort"

    val localPreviewUrl: String?
        get() = if (direction == PortForwardDirection.LOCAL && assignedPort in 1..65535) {
            "http://127.0.0.1:$assignedPort/"
        } else {
            null
        }
}

object PortForwardValidator {
    private val ALLOWED_BIND_HOSTS = setOf("127.0.0.1", "localhost", "0.0.0.0", "::1")
    private val HOSTNAME_REGEX = Regex("^[a-zA-Z0-9._-]+$")

    fun validateRule(
        direction: PortForwardDirection,
        bindHost: String,
        bindPort: Int,
        targetHost: String,
        targetPort: Int
    ): Result<PortForwardRule> {
        val cleanBindHost = bindHost.trim().ifEmpty { "127.0.0.1" }
        val cleanTargetHost = targetHost.trim().ifEmpty { "127.0.0.1" }

        if (cleanBindHost !in ALLOWED_BIND_HOSTS && !HOSTNAME_REGEX.matches(cleanBindHost)) {
            return Result.failure(IllegalArgumentException("Invalid bind host: $cleanBindHost"))
        }
        val minBindPort = if (direction == PortForwardDirection.LOCAL) 0 else 1
        if (bindPort !in minBindPort..65535) {
            return Result.failure(IllegalArgumentException("Bind port must be between $minBindPort and 65535"))
        }
        if (!HOSTNAME_REGEX.matches(cleanTargetHost) && cleanTargetHost != "::1") {
            return Result.failure(IllegalArgumentException("Invalid target host: $cleanTargetHost"))
        }
        if (targetPort !in 1..65535) {
            return Result.failure(IllegalArgumentException("Target port must be between 1 and 65535"))
        }

        return Result.success(
            PortForwardRule(
                direction = direction,
                bindHost = cleanBindHost,
                bindPort = bindPort,
                targetHost = cleanTargetHost,
                targetPort = targetPort,
                assignedPort = bindPort
            )
        )
    }

    /**
     * Parses OpenSSH-style port forward strings such as:
     * - `-L 3000:localhost:3000`
     * - `-R 8080:127.0.0.1:80`
     * - `127.0.0.1:5173:localhost:5173`
     * - `3000:localhost:3000`
     * - `3000:3000`
     */
    fun parseSpec(
        rawSpec: String,
        defaultDirection: PortForwardDirection = PortForwardDirection.LOCAL,
        label: String = ""
    ): Result<PortForwardRule> {
        val trimmed = rawSpec.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Port forward specification cannot be empty"))
        }

        var direction = defaultDirection
        var body = trimmed
        when {
            trimmed.startsWith("-L", ignoreCase = true) -> {
                direction = PortForwardDirection.LOCAL
                body = trimmed.substring(2).trim()
            }
            trimmed.startsWith("-R", ignoreCase = true) -> {
                direction = PortForwardDirection.REMOTE
                body = trimmed.substring(2).trim()
            }
        }

        val parts = body.split(':').map { it.trim() }.filter { it.isNotEmpty() }
        val (bindHost, bindPortStr, targetHost, targetPortStr) = when (parts.size) {
            2 -> listOf("127.0.0.1", parts[0], "127.0.0.1", parts[1])
            3 -> listOf("127.0.0.1", parts[0], parts[1], parts[2])
            4 -> listOf(parts[0], parts[1], parts[2], parts[3])
            else -> return Result.failure(
                IllegalArgumentException("Expected [bind_address:]port:host:hostport or port:hostport")
            )
        }

        val bindPort = bindPortStr.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid bind port: $bindPortStr"))
        val targetPort = targetPortStr.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid target port: $targetPortStr"))

        return validateRule(
            direction = direction,
            bindHost = bindHost,
            bindPort = bindPort,
            targetHost = targetHost,
            targetPort = targetPort
        ).map { it.copy(label = label.ifBlank { "${direction.flag} :$bindPort → $targetHost:$targetPort" }) }
    }

    /**
     * Enforces locked-down in-app preview security: only `http://127.0.0.1:<port>` or
     * `http://localhost:<port>` URLs matching an active local port forward are allowed.
     */
    fun isAllowedLocalPreviewUrl(url: String, allowedPorts: Set<Int> = emptySet()): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            if (host != "127.0.0.1" && host != "localhost") return false
            val port = uri.port
            if (port !in 1..65535) return false
            allowedPorts.isEmpty() || port in allowedPorts
        } catch (_: Exception) {
            false
        }
    }
}
