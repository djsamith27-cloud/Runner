package com.example.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class GlbMaterial(
    val color: FloatArray,
    val emissive: FloatArray,
    val metallic: Float,
    val roughness: Float,
    val doubleSided: Boolean,
    val textureIndex: Int
)

class GlbPrimitive(
    val vertexData: FloatArray, // interleaved [px, py, pz, nx, ny, nz, u, v] (8 floats = 32 bytes)
    val indexData: ShortArray,
    val materialIndex: Int
) {
    var vboId: Int = 0
    var iboId: Int = 0
    val indexCount: Int get() = indexData.size

    fun uploadToGpu() {
        if (vboId != 0) return
        val buffers = IntArray(2)
        GLES20.glGenBuffers(2, buffers, 0)
        vboId = buffers[0]
        iboId = buffers[1]

        val vBuf: FloatBuffer = ByteBuffer
            .allocateDirect(vertexData.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(vertexData)
                position(0)
            }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertexData.size * 4, vBuf, GLES20.GL_STATIC_DRAW)

        val iBuf: ShortBuffer = ByteBuffer
            .allocateDirect(indexData.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(indexData)
                position(0)
            }

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexData.size * 2, iBuf, GLES20.GL_STATIC_DRAW)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun releaseGpu() {
        if (vboId != 0 || iboId != 0) {
            GLES20.glDeleteBuffers(2, intArrayOf(vboId, iboId), 0)
            vboId = 0
            iboId = 0
        }
    }
}

data class GlbMesh(
    val primitives: List<GlbPrimitive>
)

data class GlbNode(
    val name: String,
    val localMatrix: FloatArray,
    val meshIndex: Int,
    val children: IntArray
)

class GlbModel(
    val rootNodes: IntArray,
    val nodes: List<GlbNode>,
    val meshes: List<GlbMesh>,
    val materials: List<GlbMaterial>,
    private val imageBitmaps: List<Bitmap?>,
    private val textureToImage: IntArray,
    val isDoomModel: Boolean,
    val fitScale: Float,
    val centerOffsetX: Float,
    val baseOffsetY: Float,
    val centerOffsetZ: Float
) {
    private var glTextureIds: IntArray = IntArray(0)

    fun uploadToGpu() {
        meshes.forEach { mesh ->
            mesh.primitives.forEach { it.uploadToGpu() }
        }
        if (glTextureIds.isEmpty() && imageBitmaps.isNotEmpty()) {
            glTextureIds = IntArray(imageBitmaps.size)
            for (i in imageBitmaps.indices) {
                val bmp = imageBitmaps[i] ?: continue
                val texArr = IntArray(1)
                GLES20.glGenTextures(1, texArr, 0)
                val texId = texArr[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                glTextureIds[i] = texId
            }
        }
    }

    fun getGlTextureForMaterial(mat: GlbMaterial): Int {
        val texIdx = mat.textureIndex
        if (texIdx < 0 || texIdx >= textureToImage.size) return 0
        val imgIdx = textureToImage[texIdx]
        if (imgIdx < 0 || imgIdx >= glTextureIds.size) return 0
        return glTextureIds[imgIdx]
    }

    fun releaseGpu() {
        meshes.forEach { mesh ->
            mesh.primitives.forEach { it.releaseGpu() }
        }
        if (glTextureIds.isNotEmpty()) {
            val nonZero = glTextureIds.filter { it != 0 }.toIntArray()
            if (nonZero.isNotEmpty()) {
                GLES20.glDeleteTextures(nonZero.size, nonZero, 0)
            }
            glTextureIds = IntArray(0)
        }
        imageBitmaps.forEach { bmp ->
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    companion object {
        private const val TAG = "GlbModel"
        private const val GLB_MAGIC = 0x46546C67 // "glTF"
        private const val CHUNK_JSON = 0x4E4F534A // "JSON"
        private const val CHUNK_BIN = 0x004E4942 // "BIN\0"
        private const val MAX_CHUNK_VERTS = 24000

        fun loadFromAssets(assets: AssetManager, fileName: String): GlbModel? {
            return try {
                val bytes = assets.open(fileName).use { it.readBytes() }
                parse(bytes)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load GLB from assets: $fileName", e)
                null
            }
        }

        fun loadFromFile(file: File): GlbModel? {
            return try {
                if (!file.exists()) return null
                parse(file.readBytes())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load GLB from file: ${file.name}", e)
                null
            }
        }

        fun parse(bytes: ByteArray): GlbModel? {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.remaining() < 12) return null
            val magic = buf.int
            val version = buf.int
            val totalLength = buf.int
            if (magic != GLB_MAGIC || version != 2 || totalLength > bytes.size) return null

            var jsonString: String? = null
            var binBytes: ByteArray? = null

            while (buf.remaining() >= 8) {
                val chunkLength = buf.int
                val chunkType = buf.int
                if (chunkLength < 0 || chunkLength > buf.remaining()) break
                val chunkData = ByteArray(chunkLength)
                buf.get(chunkData)
                when (chunkType) {
                    CHUNK_JSON -> jsonString = String(chunkData, Charsets.UTF_8)
                    CHUNK_BIN -> binBytes = chunkData
                }
            }

            if (jsonString == null || binBytes == null) return null
            val binBuf = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)
            val root = JSONObject(jsonString)

            val bufferViews = root.optJSONArray("bufferViews") ?: return null
            val accessors = root.optJSONArray("accessors") ?: return null

            fun componentSize(compType: Int): Int = when (compType) {
                5120, 5121 -> 1
                5122, 5123 -> 2
                else -> 4
            }

            fun readFloatVec(accessorIndex: Int, components: Int): FloatArray {
                val acc = accessors.getJSONObject(accessorIndex)
                val count = acc.getInt("count")
                val compType = acc.optInt("componentType", 5126)
                val normalized = acc.optBoolean("normalized", false)
                val bvIdx = acc.getInt("bufferView")
                val accOffset = acc.optInt("byteOffset", 0)
                val bv = bufferViews.getJSONObject(bvIdx)
                val bvOffset = bv.optInt("byteOffset", 0)
                val defaultStride = components * componentSize(compType)
                val stride = bv.optInt("byteStride", defaultStride)
                val base = bvOffset + accOffset
                val out = FloatArray(count * components)
                for (i in 0 until count) {
                    val pos = base + i * stride
                    for (c in 0 until components) {
                        val p = pos + c * componentSize(compType)
                        out[i * components + c] = when (compType) {
                            5126 -> binBuf.getFloat(p)
                            5121 -> {
                                val v = (binBuf.get(p).toInt() and 0xFF).toFloat()
                                if (normalized) v / 255f else v
                            }
                            5123 -> {
                                val v = (binBuf.getShort(p).toInt() and 0xFFFF).toFloat()
                                if (normalized) v / 65535f else v
                            }
                            5120 -> {
                                val v = binBuf.get(p).toFloat()
                                if (normalized) max(-1f, v / 127f) else v
                            }
                            5122 -> {
                                val v = binBuf.getShort(p).toFloat()
                                if (normalized) max(-1f, v / 32767f) else v
                            }
                            else -> binBuf.getFloat(p)
                        }
                    }
                }
                return out
            }

            fun readIndexIntArray(accessorIndex: Int): IntArray {
                val acc = accessors.getJSONObject(accessorIndex)
                val count = acc.getInt("count")
                val compType = acc.getInt("componentType")
                val bvIdx = acc.getInt("bufferView")
                val accOffset = acc.optInt("byteOffset", 0)
                val bv = bufferViews.getJSONObject(bvIdx)
                val bvOffset = bv.optInt("byteOffset", 0)
                val stride = bv.optInt("byteStride", componentSize(compType))
                val base = bvOffset + accOffset
                val out = IntArray(count)
                for (i in 0 until count) {
                    val p = base + i * stride
                    out[i] = when (compType) {
                        5123 -> binBuf.getShort(p).toInt() and 0xFFFF
                        5121 -> binBuf.get(p).toInt() and 0xFF
                        5125 -> binBuf.getInt(p)
                        else -> binBuf.getShort(p).toInt() and 0xFFFF
                    }
                }
                return out
            }

            // Decode embedded GLB images
            val imagesList = mutableListOf<Bitmap?>()
            val imagesJson = root.optJSONArray("images")
            if (imagesJson != null) {
                for (i in 0 until imagesJson.length()) {
                    val imgObj = imagesJson.getJSONObject(i)
                    val rawImgBytes: ByteArray? = when {
                        imgObj.has("bufferView") -> {
                            val bv = bufferViews.getJSONObject(imgObj.getInt("bufferView"))
                            val bvOffset = bv.optInt("byteOffset", 0)
                            val bvLen = bv.getInt("byteLength")
                            if (bvOffset >= 0 && bvOffset + bvLen <= binBytes.size) {
                                binBytes.copyOfRange(bvOffset, bvOffset + bvLen)
                            } else null
                        }
                        imgObj.has("uri") -> {
                            val uri = imgObj.getString("uri")
                            val commaIdx = uri.indexOf(',')
                            if (uri.startsWith("data:") && commaIdx >= 0) {
                                Base64.decode(uri.substring(commaIdx + 1), Base64.DEFAULT)
                            } else null
                        }
                        else -> null
                    }
                    val bmp = rawImgBytes?.let { decodeScaledBitmap(it, 1024) }
                    imagesList.add(bmp)
                }
            }

            val texturesJson = root.optJSONArray("textures")
            val textureToImage = if (texturesJson != null) {
                IntArray(texturesJson.length()) { idx ->
                    texturesJson.getJSONObject(idx).optInt("source", -1)
                }
            } else {
                IntArray(0)
            }

            // Materials
            val materialsList = mutableListOf<GlbMaterial>()
            val materialsJson = root.optJSONArray("materials")
            if (materialsJson != null) {
                for (i in 0 until materialsJson.length()) {
                    val mat = materialsJson.getJSONObject(i)
                    val pbr = mat.optJSONObject("pbrMetallicRoughness")
                    val factor = pbr?.optJSONArray("baseColorFactor")
                    val color = if (factor != null && factor.length() >= 3) {
                        floatArrayOf(
                            factor.getDouble(0).toFloat(),
                            factor.getDouble(1).toFloat(),
                            factor.getDouble(2).toFloat()
                        )
                    } else {
                        floatArrayOf(1.0f, 1.0f, 1.0f)
                    }
                    val emiFactor = mat.optJSONArray("emissiveFactor")
                    val emissive = if (emiFactor != null && emiFactor.length() >= 3) {
                        floatArrayOf(
                            emiFactor.getDouble(0).toFloat(),
                            emiFactor.getDouble(1).toFloat(),
                            emiFactor.getDouble(2).toFloat()
                        )
                    } else {
                        floatArrayOf(0f, 0f, 0f)
                    }
                    val texIdx = pbr?.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: -1
                    val metallic = pbr?.optDouble("metallicFactor", 0.0)?.toFloat() ?: 0f
                    val roughness = pbr?.optDouble("roughnessFactor", 0.6)?.toFloat() ?: 0.6f
                    val doubleSided = mat.optBoolean("doubleSided", false)
                    materialsList.add(GlbMaterial(color, emissive, metallic, roughness, doubleSided, texIdx))
                }
            }
            if (materialsList.isEmpty()) {
                materialsList.add(GlbMaterial(floatArrayOf(0.85f, 0.85f, 0.85f), floatArrayOf(0f, 0f, 0f), 0f, 0.6f, false, -1))
            }

            // Meshes (with safe 16-bit chunk splitting for high-poly user GLBs)
            val meshesList = mutableListOf<GlbMesh>()
            val meshesJson = root.optJSONArray("meshes") ?: return null
            for (i in 0 until meshesJson.length()) {
                val meshObj = meshesJson.getJSONObject(i)
                val primsJson = meshObj.getJSONArray("primitives")
                val prims = mutableListOf<GlbPrimitive>()
                for (p in 0 until primsJson.length()) {
                    val prim = primsJson.getJSONObject(p)
                    val mode = prim.optInt("mode", 4)
                    if (mode != 4) continue // Triangles only

                    val attrs = prim.getJSONObject("attributes")
                    if (!attrs.has("POSITION")) continue
                    val posArr = readFloatVec(attrs.getInt("POSITION"), 3)
                    val vertexCount = posArr.size / 3

                    val normArr = if (attrs.has("NORMAL")) {
                        readFloatVec(attrs.getInt("NORMAL"), 3)
                    } else {
                        null
                    }
                    val uvArr = if (attrs.has("TEXCOORD_0")) {
                        readFloatVec(attrs.getInt("TEXCOORD_0"), 2)
                    } else {
                        null
                    }

                    val rawIndices = if (prim.has("indices")) {
                        readIndexIntArray(prim.getInt("indices"))
                    } else {
                        IntArray(vertexCount) { it }
                    }

                    val matIdx = prim.optInt("material", 0).coerceIn(0, materialsList.lastIndex)
                    val finalNorms = normArr ?: computeFlatNormals(posArr, rawIndices)

                    if (vertexCount <= MAX_CHUNK_VERTS && rawIndices.size <= 60000) {
                        val interleaved = FloatArray(vertexCount * 8)
                        for (v in 0 until vertexCount) {
                            val dst = v * 8
                            val src3 = v * 3
                            val src2 = v * 2
                            interleaved[dst] = posArr[src3]
                            interleaved[dst + 1] = posArr[src3 + 1]
                            interleaved[dst + 2] = posArr[src3 + 2]
                            interleaved[dst + 3] = finalNorms[src3]
                            interleaved[dst + 4] = finalNorms[src3 + 1]
                            interleaved[dst + 5] = finalNorms[src3 + 2]
                            interleaved[dst + 6] = if (uvArr != null) uvArr[src2] else 0f
                            interleaved[dst + 7] = if (uvArr != null) uvArr[src2 + 1] else 0f
                        }
                        val shortIdx = ShortArray(rawIndices.size) { rawIndices[it].toShort() }
                        prims.add(GlbPrimitive(interleaved, shortIdx, matIdx))
                    } else {
                        prims.addAll(splitIntoShortChunks(posArr, finalNorms, uvArr, rawIndices, matIdx))
                    }
                }
                meshesList.add(GlbMesh(prims))
            }

            // Nodes (supports matrix, translation, quaternion rotation, scale)
            val nodesList = mutableListOf<GlbNode>()
            val nodesJson = root.getJSONArray("nodes")
            for (i in 0 until nodesJson.length()) {
                val nObj = nodesJson.getJSONObject(i)
                val name = nObj.optString("name", "")
                val localMat = FloatArray(16)
                val matArr = nObj.optJSONArray("matrix")
                if (matArr != null && matArr.length() == 16) {
                    for (m in 0 until 16) localMat[m] = matArr.getDouble(m).toFloat()
                } else {
                    Matrix.setIdentityM(localMat, 0)
                    val tArr = nObj.optJSONArray("translation")
                    if (tArr != null && tArr.length() == 3) {
                        Matrix.translateM(
                            localMat, 0,
                            tArr.getDouble(0).toFloat(),
                            tArr.getDouble(1).toFloat(),
                            tArr.getDouble(2).toFloat()
                        )
                    }
                    val rArr = nObj.optJSONArray("rotation")
                    if (rArr != null && rArr.length() == 4) {
                        val rotM = quatToMatrix(
                            rArr.getDouble(0).toFloat(),
                            rArr.getDouble(1).toFloat(),
                            rArr.getDouble(2).toFloat(),
                            rArr.getDouble(3).toFloat()
                        )
                        val tmp = localMat.copyOf()
                        Matrix.multiplyMM(localMat, 0, tmp, 0, rotM, 0)
                    }
                    val sArr = nObj.optJSONArray("scale")
                    if (sArr != null && sArr.length() == 3) {
                        Matrix.scaleM(
                            localMat, 0,
                            sArr.getDouble(0).toFloat(),
                            sArr.getDouble(1).toFloat(),
                            sArr.getDouble(2).toFloat()
                        )
                    }
                }

                val meshIdx = nObj.optInt("mesh", -1)
                val chArr = nObj.optJSONArray("children")
                val children = if (chArr != null) {
                    IntArray(chArr.length()) { chArr.getInt(it) }
                } else {
                    IntArray(0)
                }
                nodesList.add(GlbNode(name, localMat, meshIdx, children))
            }

            val sceneIndex = root.optInt("scene", 0)
            val scenesJson = root.getJSONArray("scenes")
            val rootNodesArr = scenesJson.getJSONObject(sceneIndex).getJSONArray("nodes")
            val rootNodes = IntArray(rootNodesArr.length()) { rootNodesArr.getInt(it) }

            val isDoom = nodesList.any { it.name == "Mask" } &&
                nodesList.any { it.name == "Cloak" } &&
                nodesList.any { it.name.startsWith("ChestTile") }

            val (fitScale, cx, minY, cz) = computeBoundsFit(rootNodes, nodesList, meshesList)

            return GlbModel(
                rootNodes = rootNodes,
                nodes = nodesList,
                meshes = meshesList,
                materials = materialsList,
                imageBitmaps = imagesList,
                textureToImage = textureToImage,
                isDoomModel = isDoom,
                fitScale = fitScale,
                centerOffsetX = cx,
                baseOffsetY = minY,
                centerOffsetZ = cz
            )
        }

        private fun decodeScaledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
            return try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                var sample = 1
                val largest = max(bounds.outWidth, bounds.outHeight)
                while (largest / sample > maxDim) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } catch (_: Exception) {
                null
            }
        }

        private fun computeFlatNormals(pos: FloatArray, indices: IntArray): FloatArray {
            val out = FloatArray(pos.size)
            var t = 0
            while (t + 2 < indices.size) {
                val i0 = indices[t] * 3
                val i1 = indices[t + 1] * 3
                val i2 = indices[t + 2] * 3
                if (i0 + 2 < pos.size && i1 + 2 < pos.size && i2 + 2 < pos.size) {
                    val ax = pos[i1] - pos[i0]
                    val ay = pos[i1 + 1] - pos[i0 + 1]
                    val az = pos[i1 + 2] - pos[i0 + 2]
                    val bx = pos[i2] - pos[i0]
                    val by = pos[i2 + 1] - pos[i0 + 1]
                    val bz = pos[i2 + 2] - pos[i0 + 2]
                    var nx = ay * bz - az * by
                    var ny = az * bx - ax * bz
                    var nz = ax * by - ay * bx
                    val len = sqrt(nx * nx + ny * ny + nz * nz)
                    if (len > 1e-6f) {
                        nx /= len; ny /= len; nz /= len
                    } else {
                        nx = 0f; ny = 1f; nz = 0f
                    }
                    for (idx in intArrayOf(i0, i1, i2)) {
                        out[idx] += nx; out[idx + 1] += ny; out[idx + 2] += nz
                    }
                }
                t += 3
            }
            var v = 0
            while (v + 2 < out.size) {
                val len = sqrt(out[v] * out[v] + out[v + 1] * out[v + 1] + out[v + 2] * out[v + 2])
                if (len > 1e-6f) {
                    out[v] /= len; out[v + 1] /= len; out[v + 2] /= len
                } else {
                    out[v] = 0f; out[v + 1] = 1f; out[v + 2] = 0f
                }
                v += 3
            }
            return out
        }

        private fun splitIntoShortChunks(
            pos: FloatArray,
            norm: FloatArray,
            uv: FloatArray?,
            indices: IntArray,
            matIdx: Int
        ): List<GlbPrimitive> {
            val result = mutableListOf<GlbPrimitive>()
            val remap = HashMap<Int, Int>(4096)
            val verts = ArrayList<Float>(16384)
            val chunkIdx = ArrayList<Short>(16384)

            fun flush() {
                if (chunkIdx.isEmpty()) return
                result.add(GlbPrimitive(verts.toFloatArray(), chunkIdx.toShortArray(), matIdx))
                remap.clear()
                verts.clear()
                chunkIdx.clear()
            }

            var t = 0
            while (t + 2 < indices.size) {
                if (remap.size + 3 > MAX_CHUNK_VERTS || chunkIdx.size + 3 > 54000) {
                    flush()
                }
                for (k in 0..2) {
                    val orig = indices[t + k]
                    var mapped = remap[orig]
                    if (mapped == null) {
                        mapped = verts.size / 8
                        remap[orig] = mapped
                        val s3 = orig * 3
                        val s2 = orig * 2
                        verts.add(pos[s3]); verts.add(pos[s3 + 1]); verts.add(pos[s3 + 2])
                        verts.add(norm[s3]); verts.add(norm[s3 + 1]); verts.add(norm[s3 + 2])
                        verts.add(if (uv != null && s2 + 1 < uv.size) uv[s2] else 0f)
                        verts.add(if (uv != null && s2 + 1 < uv.size) uv[s2 + 1] else 0f)
                    }
                    chunkIdx.add(mapped.toShort())
                }
                t += 3
            }
            flush()
            return result
        }

        private fun quatToMatrix(x: Float, y: Float, z: Float, w: Float): FloatArray {
            val xx = x * x; val yy = y * y; val zz = z * z
            val xy = x * y; val xz = x * z; val yz = y * z
            val wx = w * x; val wy = w * y; val wz = w * z
            return floatArrayOf(
                1f - 2f * (yy + zz), 2f * (xy + wz), 2f * (xz - wy), 0f,
                2f * (xy - wz), 1f - 2f * (xx + zz), 2f * (yz + wx), 0f,
                2f * (xz + wy), 2f * (yz - wx), 1f - 2f * (xx + yy), 0f,
                0f, 0f, 0f, 1f
            )
        }

        private data class BoundsFit(val scale: Float, val cx: Float, val minY: Float, val cz: Float)

        private fun computeBoundsFit(
            rootNodes: IntArray,
            nodes: List<GlbNode>,
            meshes: List<GlbMesh>
        ): BoundsFit {
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY

            val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
            val inVec = FloatArray(4)
            val outVec = FloatArray(4)

            fun visit(idx: Int, parentMat: FloatArray) {
                val node = nodes[idx]
                val worldMat = FloatArray(16)
                Matrix.multiplyMM(worldMat, 0, parentMat, 0, node.localMatrix, 0)
                if (node.meshIndex in meshes.indices) {
                    for (prim in meshes[node.meshIndex].primitives) {
                        val vd = prim.vertexData
                        var v = 0
                        while (v + 7 < vd.size) {
                            inVec[0] = vd[v]; inVec[1] = vd[v + 1]; inVec[2] = vd[v + 2]; inVec[3] = 1f
                            Matrix.multiplyMV(outVec, 0, worldMat, 0, inVec, 0)
                            minX = min(minX, outVec[0]); maxX = max(maxX, outVec[0])
                            minY = min(minY, outVec[1]); maxY = max(maxY, outVec[1])
                            minZ = min(minZ, outVec[2]); maxZ = max(maxZ, outVec[2])
                            v += 8
                        }
                    }
                }
                for (ch in node.children) visit(ch, worldMat)
            }

            for (r in rootNodes) visit(r, identity)

            if (!minX.isFinite()) return BoundsFit(1f, 0f, 0f, 0f)
            val h = max(0.01f, maxY - minY)
            val w = max(0.01f, maxX - minX)
            val d = max(0.01f, maxZ - minZ)
            val span = maxOf(h, w * 0.85f, d * 0.85f)
            return BoundsFit(
                scale = 1.78f / span,
                cx = (minX + maxX) * 0.5f,
                minY = minY,
                cz = (minZ + maxZ) * 0.5f
            )
        }
    }
}
