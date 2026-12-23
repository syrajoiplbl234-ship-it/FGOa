package com.fgoa.storypilot.engine

import android.graphics.PointF
import android.graphics.Rect

data class OcrToken(
    val text: String,
    val normalized: String,
    val box: Rect
) {
    val center: PointF
        get() = PointF(box.exactCenterX(), box.exactCenterY())
}

data class OcrResult(
    val tokens: List<OcrToken>,
    val fullTextNormalized: String
) {
    fun containsAny(vararg needles: String): Boolean {
        return needles.any { fullTextNormalized.contains(it.lowercase()) }
    }

    fun findFirst(
        region: Rect? = null,
        predicate: (OcrToken) -> Boolean
    ): OcrToken? {
        return tokens.firstOrNull { token ->
            val inRegion = region == null || region.contains(token.center.x.toInt(), token.center.y.toInt())
            inRegion && predicate(token)
        }
    }

    fun findExactWord(word: String, region: Rect? = null): OcrToken? {
        val target = word.lowercase().trim()
        return findFirst(region) { token ->
            token.normalized == target ||
                token.normalized.split(" ", "/", "-", ":", "!", ".").any { it == target }
        }
    }

    fun findContaining(phrase: String, region: Rect? = null): OcrToken? {
        val target = phrase.lowercase().trim()
        return findFirst(region) { it.normalized.contains(target) }
    }

    fun findAllInRegion(region: Rect): List<OcrToken> {
        return tokens.filter { region.contains(it.center.x.toInt(), it.center.y.toInt()) }
    }
}
