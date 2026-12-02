package com.example.game

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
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

enum class ObstacleType {
    LOW,
    HIGH,
    BLOCK,
    COIN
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
    val bestScore: Int = 0
)

class TempleGameEngine(
    initialBestScore: Int = 0,
    private val onHudUpdate: (HudSnapshot) -> Unit,
    private val onNewBestScore: (Int) -> Unit
) {
    data class SegmentData(val index: Int)

    data class WorldObjectData(
        val type: ObstacleType,
        val x: Float,
        val z: Float,
        var spinRad: Float = 0f
    )

    class RenderSnapshot {
        var phase: GamePhase = GamePhase.READY
        var totalTime: Float = 0f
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
        var segments: List<SegmentData> = emptyList()
        var objects: List<WorldObjectData> = emptyList()
    }

    private val actionQueue = ConcurrentLinkedQueue<GameAction>()
    private val segments = mutableListOf<SegmentData>()
    private val objects = mutableListOf<WorldObjectData>()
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

            // Generate upcoming segments & prune passed ones
            while (nextSeg * SEG_LEN < -pz + 110f) {
                addSegment(nextSeg++)
            }
            for (i in segments.indices.reversed()) {
                if (-segments[i].index * SEG_LEN - SEG_LEN * 0.5f > pz + SEG_LEN * 2f) {
                    segments.removeAt(i)
                }
            }

            // Collision checks & coin spin
            var died = false
            for (j in objects.indices.reversed()) {
                val obj = objects[j]
                if (obj.z > pz + 10f) {
                    objects.removeAt(j)
                    continue
                }
                if (abs(obj.z - pz) < 0.9f && abs(obj.x - px) < 1.05f) {
                    when (obj.type) {
                        ObstacleType.COIN -> {
                            if (py < 2.2f) {
                                coins++
                                objects.removeAt(j)
                                continue
                            }
                        }
                        ObstacleType.LOW -> if (py < 0.7f) died = true
                        ObstacleType.HIGH -> if (slide <= 0f) died = true
                        ObstacleType.BLOCK -> died = true
                    }
                }
                if (obj.type == ObstacleType.COIN) {
                    obj.spinRad += dt * 4f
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

        val isAlive = phase == GamePhase.RUNNING
        val isAir = py > 0.05f
        val isSliding = slide > 0f && !isAir
        val isRunning = isAlive && !isAir && !isSliding
        val ph = totalTime * (if (isAlive) speed * 0.62f else 2f)
        snapshot.cloakRot = if (isRunning) sin(ph * 2f) * 0.04f else 0f

        snapshot.segments = segments
        snapshot.objects = objects
        return snapshot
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
        repeat(6) {
            addSegment(nextSeg++)
        }
    }

    private fun addSegment(index: Int) {
        segments.add(SegmentData(index))
        if (index < 3) return

        val z = -index * SEG_LEN - SEG_LEN * 0.5f
        val n = 1 + Random.nextInt(2)
        for (k in 0 until n) {
            val oz = z + SEG_LEN * 0.5f - 4f - k * (SEG_LEN / n) + (Random.nextFloat() * 3f - 1.5f)
            val l = Random.nextInt(3)
            val t = Random.nextFloat()
            val type = when {
                t < 0.35f -> ObstacleType.LOW
                t < 0.65f -> ObstacleType.HIGH
                else -> ObstacleType.BLOCK
            }
            objects.add(WorldObjectData(type = type, x = LANES[l], z = oz))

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
                ux = -0.2f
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
        upY = if (run) sin(ph) * 0.15f else 0f
    }

    private fun emitHudIfChanged(force: Boolean) {
        val d = floor(dist).toInt()
        if (force || d != lastReportedDist || coins != lastReportedCoins || phase != lastReportedPhase || bestScore != lastReportedBest) {
            lastReportedDist = d
            lastReportedCoins = coins
            lastReportedPhase = phase
            lastReportedBest = bestScore
            onHudUpdate(
                HudSnapshot(
                    phase = phase,
                    distanceMeters = d,
                    coins = coins,
                    bestScore = bestScore
                )
            )
        }
    }

    companion object {
        val LANES = floatArrayOf(-2.2f, 0f, 2.2f)
        const val SEG_LEN = 24f
    }
}
