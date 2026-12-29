package dev.androidkin.ui

import kotlin.math.roundToInt

internal fun coverWallColumns(width: Float, fontScale: Float = 1f): Int {
    val base = when {
        width >= 1440f -> ((width - 40f) / 200f).toInt().coerceAtLeast(7)
        width >= 960f -> 6
        width >= 800f -> 5
        width >= 640f -> 4
        else -> 3
    }
    return (base / fontScale.coerceAtLeast(1f)).toInt().coerceAtLeast(1)
}

internal fun coverWallGutter(width: Float): Int =
    ((width * .032f / 4f).roundToInt() * 4).coerceIn(16, 40)

internal fun coverWallRestoreIndex(urls: List<String>, returnUrl: String?): Int? {
    if (returnUrl == null || returnUrl.isBlank()) return null
    return urls.indexOf(returnUrl).takeIf { it >= 0 }
}

internal fun coverWallCanPrevious(page: Int, count: Int) = count > 0 && page > 1

internal fun coverWallCanNext(hasNext: Boolean, count: Int) = count > 0 && hasNext
