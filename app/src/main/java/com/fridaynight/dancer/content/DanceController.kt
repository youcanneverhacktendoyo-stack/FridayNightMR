package com.fridaynight.dancer.content

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.fridaynight.dancer.game.RhythmEngine
import com.fridaynight.dancer.game.XFactorMeme
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Owns the MR concert dance scene inside the DefaultStage's SpatialView:
 *  - loads the neon Friday Night concert stage (v2, top deck flush at y=0,
 *    with spinning disco balls and floating sparkles)
 *  - loads the photorealistic head-grafted full-body rigged Beck Martin GLB
 *    and loops his Blender-baked skeletal dance clip
 *  - loads the high-fidelity Nailong GLB and drives a lively 140 BPM Q-bounce,
 *    sway, dance-vibe & hit-cheer groove
 *  - mounts 4 iconic 3D X Factor Judge X Lamps above the truss (YES gold /
 *    NO red buzzer / IDLE dim) reactive to streaks & misses
 *  - drives real-time dynamic neon PointLights, 3D beat shockwave rings, and
 *    ParticleComponent confetti bursts reactive to rhythm-game hits & Fever mode
 */
class DanceController(
    private val scope: CoroutineScope,
) {
    var onStatus: (String) -> Unit = {}

    private val main = Handler(Looper.getMainLooper())

    private var stageRoot: Entity? = null
    private var rig: Entity? = null
    private var beckEntity: Entity? = null
    private var nailongRig: Entity? = null
    private var beatRingEntity: Entity? = null
    private val judgeIdleEntities = ArrayList<Entity>(4)
    private val judgeYesEntities = ArrayList<Entity>(4)
    private val judgeNoEntities = ArrayList<Entity>(4)

    private var lightLeft: PointLightComponent? = null
    private var lightRight: PointLightComponent? = null
    private var lightCenter: PointLightComponent? = null
    private var confettiParticle: ParticleComponent? = null
    private var grooveJob: Job? = null

    private var hmd: HMDTrackingProvider? = null
    private var audio: AudioPlayerController? = null

    @Volatile
    private var grooveStartMs: Long = 0L

    @Volatile
    private var beatPeriodSec: Double = 60.0 / RhythmEngine.DEFAULT_BPM

    @Volatile
    private var lastHitMs: Long = 0L

    @Volatile
    private var lastHitPerfect: Boolean = false

    @Volatile
    private var feverActive: Boolean = false

    @Volatile
    private var confettiUntilMs: Long = 0L

    @Volatile
    private var buzzerUntilMs: Long = 0L

    @Volatile
    private var currentCombo: Int = 0

    @Volatile
    private var danceVibe: XFactorMeme.DanceVibe = XFactorMeme.DanceVibe.CLASSIC

    @Volatile
    private var floorWanted = false
    private var floorLocked = false

    suspend fun populate(content: SpatialViewContent) {
        val root = Entity()
        stageRoot = root
        content.addEntity(root)

        val danceRig = Entity()
        rig = danceRig
        root.addChild(danceRig)
        // Start HMD tracking early and wait briefly so initial horizontal yaw is ready
        runCatching {
            if (hmd == null) hmd = HMDTrackingProvider().also { it.start() }
        }
        repeat(8) {
            if (hmd?.latestData?.hmdPose != null) return@repeat
            delay(40)
        }
        placeStageInFrontOfUserUpright(danceRig)

        // ---- 1. Neon Friday-Night concert stage v2 (deck flush at y=0) ----
        val stage = withContext(Dispatchers.IO) {
            Entity.load("asset://models/stage.glb")
        }
        danceRig.addChild(stage)
        loopAllAnimations(stage)

        // ---- 2. Photorealistic full-body rigged Beck Martin (left) ----
        val beck = withContext(Dispatchers.IO) {
            Entity.load("asset://models/beck_martin.glb")
        }
        beck.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(BECK_X, 0f, BECK_Z))
        }
        danceRig.addChild(beck)
        beckEntity = beck
        loopAllAnimations(beck)

        // ---- 3. High-fidelity skeletally animated Nailong (right) ----
        val nailong = withContext(Dispatchers.IO) {
            Entity.load("asset://models/nailong.glb")
        }
        nailong.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(NAIL_X, 0f, NAIL_Z))
            setScaleVector(Vector3(NAIL_SCALE, NAIL_SCALE, NAIL_SCALE))
        }
        danceRig.addChild(nailong)
        nailongRig = nailong
        loopAllAnimations(nailong)

        // ---- 4. 3D beat shockwave ring ----
        runCatching {
            val ring = withContext(Dispatchers.IO) {
                Entity.load("asset://models/beat_ring.glb")
            }
            ring.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 0.02f, 0f))
                setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
            }
            danceRig.addChild(ring)
            beatRingEntity = ring
        }.onFailure { Log.w(TAG, "beat_ring optional load skipped: ${it.message}") }

        // ---- 5. 4 iconic X Factor Judge X Lamps above the truss ----
        loadJudgeLamps(danceRig)

        // ---- 6. Dynamic beat-reactive concert PointLights ----
        setupStageLights(danceRig)

        // ---- 7. Spatial confetti particle burst ----
        setupConfettiParticles(danceRig)

        // ---- 8. Soundtrack & real-time 140 BPM groove/light loop ----
        startBeat(danceRig)
        startStageGrooveLoop()
        // Re-align once more after all GLBs finish loading (~2.5s) in case the user looked around
        // while assets were streaming in, ensuring the stage ALWAYS appears dead-center in front!
        placeStageInFrontOfUserUpright(danceRig)
        onStatus("Beck Martin 本尊 × 奶龙 已登台 · X Factor 评委席就位")
    }

    private suspend fun loadJudgeLamps(parent: Entity) {
        judgeIdleEntities.clear()
        judgeYesEntities.clear()
        judgeNoEntities.clear()
        val xs = floatArrayOf(-1.26f, -0.42f, 0.42f, 1.26f)
        // Mounted at y=3.36m right above the concert truss so all 4 X Factor judge
        // lamps stay cleanly inside the headset FOV together with Beck & Nailong!
        val lampY = 3.36f
        val lampZ = -1.42f
        runCatching {
            for (x in xs) {
                val idle = withContext(Dispatchers.IO) { Entity.load("asset://models/judge_x_idle.glb") }
                val yes = withContext(Dispatchers.IO) { Entity.load("asset://models/judge_x_yes.glb") }
                val no = withContext(Dispatchers.IO) { Entity.load("asset://models/judge_x_no.glb") }
                idle.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, lampY, lampZ))
                    setScaleVector(Vector3(0.88f, 0.88f, 0.88f))
                }
                yes.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, lampY, lampZ))
                    setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                }
                no.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, lampY, lampZ))
                    setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                }
                parent.addChild(idle)
                parent.addChild(yes)
                parent.addChild(no)
                judgeIdleEntities.add(idle)
                judgeYesEntities.add(yes)
                judgeNoEntities.add(no)
            }
            Log.i(TAG, "loaded 4 X Factor 3D judge lamps")
        }.onFailure {
            Log.w(TAG, "judge lamps optional load skipped: ${it.message}")
        }
    }

    private fun setupStageLights(parent: Entity) {
        runCatching {
            val leftEntity = Entity()
            val leftLight = PointLightComponent(COLOR_CYAN, 2.2f, 5.5f)
            leftEntity.components.set(leftLight)
            leftEntity.components[TransformComponent::class.java]?.setPosition(
                Vector3(-1.45f, 2.55f, 0.55f)
            )
            parent.addChild(leftEntity)
            lightLeft = leftLight

            val rightEntity = Entity()
            val rightLight = PointLightComponent(COLOR_MAGENTA, 2.2f, 5.5f)
            rightEntity.components.set(rightLight)
            rightEntity.components[TransformComponent::class.java]?.setPosition(
                Vector3(1.45f, 2.55f, 0.55f)
            )
            parent.addChild(rightEntity)
            lightRight = rightLight

            val centerEntity = Entity()
            val centerLight = PointLightComponent(COLOR_GOLD, 2.0f, 6.0f)
            centerEntity.components.set(centerLight)
            centerEntity.components[TransformComponent::class.java]?.setPosition(
                Vector3(0f, 2.85f, 1.05f)
            )
            parent.addChild(centerEntity)
            lightCenter = centerLight

            // Dedicated soft warm studio DirectionalLight aimed from the audience toward the
            // dancers (pitch -12 deg) — strong studio key light so Beck's face & Nailong shine!
            val keyDirEntity = Entity()
            val keyDir = DirectionalLightComponent(COLOR_WARM, 2.8f)
            keyDirEntity.components.set(keyDir)
            keyDirEntity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 2.4f, 2.4f))
                setEulerAngles(EulerAngles(-12f, 0f, 0f))
            }
            parent.addChild(keyDirEntity)

            // Close studio fill PointLight right in front of Beck & Nailong
            val keyFaceEntity = Entity()
            val keyFaceLight = PointLightComponent(COLOR_WARM, 4.5f, 6.5f)
            keyFaceEntity.components.set(keyFaceLight)
            keyFaceEntity.components[TransformComponent::class.java]?.setPosition(
                Vector3(-0.15f, 1.55f, 1.15f)
            )
            parent.addChild(keyFaceEntity)
        }.onFailure {
            Log.w(TAG, "dynamic stage lights unavailable: ${it.message}")
        }
    }

    private fun setupConfettiParticles(parent: Entity) {
        runCatching {
            val emitter = Entity()
            emitter.components[TransformComponent::class.java]?.setPosition(
                Vector3(0f, 1.95f, 0.15f)
            )
            val pc = ParticleComponent().apply {
                isLoop = true
                isEmitting = false
                maxParticleCount = 160
                birthRate = 55f
                lifetime = 1.6f
                startSize = 0.045f
                startSpeed = 1.35f
                emitSpreadingAngle = 72f
                blendingMode = ParticleBlendingMode.ADDITIVE
                startColor = ParticleColorVaryingProperty(
                    ParticleVaryingPropertyType.RANDOM,
                    COLOR_GOLD,
                    COLOR_MAGENTA,
                )
                emitterShape = ParticleEmitterShape(
                    ParticleEmitterShapeType.CONE,
                    Vector3(1.6f, 0.25f, 0.8f),
                    ParticleEmissionLocation.VOLUME,
                    0f,
                    0f,
                )
            }
            emitter.components.set(pc)
            parent.addChild(emitter)
            confettiParticle = pc
        }.onFailure {
            Log.w(TAG, "confetti particles unavailable: ${it.message}")
        }
    }

    /** Trigger 3D stage visual reaction when the player hits a beat, misses, or enters Fever. */
    fun triggerHitEffect(
        judge: RhythmEngine.Judge,
        fever: Boolean,
        milestone: Boolean,
        combo: Int = 0,
    ) {
        feverActive = fever
        currentCombo = combo
        val now = SystemClock.uptimeMillis()
        when (judge) {
            RhythmEngine.Judge.PERFECT -> {
                lastHitMs = now
                lastHitPerfect = true
                confettiUntilMs = maxOf(confettiUntilMs, now + if (milestone) 1800L else 420L)
            }

            RhythmEngine.Judge.GOOD -> {
                lastHitMs = now
                lastHitPerfect = false
                if (milestone) {
                    confettiUntilMs = maxOf(confettiUntilMs, now + 1100L)
                }
            }

            RhythmEngine.Judge.MISS -> {
                feverActive = false
                currentCombo = 0
                buzzerUntilMs = now + 900L
            }

            RhythmEngine.Judge.NONE -> Unit
        }
    }

    /** Free-play meme button: light up all 4 golden YES judge lamps & fire confetti! */
    fun triggerFourYesCelebration() {
        val now = SystemClock.uptimeMillis()
        currentCombo = 20
        lastHitMs = now
        lastHitPerfect = true
        confettiUntilMs = maxOf(confettiUntilMs, now + 2600L)
    }

    /** Free-play meme button: flash iconic Simon Red X buzzer! */
    fun triggerJudgeBuzzer() {
        val now = SystemClock.uptimeMillis()
        currentCombo = 0
        buzzerUntilMs = now + 1200L
    }

    fun setDanceVibe(vibe: XFactorMeme.DanceVibe) {
        danceVibe = vibe
    }

    fun setFeverMode(active: Boolean) {
        feverActive = active
    }

    private fun loopAllAnimations(root: Entity) {
        val played = HashSet<Long>()
        runCatching {
            root.findSkinnedMeshEntity().forEach { mesh ->
                val clip = mesh.getAnimationResources().firstOrNull() ?: return@forEach
                mesh.playAnimation(clip.repeat(9999))
                played.add(mesh.id)
            }
        }
        val queue = ArrayDeque<Entity>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur.id !in played) {
                runCatching {
                    val clips = cur.getAnimationResources()
                    if (clips.isNotEmpty()) {
                        clips.forEach { clip -> cur.playAnimation(clip.repeat(9999)) }
                        played.add(cur.id)
                    }
                }
            }
            runCatching {
                cur.getChildren().forEach { queue.addLast(it) }
            }
        }
    }

    private fun startStageGrooveLoop() {
        grooveJob?.cancel()
        grooveStartMs = SystemClock.uptimeMillis()
        grooveJob = scope.launch {
            var lastParticleState = false
            while (isActive) {
                val now = SystemClock.uptimeMillis()
                val t = (now - grooveStartMs) / 1000.0
                val period = beatPeriodSec
                val beatAngle = 2.0 * PI * (t / period)
                val pulse = abs(sin(beatAngle * 0.5)).toFloat()
                val sharpBeat = pulse * pulse
                val sway = sin(2.0 * PI * (t / (period * 4.0))).toFloat()
                val swaySlow = sin(2.0 * PI * (t / (period * 8.0))).toFloat()

                val vibe = danceVibe
                val buzzerNow = now < buzzerUntilMs

                val hitAgeSec = (now - lastHitMs) / 1000f
                val hitBoost = if (hitAgeSec in 0f..0.32f) {
                    val k = 1f - hitAgeSec / 0.32f
                    k * k * (if (lastHitPerfect) 1.0f else 0.55f)
                } else {
                    0f
                }

                // 1. Nailong stage presence groove (layered gently over its 12-bone 5-phrase skeletal dance!)
                nailongRig?.let { e ->
                    runCatching {
                        e.components[TransformComponent::class.java]?.apply {
                            val hopY = (0.018f * vibe.hopMul * pulse) + (0.065f * hitBoost) +
                                (if (feverActive) 0.020f * sharpBeat else 0f)
                            setPosition(
                                Vector3(
                                    NAIL_X + 0.032f * vibe.swayMul * sway,
                                    hopY,
                                    NAIL_Z + 0.015f * cos(beatAngle * 0.5).toFloat(),
                                )
                            )
                            val boostScale = NAIL_SCALE * (1f + 0.04f * hitBoost)
                            setScaleVector(Vector3(boostScale, boostScale, boostScale))
                            val spinYaw = if (vibe == XFactorMeme.DanceVibe.SPIN) {
                                ((t * 95.0) % 360.0).toFloat()
                            } else {
                                6.0f * vibe.swayMul * swaySlow
                            }
                            setEulerAngles(
                                EulerAngles(
                                    pitch = 0f,
                                    yaw = spinYaw,
                                    roll = 0f,
                                )
                            )
                        }
                    }
                }

                // 2. Beck stage presence groove (layered over baked skeletal animation)
                beckEntity?.let { b ->
                    runCatching {
                        b.components[TransformComponent::class.java]?.apply {
                            setPosition(
                                Vector3(
                                    BECK_X + 0.032f * vibe.swayMul * swaySlow,
                                    0.018f * hitBoost + (if (vibe == XFactorMeme.DanceVibe.HYPED) 0.022f * pulse else 0f),
                                    BECK_Z,
                                )
                            )
                            val beckYaw = if (vibe == XFactorMeme.DanceVibe.SPIN) {
                                22.0f * swaySlow
                            } else {
                                7.5f * vibe.swayMul * swaySlow
                            }
                            setEulerAngles(
                                EulerAngles(
                                    pitch = 0f,
                                    yaw = beckYaw,
                                    roll = if (vibe == XFactorMeme.DanceVibe.HYPED) 2.5f * sway else 0f,
                                )
                            )
                        }
                    }
                }

                // 3. Expanding 3D beat shockwave ring on hits
                beatRingEntity?.let { ring ->
                    runCatching {
                        val ringAge = (now - lastHitMs) / 1000f
                        ring.components[TransformComponent::class.java]?.apply {
                            if (ringAge in 0f..0.42f) {
                                val p = ringAge / 0.42f
                                val sc = 0.55f + 1.55f * p
                                val heightScale = (1f - p).coerceAtLeast(0.05f)
                                setPosition(Vector3(0f, 0.03f + 0.22f * p, 0f))
                                setScaleVector(Vector3(sc, heightScale, sc))
                            } else {
                                setScaleVector(Vector3(0.001f, 0.001f, 0.001f))
                            }
                        }
                    }
                }

                // 4. Update the 4 iconic 3D X Factor Judge X Lamps above the stage
                if (judgeIdleEntities.size == 4) {
                    val states = XFactorMeme.computeJudgeStates(currentCombo, buzzerNow)
                    val lampPulse = 0.90f + 0.12f * sharpBeat
                    // During idle party mode (no active buzzer & combo==0), smoothly ripple a
                    // golden X chase across the 4 judge lamps every 2 beats so they feel alive!
                    val partyChaseIdx = if (currentCombo == 0 && !buzzerNow) (t / (period * 2.0)).toInt().mod(4) else -1
                    for (i in 0 until 4) {
                        val st = if (partyChaseIdx == i) XFactorMeme.JudgeLampState.YES else states[i]
                        runCatching {
                            judgeIdleEntities[i].components[TransformComponent::class.java]?.setScaleVector(
                                if (st == XFactorMeme.JudgeLampState.IDLE) Vector3(0.88f, 0.88f, 0.88f) else TINY
                            )
                            judgeYesEntities[i].components[TransformComponent::class.java]?.setScaleVector(
                                if (st == XFactorMeme.JudgeLampState.YES) Vector3(lampPulse, lampPulse, lampPulse) else TINY
                            )
                            judgeNoEntities[i].components[TransformComponent::class.java]?.setScaleVector(
                                if (st == XFactorMeme.JudgeLampState.NO_BUZZ) Vector3(1.08f, 1.08f, 1.08f) else TINY
                            )
                        }
                    }
                }

                // 5. Beat-reactive neon PointLights (flashes red on buzzer, gold/magenta in Fever)
                val beatIdx = (t / period).toInt()
                val feverBoost = if (feverActive) 1.55f else 1.0f
                val flash = 1.0f + 1.25f * sharpBeat + 1.8f * hitBoost
                runCatching {
                    lightLeft?.apply {
                        intensity = 1.6f * flash * feverBoost
                        color = when {
                            buzzerNow -> COLOR_RED
                            beatIdx % 4 < 2 -> COLOR_CYAN
                            else -> COLOR_MAGENTA
                        }
                    }
                    lightRight?.apply {
                        intensity = 1.6f * flash * feverBoost
                        color = when {
                            buzzerNow -> COLOR_RED
                            beatIdx % 4 < 2 -> COLOR_MAGENTA
                            else -> COLOR_CYAN
                        }
                    }
                    lightCenter?.apply {
                        intensity = (1.3f + 1.4f * hitBoost) * feverBoost
                        color = when {
                            buzzerNow -> COLOR_RED
                            hitBoost > 0.35f && lastHitPerfect -> COLOR_GOLD
                            feverActive -> if (beatIdx % 2 == 0) COLOR_GOLD else COLOR_PURPLE
                            else -> COLOR_WARM
                        }
                    }
                }

                // 6. Confetti particles on Perfect / Combo milestones / Fever / 4-YES
                val shouldEmit = feverActive || now < confettiUntilMs
                if (shouldEmit != lastParticleState) {
                    runCatching {
                        confettiParticle?.isEmitting = shouldEmit
                    }
                    lastParticleState = shouldEmit
                }

                delay(GROOVE_FRAME_MS)
            }
        }
    }

    private fun startBeat(parent: Entity) {
        val candidates = listOf(
            Triple("friday_original", "asset://audio/friday_night_original.wav", 60.0 / RhythmEngine.DEFAULT_BPM),
            Triple("friday_beat", "asset://audio/friday_beat.wav", 0.5),
        )
        for ((name, uri, period) in candidates) {
            try {
                val audioEntity = Entity()
                parent.addChild(audioEntity)
                audioEntity.components.set(ObjectAudioComponent())
                val resource = AudioResource.load(name, uri, LoadType.FROM_ASSETS)
                audio = audioEntity.playAudio(resource)?.also { it.setLoop(true) }
                if (audio != null) {
                    beatPeriodSec = period
                    Log.i(TAG, "playing soundtrack: $name (beatPeriod=${period}s)")
                    return
                }
            } catch (t: Throwable) {
                Log.w(TAG, "audio unavailable: $name (${t.message})")
            }
        }
        Log.e(TAG, "no soundtrack could be started")
    }

    fun setMusicPlaying(playing: Boolean) {
        val c = audio ?: return
        if (playing) c.play() else c.pause()
    }

    fun restartSoundtrack() {
        grooveStartMs = SystemClock.uptimeMillis()
        currentCombo = 0
        main.post {
            runCatching {
                val p = audio ?: return@runCatching
                p.seekTo(0L)
                p.play()
            }.onFailure { Log.w(TAG, "restart soundtrack failed: ${it.message}") }
        }
    }

    /**
     * Place the concert stage directly in front of where the user is currently
     * facing using **horizontal YAW only** (strictly zero pitch/roll!).
     *  - Always lands upright, level with the horizon, never tipped onto feet.
     *  - Even if the user turned around or the headset sits angled on a desk,
     *    the stage spawns right in front of the current gaze direction!
     */
    private fun placeStageInFrontOfUserUpright(danceRig: Entity, floorYOverride: Float? = null) {
        val pose = runCatching {
            if (hmd == null) {
                hmd = HMDTrackingProvider().also { it.start() }
            }
            hmd?.latestData?.hmdPose
        }.getOrNull()

        if (pose != null) {
            val hPos = pose.position
            // Project HMD forward (-Z) onto the horizontal XZ plane (strip pitch & roll!)
            val fwd = pose.rotation.rotateVector(Vector3(0f, 0f, -1f))
            val fx = fwd.x
            val fz = fwd.z
            val len = kotlin.math.hypot(fx.toDouble(), fz.toDouble()).toFloat()
            val (dirX, dirZ) = if (len > 0.05f) (fx / len) to (fz / len) else 0f to -1f

            // Stage sits STAGE_DIST_M metres in front along horizontal forward,
            // facing back toward the user (yaw only, zero pitch/roll!).
            val stageX = hPos.x + dirX * STAGE_DIST_M
            val stageZ = hPos.z + dirZ * STAGE_DIST_M
            val stageY = floorYOverride ?: (hPos.y - STAGE_EYE_DROP_M)
            // Stage local +Z faces audience; to face (-dirX, -dirZ), yaw = atan2(-dirX, -dirZ)
            val yawDeg = Math.toDegrees(kotlin.math.atan2((-dirX).toDouble(), (-dirZ).toDouble())).toFloat()

            danceRig.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(stageX, stageY, stageZ))
                setEulerAngles(EulerAngles(0f, yawDeg, 0f))
            }
            Log.i(TAG, "placed upright stage at ($stageX, $stageY, $stageZ) yaw=$yawDeg deg")
            return
        }

        // Fallback if HMD tracking data has not arrived yet
        danceRig.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, floorYOverride ?: STAGE_GROUND_Y, STAGE_FRONT_Z))
            setEulerAngles(EulerAngles(0f, 0f, 0f))
        }
    }

    fun recenterInFrontOfHead() {
        val danceRig = rig ?: return
        floorLocked = false
        floorWanted = false
        stageRoot?.addChild(danceRig)
        placeStageInFrontOfUserUpright(danceRig)
        onStatus("已归位到正前方，正在重新识别地板…")
        lockFloor()
    }

    fun lockFloor() {
        if (floorLocked) return
        floorWanted = true
        scope.launch {
            try {
                PlaneTrackingManager.start()
            } catch (t: Throwable) {
                Log.e(TAG, "plane tracking unavailable", t)
                onStatus("地板识别不可用，继续使用面前位置")
                floorWanted = false
                return@launch
            }
            onStatus("正在扫描脚下地板，低头环视一下…")
            repeat(FLOOR_SCAN_TRIES) {
                if (floorLocked) return@launch
                val anchors = runCatching { PlaneTrackingManager.loadAllAnchors() }
                    .getOrNull()
                val upward = anchors?.filter {
                    it.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD
                }.orEmpty()
                val floor = upward.firstOrNull { it.semantics == SemanticLabelType.FLOOR }
                    ?: upward.minByOrNull { it.transform.position.y }
                        ?.takeIf { it.transform.position.y < MAX_FLOOR_HEIGHT_M }
                if (floor != null) {
                    main.post { applyFloor(floor) }
                    return@launch
                }
                delay(FLOOR_SCAN_INTERVAL_MS)
            }
            if (!floorLocked) {
                floorWanted = false
                onStatus("暂未扫描到地板，已保留面前位置；可环视地面后点「锁定地板」")
            }
        }
    }

    private fun applyFloor(anchor: PlaneAnchor) {
        val root = stageRoot ?: return
        val danceRig = rig ?: return
        val p = root.convertPositionFrom(anchor.transform.position, null)

        // Guard against bogus floor detections (e.g. ceiling/shelf planes or far-away planes)
        // that would teleport the entire stage out of the user's FOV!
        val hmdY = runCatching { hmd?.latestData?.hmdPose?.position?.y }.getOrNull() ?: 0f
        val safeFloorY = p.y.coerceIn(hmdY - 1.55f, hmdY - 0.30f)

        root.addChild(danceRig)
        placeStageInFrontOfUserUpright(danceRig, floorYOverride = safeFloorY)
        floorLocked = true
        floorWanted = false
        onStatus("已锁定真实地板，周五开跳！")
    }

    fun release() {
        grooveJob?.cancel()
        grooveJob = null
        beckEntity = null
        nailongRig = null
        beatRingEntity = null
        judgeIdleEntities.clear()
        judgeYesEntities.clear()
        judgeNoEntities.clear()
        lightLeft = null
        lightRight = null
        lightCenter = null
        confettiParticle = null
        runCatching { audio?.stop() }
        runCatching { PlaneTrackingManager.stop() }
        runCatching { hmd?.stop() }
        audio = null
        hmd = null
    }

    companion object {
        private const val TAG = "FridayNight"
        // Distance & vertical drop calibrated from 3 rounds of live PICO 4 Ultra screenshots:
        // at 3.85 m distance and -0.45 m drop (so stage center y≈+1.0 m sits right in the
        // middle of the user's eye line!), the ENTIRE circular dancefloor, Beck's full body
        // head-to-shoes, Nailong head-to-toes, twin speaker stacks, neon X, disco balls,
        // AND all 4 X Factor judge lamps fit comfortably inside one glance!
        private const val STAGE_DIST_M = 3.85f
        private const val STAGE_EYE_DROP_M = 0.45f
        private const val STAGE_FRONT_Z = -3.85f
        private const val STAGE_GROUND_Y = -0.45f

        private const val BECK_X = -0.62f
        private const val BECK_Z = 0f
        private const val NAIL_X = 0.66f
        private const val NAIL_Z = 0.08f
        private const val NAIL_SCALE = 1.06f

        private const val GROOVE_FRAME_MS = 33L
        private const val FLOOR_SCAN_TRIES = 30
        private const val FLOOR_SCAN_INTERVAL_MS = 1000L
        private const val MAX_FLOOR_HEIGHT_M = 0.60f

        private val TINY = Vector3(0.001f, 0.001f, 0.001f)
        private val COLOR_CYAN = Color4(0.10f, 0.92f, 1.0f, 1.0f)
        private val COLOR_MAGENTA = Color4(1.0f, 0.14f, 0.80f, 1.0f)
        private val COLOR_GOLD = Color4(1.0f, 0.86f, 0.18f, 1.0f)
        private val COLOR_PURPLE = Color4(0.66f, 0.28f, 1.0f, 1.0f)
        private val COLOR_WARM = Color4(1.0f, 0.92f, 0.72f, 1.0f)
        private val COLOR_RED = Color4(1.0f, 0.08f, 0.12f, 1.0f)

        const val PERMISSION_SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"
        const val EXTRA_FORCE = "force"
    }
}
