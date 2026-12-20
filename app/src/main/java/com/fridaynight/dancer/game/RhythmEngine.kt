package com.fridaynight.dancer.game

/**
 * Framework-free rhythm-game core for the Friday Night MR beat challenge.
 *
 * Time is always supplied in seconds by the caller (the Compose frame loop /
 * System.nanoTime), so the whole judge/score/state machine runs on the JVM in
 * unit tests without an Android device.
 *
 * Soundtrack alignment:
 *  - `friday_night_original.wav` is 32.000 s long; spectral/kick-onset analysis
 *    measured its groove at **140.0 BPM** (beat period = 60/140 = 0.42857 s,
 *    phase offset ≈ 0.060 s), while the fallback `friday_beat.wav` is 120 BPM.
 *  - Three difficulty tiers scale note density & judging precision:
 *      * [Difficulty.CHILL]  — half-time / quarter-beat groove, generous windows
 *      * [Difficulty.PARTY]  — full quarter-beat groove + chorus off-beats (default)
 *      * [Difficulty.CRAZY]  — full beat + dense chorus syncopation & double-taps
 */
class RhythmEngine(
    val bpm: Double = DEFAULT_BPM,
    val phaseOffsetSec: Double = DEFAULT_PHASE_SEC,
    val countdownSeconds: Double = 2.0,
    val perfectWindow: Double = 0.09,
    val goodWindow: Double = 0.19,
    val tailSeconds: Double = 1.5,
    initialDifficulty: Difficulty = Difficulty.PARTY,
) {
    enum class Phase { IDLE, COUNTDOWN, PLAYING, RESULT }
    enum class Judge { NONE, PERFECT, GOOD, MISS }

    enum class Difficulty(
        val label: String,
        val subtitle: String,
        val perfectWindowSec: Double,
        val goodWindowSec: Double,
    ) {
        CHILL("轻松微醺", "半拍节拍 · 宽松判定", 0.115, 0.225),
        PARTY("周五狂欢", "原曲主拍 · 副歌加花", 0.090, 0.190),
        CRAZY("魔性蹦迪", "密集八分 · 精准挑战", 0.075, 0.160),
    }

    data class Note(
        val time: Double,
        val isAccent: Boolean = false,
        var judged: Boolean = false,
    )

    data class Hit(
        val judge: Judge,
        val gained: Int,
        val combo: Int,
        val score: Int,
        val token: Int,
        val isComboMilestone: Boolean,
        val timingErrorSec: Double,
    )

    val beatSeconds: Double = 60.0 / bpm

    var difficulty: Difficulty = initialDifficulty
        private set

    var notes: List<Note> = buildChart(initialDifficulty)
        private set

    var phase: Phase = Phase.IDLE
        private set

    /** Song time in seconds while [Phase.PLAYING]; 0 before the downbeat. */
    var songTime: Double = 0.0
        private set

    var score: Int = 0
        private set
    var combo: Int = 0
        private set
    var maxCombo: Int = 0
        private set

    var perfectCount: Int = 0
        private set
    var goodCount: Int = 0
        private set
    var missCount: Int = 0
        private set

    /** Latest judgement, surfaced by the HUD. */
    var lastJudge: Judge = Judge.NONE
        private set

    /** Signed timing delta of latest hit (<0 early, >0 late). */
    var lastTimingErrorSec: Double = 0.0
        private set

    /** Increments on every new judgement so the UI can replay its flash. */
    var judgeToken: Int = 0
        private set

    /** Countdown value in seconds (ceil to get the 3-2-1 style number). */
    var countdownRemain: Double = 0.0
        private set

    var accuracy: Double = 0.0
        private set
    var rank: String = "-"
        private set

    /** True while combo >= FEVER_THRESHOLD — lights & dancers intensify. */
    val isFever: Boolean get() = combo >= FEVER_THRESHOLD

    val activePerfectWindow: Double
        get() = if (difficulty == Difficulty.PARTY) perfectWindow else difficulty.perfectWindowSec

    val activeGoodWindow: Double
        get() = if (difficulty == Difficulty.PARTY) goodWindow else difficulty.goodWindowSec

    private var playingStartSec: Double = 0.0
    private var endTimeSec: Double = computeEndTime(notes)

    val totalNotes: Int get() = notes.size
    val judgedCount: Int get() = perfectCount + goodCount + missCount
    val progress: Float
        get() = when (phase) {
            Phase.IDLE -> 0f
            Phase.COUNTDOWN -> 0f
            Phase.PLAYING -> ((songTime / endTimeSec).coerceIn(0.0, 1.0)).toFloat()
            Phase.RESULT -> 1f
        }

    /** Switch difficulty and regenerate the deterministic chart (resets current run). */
    fun setDifficulty(newDifficulty: Difficulty) {
        if (difficulty == newDifficulty && phase == Phase.IDLE) return
        difficulty = newDifficulty
        notes = buildChart(newDifficulty)
        endTimeSec = computeEndTime(notes)
        reset()
    }

    /** Start the pre-roll countdown; the downbeat lands after [countdownSeconds]. */
    fun beginCountdown(nowSec: Double) {
        reset()
        phase = Phase.COUNTDOWN
        playingStartSec = nowSec + countdownSeconds
        countdownRemain = countdownSeconds
    }

    /** Advance the state machine. Call once per rendered frame. */
    fun tick(nowSec: Double) {
        when (phase) {
            Phase.COUNTDOWN -> {
                countdownRemain = (playingStartSec - nowSec).coerceAtLeast(0.0)
                if (nowSec >= playingStartSec) {
                    phase = Phase.PLAYING
                    songTime = 0.0
                }
            }

            Phase.PLAYING -> {
                songTime = (nowSec - playingStartSec).coerceAtLeast(0.0)
                val gw = activeGoodWindow
                // Auto-miss notes whose good window has fully passed.
                for (n in notes) {
                    if (!n.judged && songTime - n.time > gw) {
                        markMiss()
                        n.judged = true
                    }
                }
                if (songTime >= endTimeSec) finish()
            }

            else -> Unit
        }
    }

    /**
     * Player struck a beat. Hits the closest un-judged note within the good
     * window. Stray taps that match nothing are ignored (no punishment).
     */
    fun tap(nowSec: Double): Hit? {
        if (phase != Phase.PLAYING) return null
        val t = nowSec - playingStartSec
        val gw = activeGoodWindow
        val pw = activePerfectWindow
        var best: Note? = null
        var bestAbs = Double.MAX_VALUE
        var bestSigned = 0.0
        for (n in notes) {
            if (n.judged) continue
            val signed = t - n.time
            val d = kotlin.math.abs(signed)
            if (d <= gw && d < bestAbs) {
                bestAbs = d
                bestSigned = signed
                best = n
            }
        }
        if (best == null) return null
        best.judged = true

        val judge = if (bestAbs <= pw) Judge.PERFECT else Judge.GOOD
        val base = if (judge == Judge.PERFECT) SCORE_PERFECT else SCORE_GOOD
        val bonus = minOf(combo, COMBO_BONUS_CAP) * COMBO_BONUS_PER
        val accentBonus = if (best.isAccent && judge == Judge.PERFECT) ACCENT_BONUS else 0
        val feverMul = if (combo >= FEVER_THRESHOLD) FEVER_MULTIPLIER else 1.0
        val gained = kotlin.math.round((base + bonus + accentBonus) * feverMul).toInt()

        score += gained
        combo += 1
        maxCombo = maxOf(maxCombo, combo)
        if (judge == Judge.PERFECT) perfectCount += 1 else goodCount += 1
        lastJudge = judge
        lastTimingErrorSec = bestSigned
        judgeToken += 1

        val milestone = combo > 0 && (combo == 10 || combo == 25 || combo == 50 || combo % 30 == 0)
        return Hit(judge, gained, combo, score, judgeToken, milestone, bestSigned)
    }

    fun reset() {
        phase = Phase.IDLE
        songTime = 0.0
        score = 0
        combo = 0
        maxCombo = 0
        perfectCount = 0
        goodCount = 0
        missCount = 0
        lastJudge = Judge.NONE
        lastTimingErrorSec = 0.0
        judgeToken = 0
        countdownRemain = 0.0
        accuracy = 0.0
        rank = "-"
        for (n in notes) n.judged = false
    }

    private fun markMiss() {
        missCount += 1
        combo = 0
        lastJudge = Judge.MISS
        lastTimingErrorSec = 0.0
        judgeToken += 1
    }

    private fun finish() {
        for (n in notes) {
            if (!n.judged) {
                n.judged = true
                markMiss()
            }
        }
        val weighted = perfectCount * 1.0 + goodCount * 0.6
        accuracy = if (totalNotes == 0) 0.0 else weighted / totalNotes
        rank = when {
            accuracy >= RANK_S -> "S"
            accuracy >= RANK_A -> "A"
            accuracy >= RANK_B -> "B"
            else -> "C"
        }
        phase = Phase.RESULT
        songTime = endTimeSec
    }

    private fun computeEndTime(chart: List<Note>): Double =
        (chart.lastOrNull()?.time ?: DURATION_SEC) + tailSeconds

    private fun buildChart(diff: Difficulty): List<Note> {
        val list = ArrayList<Note>(110)
        val totalBeats = ((DURATION_SEC - 1.8 - phaseOffsetSec) / beatSeconds).toInt()
        for (b in 1..totalBeats) {
            val t = phaseOffsetSec + b * beatSeconds
            if (t < 0.45 || t > DURATION_SEC - 1.6) continue
            val isDownbeat = (b % 4 == 1)
            val inChorus = t in CHORUS_START_SEC..CHORUS_END_SEC

            when (diff) {
                Difficulty.CHILL -> {
                    // Every 2nd beat (half-time groove), plus quarter beats during peak chorus
                    if (b % 2 == 1 || (inChorus && b % 4 == 2)) {
                        list.add(Note(round3(t), isAccent = isDownbeat))
                    }
                }

                Difficulty.PARTY -> {
                    list.add(Note(round3(t), isAccent = isDownbeat))
                    // Sparse off-beat eighth notes in the energetic chorus section
                    if (inChorus && b % 4 == 3) {
                        val half = t + beatSeconds * 0.5
                        if (half <= DURATION_SEC - 1.6) {
                            list.add(Note(round3(half), isAccent = false))
                        }
                    }
                }

                Difficulty.CRAZY -> {
                    list.add(Note(round3(t), isAccent = isDownbeat))
                    // Frequent syncopated eighth notes in chorus & finale
                    val addEighth = (inChorus && b % 2 == 1) || (t >= 24.5 && b % 2 == 0)
                    if (addEighth) {
                        val half = t + beatSeconds * 0.5
                        if (half <= DURATION_SEC - 1.6) {
                            list.add(Note(round3(half), isAccent = false))
                        }
                    }
                }
            }
        }
        return list.sortedBy { it.time }
    }

    private fun round3(v: Double) = kotlin.math.round(v * 1000.0) / 1000.0

    companion object {
        // Measured from friday_night_original.wav bass/kick onset autocorrelation
        const val DEFAULT_BPM = 140.0
        const val DEFAULT_PHASE_SEC = 0.060
        const val SCORE_PERFECT = 100
        const val SCORE_GOOD = 60
        const val ACCENT_BONUS = 20
        const val COMBO_BONUS_CAP = 50
        const val COMBO_BONUS_PER = 2
        const val FEVER_THRESHOLD = 15
        const val FEVER_MULTIPLIER = 1.25
        const val DURATION_SEC = 32.0
        const val CHORUS_START_SEC = 10.5
        const val CHORUS_END_SEC = 23.5
        const val RANK_S = 0.95
        const val RANK_A = 0.85
        const val RANK_B = 0.70
    }
}
