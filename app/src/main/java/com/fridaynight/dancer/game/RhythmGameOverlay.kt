package com.fridaynight.dancer.game

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.CoroutineScope
import kotlin.math.ceil

private val NightYellow = Color(0xFFFFD21F)
private val NeonCyan = Color(0xFF1EEBFF)
private val NeonMagenta = Color(0xFFFF2AD4)
private val PanelDark = Color(0xE614141B)
private val CardDark = Color(0xCC222230)
private val TrackLine = Color(0x44FFFFFF)
private val NoteCyan = Color(0xFF66EEFF)
private val NoteAccent = Color(0xFFFF42C6)
private val TextWhite = Color(0xFFF4F4F7)
private val TextDim = Color(0xFFB9B9C6)
private val JudgePerfect = Color(0xFFFFE14D)
private val JudgeGood = Color(0xFF5BE7FF)
private val JudgeMiss = Color(0xFFFF6A5A)

/**
 * Full rhythm-game overlay:
 *  IDLE (difficulty picker + personal bests)
 *    -> COUNTDOWN (2s with tick SFX)
 *    -> PLAYING (beat track + accent notes + Fever banner + hit button + 3D stage fx)
 *    -> RESULT (S/A/B/C rank + NEW RECORD badge + retry / change difficulty / exit)
 */
@Composable
fun RhythmGameOverlay(
    engine: RhythmEngine,
    scoreStore: ScoreStore,
    sfx: SoundFxPlayer,
    scope: CoroutineScope,
    onDownbeat: () -> Unit,
    onHitEffect: (RhythmEngine.Judge, Boolean, Boolean, Int) -> Unit,
    onFeverChange: (Boolean) -> Unit,
    onExit: () -> Unit,
) {
    var frame by remember { mutableStateOf(0) }
    var isNewRecord by remember { mutableStateOf(false) }
    var bestRecord by remember(engine.difficulty) {
        mutableStateOf(scoreStore.load(engine.difficulty))
    }

    val tapHolder = remember { arrayOfNulls<() -> Unit>(1) }
    val phaseRef = remember { arrayOf(engine.phase) }
    val lastCountdownTick = remember { intArrayOf(-1) }
    val lastMissCount = remember { intArrayOf(0) }
    val lastYesCount = remember { intArrayOf(0) }

    fun startRun(diff: RhythmEngine.Difficulty = engine.difficulty) {
        engine.setDifficulty(diff)
        bestRecord = scoreStore.load(diff)
        isNewRecord = false
        lastCountdownTick[0] = -1
        lastMissCount[0] = 0
        lastYesCount[0] = 0
        onFeverChange(false)
        engine.beginCountdown(System.nanoTime() / 1_000_000_000.0)
    }

    fun performTap() {
        val hit = engine.tap(System.nanoTime() / 1_000_000_000.0) ?: return
        when (hit.judge) {
            RhythmEngine.Judge.PERFECT -> sfx.playPerfect(hit.combo)
            RhythmEngine.Judge.GOOD -> sfx.playGood()
            else -> Unit
        }
        val yesNow = XFactorMeme.yesCount(hit.combo)
        if (yesNow > lastYesCount[0]) {
            lastYesCount[0] = yesNow
            if (yesNow == 4) sfx.playYes() else sfx.playComboMilestone()
        } else if (hit.isComboMilestone) {
            sfx.playComboMilestone()
        }
        onHitEffect(hit.judge, engine.isFever, hit.isComboMilestone || yesNow == 4, hit.combo)
    }
    tapHolder[0] = { performTap() }

    val bridge = remember(scope) {
        GameInputBridge(scope) { tapHolder[0]?.invoke() }
    }

    DisposableEffect(Unit) {
        bridge.start()
        onDispose {
            onFeverChange(false)
            bridge.stop()
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanosCompat { ns ->
                val prevPhase = phaseRef[0]
                engine.tick(ns / 1_000_000_000.0)

                if (engine.phase == RhythmEngine.Phase.COUNTDOWN) {
                    val tickNum = ceil(engine.countdownRemain).toInt().coerceAtLeast(1)
                    if (tickNum != lastCountdownTick[0]) {
                        lastCountdownTick[0] = tickNum
                        sfx.playCountdown()
                    }
                }

                if (prevPhase == RhythmEngine.Phase.COUNTDOWN &&
                    engine.phase == RhythmEngine.Phase.PLAYING
                ) {
                    sfx.playGo()
                    onDownbeat()
                }

                if (engine.phase == RhythmEngine.Phase.PLAYING &&
                    engine.missCount > lastMissCount[0]
                ) {
                    lastMissCount[0] = engine.missCount
                    lastYesCount[0] = 0
                    // Every 3rd miss blasts the dramatic X Factor red-X buzzer; other misses play soft thud
                    if (engine.missCount % 3 == 1) sfx.playBuzzer() else sfx.playMiss()
                    onHitEffect(RhythmEngine.Judge.MISS, false, false, 0)
                }

                if (prevPhase == RhythmEngine.Phase.PLAYING &&
                    engine.phase == RhythmEngine.Phase.RESULT
                ) {
                    onFeverChange(false)
                    sfx.playFinish()
                    isNewRecord = scoreStore.recordIfBest(
                        difficulty = engine.difficulty,
                        score = engine.score,
                        rank = engine.rank,
                        maxCombo = engine.maxCombo,
                    )
                    bestRecord = scoreStore.load(engine.difficulty)
                }

                phaseRef[0] = engine.phase
                frame++
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (engine.phase) {
            RhythmEngine.Phase.IDLE -> DifficultyPickerView(
                selected = engine.difficulty,
                scoreStore = scoreStore,
                onSelect = { diff ->
                    engine.setDifficulty(diff)
                    bestRecord = scoreStore.load(diff)
                },
                onStart = { startRun(engine.difficulty) },
                onExit = onExit,
            )

            RhythmEngine.Phase.COUNTDOWN -> CountdownView(engine, frame)

            RhythmEngine.Phase.PLAYING -> PlayingView(
                engine = engine,
                bestScore = bestRecord.bestScore,
                frame = frame,
                onHit = { performTap() },
            )

            RhythmEngine.Phase.RESULT -> ResultView(
                engine = engine,
                bestRecord = bestRecord,
                isNewRecord = isNewRecord,
                onRetry = { startRun(engine.difficulty) },
                onChangeDifficulty = { engine.reset() },
                onExit = onExit,
            )
        }

        if (engine.phase == RhythmEngine.Phase.COUNTDOWN ||
            engine.phase == RhythmEngine.Phase.PLAYING
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 26.dp, end = 22.dp)
                    .size(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xCC26262F))
                    .clickable {
                        onFeverChange(false)
                        onExit()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DifficultyPickerView(
    selected: RhythmEngine.Difficulty,
    scoreStore: ScoreStore,
    onSelect: (RhythmEngine.Difficulty) -> Unit,
    onStart: () -> Unit,
    onExit: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelDark)
                .border(2.dp, Color(0x44FFD21F), RoundedCornerShape(28.dp))
                .padding(horizontal = 28.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "周五节拍挑战 · 140 BPM",
                color = NightYellow,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "选择挑战难度，随原曲《Friday Night》节拍点亮霓虹舞台",
                color = TextDim,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (diff in RhythmEngine.Difficulty.values()) {
                    val active = diff == selected
                    val rec = scoreStore.load(diff)
                    val accent = when (diff) {
                        RhythmEngine.Difficulty.CHILL -> NeonCyan
                        RhythmEngine.Difficulty.PARTY -> NightYellow
                        RhythmEngine.Difficulty.CRAZY -> NeonMagenta
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (active) Color(0xFF2B2B3D) else CardDark)
                            .border(
                                width = if (active) 3.dp else 1.dp,
                                color = if (active) accent else Color(0x33FFFFFF),
                                shape = RoundedCornerShape(20.dp),
                            )
                            .clickable { onSelect(diff) }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            diff.label,
                            color = if (active) accent else TextWhite,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            diff.subtitle,
                            color = TextDim,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (rec.bestScore > 0) "最佳 ${rec.bestScore} (${rec.bestRank})" else "暂无记录",
                            color = if (rec.bestScore > 0) NightYellow else Color(0xFF77778A),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                GameButton("开始挑战！", primary = true, onClick = onStart)
                GameButton("返回舞会", onClick = onExit)
            }
        }
    }
}

@Composable
private fun CountdownView(engine: RhythmEngine, @Suppress("UNUSED_PARAMETER") frame: Int) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "节拍挑战 · ${engine.difficulty.label}",
                color = NeonCyan,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = ceil(engine.countdownRemain).toInt().coerceAtLeast(1).toString(),
                color = NightYellow,
                fontSize = 120.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "在音符到达黄色判定环时拍下去 · 连续 15 连击触发 FEVER 狂欢灯光！",
                color = TextDim,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PlayingView(
    engine: RhythmEngine,
    bestScore: Int,
    frame: Int,
    onHit: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Hud(engine, bestScore)
        Spacer(Modifier.weight(1f))
        JudgementBlock(engine)
        Spacer(Modifier.height(6.dp))
        BeatTrack(engine, frame)
        Spacer(Modifier.height(16.dp))
        HitButton(isFever = engine.isFever, onHit = onHit)
        Spacer(Modifier.height(10.dp))
        Text(
            "点按「拍!」 · 手柄 Trigger / A 键 · 裸手捏合",
            color = TextDim,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Hud(engine: RhythmEngine, bestScore: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column {
                Text(
                    if (bestScore > 0) "SCORE · BEST $bestScore" else "SCORE",
                    color = TextDim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    engine.score.toString(),
                    color = if (engine.isFever) NightYellow else TextWhite,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (engine.isFever) {
                    Text(
                        "FEVER ×1.25",
                        color = NeonMagenta,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    if (engine.combo > 1) "${engine.combo} COMBO" else "COMBO",
                    color = when {
                        engine.isFever -> NeonMagenta
                        engine.combo >= 8 -> NightYellow
                        else -> TextDim
                    },
                    fontSize = if (engine.combo > 1) 26.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${engine.difficulty.label} · MAX ${engine.maxCombo}",
                    color = TextDim,
                    fontSize = 11.sp,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("PERFECT", color = TextDim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    engine.perfectCount.toString(),
                    color = JudgePerfect,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0x28FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(engine.progress.coerceIn(0f, 1f))
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (engine.isFever) NeonMagenta else NightYellow),
            )
        }
        // X Factor 4 Judges live YES/NO indicator strip
        val yesCount = XFactorMeme.yesCount(engine.combo)
        val buzzed = engine.lastJudge == RhythmEngine.Judge.MISS
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val states = XFactorMeme.computeJudgeStates(engine.combo, buzzed)
                for (i in XFactorMeme.JUDGES.indices) {
                    val j = XFactorMeme.JUDGES[i]
                    val st = states[i]
                    val pillBg = when (st) {
                        XFactorMeme.JudgeLampState.YES -> NightYellow
                        XFactorMeme.JudgeLampState.NO_BUZZ -> Color(0xFFFF2B3E)
                        XFactorMeme.JudgeLampState.IDLE -> Color(0x44FFFFFF)
                    }
                    val pillFg = if (st == XFactorMeme.JudgeLampState.YES) Color(0xFF191919) else TextWhite
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(pillBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = when (st) {
                                XFactorMeme.JudgeLampState.YES -> "${j.name} YES"
                                XFactorMeme.JudgeLampState.NO_BUZZ -> "${j.name} ✕"
                                XFactorMeme.JudgeLampState.IDLE -> j.name
                            },
                            color = pillFg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Text(
                text = XFactorMeme.pickJudgeQuote(yesCount, buzzed, engine.judgeToken),
                color = if (buzzed) JudgeMiss else NeonCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun JudgementBlock(engine: RhythmEngine) {
    val label: String
    val sub: String
    val color: Color
    when (engine.lastJudge) {
        RhythmEngine.Judge.PERFECT -> {
            label = if (engine.isFever) "FEVER 完美!" else "完美!"
            sub = when {
                engine.lastTimingErrorSec < -0.03 -> "微早"
                engine.lastTimingErrorSec > 0.03 -> "微晚"
                else -> "正中红心"
            }
            color = JudgePerfect
        }

        RhythmEngine.Judge.GOOD -> {
            label = "不错"
            sub = if (engine.lastTimingErrorSec < 0) "稍早" else "稍晚"
            color = JudgeGood
        }

        RhythmEngine.Judge.MISS -> {
            label = "Miss"
            sub = "没关系，跟紧下一拍"
            color = JudgeMiss
        }

        RhythmEngine.Judge.NONE -> {
            label = " "
            sub = " "
            color = TextDim
        }
    }
    Column(
        modifier = Modifier.height(86.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            color = color,
            fontSize = 42.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            sub,
            color = TextDim,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BeatTrack(engine: RhythmEngine, @Suppress("UNUSED_PARAMETER") frame: Int) {
    val approach = 1.35
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .padding(horizontal = 22.dp),
    ) {
        val w = maxWidth
        val judgeX = w * 0.82f
        val travel = w * 0.72f
        val ringColor = if (engine.isFever) NeonMagenta else NightYellow

        // centre rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = 64.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(TrackLine),
        )
        // judgement ring
        Box(
            modifier = Modifier
                .offset(x = judgeX - 28.dp, y = 36.dp)
                .size(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .border(4.dp, ringColor, RoundedCornerShape(28.dp)),
        )
        // judgement line
        Box(
            modifier = Modifier
                .offset(x = judgeX - 2.dp, y = 22.dp)
                .size(4.dp, 88.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(ringColor),
        )

        for (n in engine.notes) {
            if (n.judged) continue
            val delta = n.time - engine.songTime
            if (delta < -0.18 || delta > approach) continue
            val x = judgeX - travel * (delta / approach).toFloat()
            val close = kotlin.math.abs(delta) <= engine.activeGoodWindow
            val d = when {
                close && n.isAccent -> 36.dp
                close -> 30.dp
                n.isAccent -> 28.dp
                else -> 22.dp
            }
            val bg = when {
                close -> NightYellow
                n.isAccent -> NoteAccent
                else -> NoteCyan
            }
            Box(
                modifier = Modifier
                    .offset(x = x - d / 2, y = 66.dp - d / 2)
                    .size(d)
                    .clip(RoundedCornerShape(d / 2))
                    .background(bg)
                    .border(
                        width = if (n.isAccent) 2.dp else 0.dp,
                        color = if (n.isAccent) Color.White else Color.Transparent,
                        shape = RoundedCornerShape(d / 2),
                    ),
            )
        }
    }
}

@Composable
private fun HitButton(isFever: Boolean, onHit: () -> Unit) {
    val bg = if (isFever) NeonMagenta else NightYellow
    val fg = if (isFever) Color.White else Color(0xFF191919)
    Box(
        modifier = Modifier
            .size(124.dp)
            .clip(RoundedCornerShape(62.dp))
            .background(bg)
            .border(6.dp, Color(0x88FFFFFF), RoundedCornerShape(62.dp))
            .clickable(onClick = onHit),
        contentAlignment = Alignment.Center,
    ) {
        Text("拍!", color = fg, fontSize = 42.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ResultView(
    engine: RhythmEngine,
    bestRecord: ScoreStore.Record,
    isNewRecord: Boolean,
    onRetry: () -> Unit,
    onChangeDifficulty: () -> Unit,
    onExit: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xAA000000))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelDark)
                .border(
                    2.dp,
                    if (isNewRecord) NightYellow else Color(0x44FFFFFF),
                    RoundedCornerShape(28.dp),
                )
                .padding(horizontal = 32.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "舞会结算 · ${engine.difficulty.label}",
                color = TextDim,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (isNewRecord) {
                Text(
                    "NEW RECORD · 刷新最高分！",
                    color = NeonMagenta,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(
                engine.rank,
                color = when (engine.rank) {
                    "S" -> JudgePerfect
                    "A" -> JudgeGood
                    "B" -> TextWhite
                    else -> TextDim
                },
                fontSize = 92.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                engine.score.toString(),
                color = NightYellow,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "总分 · 历史最高 ${bestRecord.bestScore} (${bestRecord.bestRank})",
                color = TextDim,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                StatColumn("完美", engine.perfectCount.toString(), JudgePerfect)
                StatColumn("不错", engine.goodCount.toString(), JudgeGood)
                StatColumn("Miss", engine.missCount.toString(), JudgeMiss)
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "最大连击 ${engine.maxCombo}   ·   准确率 ${(engine.accuracy * 100).toInt()}%",
                color = TextWhite,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GameButton("再来一曲", primary = true, onClick = onRetry)
                GameButton("切换难度", onClick = onChangeDifficulty)
                GameButton("返回舞会", onClick = onExit)
            }
        }
    }
}

@Composable
private fun StatColumn(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(label, color = TextDim, fontSize = 13.sp)
    }
}

@Composable
private fun GameButton(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(if (primary) NightYellow else Color(0xFF2E2E3A))
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
    ) {
        Text(
            text,
            color = if (primary) Color(0xFF191919) else TextWhite,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

/** withFrameNanos is a runtime composable suspend hook; isolated for clarity. */
private suspend fun withFrameNanosCompat(block: (Long) -> Unit) {
    androidx.compose.runtime.withFrameNanos(block)
}
