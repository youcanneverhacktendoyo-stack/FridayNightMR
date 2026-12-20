package com.fridaynight.dancer.game

import android.content.Context

/**
 * Lightweight local high-score persistence backed by SharedPreferences.
 * Stores best score & best rank independently for each [RhythmEngine.Difficulty].
 */
class ScoreStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class Record(val bestScore: Int, val bestRank: String, val bestCombo: Int)

    fun load(difficulty: RhythmEngine.Difficulty): Record {
        val k = difficulty.name
        return Record(
            bestScore = prefs.getInt("score_$k", 0),
            bestRank = prefs.getString("rank_$k", "-") ?: "-",
            bestCombo = prefs.getInt("combo_$k", 0),
        )
    }

    /** Returns true if this run beat the previous best score for [difficulty]. */
    fun recordIfBest(
        difficulty: RhythmEngine.Difficulty,
        score: Int,
        rank: String,
        maxCombo: Int,
    ): Boolean {
        val prev = load(difficulty)
        val isNewBest = score > prev.bestScore
        val edit = prefs.edit()
        if (isNewBest) {
            edit.putInt("score_${difficulty.name}", score)
        }
        if (rankValue(rank) > rankValue(prev.bestRank)) {
            edit.putString("rank_${difficulty.name}", rank)
        }
        if (maxCombo > prev.bestCombo) {
            edit.putInt("combo_${difficulty.name}", maxCombo)
        }
        edit.apply()
        return isNewBest
    }

    private fun rankValue(r: String): Int = when (r) {
        "S" -> 4
        "A" -> 3
        "B" -> 2
        "C" -> 1
        else -> 0
    }

    companion object {
        private const val PREFS_NAME = "friday_night_scores"
    }
}
