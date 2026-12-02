package com.example.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.example.data.CustomAssetsRepository
import com.example.game.BiomeType
import com.example.game.GamePhase
import com.example.game.ObstacleType
import com.example.game.TempleGameEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class TempleGlRenderer(
    private val context: Context,
    private val gameEngine: TempleGameEngine,
    private val customAssets: CustomAssetsRepository
) : GLSurfaceView.Renderer {

    private lateinit var shader: TempleShader
    private lateinit var cubeMesh: MeshBuffer
    private lateinit var coinMesh: MeshBuffer
    private lateinit var sphereMesh: MeshBuffer
    private lateinit var coneMesh: MeshBuffer
    private var backdropVboId: Int = 0
    private var viewAspect: Float = 1f

    private var characterModel: GlbModel? = null
    private var customBgTexId: Int = 0
    private var customBgAspect: Float = 1f
    private val customBgTint = floatArrayOf(0.55f, 0.55f, 0.6f)
    private var loadedBgVersion: Int = -1
    private var loadedCharVersion: Int = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val invModel = FloatArray(16)
    private val normalMatrix = FloatArray(9)

    private var lastTimeNs: Long = 0L
    private var heroShowcaseBlend: Float = 1f

    // Smoothly interpolated biome atmosphere
    private val curFog = floatArrayOf(0.910f, 0.659f, 0.353f)
    private val curSky = floatArrayOf(1.0f, 0.941f, 0.816f)
    private val curGround = floatArrayOf(0.353f, 0.227f, 0.102f)
    private val curFloorA = floatArrayOf(0.541f, 0.416f, 0.271f)
    private val curFloorB = floatArrayOf(0.478f, 0.361f, 0.231f)
    private val curWall = floatArrayOf(0.365f, 0.290f, 0.208f)

    private data class WeatherParticle(
        var x: Float,
        var y: Float,
        var zOffset: Float,
        var speedY: Float,
        var driftPhase: Float
    )

    private val particles = List(72) {
        WeatherParticle(
            x = (Random.nextFloat() - 0.5f) * 14f,
            y = Random.nextFloat() * 8f,
            zOffset = -Random.nextFloat() * 44f,
            speedY = 0.7f + Random.nextFloat() * 0.6f,
            driftPhase = Random.nextFloat() * 6.28f
        )
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(curFog[0], curFog[1], curFog[2], 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        shader = TempleShader()
        cubeMesh = MeshBuffer.createUnitCube()
        coinMesh = MeshBuffer.createCylinder(radius = 0.3f, height = 0.08f, segments = 16)
        sphereMesh = MeshBuffer.createSphere(radius = 0.5f, stacks = 10, slices = 14)
        coneMesh = MeshBuffer.createCone(radius = 0.22f, height = 0.65f, segments = 8)
        createBackdropQuad()

        characterModel = null
        customBgTexId = 0
        loadedBgVersion = -1
        loadedCharVersion = -1
        lastTimeNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewAspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 65f, viewAspect, 0.1f, 200f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastTimeNs == 0L) 0.016f else ((now - lastTimeNs) / 1_000_000_000f).coerceAtMost(0.05f)
        lastTimeNs = now

        syncCustomAssetsOnGlThread()

        val state = gameEngine.step(dt)
        val targetBlend = if (state.phase == GamePhase.READY) 1f else 0f
        heroShowcaseBlend += (targetBlend - heroShowcaseBlend) * min(1f, dt * 6.5f)

        updateAtmosphere(state.biome, state.lightningFlash, dt)

        GLES20.glClearColor(curFog[0], curFog[1], curFog[2], 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Draw user's custom background image behind the 3D scene if set
        if (customBgTexId != 0) {
            drawCustomBackdrop()
        }

        GLES20.glUseProgram(shader.programId)

        val runCamX = state.px * 0.6f
        val runCamY = 3.6f + state.py * 0.3f
        val runCamZ = state.pz + 6.5f
        val runLookX = state.px * 0.5f
        val runLookY = 1.25f
        val runLookZ = state.pz - 8f

        val heroCamX = state.px + 0.55f
        val heroCamY = 1.85f
        val heroCamZ = state.pz + 3.15f
        val heroLookX = state.px
        val heroLookY = 1.02f
        val heroLookZ = state.pz

        val camX = lerp(runCamX, heroCamX, heroShowcaseBlend)
        val camY = lerp(runCamY, heroCamY, heroShowcaseBlend)
        val camZ = lerp(runCamZ, heroCamZ, heroShowcaseBlend)
        val lookX = lerp(runLookX, heroLookX, heroShowcaseBlend)
        val lookY = lerp(runLookY, heroLookY, heroShowcaseBlend)
        val lookZ = lerp(runLookZ, heroLookZ, heroShowcaseBlend)

        Matrix.setLookAtM(
            viewMatrix, 0,
            camX, camY, camZ,
            lookX, lookY, lookZ,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        GLES20.glUniform3f(shader.uCameraPos, camX, camY, camZ)
        GLES20.glUniform3fv(shader.uFogColor, 1, if (customBgTexId != 0) customBgTint else curFog, 0)
        GLES20.glUniform3fv(shader.uSkyColor, 1, curSky, 0)
        GLES20.glUniform3fv(shader.uGroundColor, 1, curGround, 0)
        GLES20.glUniform1f(shader.uFogDensity, if (customBgTexId != 0) 0.25f else 1.0f)

        // Draw floor segments, stepped temple walls, and biome side pillars/torches
        for (seg in state.segments) {
            val z = -seg.index * TempleGameEngine.SEG_LEN - TempleGameEngine.SEG_LEN * 0.5f
            val floorColor = if (seg.index % 2 == 0) curFloorA else curFloorB
            drawBox(
                x = 0f, y = -0.2f, z = z,
                sx = 7.6f, sy = 0.4f, sz = TempleGameEngine.SEG_LEN,
                color = floorColor
            )
            val wallHeight = 2.0f + (seg.index % 3) * 0.6f
            drawBox(
                x = -4.3f, y = 0.8f, z = z,
                sx = 1.0f, sy = wallHeight, sz = TempleGameEngine.SEG_LEN,
                color = curWall
            )
            drawBox(
                x = 4.3f, y = 0.8f, z = z,
                sx = 1.0f, sy = wallHeight, sz = TempleGameEngine.SEG_LEN,
                color = curWall
            )

            for (pOffset in listOf(-6f, 6f)) {
                val pz = z + pOffset
                drawSceneryPillar(-3.95f, pz, state.biome, state.totalTime)
                drawSceneryPillar(3.95f, pz, state.biome, state.totalTime)
            }
        }

        // Draw obstacles, coins, and orbs
        for (obj in state.objects) {
            when (obj.type) {
                ObstacleType.LOW -> drawBox(
                    x = obj.x, y = 0.35f, z = obj.z,
                    sx = 2.0f, sy = 0.7f, sz = 0.6f,
                    color = COLOR_LOW
                )
                ObstacleType.HIGH -> drawHighGate(obj.x, obj.z)
                ObstacleType.BLOCK -> drawBox(
                    x = obj.x, y = 1.1f, z = obj.z,
                    sx = 1.8f, sy = 2.2f, sz = 1.2f,
                    color = COLOR_BLOCK
                )
                ObstacleType.SPIKES -> drawSpikes(obj.x, obj.z)
                ObstacleType.BOULDER -> drawBoulder(obj.x, obj.z, obj.spinRad)
                ObstacleType.COIN -> drawCoin(obj.x, 1.0f, obj.z, obj.spinRad)
                ObstacleType.POWER_ORB -> drawPowerOrb(obj.x, 1.05f, obj.z, obj.spinRad, state.totalTime)
                ObstacleType.BOSS_ORB -> drawBossOrb(obj.x, 0.9f, obj.z, obj.spinRad)
            }
        }

        for (blast in state.blasts) {
            drawDoomBlast(blast.x, blast.y, blast.z, state.totalTime)
        }

        if (state.bossActive) {
            drawBossGuardian(state)
        }

        drawPlayerShadow(state.px, state.py, state.pz)

        val glb = characterModel
        if (glb != null) {
            drawGlbCharacter(glb, state)
        } else {
            drawFallbackCharacter(state)
        }

        drawWeatherParticles(state, dt)
    }

    private fun syncCustomAssetsOnGlThread() {
        val assetState = customAssets.state.value

        if (assetState.bgVersion != loadedBgVersion) {
            if (customBgTexId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(customBgTexId), 0)
                customBgTexId = 0
            }
            val bgFile = customAssets.getCustomBackgroundFile()
            if (bgFile != null) {
                val bmp = BitmapFactory.decodeFile(bgFile.absolutePath)
                if (bmp != null) {
                    customBgAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                    sampleAverageTint(bmp, customBgTint)
                    val texArr = IntArray(1)
                    GLES20.glGenTextures(1, texArr, 0)
                    customBgTexId = texArr[0]
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, customBgTexId)
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                    bmp.recycle()
                }
            }
            loadedBgVersion = assetState.bgVersion
        }

        if (assetState.charVersion != loadedCharVersion) {
            characterModel?.releaseGpu()
            characterModel = null
            val customGlb = customAssets.getCustomCharacterFile()?.let { GlbModel.loadFromFile(it) }
            characterModel = (customGlb ?: GlbModel.loadFromAssets(context.assets, "character.glb"))?.also {
                it.uploadToGpu()
            }
            loadedCharVersion = assetState.charVersion
        }
    }

    private fun sampleAverageTint(bmp: Bitmap, outTint: FloatArray) {
        var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0
        val stepX = max(1, bmp.width / 12)
        val stepY = max(1, bmp.height / 12)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val px = bmp.getPixel(x, y)
                rSum += (px shr 16) and 0xFF
                gSum += (px shr 8) and 0xFF
                bSum += px and 0xFF
                count++
                x += stepX
            }
            y += stepY
        }
        if (count > 0) {
            outTint[0] = (rSum / count) / 255f
            outTint[1] = (gSum / count) / 255f
            outTint[2] = (bSum / count) / 255f
        }
    }

    private fun createBackdropQuad() {
        val quadData = floatArrayOf(
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
        )
        val buf = ByteBuffer.allocateDirect(quadData.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(quadData); position(0) }
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        backdropVboId = ids[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, backdropVboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quadData.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun drawCustomBackdrop() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(shader.backdropProgramId)

        var uvScaleX = 1f
        var uvScaleY = 1f
        if (viewAspect > customBgAspect) {
            uvScaleY = customBgAspect / viewAspect
        } else {
            uvScaleX = viewAspect / customBgAspect
        }
        GLES20.glUniform2f(shader.bdUvScale, uvScaleX, uvScaleY)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, customBgTexId)
        GLES20.glUniform1i(shader.bdTexture, 0)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, backdropVboId)
        GLES20.glEnableVertexAttribArray(shader.bdPos)
        GLES20.glVertexAttribPointer(shader.bdPos, 2, GLES20.GL_FLOAT, false, 16, 0)
        GLES20.glEnableVertexAttribArray(shader.bdUv)
        GLES20.glVertexAttribPointer(shader.bdUv, 2, GLES20.GL_FLOAT, false, 16, 8)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun updateAtmosphere(biome: BiomeType, lightning: Float, dt: Float) {
        val targetFog: FloatArray
        val targetSky: FloatArray
        val targetGround: FloatArray
        val targetFloorA: FloatArray
        val targetFloorB: FloatArray
        val targetWall: FloatArray

        when (biome) {
            BiomeType.SUNSET -> {
                targetFog = floatArrayOf(0.910f, 0.659f, 0.353f)
                targetSky = floatArrayOf(1.0f, 0.941f, 0.816f)
                targetGround = floatArrayOf(0.353f, 0.227f, 0.102f)
                targetFloorA = floatArrayOf(0.541f, 0.416f, 0.271f)
                targetFloorB = floatArrayOf(0.478f, 0.361f, 0.231f)
                targetWall = floatArrayOf(0.365f, 0.290f, 0.208f)
            }
            BiomeType.RAIN -> {
                targetFog = floatArrayOf(0.18f + lightning * 0.45f, 0.27f + lightning * 0.48f, 0.33f + lightning * 0.50f)
                targetSky = floatArrayOf(0.56f + lightning * 0.4f, 0.72f + lightning * 0.25f, 0.82f + lightning * 0.18f)
                targetGround = floatArrayOf(0.10f, 0.16f, 0.14f)
                targetFloorA = floatArrayOf(0.24f, 0.29f, 0.28f)
                targetFloorB = floatArrayOf(0.19f, 0.24f, 0.23f)
                targetWall = floatArrayOf(0.16f, 0.22f, 0.20f)
            }
            BiomeType.VOLCANO -> {
                targetFog = floatArrayOf(0.28f, 0.10f, 0.07f)
                targetSky = floatArrayOf(1.0f, 0.56f, 0.26f)
                targetGround = floatArrayOf(0.24f, 0.06f, 0.03f)
                targetFloorA = floatArrayOf(0.22f, 0.17f, 0.16f)
                targetFloorB = floatArrayOf(0.16f, 0.12f, 0.12f)
                targetWall = floatArrayOf(0.25f, 0.11f, 0.09f)
            }
            BiomeType.SNOW -> {
                targetFog = floatArrayOf(0.58f, 0.74f, 0.89f)
                targetSky = floatArrayOf(0.92f, 0.96f, 1.0f)
                targetGround = floatArrayOf(0.24f, 0.34f, 0.46f)
                targetFloorA = floatArrayOf(0.68f, 0.76f, 0.84f)
                targetFloorB = floatArrayOf(0.56f, 0.65f, 0.75f)
                targetWall = floatArrayOf(0.42f, 0.52f, 0.63f)
            }
        }

        val k = min(1f, dt * 2.2f)
        for (i in 0..2) {
            curFog[i] += (targetFog[i] - curFog[i]) * k
            curSky[i] += (targetSky[i] - curSky[i]) * k
            curGround[i] += (targetGround[i] - curGround[i]) * k
            curFloorA[i] += (targetFloorA[i] - curFloorA[i]) * k
            curFloorB[i] += (targetFloorB[i] - curFloorB[i]) * k
            curWall[i] += (targetWall[i] - curWall[i]) * k
        }
    }

    private fun drawSceneryPillar(x: Float, z: Float, biome: BiomeType, time: Float) {
        drawBox(x, 1.7f, z, 0.55f, 3.4f, 0.55f, curWall)
        drawBox(x, 3.45f, z, 0.75f, 0.24f, 0.75f, curFloorA)
        val (glowCol, pulse) = when (biome) {
            BiomeType.SUNSET -> COLOR_TORCH to (0.7f + sin(time * 9f + z) * 0.2f)
            BiomeType.RAIN -> floatArrayOf(0.2f, 0.75f, 0.68f) to 0.55f
            BiomeType.VOLCANO -> floatArrayOf(1.0f, 0.34f, 0.05f) to (0.85f + sin(time * 12f + z) * 0.2f)
            BiomeType.SNOW -> floatArrayOf(0.45f, 0.85f, 1.0f) to 0.65f
        }
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, 3.78f, z)
        Matrix.scaleM(modelMatrix, 0, 0.35f * pulse, 0.42f * pulse, 0.35f * pulse)
        drawMesh(sphereMesh.vboId, sphereMesh.iboId, sphereMesh.indexCount, modelMatrix, glowCol, glowCol, 0f, 0.9f, 0f)
    }

    private fun drawHighGate(x: Float, z: Float) {
        drawBox(x, 1.5f, z, 2.1f, 0.9f, 0.5f, COLOR_HIGH)
        drawBox(x - 0.92f, 0.85f, z, 0.22f, 1.7f, 0.26f, curWall)
        drawBox(x + 0.92f, 0.85f, z, 0.22f, 1.7f, 0.26f, curWall)
    }

    private fun drawSpikes(x: Float, z: Float) {
        drawBox(x, 0.06f, z, 2.0f, 0.12f, 0.75f, COLOR_BLOCK)
        for (dx in listOf(-0.72f, -0.36f, 0f, 0.36f, 0.72f)) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, x + dx, 0.10f, z)
            drawMesh(coneMesh.vboId, coneMesh.iboId, coneMesh.indexCount, modelMatrix, COLOR_SPIKE, COLOR_SPIKE_EMISSIVE, 0.9f, 0.25f, 0.3f)
        }
    }

    private fun drawBoulder(x: Float, z: Float, spinRad: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, 0.88f, z)
        Matrix.rotateM(modelMatrix, 0, spinRad * RAD_TO_DEG, 0f, 0f, 1f)
        Matrix.rotateM(modelMatrix, 0, spinRad * 0.6f * RAD_TO_DEG, 1f, 0f, 0f)
        Matrix.scaleM(modelMatrix, 0, 1.75f, 1.75f, 1.75f)
        drawMesh(sphereMesh.vboId, sphereMesh.iboId, sphereMesh.indexCount, modelMatrix, COLOR_BOULDER, COLOR_BLACK, 0.2f, 0.75f, 0.2f)
    }

    private fun drawBossOrb(x: Float, y: Float, z: Float, spinRad: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.rotateM(modelMatrix, 0, spinRad * RAD_TO_DEG, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, 1.15f, 1.15f, 1.15f)
        drawMesh(sphereMesh.vboId, sphereMesh.iboId, sphereMesh.indexCount, modelMatrix, COLOR_BOSS_ORB, COLOR_BOSS_ORB_EMI, 0.2f, 0.3f, 0.6f)
    }

    private fun drawPowerOrb(x: Float, y: Float, z: Float, spinRad: Float, time: Float) {
        val bob = sin(time * 5f) * 0.12f
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y + bob, z)
        Matrix.rotateM(modelMatrix, 0, spinRad * RAD_TO_DEG, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, 0.92f, 0.92f, 0.92f)
        drawMesh(sphereMesh.vboId, sphereMesh.iboId, sphereMesh.indexCount, modelMatrix, COLOR_DOOM_BLAST, COLOR_DOOM_BLAST_EMI, 0.5f, 0.2f, 0.8f)
    }

    private fun drawDoomBlast(x: Float, y: Float, z: Float, time: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        val s = 0.75f + sin(time * 24f) * 0.1f
        Matrix.scaleM(modelMatrix, 0, s, s, 1.6f)
        drawMesh(sphereMesh.vboId, sphereMesh.iboId, sphereMesh.indexCount, modelMatrix, COLOR_DOOM_BLAST, COLOR_DOOM_BLAST_EMI, 0.4f, 0.2f, 0.9f)
    }

    private fun drawBossGuardian(state: TempleGameEngine.RenderSnapshot) {
        val bx = state.bossX
        val by = 2.0f + sin(state.totalTime * 2.5f) * 0.24f
        val bz = state.bossZ
        val flash = state.bossHitFlash
        val armorCol = if (flash > 0.1f) floatArrayOf(1f, 0.85f, 0.6f) else COLOR_BOSS_STONE
        val coreEmissive = if (flash > 0.1f) floatArrayOf(0.8f, 1.0f, 0.4f) else COLOR_BOSS_CORE_EMI

        val root = FloatArray(16)
        Matrix.setIdentityM(root, 0)
        Matrix.translateM(root, 0, bx, by, bz)
        Matrix.rotateM(root, 0, sin(state.totalTime * 1.8f) * 8f, 0f, 1f, 0f)

        drawPart(root, 0f, 0.2f, 0f, 2.2f, 1.9f, 1.2f, armorCol, 0.35f, 0.55f)
        drawPart(root, 0f, 0.35f, 0.62f, 0.75f, 0.75f, 0.2f, COLOR_BOSS_ORB, 0.1f, 0.3f, coreEmissive)
        drawPart(root, 0f, 1.55f, 0.1f, 1.15f, 1.0f, 0.95f, armorCol, 0.5f, 0.45f)
        drawPart(root, -0.58f, 2.25f, 0.1f, 0.25f, 0.75f, 0.25f, COLOR_BOSS_HORN, 0.8f, 0.3f)
        drawPart(root, 0.58f, 2.25f, 0.1f, 0.25f, 0.75f, 0.25f, COLOR_BOSS_HORN, 0.8f, 0.3f)
        drawPart(root, -0.25f, 1.62f, 0.59f, 0.24f, 0.12f, 0.08f, COLOR_BOSS_ORB, 0f, 0.2f, COLOR_BOSS_ORB_EMI)
        drawPart(root, 0.25f, 1.62f, 0.59f, 0.24f, 0.12f, 0.08f, COLOR_BOSS_ORB, 0f, 0.2f, COLOR_BOSS_ORB_EMI)

        val punchZ = state.bossAttackAnim * 1.4f
        val fistBob = sin(state.totalTime * 4f) * 0.25f
        drawPart(root, -1.75f, 0.1f + fistBob, 0.6f + punchZ, 0.85f, 0.95f, 0.85f, armorCol, 0.5f, 0.4f)
        drawPart(root, 1.75f, 0.1f - fistBob, 0.6f + punchZ, 0.85f, 0.95f, 0.85f, armorCol, 0.5f, 0.4f)
    }

    private fun drawPlayerShadow(px: Float, py: Float, pz: Float) {
        val scale = max(0.35f, 1.0f - py * 0.22f)
        val alpha = max(0.12f, 0.42f - py * 0.1f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, px, 0.015f, pz)
        Matrix.scaleM(modelMatrix, 0, 1.9f * scale, 0.2f, 1.9f * scale)
        drawMesh(coinMesh.vboId, coinMesh.iboId, coinMesh.indexCount, modelMatrix, COLOR_BLACK, COLOR_BLACK, 0f, 1f, 0f, alpha)
    }

    private fun drawWeatherParticles(state: TempleGameEngine.RenderSnapshot, dt: Float) {
        val biome = state.biome
        val pColor = when (biome) {
            BiomeType.SUNSET -> floatArrayOf(1.0f, 0.86f, 0.48f)
            BiomeType.RAIN -> floatArrayOf(0.75f, 0.88f, 1.0f)
            BiomeType.VOLCANO -> floatArrayOf(1.0f, 0.42f, 0.08f)
            BiomeType.SNOW -> floatArrayOf(0.95f, 0.98f, 1.0f)
        }
        val pEmissive = if (biome == BiomeType.VOLCANO) floatArrayOf(0.8f, 0.25f, 0.0f) else COLOR_BLACK
        val pAlpha = when (biome) {
            BiomeType.SUNSET -> 0.55f
            BiomeType.RAIN -> 0.68f
            BiomeType.VOLCANO -> 0.85f
            BiomeType.SNOW -> 0.82f
        }

        for (p in particles) {
            when (biome) {
                BiomeType.SUNSET -> {
                    p.y += sin(state.totalTime * 1.5f + p.driftPhase) * dt * 0.4f
                    p.x += sin(state.totalTime + p.driftPhase) * dt * 0.3f
                }
                BiomeType.RAIN -> {
                    p.y -= 18f * p.speedY * dt
                    p.x -= 2.5f * dt
                    if (p.y < 0f) {
                        p.y = 7.5f + Random.nextFloat() * 2f
                        p.x = (Random.nextFloat() - 0.5f) * 14f
                    }
                }
                BiomeType.VOLCANO -> {
                    p.y += 3.2f * p.speedY * dt
                    p.x += sin(state.totalTime * 3f + p.driftPhase) * dt * 0.7f
                    if (p.y > 7.5f) {
                        p.y = 0.1f
                        p.x = (Random.nextFloat() - 0.5f) * 12f
                    }
                }
                BiomeType.SNOW -> {
                    p.y -= 2.4f * p.speedY * dt
                    p.x += sin(state.totalTime * 2f + p.driftPhase) * dt * 0.9f
                    if (p.y < 0f) {
                        p.y = 7.5f + Random.nextFloat() * 2f
                        p.x = (Random.nextFloat() - 0.5f) * 14f
                    }
                }
            }
            if (p.x > 7f) p.x -= 14f
            if (p.x < -7f) p.x += 14f

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, state.px + p.x, p.y, state.pz + p.zOffset)
            when (biome) {
                BiomeType.RAIN -> {
                    Matrix.rotateM(modelMatrix, 0, 8f, 0f, 0f, 1f)
                    Matrix.scaleM(modelMatrix, 0, 0.025f, 0.65f, 0.025f)
                }
                BiomeType.VOLCANO -> Matrix.scaleM(modelMatrix, 0, 0.07f, 0.09f, 0.07f)
                BiomeType.SNOW -> Matrix.scaleM(modelMatrix, 0, 0.09f, 0.09f, 0.09f)
                BiomeType.SUNSET -> Matrix.scaleM(modelMatrix, 0, 0.055f, 0.055f, 0.055f)
            }
            drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, modelMatrix, pColor, pEmissive, 0f, 0.9f, 0f, pAlpha)
        }
    }

    private fun drawBox(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, color: FloatArray) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, modelMatrix, color, COLOR_BLACK, 0f, 0.85f, 0f)
    }

    private fun drawCoin(x: Float, y: Float, z: Float, spinRad: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, spinRad * RAD_TO_DEG, 0f, 0f, 1f)
        drawMesh(coinMesh.vboId, coinMesh.iboId, coinMesh.indexCount, modelMatrix, COLOR_COIN, COLOR_COIN_EMISSIVE, 0.85f, 0.22f, 0.35f)
    }

    private fun drawGlbCharacter(glb: GlbModel, state: TempleGameEngine.RenderSnapshot) {
        val rootMatrix = FloatArray(16)
        Matrix.setIdentityM(rootMatrix, 0)
        Matrix.translateM(rootMatrix, 0, state.px, state.py, state.pz)
        Matrix.rotateM(rootMatrix, 0, state.bankRollRad * RAD_TO_DEG, 0f, 0f, 1f)

        val facingYaw = lerp(180f, -14f, heroShowcaseBlend)

        if (glb.isDoomModel) {
            Matrix.translateM(rootMatrix, 0, 0f, state.rigY - 0.15f, 0f)
            Matrix.rotateM(rootMatrix, 0, (state.rigX + state.upX * 0.7f) * RAD_TO_DEG, 1f, 0f, 0f)
            Matrix.rotateM(rootMatrix, 0, facingYaw, 0f, 1f, 0f)
            Matrix.translateM(rootMatrix, 0, 0f, -0.8f, 0f)
        } else {
            // Custom GLB rendered faithfully to its exact file geometry, materials & textures
            val bounceY = (state.rigY - 0.95f) * 1.15f
            Matrix.translateM(rootMatrix, 0, 0f, max(0f, bounceY), 0f)
            Matrix.rotateM(rootMatrix, 0, (state.rigX + state.upX * 0.5f) * RAD_TO_DEG, 1f, 0f, 0f)
            Matrix.rotateM(rootMatrix, 0, facingYaw, 0f, 1f, 0f)
            Matrix.scaleM(rootMatrix, 0, glb.fitScale, glb.fitScale, glb.fitScale)
            Matrix.translateM(rootMatrix, 0, -glb.centerOffsetX, -glb.baseOffsetY, -glb.centerOffsetZ)
        }

        for (rootIdx in glb.rootNodes) {
            drawGlbNode(glb, rootIdx, rootMatrix, state)
        }
    }

    private fun drawGlbNode(
        glb: GlbModel,
        nodeIdx: Int,
        parentMatrix: FloatArray,
        state: TempleGameEngine.RenderSnapshot
    ) {
        val node = glb.nodes[nodeIdx]
        val localMatrix = FloatArray(16)
        Matrix.multiplyMM(localMatrix, 0, parentMatrix, 0, node.localMatrix, 0)

        val rotX = if (glb.isDoomModel) {
            when (node.name) {
                "Leg_L" -> -(state.hipL * 0.85f + state.kneeL * 0.3f)
                "Leg_R" -> -(state.hipR * 0.85f + state.kneeR * 0.3f)
                "Arm_L" -> -(state.armL + state.elbL * 0.3f)
                "Arm_R" -> -(state.armR + state.elbR * 0.3f)
                "Head" -> state.upX * 0.7f
                "Cloak" -> state.cloakRot + sin(state.totalTime * 2.6f) * (0.04f * heroShowcaseBlend)
                else -> 0f
            }
        } else {
            val lower = node.name.lowercase()
            when {
                lower.contains("leftleg") || lower.contains("leg_l") || lower.contains("leftupleg") -> -(state.hipL * 0.7f)
                lower.contains("rightleg") || lower.contains("leg_r") || lower.contains("rightupleg") -> -(state.hipR * 0.7f)
                lower.contains("leftarm") || lower.contains("arm_l") -> -(state.armL * 0.7f)
                lower.contains("rightarm") || lower.contains("arm_r") -> -(state.armR * 0.7f)
                else -> 0f
            }
        }
        if (rotX != 0f) {
            Matrix.rotateM(localMatrix, 0, rotX * RAD_TO_DEG, 1f, 0f, 0f)
        }

        val drawMatrix = if (glb.isDoomModel && node.name == "Hood") {
            localMatrix.copyOf().also { m ->
                Matrix.translateM(m, 0, 0f, 0.025f, 0.028f)
                Matrix.scaleM(m, 0, 1.09f, 1.14f, 1.18f)
            }
        } else {
            localMatrix
        }

        if (node.meshIndex in glb.meshes.indices) {
            val mesh = glb.meshes[node.meshIndex]
            for (prim in mesh.primitives) {
                val mat = glb.materials.getOrElse(prim.materialIndex) {
                    GlbMaterial(COLOR_FALLBACK_SHIRT, COLOR_BLACK, 0f, 0.6f, false, -1)
                }
                if (glb.isDoomModel) {
                    val style = resolveDoomStyle(node.name, mat)
                    drawGlbPrimitive(
                        prim.vboId, prim.iboId, prim.indexCount, drawMatrix,
                        style.color, style.emissive, style.metallic, style.roughness, style.rim, 0
                    )
                } else {
                    val texId = glb.getGlTextureForMaterial(mat)
                    drawGlbPrimitive(
                        prim.vboId, prim.iboId, prim.indexCount, drawMatrix,
                        mat.color, mat.emissive, mat.metallic, mat.roughness, 0.25f, texId
                    )
                }
            }
        }

        if (glb.isDoomModel) {
            when (node.name) {
                "Character" -> {
                    drawFrontMedallion(localMatrix, -0.28f, 1.485f, 0.165f)
                    drawFrontMedallion(localMatrix, 0.28f, 1.485f, 0.165f)
                    drawTunicSideFlap(localMatrix, -0.205f, 0.63f, 0f, -13f)
                    drawTunicSideFlap(localMatrix, 0.205f, 0.63f, 0f, 13f)
                }
                "Cloak" -> {
                    val wave1 = sin(state.totalTime * 3.8f) * 4.0f + state.cloakRot * RAD_TO_DEG * 1.4f
                    val wave2 = sin(state.totalTime * 5.2f + 1.2f) * 5.0f + state.cloakRot * RAD_TO_DEG * 1.9f
                    drawCapeWing(localMatrix, side = -1f, waveDeg = wave1, yOff = 0.78f, scaleY = 1.28f)
                    drawCapeWing(localMatrix, side = 1f, waveDeg = -wave1, yOff = 0.78f, scaleY = 1.28f)
                    drawCapeWing(localMatrix, side = -1f, waveDeg = wave2, yOff = 0.45f, scaleY = 0.72f, xOff = 0.76f)
                    drawCapeWing(localMatrix, side = 1f, waveDeg = -wave2, yOff = 0.45f, scaleY = 0.72f, xOff = 0.76f)
                }
                "Arm_L" -> {
                    val band = localMatrix.copyOf()
                    Matrix.translateM(band, 0, 0f, -0.22f, 0f)
                    Matrix.scaleM(band, 0, 0.175f, 0.085f, 0.175f)
                    drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, band, COLOR_DOOM_ARMBAND, COLOR_BLACK, 0f, 0.85f, 0.25f)
                }
                "Hand_L", "Hand_R" -> {
                    val plate = localMatrix.copyOf()
                    Matrix.translateM(plate, 0, 0f, -0.66f, 0.045f)
                    Matrix.scaleM(plate, 0, 0.135f, 0.10f, 0.08f)
                    drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, plate, COLOR_DOOM_STEEL, COLOR_BLACK, 0.96f, 0.20f, 0.5f)
                }
            }
        }

        for (childIdx in node.children) {
            drawGlbNode(glb, childIdx, localMatrix, state)
        }
    }

    private fun resolveDoomStyle(nodeName: String, mat: GlbMaterial): MaterialStyle {
        return when {
            nodeName == "Mask" || nodeName == "Nose" -> MaterialStyle(
                color = COLOR_DOOM_MASK, emissive = COLOR_BLACK, metallic = 0.96f, roughness = 0.18f, rim = 0.55f
            )
            nodeName == "Eye_L" || nodeName == "Eye_R" -> MaterialStyle(
                color = COLOR_DOOM_RECESS, emissive = COLOR_DOOM_EYE_GLINT, metallic = 0.1f, roughness = 0.3f, rim = 0.0f
            )
            nodeName == "Mouth" -> MaterialStyle(
                color = COLOR_DOOM_RECESS, emissive = COLOR_BLACK, metallic = 0.2f, roughness = 0.4f, rim = 0.0f
            )
            nodeName == "Hand_L" || nodeName == "Hand_R" ||
                nodeName.startsWith("Pauldron") || nodeName.startsWith("Emblem") ||
                nodeName.startsWith("Chain") || nodeName.startsWith("Bracer") ||
                nodeName.startsWith("Knee") || nodeName.startsWith("Greave") ||
                nodeName.startsWith("Foot") || nodeName == "Buckle" -> MaterialStyle(
                color = COLOR_DOOM_STEEL, emissive = COLOR_BLACK, metallic = 0.96f, roughness = 0.20f, rim = 0.50f
            )
            nodeName == "Cloak" || nodeName == "Hood" -> MaterialStyle(
                color = if (nodeName == "Hood") COLOR_DOOM_HOOD else COLOR_DOOM_CLOAK,
                emissive = COLOR_BLACK, metallic = 0.02f, roughness = 0.88f, rim = 0.68f
            )
            nodeName.startsWith("ChestTile") -> MaterialStyle(
                color = COLOR_DOOM_CHEST_TILE, emissive = COLOR_BLACK, metallic = 0.46f, roughness = 0.34f, rim = 0.32f
            )
            nodeName == "Torso" || nodeName.startsWith("Tunic") -> MaterialStyle(
                color = COLOR_DOOM_TUNIC, emissive = COLOR_BLACK, metallic = 0.05f, roughness = 0.78f, rim = 0.38f
            )
            else -> MaterialStyle(
                color = mat.color, emissive = mat.emissive, metallic = mat.metallic, roughness = mat.roughness, rim = 0.24f
            )
        }
    }

    private fun drawFrontMedallion(parent: FloatArray, x: Float, y: Float, z: Float) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, 0.26f, 0.42f, 0.26f)
        drawMesh(coinMesh.vboId, coinMesh.iboId, coinMesh.indexCount, m, COLOR_DOOM_STEEL, COLOR_BLACK, 0.96f, 0.20f, 0.5f)

        val inner = parent.copyOf()
        Matrix.translateM(inner, 0, x, y, z + 0.012f)
        Matrix.rotateM(inner, 0, 90f, 1f, 0f, 0f)
        Matrix.scaleM(inner, 0, 0.14f, 0.35f, 0.14f)
        drawMesh(coinMesh.vboId, coinMesh.iboId, coinMesh.indexCount, inner, COLOR_DOOM_MASK, COLOR_BLACK, 0.96f, 0.22f, 0.4f)
    }

    private fun drawTunicSideFlap(parent: FloatArray, x: Float, y: Float, z: Float, tiltZDeg: Float) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, tiltZDeg, 0f, 0f, 1f)
        Matrix.scaleM(m, 0, 0.045f, 0.46f, 0.24f)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, m, COLOR_DOOM_TUNIC, COLOR_BLACK, 0.05f, 0.8f, 0.4f)
    }

    private fun drawCapeWing(
        parent: FloatArray,
        side: Float,
        waveDeg: Float,
        yOff: Float,
        scaleY: Float,
        xOff: Float = 0.56f
    ) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, side * xOff, yOff, -0.34f)
        Matrix.rotateM(m, 0, side * (22f + waveDeg), 0f, 0f, 1f)
        Matrix.rotateM(m, 0, side * -18f, 0f, 1f, 0f)
        Matrix.rotateM(m, 0, 14f, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, 0.56f, scaleY, 0.042f)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, m, COLOR_DOOM_CLOAK, COLOR_BLACK, 0.02f, 0.88f, 0.68f)
    }

    private fun drawFallbackCharacter(state: TempleGameEngine.RenderSnapshot) {
        val plMat = FloatArray(16)
        Matrix.setIdentityM(plMat, 0)
        Matrix.translateM(plMat, 0, state.px, state.py, state.pz)
        Matrix.rotateM(plMat, 0, state.bankRollRad * RAD_TO_DEG, 0f, 0f, 1f)

        val rigMat = plMat.copyOf()
        Matrix.translateM(rigMat, 0, 0f, state.rigY, 0f)
        Matrix.rotateM(rigMat, 0, state.rigX * RAD_TO_DEG, 1f, 0f, 0f)

        val upMat = rigMat.copyOf()
        Matrix.rotateM(upMat, 0, state.upX * RAD_TO_DEG, 1f, 0f, 0f)
        Matrix.rotateM(upMat, 0, state.upY * RAD_TO_DEG, 0f, 1f, 0f)

        drawPart(upMat, 0f, 0.36f, 0f, 0.48f, 0.62f, 0.28f, COLOR_DOOM_TUNIC)
        drawPart(upMat, 0f, 0.4f, 0.22f, 0.72f, 1.0f, 0.08f, COLOR_DOOM_CLOAK)
        drawPart(upMat, 0f, 0.92f, 0f, 0.34f, 0.38f, 0.34f, COLOR_DOOM_MASK, 0.9f, 0.25f)
        drawPart(upMat, 0f, 1.06f, 0f, 0.46f, 0.26f, 0.46f, COLOR_DOOM_HOOD)

        drawLimb(rigMat, -0.16f, 0f, state.hipL, state.kneeL, 0.48f, 0.2f, COLOR_DOOM_STEEL)
        drawLimb(rigMat, 0.16f, 0f, state.hipR, state.kneeR, 0.48f, 0.2f, COLOR_DOOM_STEEL)
        drawLimb(upMat, -0.35f, 0.62f, state.armL, state.elbL, 0.36f, 0.14f, COLOR_DOOM_STEEL)
        drawLimb(upMat, 0.35f, 0.62f, state.armR, state.elbR, 0.36f, 0.14f, COLOR_DOOM_STEEL)
    }

    private fun drawLimb(
        parent: FloatArray, x: Float, y: Float, upperRot: Float, lowerRot: Float,
        len: Float, width: Float, color: FloatArray
    ) {
        val upper = parent.copyOf()
        Matrix.translateM(upper, 0, x, y, 0f)
        Matrix.rotateM(upper, 0, upperRot * RAD_TO_DEG, 1f, 0f, 0f)
        drawPart(upper, 0f, -len * 0.5f, 0f, width, len, width, color)

        val lower = upper.copyOf()
        Matrix.translateM(lower, 0, 0f, -len, 0f)
        Matrix.rotateM(lower, 0, lowerRot * RAD_TO_DEG, 1f, 0f, 0f)
        drawPart(lower, 0f, -len * 0.5f, 0f, width * 0.85f, len, width * 0.85f, color)
    }

    private fun drawPart(
        parent: FloatArray, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float,
        color: FloatArray, metallic: Float = 0.4f, roughness: Float = 0.5f, emissive: FloatArray = COLOR_BLACK
    ) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        Matrix.scaleM(m, 0, sx, sy, sz)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, m, color, emissive, metallic, roughness, 0.35f)
    }

    private fun drawMesh(
        vboId: Int, iboId: Int, indexCount: Int, model: FloatArray,
        color: FloatArray, emissive: FloatArray, metallic: Float, roughness: Float,
        rimStrength: Float, alpha: Float = 1.0f
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        computeNormalMatrix(model)

        GLES20.glUniformMatrix4fv(shader.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(shader.uModelMatrix, 1, false, model, 0)
        GLES20.glUniformMatrix3fv(shader.uNormalMatrix, 1, false, normalMatrix, 0)
        GLES20.glUniform3fv(shader.uColor, 1, color, 0)
        GLES20.glUniform3fv(shader.uEmissive, 1, emissive, 0)
        GLES20.glUniform1f(shader.uMetallic, metallic)
        GLES20.glUniform1f(shader.uRoughness, roughness)
        GLES20.glUniform1f(shader.uRimStrength, rimStrength)
        GLES20.glUniform1f(shader.uAlpha, alpha)
        GLES20.glUniform1f(shader.uHasTexture, 0f)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, 24, 0)
        GLES20.glEnableVertexAttribArray(shader.aNormal)
        GLES20.glVertexAttribPointer(shader.aNormal, 3, GLES20.GL_FLOAT, false, 24, 12)
        GLES20.glDisableVertexAttribArray(shader.aTexCoord)
        GLES20.glVertexAttrib2f(shader.aTexCoord, 0f, 0f)

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun drawGlbPrimitive(
        vboId: Int, iboId: Int, indexCount: Int, model: FloatArray,
        color: FloatArray, emissive: FloatArray, metallic: Float, roughness: Float,
        rimStrength: Float, texId: Int
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        computeNormalMatrix(model)

        GLES20.glUniformMatrix4fv(shader.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(shader.uModelMatrix, 1, false, model, 0)
        GLES20.glUniformMatrix3fv(shader.uNormalMatrix, 1, false, normalMatrix, 0)
        GLES20.glUniform3fv(shader.uColor, 1, color, 0)
        GLES20.glUniform3fv(shader.uEmissive, 1, emissive, 0)
        GLES20.glUniform1f(shader.uMetallic, metallic)
        GLES20.glUniform1f(shader.uRoughness, roughness)
        GLES20.glUniform1f(shader.uRimStrength, rimStrength)
        GLES20.glUniform1f(shader.uAlpha, 1.0f)

        if (texId != 0) {
            GLES20.glUniform1f(shader.uHasTexture, 1f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(shader.uTexture, 0)
        } else {
            GLES20.glUniform1f(shader.uHasTexture, 0f)
        }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, 32, 0)
        GLES20.glEnableVertexAttribArray(shader.aNormal)
        GLES20.glVertexAttribPointer(shader.aNormal, 3, GLES20.GL_FLOAT, false, 32, 12)
        GLES20.glEnableVertexAttribArray(shader.aTexCoord)
        GLES20.glVertexAttribPointer(shader.aTexCoord, 2, GLES20.GL_FLOAT, false, 32, 24)

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        if (texId != 0) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun computeNormalMatrix(model: FloatArray) {
        if (Matrix.invertM(invModel, 0, model, 0)) {
            normalMatrix[0] = invModel[0]; normalMatrix[1] = invModel[4]; normalMatrix[2] = invModel[8]
            normalMatrix[3] = invModel[1]; normalMatrix[4] = invModel[5]; normalMatrix[5] = invModel[9]
            normalMatrix[6] = invModel[2]; normalMatrix[7] = invModel[6]; normalMatrix[8] = invModel[10]
        } else {
            normalMatrix[0] = 1f; normalMatrix[1] = 0f; normalMatrix[2] = 0f
            normalMatrix[3] = 0f; normalMatrix[4] = 1f; normalMatrix[5] = 0f
            normalMatrix[6] = 0f; normalMatrix[7] = 0f; normalMatrix[8] = 1f
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private data class MaterialStyle(
        val color: FloatArray, val emissive: FloatArray, val metallic: Float, val roughness: Float, val rim: Float
    )

    companion object {
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()

        private val COLOR_LOW = floatArrayOf(0.420f, 0.420f, 0.420f)
        private val COLOR_HIGH = floatArrayOf(0.690f, 0.290f, 0.165f)
        private val COLOR_BLOCK = floatArrayOf(0.247f, 0.290f, 0.322f)
        private val COLOR_SPIKE = floatArrayOf(0.75f, 0.78f, 0.82f)
        private val COLOR_SPIKE_EMISSIVE = floatArrayOf(0.25f, 0.03f, 0.02f)
        private val COLOR_BOULDER = floatArrayOf(0.42f, 0.37f, 0.33f)
        private val COLOR_COIN = floatArrayOf(1.0f, 0.824f, 0.247f)
        private val COLOR_COIN_EMISSIVE = floatArrayOf(0.541f, 0.416f, 0.0f)
        private val COLOR_TORCH = floatArrayOf(1.0f, 0.62f, 0.18f)
        private val COLOR_BLACK = floatArrayOf(0f, 0f, 0f)

        private val COLOR_BOSS_STONE = floatArrayOf(0.26f, 0.21f, 0.22f)
        private val COLOR_BOSS_HORN = floatArrayOf(0.65f, 0.56f, 0.32f)
        private val COLOR_BOSS_ORB = floatArrayOf(1.0f, 0.25f, 0.08f)
        private val COLOR_BOSS_ORB_EMI = floatArrayOf(0.85f, 0.16f, 0.02f)
        private val COLOR_BOSS_CORE_EMI = floatArrayOf(0.9f, 0.22f, 0.04f)
        private val COLOR_DOOM_BLAST = floatArrayOf(0.25f, 1.0f, 0.45f)
        private val COLOR_DOOM_BLAST_EMI = floatArrayOf(0.12f, 0.78f, 0.25f)

        private val COLOR_DOOM_MASK = floatArrayOf(0.46f, 0.49f, 0.54f)
        private val COLOR_DOOM_STEEL = floatArrayOf(0.68f, 0.71f, 0.76f)
        private val COLOR_DOOM_CLOAK = floatArrayOf(0.09f, 0.33f, 0.08f)
        private val COLOR_DOOM_HOOD = floatArrayOf(0.07f, 0.27f, 0.06f)
        private val COLOR_DOOM_TUNIC = floatArrayOf(0.11f, 0.38f, 0.11f)
        private val COLOR_DOOM_CHEST_TILE = floatArrayOf(0.15f, 0.54f, 0.16f)
        private val COLOR_DOOM_ARMBAND = floatArrayOf(0.68f, 0.54f, 0.25f)
        private val COLOR_DOOM_RECESS = floatArrayOf(0.02f, 0.02f, 0.02f)
        private val COLOR_DOOM_EYE_GLINT = floatArrayOf(0.18f, 0.36f, 0.22f)

        private val COLOR_FALLBACK_SHIRT = floatArrayOf(0.165f, 0.498f, 0.722f)
    }
}
