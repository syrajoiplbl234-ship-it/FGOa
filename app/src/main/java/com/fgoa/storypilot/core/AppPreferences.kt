package com.fgoa.storypilot.core

import android.content.Context

data class BotSettings(
    val autoSkills: Boolean = true,
    val autoAdvanceCutscene: Boolean = true,
    val allowApples: Boolean = false,
    val autoFriendDecline: Boolean = true
)

object AppPreferences {
    private const val PREF_NAME = "fgoa_prefs"
    private const val KEY_AUTO_SKILLS = "auto_skills"
    private const val KEY_AUTO_ADVANCE = "auto_advance_cutscene"
    private const val KEY_ALLOW_APPLES = "allow_apples"
    private const val KEY_AUTO_FRIEND_DECLINE = "auto_friend_decline"

    fun load(context: Context): BotSettings {
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return BotSettings(
            autoSkills = sp.getBoolean(KEY_AUTO_SKILLS, true),
            autoAdvanceCutscene = sp.getBoolean(KEY_AUTO_ADVANCE, true),
            allowApples = sp.getBoolean(KEY_ALLOW_APPLES, false),
            autoFriendDecline = sp.getBoolean(KEY_AUTO_FRIEND_DECLINE, true)
        )
    }

    fun save(context: Context, settings: BotSettings) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SKILLS, settings.autoSkills)
            .putBoolean(KEY_AUTO_ADVANCE, settings.autoAdvanceCutscene)
            .putBoolean(KEY_ALLOW_APPLES, settings.allowApples)
            .putBoolean(KEY_AUTO_FRIEND_DECLINE, settings.autoFriendDecline)
            .apply()
    }
}
