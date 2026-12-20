package com.fridaynight.dancer.game

/**
 * X Factor UK "Friday Night" audition meme engine:
 *  - Tracks the 4 iconic judges (Simon, Sharon, Nicole, Louis) as 4 YES/NO lamps:
 *      * Every 5 consecutive hits lights up another golden YES judge lamp
 *        (5 -> Louis, 10 -> Nicole, 15 -> Sharon, 20 -> Simon = 4 YESes!)
 *      * A Miss triggers a dramatic Red X buzzer flash on one judge lamp
 *  - Supplies authentic Friday Night / X Factor meme quotes & live audience
 *    danmaku reactions matching the player's current vibe & combo.
 */
object XFactorMeme {

    enum class JudgeLampState { IDLE, YES, NO_BUZZ }

    data class JudgeInfo(val name: String, val role: String, val thresholdCombo: Int)

    val JUDGES = listOf(
        JudgeInfo("Louis", "先给过!", 5),
        JudgeInfo("Nicole", "一起举手!", 10),
        JudgeInfo("Sharon", "笑出眼泪!", 15),
        JudgeInfo("Simon", "魔性上头!", 20),
    )

    enum class DanceVibe(val label: String, val subtitle: String, val swayMul: Float, val hopMul: Float) {
        CLASSIC("经典举手", "招牌挥手摇摆", 1.0f, 1.0f),
        HYPED("魔性蹦迪", "双倍弹跳狂摇", 1.65f, 1.55f),
        SPIN("全场巡演", "360° 舞台互动", 1.35f, 1.25f),
    }

    /** Compute the 4 judge lamp states from current combo & buzzer cooldown. */
    fun computeJudgeStates(combo: Int, buzzerActive: Boolean): List<JudgeLampState> {
        return JUDGES.mapIndexed { idx, judge ->
            when {
                buzzerActive && idx == 3 -> JudgeLampState.NO_BUZZ
                combo >= judge.thresholdCombo -> JudgeLampState.YES
                else -> JudgeLampState.IDLE
            }
        }
    }

    /** Count how many judges currently say YES (0..4). */
    fun yesCount(combo: Int): Int = JUDGES.count { combo >= it.thresholdCombo }

    private val IDLE_QUOTES = listOf(
        "\"It's Friday Night!\" — 评委席已就位，等你开跳！",
        "Nicole 已经站起来跟着挥手了，你还在等什么？",
        "Simon 皱着眉头喝了一口水，但脚已经在打拍子…",
        "前方高能：魔性 140 BPM《Friday Night》洗脑循环中！",
        "奶龙 × Beck Martin：周五下班唯一指定精神图腾！",
    )

    private val HYPE_QUOTES = listOf(
        "Louis: \"You've got the Friday Night vibe! It's a YES!\"",
        "Nicole 跟着奶龙举起双手：\"WOOHOO! FRIDAY NIGHT!\"",
        "Sharon 笑到拍桌：\"太魔性了，我给你一个 YES!\"",
        "Simon 居然也笑了：\"4 个 YES，直接晋级周五总决赛！\"",
        "全场观众起立跟跳！这就是周五晚上该有的样子！",
    )

    private val BUZZ_QUOTES = listOf(
        "BZZT! Simon 按下了红 X：\"拍子跑偏啦，稳住！\"",
        "红 X 警告！跟紧 Beck 的挥手节奏别掉队！",
        "奶龙回头看了你一眼：\"别慌，下一拍拍回来！\"",
    )

    fun pickIdleQuote(tickIndex: Int): String = IDLE_QUOTES[tickIndex.mod(IDLE_QUOTES.size)]

    fun pickJudgeQuote(yesCount: Int, buzzer: Boolean, token: Int): String = when {
        buzzer -> BUZZ_QUOTES[token.mod(BUZZ_QUOTES.size)]
        yesCount >= 4 -> HYPE_QUOTES[3]
        yesCount > 0 -> HYPE_QUOTES[(yesCount - 1).coerceIn(0, HYPE_QUOTES.lastIndex)]
        else -> IDLE_QUOTES[token.mod(IDLE_QUOTES.size)]
    }
}
