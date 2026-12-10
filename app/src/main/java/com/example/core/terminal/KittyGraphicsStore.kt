package com.example.core.terminal

class KittyGraphicsStore<Image : Any>(
    private val budgetBytes: Int = DEFAULT_BUDGET_BYTES,
    private val sizeBytes: (Image) -> Int,
) {
    data class Placement<Image>(val id: Int, val image: Image, val control: Map<String, String>)

    private val entries = LinkedHashMap<Int, Placement<Image>>()

    @Volatile private var snapshot = emptyList<Placement<Image>>()
    private var usedBytes = 0L
    private var nextId = -1
    private var pending: Map<String, String>? = null
    private val chunks = StringBuilder()
    private var discarding = false
    private var closed = false

    @Synchronized
    fun transmit(command: String, decode: (Map<String, String>, String) -> Image?): Placement<Image>? {
        if (closed) return null
        val control = command.substringBefore(';').split(',').mapNotNull {
            val pair = it.split('=', limit = 2)
            if (pair.size == 2) pair[0].trim() to pair[1].trim() else null
        }.toMap()
        return if (control["a"] == "d") {
            control["i"]?.toIntOrNull()?.let(::remove)
            snapshot = entries.values.toList()
            null
        } else {
            appendChunk(command.substringAfter(';', ""), control)?.let { (metadata, payload) ->
                decode(metadata, payload)?.let { place(it, metadata) }
            }
        }
    }

    private fun place(image: Image, control: Map<String, String>): Placement<Image>? {
        val size = sizeBytes(image)
        if (size !in 1..budgetBytes) return null
        val id = control["i"]?.toIntOrNull() ?: nextId--
        remove(id)
        while (usedBytes + size > budgetBytes) remove(entries.keys.first())
        val placement = Placement(id, image, control)
        entries[id] = placement
        usedBytes += size
        snapshot = entries.values.toList()
        return placement
    }

    private fun appendChunk(payload: String, control: Map<String, String>): Pair<Map<String, String>, String>? {
        val more = control["m"] == "1"
        val limit = budgetBytes.toLong() * BASE64_SCALE / BASE64_GROUP + BASE64_SCALE
        if (discarding || chunks.length.toLong() + payload.length > limit) {
            discarding = more
            chunks.setLength(0)
            pending = null
            return null
        }
        chunks.append(payload)
        return if (more) {
            if (pending == null) pending = control
            null
        } else {
            val fullControl = pending ?: control
            pending = null
            val fullPayload = chunks.toString().trim()
            chunks.setLength(0)
            if (fullPayload.isEmpty()) null else fullControl to fullPayload
        }
    }

    private fun remove(id: Int) {
        entries.remove(id)?.let { usedBytes -= sizeBytes(it.image) }
    }

    fun images(): List<Placement<Image>> = snapshot

    @Synchronized
    internal fun resetPendingTransmission() {
        chunks.clear()
        chunks.trimToSize()
        pending = null
        discarding = false
    }

    @Synchronized
    fun close() {
        closed = true
        entries.clear()
        snapshot = emptyList()
        usedBytes = 0
        resetPendingTransmission()
    }

    companion object {
        const val DEFAULT_BUDGET_BYTES = 32 * 1024 * 1024
        private const val BASE64_SCALE = 4
        private const val BASE64_GROUP = 3
    }
}
