package com.fridaynight.dancer.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.fridaynight.dancer.game.RhythmEngine
import com.fridaynight.dancer.game.RhythmGameOverlay
import com.fridaynight.dancer.game.ScoreStore
import com.fridaynight.dancer.game.SoundFxPlayer
import com.fridaynight.dancer.game.XFactorMeme
import com.fridaynight.dancer.platform.LaunchActivity
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private val NightYellow = Color(0xFFFFD21F)
private val NeonCyan = Color(0xFF1EEBFF)
private val NeonRed = Color(0xFFFF364A)
private val PanelDark = Color(0xCC14141B)
private val BtnDark = Color(0xE626262F)
private val TextWhite = Color(0xFFF4F4F7)
private val TextDim = Color(0xFFB9B9C6)

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val controller = remember { DanceController(scope) }
    val rhythmEngine = remember { RhythmEngine() }
    val scoreStore = remember(context) { ScoreStore(context) }
    val sfx = remember(context) { SoundFxPlayer(context) }
    var gameVisible by remember { mutableStateOf(false) }

    val forced = remember {
        activity?.intent?.getBooleanExtra(DanceController.EXTRA_FORCE, false) == true
    }
    val today = remember { LocalDate.now() }
    val isFriday = remember { forced || today.dayOfWeek == DayOfWeek.FRIDAY }
    val weekdayName = remember {
        today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    }

    // Launch straight onto the MR stage so opening from the PICO launcher ALWAYS shows
    // the X Factor stage, Beck Martin & Nailong immediately (no blank/empty wait screen)!
    var started by remember { mutableStateOf(true) }
    var musicOn by remember { mutableStateOf(true) }
    var partyBoost by remember { mutableStateOf(false) }
    var vibeIdx by remember { mutableStateOf(0) }
    var quoteTick by remember { mutableStateOf(0) }
    var memeBanner by remember { mutableStateOf<String?>(null) }
    var status by remember {
        mutableStateOf(
            if (isFriday) "今天就是星期五，舞会即将自动开场…"
            else "今天是 $weekdayName · 周五检测未命中"
        )
    }
    controller.onStatus = { msg -> status = msg }

    DisposableEffect(Unit) {
        onDispose {
            sfx.release()
            controller.release()
        }
    }

    // Rotate live X Factor audience meme quotes every 5 seconds on the party stage
    LaunchedEffect(started, gameVisible) {
        while (started && !gameVisible) {
            kotlinx.coroutines.delay(5000)
            quoteTick++
            memeBanner = null
        }
    }

    LaunchedEffect(isFriday) {
        if (isFriday) {
            kotlinx.coroutines.delay(1500)
            started = true
        }
    }

    // Do NOT auto-hijack stage height via background plane-locking on startup (which could
    // jump the stage to a far floor/desk plane out of sight). Users can tap "锁定地板" anytime!
    LaunchedEffect(started) {
        if (started) {
            requestFloorPermission(context) { _ -> }
        }
    }

    val currentVibe = XFactorMeme.DanceVibe.values()[vibeIdx]

    Box(modifier = Modifier.fillMaxSize()) {
        if (started) {
            SpatialView(
                modifier = Modifier.fillMaxSize(),
                initial = { content, _ -> controller.populate(content) },
            )
        }

        // ---- top status + live X Factor meme ticker (hidden while rhythm game is open) ----
        if (!gameVisible) Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 680.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(PanelDark)
                .padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "FRIDAY NIGHT · X FACTOR 周五舞会",
                color = NightYellow,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = memeBanner ?: if (started) XFactorMeme.pickIdleQuote(quoteTick) else status,
                color = if (memeBanner != null) NeonCyan else TextDim,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (!started) {
            // ---- welcome / gate card ----
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(PanelDark)
                    .padding(horizontal = 30.dp, vertical = 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (isFriday) "今晚就是 Friday Night！" else "周五还没到，但快乐可以提前",
                    color = TextWhite,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Beck Martin 本尊达人秀魔性舞步 × 奶龙 双人 MR 演唱会。" +
                        "霓虹舞台 + 4 盏 X Factor 评委灯会在你真实房间里落地！",
                    color = TextDim,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp, bottom = 24.dp),
                )
                PicoButton(
                    text = if (isFriday) "立即开场" else "不管，先跳为敬",
                    primary = true,
                ) { started = true }
                if (!isFriday) {
                    Text(
                        text = "（正式规则：仅星期五自动开场；也可用 --force / --ez force true 演练）",
                        color = Color(0xFF7E7E8C),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }
        } else if (!gameVisible) {
            // ---- bottom control bar with X Factor meme toys & stage controls ----
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 26.dp, start = 12.dp, end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Row 1: Fun X Factor interactive meme buttons
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(PanelDark)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PicoButton("节拍挑战", primary = true) {
                        rhythmEngine.reset()
                        gameVisible = true
                    }
                    PicoButton("4个YES!", accentColor = Color(0xFF1A7F5A)) {
                        sfx.playYes()
                        controller.triggerFourYesCelebration()
                        memeBanner = "Simon & 评委团全票通过：4 个 YES！直接晋级周五总决赛！"
                    }
                    PicoButton("按红X!", accentColor = NeonRed) {
                        sfx.playBuzzer()
                        controller.triggerJudgeBuzzer()
                        memeBanner = "BZZT! 评委按下红 X —— 但 Beck 根本停不下来，继续跳！"
                    }
                    PicoButton("舞风·${currentVibe.label}") {
                        vibeIdx = (vibeIdx + 1) % XFactorMeme.DanceVibe.values().size
                        val next = XFactorMeme.DanceVibe.values()[vibeIdx]
                        controller.setDanceVibe(next)
                        sfx.playCheer()
                        memeBanner = "切换舞台模式：${next.label}（${next.subtitle}）"
                    }
                }

                // Row 2: Room / audio / lighting utilities
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(PanelDark)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PicoButton(if (partyBoost) "狂欢灯光·开" else "狂欢灯光", compact = true) {
                        partyBoost = !partyBoost
                        controller.setFeverMode(partyBoost)
                        if (partyBoost) {
                            sfx.playComboMilestone()
                            controller.triggerHitEffect(RhythmEngine.Judge.PERFECT, true, true, 20)
                        }
                    }
                    PicoButton("重新归位", compact = true) { controller.recenterInFrontOfHead() }
                    PicoButton("锁定地板", compact = true) {
                        requestFloorPermission(context) { granted ->
                            if (granted) controller.lockFloor()
                        }
                    }
                    PicoButton(if (musicOn) "暂停音乐" else "播放音乐", compact = true) {
                        musicOn = !musicOn
                        controller.setMusicPlaying(musicOn)
                    }
                    PicoButton("结束", danger = true, compact = true) { activity?.finish() }
                }
            }
        }

        if (gameVisible) {
            RhythmGameOverlay(
                engine = rhythmEngine,
                scoreStore = scoreStore,
                sfx = sfx,
                scope = scope,
                onDownbeat = { controller.restartSoundtrack() },
                onHitEffect = { judge, fever, milestone, combo ->
                    controller.triggerHitEffect(judge, fever, milestone, combo)
                },
                onFeverChange = { fever ->
                    controller.setFeverMode(fever || partyBoost)
                },
                onExit = {
                    gameVisible = false
                    rhythmEngine.reset()
                    controller.setFeverMode(partyBoost)
                },
            )
        }
    }
}

@Composable
private fun PicoButton(
    text: String,
    primary: Boolean = false,
    danger: Boolean = false,
    accentColor: Color? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        accentColor != null -> accentColor
        primary -> NightYellow
        danger -> Color(0xFFB3402F)
        else -> BtnDark
    }
    val fg = if (primary) Color(0xFF191919) else TextWhite
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (compact) 14.dp else 18.dp,
                vertical = if (compact) 9.dp else 11.dp,
            ),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = if (compact) 13.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

private fun requestFloorPermission(context: Context, onResult: (Boolean) -> Unit) {
    val permission = DanceController.PERMISSION_SPATIAL_DATA
    if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
        onResult(true)
        return
    }
    val activity = context.findActivity() as? LaunchActivity
    if (activity == null) {
        onResult(false)
        return
    }
    activity.spatialDataCallback = onResult
    ActivityCompat.requestPermissions(
        activity,
        arrayOf(permission),
        LaunchActivity.REQ_SPATIAL_DATA,
    )
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
