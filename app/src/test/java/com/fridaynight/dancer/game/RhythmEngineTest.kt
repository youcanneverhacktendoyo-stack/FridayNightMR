package com.fridaynight.dancer.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RhythmEngineTest {

    @Test
    fun chart_isMonotonicAndWithinTrack_forAllDifficulties() {
        for (diff in RhythmEngine.Difficulty.values()) {
            val e = RhythmEngine(initialDifficulty = diff)
            assertTrue("chart should have notes for $diff", e.totalNotes >= 35)
            var last = -1.0
            for (n in e.notes) {
                assertTrue("note time must be strictly increasing ($diff)", n.time > last)
                assertTrue("note within 32s track ($diff)", n.time in 0.44..30.45)
                last = n.time
            }
        }
        val chill = RhythmEngine(initialDifficulty = RhythmEngine.Difficulty.CHILL).totalNotes
        val party = RhythmEngine(initialDifficulty = RhythmEngine.Difficulty.PARTY).totalNotes
        val crazy = RhythmEngine(initialDifficulty = RhythmEngine.Difficulty.CRAZY).totalNotes
        assertTrue("CHILL ($chill) < PARTY ($party) < CRAZY ($crazy)", chill < party && party < crazy)
    }

    @Test
    fun countdownTransitionsToPlayingAtZero() {
        val e = RhythmEngine()
        e.beginCountdown(nowSec = 1000.0)
        assertEquals(RhythmEngine.Phase.COUNTDOWN, e.phase)
        assertEquals(2.0, e.countdownRemain, 1e-6)

        e.tick(1001.0)
        assertEquals(RhythmEngine.Phase.COUNTDOWN, e.phase)

        e.tick(1002.0) // playingStart = 1000 + 2
        assertEquals(RhythmEngine.Phase.PLAYING, e.phase)
        assertEquals(0.0, e.songTime, 1e-6)
    }

    @Test
    fun perfectTapScoresAndBuildsCombo() {
        val e = playingEngine()
        val first = e.notes[0]
        val second = e.notes[1]

        val hit = e.tap(nowSec = START + first.time + 0.015)
        requireNotNull(hit)
        assertEquals(RhythmEngine.Judge.PERFECT, hit.judge)
        val expectedFirst = 100 + if (first.isAccent) RhythmEngine.ACCENT_BONUS else 0
        assertEquals(expectedFirst, hit.gained)
        assertEquals(1, e.combo)
        assertEquals(1, e.perfectCount)
        assertEquals(expectedFirst, e.score)

        val hit2 = e.tap(nowSec = START + second.time + 0.01)
        requireNotNull(hit2)
        assertEquals(RhythmEngine.Judge.PERFECT, hit2.judge)
        val expectedSecond = 100 + 2 + if (second.isAccent) RhythmEngine.ACCENT_BONUS else 0
        assertEquals(expectedSecond, hit2.gained)
        assertEquals(2, e.combo)
        assertEquals(expectedFirst + expectedSecond, e.score)
    }

    @Test
    fun feverActivatesAtThresholdAndMultipliesScore() {
        val e = playingEngine()
        for (i in 0 until RhythmEngine.FEVER_THRESHOLD) {
            val h = e.tap(START + e.notes[i].time)
            requireNotNull(h)
        }
        assertTrue(e.isFever)
        val nextNote = e.notes[RhythmEngine.FEVER_THRESHOLD]
        val feverHit = e.tap(START + nextNote.time)
        requireNotNull(feverHit)
        val base = 100 + RhythmEngine.FEVER_THRESHOLD * 2 +
            if (nextNote.isAccent) RhythmEngine.ACCENT_BONUS else 0
        assertEquals(kotlin.math.round(base * RhythmEngine.FEVER_MULTIPLIER).toInt(), feverHit.gained)
    }

    @Test
    fun goodWindowWorks() {
        val e = playingEngine()
        val first = e.notes[0]
        // 0.14 s off -> GOOD (>0.09, <=0.19).
        val hit = e.tap(nowSec = START + first.time + 0.14)
        requireNotNull(hit)
        assertEquals(RhythmEngine.Judge.GOOD, hit.judge)
        assertEquals(60, hit.gained)
        assertEquals(1, e.goodCount)
    }

    @Test
    fun strayTapOnEmptyWindowIsIgnored() {
        val e = playingEngine()
        val hit = e.tap(nowSec = START + 0.05)
        assertEquals(null, hit)
        assertEquals(0, e.score)
        assertEquals(0, e.combo)
    }

    @Test
    fun missedNoteAutoJudgesAndBreaksCombo() {
        val e = playingEngine()
        e.tap(START + e.notes[0].time)
        assertEquals(1, e.combo)

        e.tick(START + e.notes[1].time + e.activeGoodWindow + 0.02)
        assertEquals(1, e.missCount)
        assertEquals(0, e.combo)
        assertFalse(e.isFever)
    }

    @Test
    fun fullRunWithoutTapsEndsWithResultAndRankC() {
        val e = RhythmEngine()
        e.beginCountdown(0.0)
        var t = 2.0
        while (e.phase != RhythmEngine.Phase.RESULT && t < 40.0) {
            e.tick(t)
            t += 0.05
        }
        assertEquals(RhythmEngine.Phase.RESULT, e.phase)
        assertEquals(e.totalNotes, e.judgedCount)
        assertEquals(e.totalNotes, e.missCount)
        assertEquals("C", e.rank)
        assertEquals(0.0, e.accuracy, 1e-9)
    }

    @Test
    fun perfectFullRunEndsWithRankS() {
        val e = playingEngine()
        for (n in e.notes) {
            e.tick(START + n.time)
            val hit = e.tap(START + n.time)
            requireNotNull(hit)
            assertEquals(RhythmEngine.Judge.PERFECT, hit.judge)
        }
        e.tick(START + 36.0)
        assertEquals(RhythmEngine.Phase.RESULT, e.phase)
        assertEquals("S", e.rank)
        assertEquals(1.0, e.accuracy, 1e-9)
        assertEquals(e.totalNotes, e.maxCombo)
    }

    @Test
    fun switchDifficultyAndResetClearsRun() {
        val e = playingEngine()
        e.tap(START + e.notes[0].time)
        e.setDifficulty(RhythmEngine.Difficulty.CRAZY)
        assertEquals(RhythmEngine.Difficulty.CRAZY, e.difficulty)
        assertEquals(RhythmEngine.Phase.IDLE, e.phase)
        assertEquals(0, e.score)
        assertEquals(0, e.combo)
        assertEquals(0, e.judgedCount)
        assertTrue(e.notes.none { it.judged })
    }

    @Test
    fun xFactorJudgeLampsReactToComboAndBuzzer() {
        assertEquals(0, XFactorMeme.yesCount(0))
        assertEquals(1, XFactorMeme.yesCount(5))
        assertEquals(2, XFactorMeme.yesCount(10))
        assertEquals(3, XFactorMeme.yesCount(15))
        assertEquals(4, XFactorMeme.yesCount(20))

        val buzzStates = XFactorMeme.computeJudgeStates(combo = 0, buzzerActive = true)
        assertEquals(4, buzzStates.size)
        assertEquals(XFactorMeme.JudgeLampState.NO_BUZZ, buzzStates[3])

        val fourYes = XFactorMeme.computeJudgeStates(combo = 22, buzzerActive = false)
        assertTrue(fourYes.all { it == XFactorMeme.JudgeLampState.YES })
        assertTrue(XFactorMeme.pickJudgeQuote(4, false, 0).contains("4"))
    }

    private fun playingEngine(): RhythmEngine {
        val e = RhythmEngine(countdownSeconds = 0.0)
        e.beginCountdown(START)
        e.tick(START)
        assertEquals(RhythmEngine.Phase.PLAYING, e.phase)
        return e
    }

    companion object {
        private const val START = 500.0
    }
}
