package com.example.game

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class GamePhase {
    READY,
    RUNNING,
    GAME_OVER
}

enum class BiomeType {
    SUNSET,
    RAIN,
    VOLCANO,
    SNOW
}

enum class ObstacleType {
    LOW,
    HIGH,
    BLOCK,
    SPIKES,
    BOULDER,
    COIN,
    BOSS_ORB,
    POWER_ORB
}

enum class GameAction {
    START,
    LEFT,
    RIGHT,
    JUMP,
    SLIDE
}

data class HudSnapshot(
    val phase: GamePhase = GamePhase.READY,
    val distanceMeters: Int = 0,
    val coins: Int = 0,
    val bestScore: Int = 0,
    val biome: BiomeType = BiomeType.SUNSET,
    val bossActive: Boolean = false,
    val bossLevel: Int = 1,
    val bossHp: Int = 0,
    val bossMaxHp: Int = 4,
    val showBossWarning: Boolean = false,
    val showBossDefeated: Boolean = false
)

class TempleGameEngine(
    initialBestScore: Int = 0,
    private val onHudUpdate: (HudSnapshot) -> Unit,
    private val onNewBestScore: (Int) -> Unit
) {
    data class SegmentData(val index: Int)

    data class WorldObjectData(
        val type: ObstacleType,
        var x: Float,
        var z: Float,
        var spinRad: Float = 0f,
        val baseX: Float = x,
        val phaseOffset: Float = 0f
    )

    data class DoomBlastData(
        var x: Float,
        var y: Float,
        var z: Float
    )

    class RenderSnapshot {
        var phase: GamePhase = GamePhase.READY
        var totalTime: Float = 0f
        var speed: Float = 11f
        var dist: Float = 0f
        var biome: BiomeType = BiomeType.SUNSET
        var lightningFlash: Float = 0f
        var px: Float = 0f
        var py: Float = 0f
        var pz: Float = 0f
        var bankRollRad: Float = 0f
        var rigY: Float = 0.95f
        var rigX: Float = 0f
        var upX: Float = 0f
        var upY: Float = 0f
        var hipL: Float = 0f
        var hipR: Float = 0f
        var kneeL: Float = -0.1f
        var kneeR: Float = -0.1f
        var armL: Float = 0f
        var armR: Float = 0f
        var elbL: Float = 0.15f
        var elbR: Float = 0.15f
        var cloakRot: Float = 0f
        var bossActive: Boolean = false
        var bossX: Float = 0f
        var bossZ: Float = -19f
        var bossLevel: Int = 1
        var bossHitFlash: Float = 0f
        var bossAttackAnim: Float = 0f
        var segments: List<SegmentData> = emptyList()
        var objects: List<WorldObjectData> = emptyList()
        var blasts: List<DoomBlastData> = emptyList()
    }

    private val actionQueue = ConcurrentLinkedQueue<GameAction>()
    private val segments = mutableListOf<SegmentData>()
    private val objects = mutableListOf<WorldObjectData>()
    private val blasts = mutableListOf<DoomBlastData>()
    private val snapshot = RenderSnapshot()

    private var phase: GamePhase = GamePhase.READY
    private var nextSeg: Int = 0
    private var lane: Int = 1
    private var px: Float = 0f
    private var py: Float = 0f
    private var vy: Float = 0f
    private var slide: Float = 0f
    private var speed: Float = 11f
    private var dist: Float = 0f
    private var coins: Int = 0
    private var pz: Float = 0f
    @Volatile
    private var bestScore: Int = initialBestScore
    private var totalTime: Float = 0f

    // Biome & Weather state
    private var currentBiome: BiomeType = BiomeType.SUNSET
    private var lightningTimer: Float = 4f
    private var lightningFlash: Float = 0f

    // Boss battle state
    private var bossActive: Boolean = false
    private var bossLevel: Int = 1
    private var bossHp: Int = 0
    private var bossMaxHp: Int = 4
    private var bossX: Float = 0f
    private var bossAttackTimer: Float = 1.6f
    private var powerOrbTimer: Float = 1.2f
    private var bossHitFlash: Float = 0f
    private var bossAttackAnim: Float = 0f
    private var nextBossDist: Float = 180f
    private var bossWarningTimer: Float = 0f
    private var bossDefeatedTimer: Float = 0f

    // Pose state
    private var hipL = 0f
    private var hipR = 0f
    private var kneeL = -0.1f
    private var kneeR = -0.1f
    private var armL = 0f
    private var armR = 0f
    private var elbL = 0.15f
    private var elbR = 0.15f
    private var upX = 0f
    private var rigX = 0f
    private var rigY = 0.95f
    private var upY = 0f

    private var lastReportedDist = -1
    private var lastReportedCoins = -1
    private var lastReportedPhase: GamePhase? = null
    private var lastReportedBest = -1
    private var lastReportedBiome: BiomeType? = null
    private var lastReportedBossActive = false
    private var lastReportedBossHp = -1
    private var lastReportedWarning = false
    private var lastReportedDefeated = false

    init {
        resetWorld()
        emitHudIfChanged(force = true)
    }

    fun setInitialBestScore(best: Int) {
        if (best > bestScore) {
            bestScore = best
            emitHudIfChanged(force = true)
        }
    }

    fun enqueueAction(action: GameAction) {
        actionQueue.add(action)
    }

    fun step(dt: Float): RenderSnapshot {
        drainActions()
        totalTime += dt

        if (phase == GamePhase.RUNNING) {
            speed = min(11f + dist * 0.012f, 26f)
            pz -= speed * dt
            dist += speed * dt

            val targetX = LANES[lane]
            px += (targetX - px) * min(1f, dt * 12f)

            vy -= 26f * dt
            py += vy * dt
            if (py < 0f) {
                py = 0f
                vy = 0f
            }
            if (slide > 0f) {
                slide -= dt
            }

            // Update Biome every 220m
            val biomeIdx = ((dist / 220f).toInt()) % BiomeType.entries.size
            currentBiome = BiomeType.entries[biomeIdx]

            if (currentBiome == BiomeType.RAIN) {
                lightningTimer -= dt
                if (lightningTimer <= 0f) {
                    lightningFlash = 1f
                    lightningTimer = 3.5f + Random.nextFloat() * 4.5f
                }
            }
            if (lightningFlash > 0f) {
                lightningFlash = max(0f, lightningFlash - dt * 3.5f)
            }

            // Boss battle trigger & updates
            if (!bossActive && dist >= nextBossDist) {
                startBossBattle()
            }
            if (bossWarningTimer > 0f) bossWarningTimer = max(0f, bossWarningTimer - dt)
            if (bossDefeatedTimer > 0f) bossDefeatedTimer = max(0f, bossDefeatedTimer - dt)
            if (bossHitFlash > 0f) bossHitFlash = max(0f, bossHitFlash - dt * 4f)
            if (bossAttackAnim > 0f) bossAttackAnim = max(0f, bossAttackAnim - dt * 3f)

            if (bossActive) {
                updateBoss(dt)
            }

            // Generate upcoming segments & prune passed ones
            while (nextSeg * SEG_LEN < -pz + 110f) {
                addSegment(nextSeg++)
            }
            for (i in segments.indices.reversed()) {
                if (-segments[i].index * SEG_LEN - SEG_LEN * 0.5f > pz + SEG_LEN * 2f) {
                    segments.removeAt(i)
                }
            }

            // Update Doctor Doom arcane blasts toward the Boss
            val bossTargetZ = pz - 19f
            for (bIdx in blasts.indices.reversed()) {
                val blast = blasts[bIdx]
                blast.z -= (speed + 32f) * dt
                blast.x += (bossX - blast.x) * min(1f, dt * 8f)
                if (blast.z <= bossTargetZ + 1.2f) {
                    blasts.removeAt(bIdx)
                    if (bossActive) {
                        bossHitFlash = 1f
                        bossHp--
                        if (bossHp <= 0) {
                            defeatBoss()
                        }
                    }
                }
            }

            // Update obstacles, moving boulders, boss projectiles & collisions
            var died = false
            for (j in objects.indices.reversed()) {
                val obj = objects[j]
                if (obj.type == ObstacleType.BOULDER) {
                    obj.x = (sin(totalTime * 2.3f + obj.phaseOffset) * 2.2f)
                    obj.spinRad -= dt * 6f
                } else if (obj.type == ObstacleType.BOSS_ORB) {
                    obj.z += 7.5f * dt
                    obj.spinRad += dt * 7f
                } else if (obj.type == ObstacleType.COIN || obj.type == ObstacleType.POWER_ORB) {
                    obj.spinRad += dt * 4.5f
                }

                if (obj.z > pz + 10f) {
                    objects.removeAt(j)
                    continue
                }

                val hitZ = if (obj.type == ObstacleType.BOSS_ORB) 1.05f else 0.9f
                if (abs(obj.z - pz) < hitZ && abs(obj.x - px) < 1.05f) {
                    when (obj.type) {
                        ObstacleType.COIN -> {
                            if (py < 2.2f) {
                                coins++
                                objects.removeAt(j)
                                continue
                            }
                        }
                        ObstacleType.POWER_ORB -> {
                            if (py < 2.4f) {
                                blasts.add(DoomBlastData(px, max(1.1f, py + 1.0f), pz - 0.8f))
                                objects.removeAt(j)
                                continue
                            }
                        }
                        ObstacleType.LOW, ObstacleType.SPIKES -> if (py < 0.7f) died = true
                        ObstacleType.HIGH -> if (slide <= 0f) died = true
                        ObstacleType.BOULDER -> if (py < 1.15f) died = true
                        ObstacleType.BOSS_ORB -> if (py < 0.95f) died = true
                        ObstacleType.BLOCK -> died = true
                    }
                }
            }

            if (died) {
                die()
            }
        }

        updatePose(dt, totalTime)
        emitHudIfChanged(force = false)

        snapshot.phase = phase
        snapshot.totalTime = totalTime
        snapshot.speed = speed
        snapshot.dist = dist
        snapshot.biome = currentBiome
        snapshot.lightningFlash = lightningFlash
        snapshot.px = px
        snapshot.py = py
        snapshot.pz = pz
        snapshot.bankRollRad = (px - LANES[lane]) * 0.12f
        snapshot.rigY = rigY
        snapshot.rigX = rigX
        snapshot.upX = upX
        snapshot.upY = upY
        snapshot.hipL = hipL
        snapshot.hipR = hipR
        snapshot.kneeL = kneeL
        snapshot.kneeR = kneeR
        snapshot.armL = armL
        snapshot.armR = armR
        snapshot.elbL = elbL
        snapshot.elbR = elbR
        snapshot.bossActive = bossActive
        snapshot.bossX = bossX
        snapshot.bossZ = pz - 19f
        snapshot.bossLevel = bossLevel
        snapshot.bossHitFlash = bossHitFlash
        snapshot.bossAttackAnim = bossAttackAnim

        val isAlive = phase == GamePhase.RUNNING
        val isAir = py > 0.05f
        val isSliding = slide > 0f && !isAir
        val isRunning = isAlive && !isAir && !isSliding
        val ph = totalTime * (if (isAlive) speed * 0.62f else 2f)
        snapshot.cloakRot = if (isRunning) sin(ph * 2f) * 0.04f else 0f

        snapshot.segments = segments
        snapshot.objects = objects
        snapshot.blasts = blasts
        return snapshot
    }

    private fun startBossBattle() {
        bossActive = true
        bossMaxHp = 3 + bossLevel
        bossHp = bossMaxHp
        bossX = 0f
        bossAttackTimer = 1.6f
        powerOrbTimer = 1.1f
        bossWarningTimer = 2.2f
        // Clear upcoming regular obstacles immediately ahead so boss arena is clean
        for (i in objects.indices.reversed()) {
            if (objects[i].z < pz - 4f && objects[i].type != ObstacleType.COIN) {
                objects.removeAt(i)
            }
        }
    }

    private fun updateBoss(dt: Float) {
        bossX = sin(totalTime * (1.4f + bossLevel * 0.25f)) * 2.2f

        bossAttackTimer -= dt
        if (bossAttackTimer <= 0f) {
            bossAttackAnim = 1f
            val interval = max(1.05f, 1.85f - bossLevel * 0.15f)
            bossAttackTimer = interval

            // Attack 1 or 2 lanes with fiery boss orbs, always leaving at least 1 safe lane
            val safeLane = Random.nextInt(3)
            val twoLanes = bossLevel >= 2 || Random.nextFloat() < 0.45f
            for (l in 0..2) {
                if (l == safeLane) continue
                if (twoLanes || l == (safeLane + 1) % 3) {
                    objects.add(
                        WorldObjectData(
                            type = ObstacleType.BOSS_ORB,
                            x = LANES[l],
                            z = pz - 20f
                        )
                    )
                }
            }
        }

        powerOrbTimer -= dt
        if (powerOrbTimer <= 0f) {
            powerOrbTimer = 2.1f
            val orbLane = Random.nextInt(3)
            objects.add(
                WorldObjectData(
                    type = ObstacleType.POWER_ORB,
                    x = LANES[orbLane],
                    z = pz - 28f
                )
            )
        }
    }

    private fun defeatBoss() {
        bossActive = false
        bossHp = 0
        coins += 25
        bossLevel++
        nextBossDist = dist + 200f
        bossDefeatedTimer = 2.4f
        // Clear any remaining boss orbs on screen
        for (i in objects.indices.reversed()) {
            if (objects[i].type == ObstacleType.BOSS_ORB || objects[i].type == ObstacleType.POWER_ORB) {
                objects.removeAt(i)
            }
        }
    }

    private fun drainActions() {
        while (true) {
            val action = actionQueue.poll() ?: break
            when (action) {
                GameAction.START -> {
                    resetWorld()
                    phase = GamePhase.RUNNING
                }
                GameAction.LEFT -> {
                    if (phase == GamePhase.RUNNING && lane > 0) lane--
                }
                GameAction.RIGHT -> {
                    if (phase == GamePhase.RUNNING && lane < 2) lane++
                }
                GameAction.JUMP -> {
                    if (phase == GamePhase.RUNNING && py <= 0.01f) {
                        vy = 9.5f
                        slide = 0f
                    }
                }
                GameAction.SLIDE -> {
                    if (phase == GamePhase.RUNNING) {
                        if (py > 0.01f) vy = -14f
                        slide = 0.7f
                    }
                }
            }
        }
    }

    private fun resetWorld() {
        segments.clear()
        objects.clear()
        blasts.clear()
        nextSeg = 0
        lane = 1
        px = 0f
        py = 0f
        vy = 0f
        slide = 0f
        speed = 11f
        dist = 0f
        coins = 0
        pz = 0f
        currentBiome = BiomeType.SUNSET
        lightningFlash = 0f
        lightningTimer = 4f
        bossActive = false
        bossLevel = 1
        bossHp = 0
        bossMaxHp = 4
        nextBossDist = 180f
        bossWarningTimer = 0f
        bossDefeatedTimer = 0f
        bossHitFlash = 0f
        bossAttackAnim = 0f
        repeat(6) {
            addSegment(nextSeg++)
        }
    }

    private fun addSegment(index: Int) {
        segments.add(SegmentData(index))
        if (index < 3 || bossActive) return

        val z = -index * SEG_LEN - SEG_LEN * 0.5f
        val n = 1 + Random.nextInt(2)
        for (k in 0 until n) {
            val oz = z + SEG_LEN * 0.5f - 4f - k * (SEG_LEN / n) + (Random.nextFloat() * 3f - 1.5f)
            val l = Random.nextInt(3)
            val t = Random.nextFloat()
            val type = when {
                t < 0.24f -> ObstacleType.LOW
                t < 0.48f -> ObstacleType.HIGH
                t < 0.70f -> ObstacleType.BLOCK
                t < 0.86f -> ObstacleType.SPIKES
                else -> ObstacleType.BOULDER
            }
            objects.add(
                WorldObjectData(
                    type = type,
                    x = LANES[l],
                    z = oz,
                    baseX = LANES[l],
                    phaseOffset = Random.nextFloat() * 6.28f
                )
            )

            if (Random.nextFloat() < 0.7f) {
                val coinLane = (l + 1 + Random.nextInt(2)) % 3
                for (c in 0 until 4) {
                    objects.add(
                        WorldObjectData(
                            type = ObstacleType.COIN,
                            x = LANES[coinLane],
                            z = oz + c * 1.8f - 2.7f,
                            spinRad = c * 0.4f
                        )
                    )
                }
            }
        }
    }

    private fun die() {
        phase = GamePhase.GAME_OVER
        bossActive = false
        val d = floor(dist).toInt()
        if (d > bestScore) {
            bestScore = d
            onNewBestScore(bestScore)
        }
    }

    private fun updatePose(dt: Float, t: Float) {
        val k = min(1f, dt * 16f)
        val alive = phase == GamePhase.RUNNING
        val air = py > 0.05f
        val sl = slide > 0f && !air
        val run = alive && !air && !sl

        val ph = t * (if (alive) speed * 0.62f else 2f)
        val s = sin(ph)
        val c = cos(ph)

        var hl = 0f
        var hr = 0f
        var kl = -0.1f
        var kr = -0.1f
        var al = 0f
        var ar = 0f
        var el = 0.15f
        var er = 0.15f
        var ux = 0f
        var rx = 0f
        var ry = 0.95f

        when {
            !alive -> {
                ry = 0.95f + sin(t * 2f) * 0.01f
                al = sin(t * 2f) * 0.05f
                ar = -al
            }
            air -> {
                hl = 1.0f; kl = -1.3f; hr = -0.3f; kr = -0.7f
                al = 2.4f; ar = 2.4f; el = 0.3f; er = 0.3f; ux = -0.08f
            }
            sl -> {
                rx = 1.25f; ry = 0.45f
                hl = 0.05f; hr = 0.05f
                al = -1.7f; ar = -1.7f; el = 0.1f; er = 0.1f
            }
            run -> {
                hl = s * 0.95f
                hr = -s * 0.95f
                kl = -(0.2f + max(0f, -c) * 1.3f)
                kr = -(0.2f + max(0f, c) * 1.3f)
                al = -s * 0.85f
                ar = s * 0.85f
                el = 0.95f
                er = 0.95f
                ux = -0.22f
                ry = 0.95f + abs(c) * 0.07f
            }
        }

        hipL += (hl - hipL) * k
        hipR += (hr - hipR) * k
        kneeL += (kl - kneeL) * k
        kneeR += (kr - kneeR) * k
        armL += (al - armL) * k
        armR += (ar - armR) * k
        elbL += (el - elbL) * k
        elbR += (er - elbR) * k
        upX += (ux - upX) * k
        rigX += (rx - rigX) * k
        rigY += (ry - rigY) * k
        upY = if (run) sin(ph) * 0.16f else 0f
    }

    private fun emitHudIfChanged(force: Boolean) {
        val d = floor(dist).toInt()
        val warn = bossWarningTimer > 0f
        val def = bossDefeatedTimer > 0f
        if (force || d != lastReportedDist || coins != lastReportedCoins || phase != lastReportedPhase ||
            bestScore != lastReportedBest || currentBiome != lastReportedBiome ||
            bossActive != lastReportedBossActive || bossHp != lastReportedBossHp ||
            warn != lastReportedWarning || def != lastReportedDefeated
        ) {
            lastReportedDist = d
            lastReportedCoins = coins
            lastReportedPhase = phase
            lastReportedBest = bestScore
            lastReportedBiome = currentBiome
            lastReportedBossActive = bossActive
            lastReportedBossHp = bossHp
            lastReportedWarning = warn
            lastReportedDefeated = def
            onHudUpdate(
                HudSnapshot(
                    phase = phase,
                    distanceMeters = d,
                    coins = coins,
                    bestScore = bestScore,
                    biome = currentBiome,
                    bossActive = bossActive,
                    bossLevel = bossLevel,
                    bossHp = bossHp,
                    bossMaxHp = bossMaxHp,
                    showBossWarning = warn,
                    showBossDefeated = def
                )
            )
        }
    }

    companion object {
        val LANES = floatArrayOf(-2.2f, 0f, 2.2f)
        const val SEG_LEN = 24f
    }
}
