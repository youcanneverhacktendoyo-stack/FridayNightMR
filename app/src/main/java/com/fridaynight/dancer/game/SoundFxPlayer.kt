package com.fridaynight.dancer.game

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log

/**
 * Low-latency SoundPool player for rhythm-game hit feedback, countdown ticks,
 * combo milestones, stage finish fanfare, and X Factor meme sounds
 * (red-X buzzer, 4-YES golden chime, party hype cheer).
 * Loads short uncompressed WAV clips from `assets/audio/sfx/`.
 */
class SoundFxPlayer(context: Context) {
    private var pool: SoundPool? = null
    private var idPerfect = 0
    private var idGood = 0
    private var idMiss = 0
    private var idCountdown = 0
    private var idGo = 0
    private var idCombo = 0
    private var idFinish = 0
    private var idBuzzer = 0
    private var idYes = 0
    private var idCheer = 0

    var enabled: Boolean = true

    init {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder()
                .setMaxStreams(8)
                .setAudioAttributes(attrs)
                .build()
            val am = context.applicationContext.assets
            fun load(file: String): Int = runCatching {
                am.openFd("audio/sfx/$file").use { afd -> sp.load(afd, 1) }
            }.onFailure {
                Log.w(TAG, "failed loading sfx/$file: ${it.message}")
            }.getOrDefault(0)

            idPerfect = load("sfx_perfect.wav")
            idGood = load("sfx_good.wav")
            idMiss = load("sfx_miss.wav")
            idCountdown = load("sfx_countdown.wav")
            idGo = load("sfx_go.wav")
            idCombo = load("sfx_combo.wav")
            idFinish = load("sfx_finish.wav")
            idBuzzer = load("sfx_buzzer.wav")
            idYes = load("sfx_yes.wav")
            idCheer = load("sfx_cheer.wav")
            pool = sp
        }.onFailure {
            Log.w(TAG, "SoundPool init failed: ${it.message}")
        }
    }

    fun playPerfect(combo: Int = 0) {
        val rate = (1.0f + minOf(combo, 30) * 0.006f).coerceIn(1.0f, 1.18f)
        play(idPerfect, vol = 0.85f, rate = rate)
    }

    fun playGood() = play(idGood, vol = 0.72f)
    fun playMiss() = play(idMiss, vol = 0.55f)
    fun playCountdown() = play(idCountdown, vol = 0.78f)
    fun playGo() = play(idGo, vol = 0.88f)
    fun playComboMilestone() = play(idCombo, vol = 0.82f)
    fun playFinish() = play(idFinish, vol = 0.86f)
    fun playBuzzer() = play(idBuzzer, vol = 0.78f)
    fun playYes() = play(idYes, vol = 0.86f)
    fun playCheer() = play(idCheer, vol = 0.80f)

    private fun play(id: Int, vol: Float, rate: Float = 1.0f) {
        if (!enabled || id == 0) return
        runCatching {
            pool?.play(id, vol, vol, 1, 0, rate)
        }
    }

    fun release() {
        runCatching { pool?.release() }
        pool = null
    }

    companion object {
        private const val TAG = "FridaySfx"
    }
}
