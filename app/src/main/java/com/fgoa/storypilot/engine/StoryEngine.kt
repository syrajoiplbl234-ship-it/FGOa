package com.fgoa.storypilot.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import com.fgoa.storypilot.core.BotSettings

sealed class BotAction {
    data class Tap(
        val point: PointF,
        val reason: String,
        val pillStatus: String = reason,
        val delayAfterMs: Long = 850L
    ) : BotAction()

    data class TapSequence(
        val points: List<PointF>,
        val reason: String,
        val pillStatus: String = reason,
        val gapMs: Long = 220L,
        val delayAfterMs: Long = 1400L
    ) : BotAction()

    data class Wait(
        val reason: String,
        val pillStatus: String = reason,
        val delayMs: Long = 1000L
    ) : BotAction()

    data class StopWithAlert(
        val reason: String,
        val pillStatus: String = reason
    ) : BotAction()
}

/**
 * Pure state-based decision engine for FGO NA Story Mode.
 * Priorities are ordered from highest safety & specificity down to fallback navigation.
 */
class StoryEngine {

    private var skillCursor = 0
    private var idleCutsceneTaps = 0
    private var lastAttackTapAtMs = 0L

    // Relative coordinates of Servant 1-3 active skills inside the 16:9 viewport
    private val skillCoords = listOf(
        0.056f to 0.805f, 0.128f to 0.805f, 0.200f to 0.805f,
        0.306f to 0.805f, 0.378f to 0.805f, 0.450f to 0.805f,
        0.556f to 0.805f, 0.628f to 0.805f, 0.700f to 0.805f
    )

    fun reset() {
        skillCursor = 0
        idleCutsceneTaps = 0
        lastAttackTapAtMs = 0L
    }

    fun decide(bitmap: Bitmap, ocr: OcrResult, settings: BotSettings): BotAction {
        val gameRect = GameAreaDetector.detect(bitmap)
        val full = ocr.fullTextNormalized

        // 0. Loading / fade transition — wait calmly instead of spamming taps
        if (GameAreaDetector.isMostlyBlackOrLoading(bitmap) ||
            full.contains("connecting") ||
            full.contains("now loading") ||
            (full.contains("loading") && ocr.tokens.size <= 3)
        ) {
            return BotAction.Wait("Đang tải màn hình...", "Đang tải...", 1100L)
        }

        // 1. ABSOLUTE SAFETY: Defeat / Revive / Command Spell continue dialog
        if ((full.contains("defeat") && (full.contains("continue") || full.contains("withdraw"))) ||
            (full.contains("continue") && full.contains("saint quartz")) ||
            (full.contains("command spell") && full.contains("revive")) ||
            full.contains("use 3 command")
        ) {
            return BotAction.StopWithAlert(
                "Đã dừng: Trận đấu thua (bảo vệ Saint Quartz & Command Spell)",
                "Dừng: Thua trận"
            )
        }

        // 2. ABSOLUTE SAFETY: AP Refill popup (never touch Saint Quartz!)
        if (full.contains("recover ap") ||
            full.contains("ap recovery") ||
            full.contains("recover your ap") ||
            (full.contains("saint quartz") && full.contains("ap"))
        ) {
            if (!settings.allowApples) {
                return BotAction.StopWithAlert(
                    "Đã dừng: Hết AP (chặn dùng Saint Quartz)",
                    "Dừng: Hết AP"
                )
            }
            // Only pick Bronze, Cobalt, or Silver Fruit (NEVER Golden Fruit or Saint Quartz)
            val safeFruit = ocr.findContaining("cobalt fruit")
                ?: ocr.findContaining("bronze fruit")
                ?: ocr.findContaining("silver fruit")
            if (safeFruit != null) {
                return BotAction.Tap(
                    safeFruit.center,
                    "Hết AP → chọn ${safeFruit.text} (an toàn, không đụng SQ)",
                    "Ăn Táo hồi AP",
                    950L
                )
            }
            // If confirmation dialog after selecting a safe apple is open, only tap OK if SQ isn't being spent
            val okBtn = ocr.findExactWord("ok") ?: ocr.findExactWord("yes")
            if (okBtn != null && !full.contains("use 1 saint quartz") && !full.contains("consume 1 saint")) {
                return BotAction.Tap(okBtn.center, "Xác nhận ăn Táo hồi AP", "Xác nhận Táo", 1100L)
            }
            return BotAction.StopWithAlert(
                "Đã dừng: Hết AP & không thấy Táo Bạc/Đồng",
                "Dừng: Hết Táo"
            )
        }

        // 3. Secondary SQ Guard: generic purchase/use SQ confirmation
        if (full.contains("saint quartz") &&
            (full.contains("would you like to") || full.contains("use 1") || full.contains("purchase"))
        ) {
            return BotAction.StopWithAlert(
                "Đã dừng: Phát hiện hộp thoại Saint Quartz",
                "Dừng: Chặn SQ"
            )
        }

        // 4. Cutscene SKIP confirmation popup ("Skip the story?" -> YES)
        if ((full.contains("skip") && full.contains("yes")) ||
            (full.contains("skip the") && full.contains("cancel"))
        ) {
            val yesBtn = ocr.findExactWord("yes", rectFrac(gameRect, 0.45f, 0.45f, 0.90f, 0.85f))
                ?: ocr.findExactWord("yes")
            if (yesBtn != null) {
                idleCutsceneTaps = 0
                return BotAction.Tap(yesBtn.center, "Xác nhận Skip đoạn thoại (YES)", "Skip → YES", 950L)
            }
        }

        // 5. Cutscene top-right SKIP button
        val skipRegion = rectFrac(gameRect, 0.78f, 0.0f, 1.0f, 0.16f)
        val skipBtn = ocr.findExactWord("skip", skipRegion)
            ?: ocr.findContaining("skip", skipRegion)
        if (skipBtn != null) {
            idleCutsceneTaps = 0
            skillCursor = 0
            return BotAction.Tap(skipBtn.center, "Phát hiện nút SKIP → bấm Skip thoại", "Bấm SKIP", 700L)
        }

        // 6. Skill target / Master skill dialog ("Select a Servant" / "Choose target")
        if (full.contains("choose a servant") ||
            full.contains("select target") ||
            full.contains("select a target") ||
            full.contains("target servant")
        ) {
            val target1 = PointF(GameAreaDetector.nx(gameRect, 0.25f), GameAreaDetector.ny(gameRect, 0.56f))
            return BotAction.Tap(target1, "Chọn mục tiêu skill → Servant 1", "Chọn mục tiêu", 750L)
        }

        // 7. Generic skill confirmation popup ("Use skill?" -> Use / OK / Yes)
        if (full.contains("use skill") && (full.contains("cancel") || full.contains("close"))) {
            val confirm = ocr.findExactWord("use") ?: ocr.findExactWord("ok") ?: ocr.findExactWord("yes")
            if (confirm != null) {
                return BotAction.Tap(confirm.center, "Xác nhận dùng Skill", "Bật Skill", 950L)
            }
        }

        // 8. Battle: Command Card Selection screen (smart NP + Mighty Chain + Effective AI)
        if (CardAnalyzer.isCardSelectionScreen(bitmap, gameRect, ocr)) {
            val plan = CardAnalyzer.chooseBestChain(bitmap, gameRect, ocr)
            idleCutsceneTaps = 0
            return BotAction.TapSequence(
                points = plan.taps,
                reason = "Chọn bài tối ưu: ${plan.summary}",
                pillStatus = "Bài: ${plan.summary}",
                gapMs = 210L,
                delayAfterMs = 2400L
            )
        }

        // 9. Battle: Main Command screen ("ATTACK" button)
        val attackRegion = rectFrac(gameRect, 0.72f, 0.62f, 1.0f, 1.0f)
        val attackBtn = ocr.findExactWord("attack", attackRegion)
            ?: ocr.findContaining("attack", attackRegion)
        if (attackBtn != null) {
            idleCutsceneTaps = 0
            val now = System.currentTimeMillis()
            // Reset skill cursor if it's been a new battle or long animation cycle
            if (now - lastAttackTapAtMs > 16000L && skillCursor >= skillCoords.size) {
                skillCursor = 0
            }

            if (settings.autoSkills && skillCursor < skillCoords.size) {
                // Find the next visually ready (non-dimmed) Servant skill icon
                while (skillCursor < skillCoords.size) {
                    val (sx, sy) = skillCoords[skillCursor]
                    val currentIdx = skillCursor
                    skillCursor++
                    if (isSkillIconBright(bitmap, gameRect, sx, sy)) {
                        val pt = PointF(GameAreaDetector.nx(gameRect, sx), GameAreaDetector.ny(gameRect, sy))
                        val servantNum = (currentIdx / 3) + 1
                        val slotNum = (currentIdx % 3) + 1
                        return BotAction.Tap(
                            pt,
                            "Dùng Skill Servant $servantNum (ô $slotNum)",
                            "Skill S$servantNum-$slotNum",
                            1150L
                        )
                    }
                }
            }

            lastAttackTapAtMs = now
            // After attacking, reset cursor for next wave/turn checks only sparingly
            return BotAction.Tap(attackBtn.center, "Bấm ATTACK vào chọn thẻ", "Bấm ATTACK", 900L)
        }

        // 10. Friend Request popup after clearing quest
        if (full.contains("friend request") || full.contains("request friend")) {
            val decline = if (settings.autoFriendDecline) {
                ocr.findContaining("don't request")
                    ?: ocr.findContaining("dont request")
                    ?: ocr.findExactWord("no")
                    ?: ocr.findExactWord("close")
            } else {
                null
            }
            if (decline != null) {
                return BotAction.Tap(decline.center, "Bỏ qua lời mời kết bạn", "Bỏ qua kết bạn", 800L)
            }
        }

        // 11. Support Selection screen (NPC/Story priority first!)
        if (full.contains("select support") || full.contains("support selection")) {
            skillCursor = 0
            val npcToken = ocr.findExactWord("npc", rectFrac(gameRect, 0.0f, 0.16f, 1.0f, 0.90f))
                ?: ocr.findContaining("story", rectFrac(gameRect, 0.0f, 0.22f, 0.30f, 0.86f))
            if (npcToken != null) {
                val tapPoint = PointF(
                    GameAreaDetector.nx(gameRect, 0.50f),
                    npcToken.center.y.coerceIn(
                        GameAreaDetector.ny(gameRect, 0.28f),
                        GameAreaDetector.ny(gameRect, 0.82f)
                    )
                )
                return BotAction.Tap(tapPoint, "Chọn NPC / Story Support", "Chọn NPC", 1100L)
            }
            val firstSupport = PointF(GameAreaDetector.nx(gameRect, 0.50f), GameAreaDetector.ny(gameRect, 0.35f))
            return BotAction.Tap(firstSupport, "Chọn Support đầu danh sách", "Chọn Support", 1100L)
        }

        // 12. Party Setup -> Start Quest
        val startQuestBtn = ocr.findContaining("start quest")
            ?: ocr.findExactWord("start", rectFrac(gameRect, 0.72f, 0.72f, 1.0f, 1.0f))
        if (startQuestBtn != null) {
            skillCursor = 0
            idleCutsceneTaps = 0
            return BotAction.Tap(startQuestBtn.center, "Bấm Start Quest bắt đầu trận", "Vào trận!", 1400L)
        }

        // 13. Post-battle / Story reward / Level up / Close / Next buttons
        val bottomRight = rectFrac(gameRect, 0.55f, 0.72f, 1.0f, 1.0f)
        val nextBtn = ocr.findExactWord("next", bottomRight)
            ?: ocr.findExactWord("next", rectFrac(gameRect, 0.70f, 0.70f, 1.0f, 1.0f))
        if (nextBtn != null) {
            skillCursor = 0
            idleCutsceneTaps = 0
            return BotAction.Tap(nextBtn.center, "Qua màn kết quả (NEXT)", "Bấm NEXT", 950L)
        }

        val closeBtn = ocr.findExactWord("close") ?: ocr.findContaining("close", rectFrac(gameRect, 0.30f, 0.65f, 0.75f, 0.96f))
        if (closeBtn != null && !full.contains("quit") && !full.contains("withdraw")) {
            return BotAction.Tap(closeBtn.center, "Đóng hộp thoại (CLOSE)", "Bấm CLOSE", 850L)
        }

        val okGeneric = ocr.findExactWord("ok", rectFrac(gameRect, 0.25f, 0.60f, 0.85f, 0.95f))
        if (okGeneric != null && !full.contains("saint quartz") && !full.contains("summon")) {
            return BotAction.Tap(okGeneric.center, "Xác nhận hộp thoại (OK)", "Bấm OK", 850L)
        }

        if (full.contains("tap the screen") || full.contains("tap screen")) {
            val center = PointF(GameAreaDetector.nx(gameRect, 0.50f), GameAreaDetector.ny(gameRect, 0.80f))
            return BotAction.Tap(center, "Chạm màn hình tiếp tục", "Tiếp tục", 850L)
        }

        // 14. Story Map Navigation vs Quest List Drawer
        val drawerQuest = ocr.findContaining("main quest") ?: ocr.findContaining("arrow")
        if (drawerQuest != null) {
            skillCursor = 0
            idleCutsceneTaps = 0
            return BotAction.Tap(
                drawerQuest.center,
                "Chọn nhiệm vụ Story trong danh sách",
                "Chọn ải Story",
                1250L
            )
        }

        val mapBadge = ocr.findExactWord("next", rectFrac(gameRect, 0.0f, 0.12f, 0.85f, 0.90f))
            ?: ocr.findExactWord("new", rectFrac(gameRect, 0.0f, 0.12f, 0.85f, 0.90f))

        if (mapBadge != null) {
            skillCursor = 0
            idleCutsceneTaps = 0
            // On FGO's world map, the clickable quest node sits ~1cm (~11% of game height) below "NEXT".
            val targetY = (mapBadge.box.bottom + gameRect.height() * 0.11f)
                .coerceAtMost(GameAreaDetector.ny(gameRect, 0.90f))
            val targetPoint = PointF(mapBadge.center.x, targetY)
            return BotAction.Tap(
                targetPoint,
                "Bấm vào node dưới chữ ${mapBadge.text} (~1cm)",
                "Vào ải mới",
                1250L
            )
        }

        // 15. Visual Novel dialogue choice fallback (bars centered vertically when LOG/AUTO visible)
        val hasVnControls = ocr.findExactWord("log") != null || ocr.findExactWord("auto") != null
        if (hasVnControls) {
            idleCutsceneTaps++
            return if (idleCutsceneTaps % 2 == 0) {
                // Tap top dialogue choice area (covers single/double/triple choices cleanly!)
                val topChoice = PointF(GameAreaDetector.nx(gameRect, 0.50f), GameAreaDetector.ny(gameRect, 0.39f))
                BotAction.Tap(topChoice, "Chọn nhánh hội thoại (ô trên)", "Chọn thoại", 800L)
            } else {
                val midChoice = PointF(GameAreaDetector.nx(gameRect, 0.50f), GameAreaDetector.ny(gameRect, 0.52f))
                BotAction.Tap(midChoice, "Chạm tiếp tục / chọn nhánh giữa", "Tiếp tục thoại", 800L)
            }
        }

        // 16. Fallback: gentle cutscene advance if enabled
        if (settings.autoAdvanceCutscene) {
            idleCutsceneTaps++
            val advancePoint = if (idleCutsceneTaps % 3 == 0) {
                PointF(GameAreaDetector.nx(gameRect, 0.50f), GameAreaDetector.ny(gameRect, 0.42f))
            } else {
                PointF(GameAreaDetector.nx(gameRect, 0.52f), GameAreaDetector.ny(gameRect, 0.72f))
            }
            return BotAction.Tap(advancePoint, "Chạm màn hình để đi tiếp Story", "Đang chạy...", 950L)
        }

        return BotAction.Wait("Đang quan sát màn hình...", "Đang quét...", 950L)
    }

    private fun isSkillIconBright(bitmap: Bitmap, gameRect: Rect, fx: Float, fy: Float): Boolean {
        val cx = GameAreaDetector.nx(gameRect, fx).toInt().coerceIn(0, bitmap.width - 1)
        val cy = GameAreaDetector.ny(gameRect, fy).toInt().coerceIn(0, bitmap.height - 1)
        val radius = (gameRect.height() * 0.018f).toInt().coerceAtLeast(4)

        var brightSamples = 0
        var total = 0
        val hsv = FloatArray(3)
        for (dx in listOf(-radius, 0, radius)) {
            for (dy in listOf(-radius, 0, radius)) {
                val px = (cx + dx).coerceIn(0, bitmap.width - 1)
                val py = (cy + dy).coerceIn(0, bitmap.height - 1)
                Color.colorToHSV(bitmap.getPixel(px, py), hsv)
                total++
                if (hsv[2] > 0.52f) brightSamples++
            }
        }
        return total > 0 && brightSamples >= 4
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
