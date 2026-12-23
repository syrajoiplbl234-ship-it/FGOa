package com.fgoa.storypilot.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect

enum class CardColor(val shortLabel: String) {
    BUSTER("B"),
    ARTS("A"),
    QUICK("Q"),
    UNKNOWN("?")
}

data class FaceCard(
    val index: Int,
    val center: PointF,
    val color: CardColor,
    val isEffective: Boolean,
    val isResist: Boolean,
    val score: Int
)

data class NpCard(
    val index: Int,
    val center: PointF,
    val color: CardColor,
    val isReady: Boolean
)

data class CardPlan(
    val taps: List<PointF>,
    val summary: String
)

/**
 * Analyzes FGO's 3 NP slots and 5 command cards to pick an optimal chain automatically:
 * 1) Active NPs first (never wastes a charged NP in Story mode)
 * 2) Strong preference for Effective/Weak, strong penalty for Resist
 * 3) Bonus for forming a Mighty Chain (1 Buster + 1 Arts + 1 Quick)
 */
object CardAnalyzer {

    // Normalized centers inside the 16:9 game area
    private val FACE_CARD_XS = floatArrayOf(0.105f, 0.302f, 0.500f, 0.698f, 0.895f)
    private const val FACE_CARD_Y = 0.72f

    private val NP_CARD_XS = floatArrayOf(0.320f, 0.500f, 0.680f)
    private const val NP_CARD_Y = 0.28f

    fun isCardSelectionScreen(bitmap: Bitmap, gameRect: Rect, ocr: OcrResult): Boolean {
        // Check for the top-right "BACK" button on command card screen or effectiveness labels.
        val backRegion = rectFrac(gameRect, 0.82f, 0.0f, 1.0f, 0.16f)
        val hasBack = ocr.findExactWord("back", backRegion) != null ||
            ocr.findContaining("back", backRegion) != null

        val lowerRegion = rectFrac(gameRect, 0.0f, 0.48f, 1.0f, 0.96f)
        val lowerText = ocr.findAllInRegion(lowerRegion).joinToString(" ") { it.normalized }
        val hasCardLabels = lowerText.contains("weak") ||
            lowerText.contains("effective") ||
            lowerText.contains("resist") ||
            lowerText.contains("brave")

        if (hasBack && hasCardLabels) return true

        // Fallback: all 5 face card slots show strong red/blue/green saturated card headers
        var coloredCount = 0
        for (fx in FACE_CARD_XS) {
            if (classifyCardColor(bitmap, gameRect, fx, 0.70f, 0.79f) != CardColor.UNKNOWN) {
                coloredCount++
            }
        }
        return coloredCount >= 4 && (hasBack || hasCardLabels)
    }

    fun chooseBestChain(bitmap: Bitmap, gameRect: Rect, ocr: OcrResult): CardPlan {
        val npCards = NP_CARD_XS.mapIndexed { idx, fx ->
            val color = classifyNpColor(bitmap, gameRect, fx)
            val ready = isNpCardReady(bitmap, gameRect, fx)
            NpCard(
                index = idx,
                center = PointF(GameAreaDetector.nx(gameRect, fx), GameAreaDetector.ny(gameRect, NP_CARD_Y)),
                color = color,
                isReady = ready
            )
        }

        val faceCards = FACE_CARD_XS.mapIndexed { idx, fx ->
            val color = classifyCardColor(bitmap, gameRect, fx, 0.70f, 0.80f)
            val cardRegion = rectFrac(gameRect, (fx - 0.095f).coerceAtLeast(0f), 0.48f, (fx + 0.095f).coerceAtMost(1f), 0.88f)
            val cardText = ocr.findAllInRegion(cardRegion).joinToString(" ") { it.normalized }
            val isEffective = cardText.contains("weak") || cardText.contains("effective")
            val isResist = cardText.contains("resist")

            val baseScore = when (color) {
                CardColor.BUSTER -> 25
                CardColor.ARTS -> 22
                CardColor.QUICK -> 18
                CardColor.UNKNOWN -> 5
            }
            val score = baseScore +
                (if (isEffective) 100 else 0) +
                (if (isResist) -80 else 0)

            FaceCard(
                index = idx,
                center = PointF(GameAreaDetector.nx(gameRect, fx), GameAreaDetector.ny(gameRect, FACE_CARD_Y)),
                color = color,
                isEffective = isEffective,
                isResist = isResist,
                score = score
            )
        }

        val selectedNps = npCards.filter { it.isReady }.take(3)
        val remaining = 3 - selectedNps.size
        val chosenFaces = pickBestFaces(faceCards, selectedNps.map { it.color }, remaining)

        // Put Buster first among face cards if no NP leads, otherwise keep NPs first for clean damage bursts.
        val orderedFaces = chosenFaces.sortedWith(
            compareByDescending<FaceCard> { it.isEffective && !it.isResist }
                .thenByDescending { it.color == CardColor.BUSTER }
                .thenByDescending { it.score }
        )

        val taps = mutableListOf<PointF>()
        val labels = mutableListOf<String>()

        selectedNps.forEach { np ->
            taps.add(np.center)
            labels.add("NP${np.index + 1}")
        }
        orderedFaces.forEach { card ->
            taps.add(card.center)
            val eff = if (card.isEffective) "*" else if (card.isResist) "-" else ""
            labels.add("${card.color.shortLabel}$eff")
        }

        return CardPlan(
            taps = taps,
            summary = labels.joinToString("→")
        )
    }

    private fun pickBestFaces(
        cards: List<FaceCard>,
        alreadyColors: List<CardColor>,
        need: Int
    ): List<FaceCard> {
        if (need <= 0) return emptyList()
        if (need >= cards.size) return cards

        var bestCombo: List<FaceCard> = cards.sortedByDescending { it.score }.take(need)
        var bestTotal = Int.MIN_VALUE

        fun dfs(start: Int, current: MutableList<FaceCard>) {
            if (current.size == need) {
                val sumScore = current.sumOf { it.score }
                val allColors = alreadyColors + current.map { it.color }
                val hasB = CardColor.BUSTER in allColors
                val hasA = CardColor.ARTS in allColors
                val hasQ = CardColor.QUICK in allColors
                val distinctColors = allColors.filter { it != CardColor.UNKNOWN }.toSet()

                val synergyBonus = when {
                    // Mighty Chain (+50% ATK, NP, stars, +20% crit)
                    hasB && hasA && hasQ -> 35
                    // Same-color chain (Buster/Arts/Quick brave bonus)
                    allColors.size == 3 && distinctColors.size == 1 -> 28
                    else -> 0
                }
                val total = sumScore + synergyBonus
                if (total > bestTotal) {
                    bestTotal = total
                    bestCombo = current.toList()
                }
                return
            }
            for (i in start until cards.size) {
                current.add(cards[i])
                dfs(i + 1, current)
                current.removeAt(current.lastIndex)
            }
        }

        dfs(0, mutableListOf())
        return bestCombo
    }

    private fun classifyCardColor(
        bitmap: Bitmap,
        gameRect: Rect,
        centerXFrac: Float,
        topYFrac: Float,
        bottomYFrac: Float
    ): CardColor {
        var buster = 0
        var arts = 0
        var quick = 0
        val hsv = FloatArray(3)
        val xStart = (centerXFrac - 0.045f).coerceIn(0f, 1f)
        val xEnd = (centerXFrac + 0.045f).coerceIn(0f, 1f)

        for (ix in 0..4) {
            val fx = xStart + (xEnd - xStart) * (ix / 4f)
            for (iy in 0..4) {
                val fy = topYFrac + (bottomYFrac - topYFrac) * (iy / 4f)
                val px = GameAreaDetector.nx(gameRect, fx).toInt().coerceIn(0, bitmap.width - 1)
                val py = GameAreaDetector.ny(gameRect, fy).toInt().coerceIn(0, bitmap.height - 1)
                Color.colorToHSV(bitmap.getPixel(px, py), hsv)
                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                if (s < 0.40f || v < 0.30f) continue
                when {
                    h <= 18f || h >= 342f -> buster++
                    h in 188f..248f -> arts++
                    h in 85f..158f -> quick++
                }
            }
        }

        val max = maxOf(buster, arts, quick)
        if (max < 4) return CardColor.UNKNOWN
        return when (max) {
            buster -> CardColor.BUSTER
            arts -> CardColor.ARTS
            else -> CardColor.QUICK
        }
    }

    private fun classifyNpColor(bitmap: Bitmap, gameRect: Rect, centerXFrac: Float): CardColor {
        return classifyCardColor(bitmap, gameRect, centerXFrac, 0.22f, 0.34f)
    }

    private fun isNpCardReady(bitmap: Bitmap, gameRect: Rect, centerXFrac: Float): Boolean {
        val hsv = FloatArray(3)
        var vividCount = 0
        var total = 0
        val xStart = (centerXFrac - 0.05f).coerceIn(0f, 1f)
        val xEnd = (centerXFrac + 0.05f).coerceIn(0f, 1f)

        for (ix in 0..4) {
            val fx = xStart + (xEnd - xStart) * (ix / 4f)
            for (iy in 0..3) {
                val fy = 0.20f + 0.14f * (iy / 3f)
                val px = GameAreaDetector.nx(gameRect, fx).toInt().coerceIn(0, bitmap.width - 1)
                val py = GameAreaDetector.ny(gameRect, fy).toInt().coerceIn(0, bitmap.height - 1)
                Color.colorToHSV(bitmap.getPixel(px, py), hsv)
                total++
                // Uncharged NP cards are heavily dimmed or absent; charged NP cards glow brightly.
                if (hsv[1] >= 0.42f && hsv[2] >= 0.58f) {
                    vividCount++
                }
            }
        }
        return total > 0 && vividCount >= 6
    }

    private fun rectFrac(rect: Rect, l: Float, t: Float, r: Float, b: Float): Rect {
        return Rect(
            (rect.left + rect.width() * l).toInt(),
            (rect.top + rect.height() * t).toInt(),
            (rect.left + rect.width() * r).toInt(),
            (rect.top + rect.height() * b).toInt()
        )
    }
}
