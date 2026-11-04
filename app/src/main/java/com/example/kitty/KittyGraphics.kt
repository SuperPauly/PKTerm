package com.example.kitty

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Kitty Graphics Protocol support (https://sw.kovidgoyal.net/kitty/graphics-protocol/)
 * Handles direct image transmission, decoding, and placement in terminal cell space.
 */
object KittyGraphics {

    data class KittyImage(
        val id: Int,
        val bitmap: Bitmap,
        val startCol: Int,
        val startRow: Int,
        val cols: Int,
        val rows: Int
    )

    private val imageStore = ConcurrentHashMap<Int, Bitmap>()
    private val activePlacements = ConcurrentHashMap<Int, KittyImage>()
    private val chunkBuffer = StringBuilder()
    private var pendingControlData: Map<String, String>? = null

    fun parseGraphicsCommand(commandString: String, currentCursorCol: Int, currentCursorRow: Int): KittyImage? {
        val parts = commandString.split(";", limit = 2)
        val controlStr = parts[0]
        val payload = if (parts.size > 1) parts[1] else ""

        val controlMap = parseControlData(controlStr)
        val isMoreChunks = controlMap["m"] == "1"
        val imageId = controlMap["i"]?.toIntOrNull() ?: System.identityHashCode(payload)
        val action = controlMap["a"] ?: "t" // default 't' = transmit & display

        if (action == "d") {
            // Delete image
            controlMap["i"]?.toIntOrNull()?.let {
                imageStore.remove(it)
                activePlacements.remove(it)
                Unit
            }
            return null
        }

        chunkBuffer.append(payload)

        if (isMoreChunks) {
            pendingControlData = controlMap
            return null
        }

        // Final chunk received
        val fullControl = pendingControlData ?: controlMap
        pendingControlData = null
        val fullPayload = chunkBuffer.toString().trim()
        chunkBuffer.setLength(0)

        if (fullPayload.isEmpty()) return null

        try {
            val imageBytes = Base64.decode(fullPayload, Base64.DEFAULT)
            val format = fullControl["f"] ?: "100" // default PNG (100)
            val bitmap = when (format) {
                "100" -> BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                "32" -> decodeRgba(
                    imageBytes,
                    fullControl["s"]?.toIntOrNull() ?: 100,
                    fullControl["v"]?.toIntOrNull() ?: 100
                )
                else -> BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
            }

            if (bitmap != null) {
                imageStore[imageId] = bitmap
                val cols = fullControl["c"]?.toIntOrNull() ?: 10
                val rows = fullControl["r"]?.toIntOrNull() ?: 5
                val placement = KittyImage(
                    id = imageId,
                    bitmap = bitmap,
                    startCol = currentCursorCol,
                    startRow = currentCursorRow,
                    cols = cols,
                    rows = rows
                )
                activePlacements[imageId] = placement
                return placement
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    private fun decodeRgba(bytes: ByteArray, width: Int, height: Int): Bitmap? {
        if (width <= 0 || height <= 0 || bytes.size < width * height * 4) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        var byteIdx = 0
        for (i in 0 until width * height) {
            val r = bytes[byteIdx++].toInt() and 0xFF
            val g = bytes[byteIdx++].toInt() and 0xFF
            val b = bytes[byteIdx++].toInt() and 0xFF
            val a = bytes[byteIdx++].toInt() and 0xFF
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    private fun parseControlData(controlStr: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (item in controlStr.split(",")) {
            val kv = item.split("=", limit = 2)
            if (kv.size == 2) {
                map[kv[0].trim()] = kv[1].trim()
            }
        }
        return map
    }

    fun getActiveImages(): List<KittyImage> = activePlacements.values.toList()

    fun clear() {
        imageStore.clear()
        activePlacements.clear()
        chunkBuffer.setLength(0)
        pendingControlData = null
    }
}
