package com.example.kitty

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.core.terminal.KittyGraphicsStore

internal data class KittyImage(
    val bitmap: Bitmap,
    val startCol: Int,
    val startRow: Int,
    val cols: Int,
    val rows: Int,
)

private const val BYTES_PER_PIXEL = 4
private const val DEFAULT_RAW_DIMENSION = 100
private const val DEFAULT_CELL_WIDTH = 10
private const val DEFAULT_CELL_HEIGHT = 5
private const val CHANNEL_MASK = 0xFF
private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

internal fun decodeKittyImage(control: Map<String, String>, payload: String, col: Int, row: Int): KittyImage? {
    val bytes = try {
        Base64.decode(payload, Base64.DEFAULT)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val bitmap = if (control["f"] == "32") {
        decodeRgba(bytes, control["s"]?.toIntOrNull() ?: DEFAULT_RAW_DIMENSION, control["v"]?.toIntOrNull() ?: DEFAULT_RAW_DIMENSION)
    } else {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (fitsBudget(options.outWidth, options.outHeight)) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
    }
    return bitmap?.let {
        KittyImage(it, col, row, control["c"]?.toIntOrNull() ?: DEFAULT_CELL_WIDTH, control["r"]?.toIntOrNull() ?: DEFAULT_CELL_HEIGHT)
    }
}

private fun fitsBudget(width: Int, height: Int): Boolean = width > 0 && height > 0 &&
    width.toLong() * height <= KittyGraphicsStore.DEFAULT_BUDGET_BYTES / BYTES_PER_PIXEL

private fun decodeRgba(bytes: ByteArray, width: Int, height: Int): Bitmap? {
    if (!fitsBudget(width, height) || bytes.size < width * height * BYTES_PER_PIXEL) return null
    val pixels = IntArray(width * height)
    var index = 0
    for (i in pixels.indices) {
        val r = bytes[index++].toInt() and CHANNEL_MASK
        val g = bytes[index++].toInt() and CHANNEL_MASK
        val b = bytes[index++].toInt() and CHANNEL_MASK
        val a = bytes[index++].toInt() and CHANNEL_MASK
        pixels[i] = (a shl ALPHA_SHIFT) or (r shl RED_SHIFT) or (g shl GREEN_SHIFT) or b
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
