package com.example.core.terminal

object SecretRedactor {
    private val pemBlock = Regex("""-----BEGIN ([A-Z0-9 ]*PRIVATE KEY)-----[\s\S]*?-----END \1-----""")
    private val bearer = Regex("""(?i)\b(Bearer\s+)[A-Za-z0-9\-._~+/]{8,}=*""")
    private val knownKey = Regex(
        """\b(sk-[A-Za-z0-9_\-]{12,}|gh[pousr]_[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z\-_]{20,}|xox[baprs]-[A-Za-z0-9\-]{10,})\b"""
    )
    private val assignment = Regex(
        """(?i)\b(api[_-]?key|secret[_-]?key|access[_-]?token|auth[_-]?token|password|passwd)\s*([:=])\s*(['"]?)([^\s'"]{8,})\3"""
    )

    fun redactSecrets(input: String): String {
        val withoutPem = pemBlock.replace(input) { match ->
            val type = match.groupValues[1]
            "-----BEGIN $type-----\n[REDACTED]\n-----END $type-----"
        }
        val withoutBearer = bearer.replace(withoutPem) { "${it.groupValues[1]}[REDACTED]" }
        val withoutKnownKeys = knownKey.replace(withoutBearer, "[REDACTED_KEY]")
        return assignment.replace(withoutKnownKeys) { match ->
            val (key, separator, quote) = match.destructured
            "$key$separator$quote[REDACTED]$quote"
        }
    }
}
