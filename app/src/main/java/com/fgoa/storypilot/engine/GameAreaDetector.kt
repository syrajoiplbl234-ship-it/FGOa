package com.fgoa.storypilot.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dynamically detects the active 16:9 FGO gameplay viewport inside any phone screen
 * (including widescreen 20:9 devices like Redmi Note 14 Pro+ with black or blue sidebars).
 */
object GameAreaDetector {

    fun detect(bitmap: Bitmap): Rect {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return Rect(0, 0, w, h)

        var left = 0
        var right = w - 1
        var top = 0
        var bottom = h - 1

        val maxSideTrim = (w * 0.22f).toInt()
        val maxVertTrim = (h * 0.12f).toInt()

        while (left < maxSideTrim && isUniformDarkBar(bitmap, isVertical = true, index = left, h = h, w = w)) {
            left += 2
        }
        while (right > w - 1 - maxSideTrim && isUniformDarkBar(bitmap, isVertical = true, index = right, h = h, w = w)) {
            right -= 2
        }
        while (top < maxVertTrim && isUniformDarkBar(bitmap, isVertical = false, index = top, h = h, w = w)) {
            top += 2
        }
        while (bottom > h - 1 - maxVertTrim && isUniformDarkBar(bitmap, isVertical = false, index = bottom, h = h, w = w)) {
            bottom -= 2
        }

        val activeW = (right - left + 1).coerceAtLeast(1)
        val activeH = (bottom - top + 1).coerceAtLeast(1)

        // FGO renders its core interactive UI inside a centered 16:9 box; wider phones pad with blue borders.
        val targetAspect = 16f / 9f
        val currentAspect = activeW.toFloat() / activeH.toFloat()

        return if (currentAspect > targetAspect + 0.08f) {
            val coreW = (activeH * targetAspect).roundToInt()
            val padX = (activeW - coreW) / 2
            Rect(left + padX, top, left + padX + coreW, bottom + 1)
        } else if (currentAspect < targetAspect - 0.12f) {
            val coreH = (activeW / targetAspect).roundToInt()
            val padY = (activeH - coreH) / 2
            Rect(left, top + padY, right + 1, top + padY + coreH)
        } else {
            Rect(left, top, right + 1, bottom + 1)
        }
    }

    private fun isUniformDarkBar(
        bitmap: Bitmap,
        isVertical: Boolean,
        index: Int,
        w: Int,
        h: Int
    ): Boolean {
        val samples = 12
        var darkCount = 0
        for (i in 0 until samples) {
            val t = (i + 0.5f) / samples
            val pixel = if (isVertical) {
                bitmap.getPixel(index.coerceIn(0, w - 1), (t * (h - 1)).toInt())
            } else {
                bitmap.getPixel((t * (w - 1)).toInt(), index.coerceIn(0, h - 1))
            }
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            // Pure black bars or very dark notch letterboxing
            if (r < 22 && g < 22 && b < 28) {
                darkCount++
            }
        }
        return darkCount >= samples - 1
    }

    fun isMostlyBlackOrLoading(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val gridX = 8
        val gridY = 6
        var totalLum = 0L
        var count = 0
        for (gx in 1 until gridX) {
            for (gy in 1 until gridY) {
                val p = bitmap.getPixel(w * gx / gridX, h * gy / gridY)
                val lum = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                totalLum += lum
                count++
            }
        }
        val avg = if (count > 0) totalLum / count else 0
        return avg < 10
    }

    fun nx(rect: Rect, fracX: Float): Float = rect.left + rect.width() * fracX
    fun ny(rect: Rect, fracY: Float): Float = rect.top + rect.height() * fracY

    fun isUniformSolidColor(bitmap: Bitmap, rect: Rect, colorTolerance: Int = 18): Boolean {
        val ref = bitmap.getPixel(
            (rect.left + rect.width() * 0.2f).toInt().coerceIn(0, bitmap.width - 1),
            (rect.top + rect.height() * 0.5f).toInt().coerceIn(0, bitmap.height - 1)
        )
        val samples = 6
        for (i in 0 until samples) {
            val x = (rect.left + rect.width() * (0.1f + 0.8f * i / (samples - 1)))
                .toInt().coerceIn(0, bitmap.width - 1)
            val y = (rect.top + rect.height() * 0.5f)
                .toInt().coerceIn(0, bitmap.height - 1)
            val p = bitmap.getPixel(x, y)
            if (abs(Color.red(p) - Color.red(ref)) > colorTolerance ||
                abs(Color.green(p) - Color.green(ref)) > colorTolerance ||
                abs(Color.blue(p) - Color.blue(ref)) > colorTolerance
            ) return false
        }
        return true
    }
}
