package com.example.render

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.GamePhase
import com.example.game.ObstacleType
import com.example.game.TempleGameEngine
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

class TempleGlRenderer(
    private val context: Context,
    private val gameEngine: TempleGameEngine
) : GLSurfaceView.Renderer {

    private lateinit var shader: TempleShader
    private lateinit var cubeMesh: MeshBuffer
    private lateinit var coinMesh: MeshBuffer
    private var characterModel: GlbModel? = null

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val invModel = FloatArray(16)
    private val normalMatrix = FloatArray(9)

    private var lastTimeNs: Long = 0L
    private var heroShowcaseBlend: Float = 1f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Sunset temple sky & fog color 0xe8a85a
        GLES20.glClearColor(0.910f, 0.659f, 0.353f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        shader = TempleShader()
        cubeMesh = MeshBuffer.createUnitCube()
        coinMesh = MeshBuffer.createCylinder(radius = 0.3f, height = 0.08f, segments = 16)

        characterModel = GlbModel.loadFromAssets(context.assets, "character.glb")?.also {
            it.uploadToGpu()
        }
        lastTimeNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 65f, aspect, 0.1f, 200f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastTimeNs == 0L) 0.016f else ((now - lastTimeNs) / 1_000_000_000f).coerceAtMost(0.05f)
        lastTimeNs = now

        val state = gameEngine.step(dt)

        // Smoothly transition from front 3/4 hero showcase in READY to runner chase view in RUNNING
        val targetBlend = if (state.phase == GamePhase.READY) 1f else 0f
        heroShowcaseBlend += (targetBlend - heroShowcaseBlend) * min(1f, dt * 6.5f)

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(shader.programId)

        val runCamX = state.px * 0.6f
        val runCamY = 3.6f + state.py * 0.3f
        val runCamZ = state.pz + 6.5f
        val runLookX = state.px * 0.5f
        val runLookY = 1.2f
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

        // Draw floor segments and stepped temple walls
        for (seg in state.segments) {
            val z = -seg.index * TempleGameEngine.SEG_LEN - TempleGameEngine.SEG_LEN * 0.5f
            val floorColor = if (seg.index % 2 == 0) COLOR_FLOOR_A else COLOR_FLOOR_B
            drawBox(
                x = 0f, y = -0.2f, z = z,
                sx = 7.6f, sy = 0.4f, sz = TempleGameEngine.SEG_LEN,
                color = floorColor
            )
            val wallHeight = 2.0f + (seg.index % 3) * 0.6f
            drawBox(
                x = -4.3f, y = 0.8f, z = z,
                sx = 1.0f, sy = wallHeight, sz = TempleGameEngine.SEG_LEN,
                color = COLOR_WALL
            )
            drawBox(
                x = 4.3f, y = 0.8f, z = z,
                sx = 1.0f, sy = wallHeight, sz = TempleGameEngine.SEG_LEN,
                color = COLOR_WALL
            )
        }

        // Draw obstacles & spinning gold coins
        for (obj in state.objects) {
            when (obj.type) {
                ObstacleType.LOW -> drawBox(
                    x = obj.x, y = 0.35f, z = obj.z,
                    sx = 2.0f, sy = 0.7f, sz = 0.6f,
                    color = COLOR_LOW
                )
                ObstacleType.HIGH -> drawBox(
                    x = obj.x, y = 1.5f, z = obj.z,
                    sx = 2.1f, sy = 0.9f, sz = 0.5f,
                    color = COLOR_HIGH
                )
                ObstacleType.BLOCK -> drawBox(
                    x = obj.x, y = 1.1f, z = obj.z,
                    sx = 1.8f, sy = 2.2f, sz = 1.2f,
                    color = COLOR_BLOCK
                )
                ObstacleType.COIN -> drawCoin(
                    x = obj.x, y = 1.0f, z = obj.z,
                    spinRad = obj.spinRad
                )
            }
        }

        // Draw Doctor Doom runner character
        val glb = characterModel
        if (glb != null) {
            drawGlbCharacter(glb, state)
        } else {
            drawFallbackCharacter(state)
        }
    }

    private fun drawBox(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        color: FloatArray
    ) {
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
        drawMesh(coinMesh.vboId, coinMesh.iboId, coinMesh.indexCount, modelMatrix, COLOR_COIN, COLOR_COIN_EMISSIVE, 0.8f, 0.25f, 0.25f)
    }

    private fun drawGlbCharacter(glb: GlbModel, state: TempleGameEngine.RenderSnapshot) {
        val rootMatrix = FloatArray(16)
        Matrix.setIdentityM(rootMatrix, 0)
        Matrix.translateM(rootMatrix, 0, state.px, state.py, state.pz)
        Matrix.rotateM(rootMatrix, 0, state.bankRollRad * RAD_TO_DEG, 0f, 0f, 1f)

        // mw.position.y = rig.position.y - 0.15; mw.rotation.x = rig.rotation.x + up.rotation.x * 0.7
        Matrix.translateM(rootMatrix, 0, 0f, state.rigY - 0.15f, 0f)
        Matrix.rotateM(rootMatrix, 0, (state.rigX + state.upX * 0.7f) * RAD_TO_DEG, 1f, 0f, 0f)

        // 180 deg faces -Z (running direction); in showcase mode smoothly turns toward +Z camera (-14 deg heroic angle)
        val facingYaw = lerp(180f, -14f, heroShowcaseBlend)
        Matrix.rotateM(rootMatrix, 0, facingYaw, 0f, 1f, 0f)
        Matrix.translateM(rootMatrix, 0, 0f, -0.8f, 0f)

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
        val localMatrix = parentMatrix.copyOf()
        Matrix.translateM(
            localMatrix, 0,
            node.translation[0], node.translation[1], node.translation[2]
        )

        val rotX = when (node.name) {
            "Leg_L" -> -(state.hipL * 0.85f + state.kneeL * 0.3f)
            "Leg_R" -> -(state.hipR * 0.85f + state.kneeR * 0.3f)
            "Arm_L" -> -(state.armL + state.elbL * 0.3f)
            "Arm_R" -> -(state.armR + state.elbR * 0.3f)
            "Head" -> state.upX * 0.7f
            "Cloak" -> state.cloakRot + sin(state.totalTime * 2.6f) * (0.04f * heroShowcaseBlend)
            else -> 0f
        }
        if (rotX != 0f) {
            Matrix.rotateM(localMatrix, 0, rotX * RAD_TO_DEG, 1f, 0f, 0f)
        }

        // Extra sculptural adjustments for Doctor Doom silhouette
        val drawMatrix = if (node.name == "Hood") {
            localMatrix.copyOf().also { m ->
                Matrix.translateM(m, 0, 0f, 0.025f, 0.028f)
                Matrix.scaleM(m, 0, 1.09f, 1.14f, 1.18f)
            }
        } else {
            localMatrix
        }

        if (node.meshIndex >= 0) {
            val mesh = glb.meshes[node.meshIndex]
            for (prim in mesh.primitives) {
                val mat = glb.materials.getOrElse(prim.materialIndex) {
                    GlbMaterial(COLOR_FALLBACK_SHIRT, 0f, 0.6f, false)
                }
                val (color, metallic, roughness, rim) = resolveDoomStyle(node.name, mat)
                drawMesh(
                    prim.vboId,
                    prim.iboId,
                    prim.indexCount,
                    drawMatrix,
                    color,
                    COLOR_BLACK,
                    metallic,
                    roughness,
                    rim
                )
            }
        }

        // Custom Doom attachments anchored to character skeleton
        when (node.name) {
            "Character" -> {
                // Iconic front collar silver clasp medallions where the chain attaches
                drawFrontMedallion(localMatrix, -0.28f, 1.485f, 0.165f)
                drawFrontMedallion(localMatrix, 0.28f, 1.485f, 0.165f)

                // Flared emerald side tunic skirt panels
                drawTunicSideFlap(localMatrix, -0.205f, 0.63f, 0f, -13f)
                drawTunicSideFlap(localMatrix, 0.205f, 0.63f, 0f, 13f)
            }
            "Cloak" -> {
                // Wide billowing emerald cape side wings for dramatic Doctor Doom silhouette
                val wave = sin(state.totalTime * 3.4f) * 3.5f + state.cloakRot * RAD_TO_DEG * 1.4f
                drawCapeWing(localMatrix, side = -1f, waveDeg = wave)
                drawCapeWing(localMatrix, side = 1f, waveDeg = -wave)
            }
            "Arm_L" -> {
                // Signature tan/ochre cloth armband wrap on upper left arm
                val band = localMatrix.copyOf()
                Matrix.translateM(band, 0, 0f, -0.22f, 0f)
                Matrix.scaleM(band, 0, 0.175f, 0.085f, 0.175f)
                drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, band, COLOR_DOOM_ARMBAND, COLOR_BLACK, 0f, 0.85f, 0.25f)
            }
            "Hand_L", "Hand_R" -> {
                // Armored steel gauntlet cuff/knuckle guard
                val plate = localMatrix.copyOf()
                Matrix.translateM(plate, 0, 0f, -0.66f, 0.045f)
                Matrix.scaleM(plate, 0, 0.135f, 0.10f, 0.08f)
                drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, plate, COLOR_DOOM_STEEL, COLOR_BLACK, 0.96f, 0.22f, 0.45f)
            }
        }

        for (childIdx in node.children) {
            drawGlbNode(glb, childIdx, localMatrix, state)
        }
    }

    private fun resolveDoomStyle(nodeName: String, mat: GlbMaterial): MaterialStyle {
        return when {
            nodeName == "Mask" || nodeName == "Nose" -> MaterialStyle(
                color = COLOR_DOOM_MASK,
                metallic = 0.96f,
                roughness = 0.22f,
                rim = 0.48f
            )
            nodeName == "Hand_L" || nodeName == "Hand_R" -> MaterialStyle(
                color = COLOR_DOOM_STEEL,
                metallic = 0.95f,
                roughness = 0.25f,
                rim = 0.45f
            )
            nodeName.startsWith("Pauldron") || nodeName.startsWith("Emblem") ||
                nodeName.startsWith("Chain") || nodeName.startsWith("Bracer") ||
                nodeName.startsWith("Knee") || nodeName.startsWith("Greave") ||
                nodeName.startsWith("Foot") || nodeName == "Buckle" -> MaterialStyle(
                color = COLOR_DOOM_STEEL,
                metallic = 0.96f,
                roughness = 0.24f,
                rim = 0.45f
            )
            nodeName == "Cloak" || nodeName == "Hood" -> MaterialStyle(
                color = if (nodeName == "Hood") COLOR_DOOM_HOOD else COLOR_DOOM_CLOAK,
                metallic = 0.02f,
                roughness = 0.86f,
                rim = 0.62f
            )
            nodeName.startsWith("ChestTile") -> MaterialStyle(
                color = COLOR_DOOM_CHEST_TILE,
                metallic = 0.42f,
                roughness = 0.38f,
                rim = 0.30f
            )
            nodeName == "Torso" || nodeName.startsWith("Tunic") -> MaterialStyle(
                color = COLOR_DOOM_TUNIC,
                metallic = 0.05f,
                roughness = 0.78f,
                rim = 0.35f
            )
            nodeName == "Eye_L" || nodeName == "Eye_R" || nodeName == "Mouth" -> MaterialStyle(
                color = COLOR_DOOM_RECESS,
                metallic = 0.2f,
                roughness = 0.4f,
                rim = 0.0f
            )
            else -> MaterialStyle(
                color = mat.color,
                metallic = mat.metallic,
                roughness = mat.roughness,
                rim = 0.22f
            )
        }
    }

    private fun drawFrontMedallion(parent: FloatArray, x: Float, y: Float, z: Float) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, 0.24f, 0.42f, 0.24f)
        drawMesh(coinMesh.vboId, coinMesh.iboId, coinMesh.indexCount, m, COLOR_DOOM_STEEL, COLOR_BLACK, 0.96f, 0.22f, 0.45f)
    }

    private fun drawTunicSideFlap(parent: FloatArray, x: Float, y: Float, z: Float, tiltZDeg: Float) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, tiltZDeg, 0f, 0f, 1f)
        Matrix.scaleM(m, 0, 0.045f, 0.46f, 0.24f)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, m, COLOR_DOOM_TUNIC, COLOR_BLACK, 0.05f, 0.8f, 0.4f)
    }

    private fun drawCapeWing(parent: FloatArray, side: Float, waveDeg: Float) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, side * 0.56f, 0.76f, -0.34f)
        Matrix.rotateM(m, 0, side * (22f + waveDeg), 0f, 0f, 1f)
        Matrix.rotateM(m, 0, side * -18f, 0f, 1f, 0f)
        Matrix.rotateM(m, 0, 14f, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, 0.62f, 1.28f, 0.045f)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, m, COLOR_DOOM_CLOAK, COLOR_BLACK, 0.02f, 0.88f, 0.65f)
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
        drawPart(upMat, 0f, 0.4f, 0.22f, 0.65f, 0.95f, 0.08f, COLOR_DOOM_CLOAK)
        drawPart(upMat, 0f, 0.92f, 0f, 0.36f, 0.4f, 0.36f, COLOR_DOOM_MASK)
        drawPart(upMat, 0f, 1.08f, 0f, 0.46f, 0.24f, 0.46f, COLOR_DOOM_HOOD)

        drawLimb(rigMat, -0.16f, 0f, state.hipL, state.kneeL, 0.48f, 0.2f, COLOR_DOOM_STEEL)
        drawLimb(rigMat, 0.16f, 0f, state.hipR, state.kneeR, 0.48f, 0.2f, COLOR_DOOM_STEEL)

        drawLimb(upMat, -0.35f, 0.62f, state.armL, state.elbL, 0.36f, 0.14f, COLOR_DOOM_STEEL)
        drawLimb(upMat, 0.35f, 0.62f, state.armR, state.elbR, 0.36f, 0.14f, COLOR_DOOM_STEEL)
    }

    private fun drawLimb(
        parent: FloatArray,
        x: Float,
        y: Float,
        upperRot: Float,
        lowerRot: Float,
        len: Float,
        width: Float,
        color: FloatArray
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
        parent: FloatArray,
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        color: FloatArray
    ) {
        val m = parent.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        Matrix.scaleM(m, 0, sx, sy, sz)
        drawMesh(cubeMesh.vboId, cubeMesh.iboId, cubeMesh.indexCount, m, color, COLOR_BLACK, 0.4f, 0.5f, 0.3f)
    }

    private fun drawMesh(
        vboId: Int,
        iboId: Int,
        indexCount: Int,
        model: FloatArray,
        color: FloatArray,
        emissive: FloatArray,
        metallic: Float,
        roughness: Float,
        rimStrength: Float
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

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, 24, 0)
        GLES20.glEnableVertexAttribArray(shader.aNormal)
        GLES20.glVertexAttribPointer(shader.aNormal, 3, GLES20.GL_FLOAT, false, 24, 12)

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun computeNormalMatrix(model: FloatArray) {
        if (Matrix.invertM(invModel, 0, model, 0)) {
            normalMatrix[0] = invModel[0]
            normalMatrix[1] = invModel[4]
            normalMatrix[2] = invModel[8]
            normalMatrix[3] = invModel[1]
            normalMatrix[4] = invModel[5]
            normalMatrix[5] = invModel[9]
            normalMatrix[6] = invModel[2]
            normalMatrix[7] = invModel[6]
            normalMatrix[8] = invModel[10]
        } else {
            normalMatrix[0] = 1f; normalMatrix[1] = 0f; normalMatrix[2] = 0f
            normalMatrix[3] = 0f; normalMatrix[4] = 1f; normalMatrix[5] = 0f
            normalMatrix[6] = 0f; normalMatrix[7] = 0f; normalMatrix[8] = 1f
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private data class MaterialStyle(
        val color: FloatArray,
        val metallic: Float,
        val roughness: Float,
        val rim: Float
    )

    companion object {
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()

        private val COLOR_FLOOR_A = floatArrayOf(0.541f, 0.416f, 0.271f) // 0x8a6a45
        private val COLOR_FLOOR_B = floatArrayOf(0.478f, 0.361f, 0.231f) // 0x7a5c3b
        private val COLOR_WALL = floatArrayOf(0.365f, 0.290f, 0.208f)    // 0x5d4a35
        private val COLOR_LOW = floatArrayOf(0.420f, 0.420f, 0.420f)     // 0x6b6b6b
        private val COLOR_HIGH = floatArrayOf(0.690f, 0.290f, 0.165f)    // 0xb04a2a
        private val COLOR_BLOCK = floatArrayOf(0.247f, 0.290f, 0.322f)   // 0x3f4a52
        private val COLOR_COIN = floatArrayOf(1.0f, 0.824f, 0.247f)      // 0xffd23f
        private val COLOR_COIN_EMISSIVE = floatArrayOf(0.541f, 0.416f, 0.0f) // 0x8a6a00
        private val COLOR_BLACK = floatArrayOf(0f, 0f, 0f)

        // Doctor Doom material palette
        private val COLOR_DOOM_MASK = floatArrayOf(0.44f, 0.47f, 0.51f)
        private val COLOR_DOOM_STEEL = floatArrayOf(0.66f, 0.69f, 0.74f)
        private val COLOR_DOOM_CLOAK = floatArrayOf(0.09f, 0.33f, 0.08f)
        private val COLOR_DOOM_HOOD = floatArrayOf(0.07f, 0.27f, 0.06f)
        private val COLOR_DOOM_TUNIC = floatArrayOf(0.11f, 0.38f, 0.11f)
        private val COLOR_DOOM_CHEST_TILE = floatArrayOf(0.15f, 0.54f, 0.16f)
        private val COLOR_DOOM_ARMBAND = floatArrayOf(0.68f, 0.54f, 0.25f)
        private val COLOR_DOOM_RECESS = floatArrayOf(0.02f, 0.02f, 0.02f)

        private val COLOR_FALLBACK_SHIRT = floatArrayOf(0.165f, 0.498f, 0.722f)
    }
}
