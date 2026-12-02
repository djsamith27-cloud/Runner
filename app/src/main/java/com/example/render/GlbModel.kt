package com.example.render

import android.content.res.AssetManager
import android.opengl.GLES20
import android.util.Log
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

data class GlbMaterial(
    val color: FloatArray,
    val metallic: Float,
    val roughness: Float,
    val doubleSided: Boolean
)

class GlbPrimitive(
    val vertexData: FloatArray, // interleaved [px, py, pz, nx, ny, nz]
    val indexData: ShortArray,
    val materialIndex: Int
) {
    var vboId: Int = 0
    var iboId: Int = 0
    val indexCount: Int get() = indexData.size

    fun uploadToGpu() {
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
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            vertexData.size * 4,
            vBuf,
            GLES20.GL_STATIC_DRAW
        )

        val iBuf: ShortBuffer = ByteBuffer
            .allocateDirect(indexData.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(indexData)
                position(0)
            }

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            indexData.size * 2,
            iBuf,
            GLES20.GL_STATIC_DRAW
        )

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}

data class GlbMesh(
    val primitives: List<GlbPrimitive>
)

data class GlbNode(
    val name: String,
    val translation: FloatArray,
    val meshIndex: Int,
    val children: IntArray
)

class GlbModel(
    val rootNodes: IntArray,
    val nodes: List<GlbNode>,
    val meshes: List<GlbMesh>,
    val materials: List<GlbMaterial>
) {
    fun uploadToGpu() {
        meshes.forEach { mesh ->
            mesh.primitives.forEach { it.uploadToGpu() }
        }
    }

    companion object {
        private const val TAG = "GlbModel"
        private const val GLB_MAGIC = 0x46546C67 // "glTF"
        private const val CHUNK_JSON = 0x4E4F534A // "JSON"
        private const val CHUNK_BIN = 0x004E4942 // "BIN\0"

        fun loadFromAssets(assets: AssetManager, fileName: String): GlbModel? {
            return try {
                val bytes = assets.open(fileName).use { it.readBytes() }
                parse(bytes)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load GLB $fileName", e)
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

            val bufferViews = root.getJSONArray("bufferViews")
            val accessors = root.getJSONArray("accessors")

            fun readFloatArray(accessorIndex: Int, components: Int): FloatArray {
                val acc = accessors.getJSONObject(accessorIndex)
                val count = acc.getInt("count")
                val bvIdx = acc.getInt("bufferView")
                val accOffset = acc.optInt("byteOffset", 0)
                val bv = bufferViews.getJSONObject(bvIdx)
                val bvOffset = bv.optInt("byteOffset", 0)
                val stride = bv.optInt("byteStride", components * 4)
                val base = bvOffset + accOffset
                val out = FloatArray(count * components)
                for (i in 0 until count) {
                    val pos = base + i * stride
                    for (c in 0 until components) {
                        out[i * components + c] = binBuf.getFloat(pos + c * 4)
                    }
                }
                return out
            }

            fun readIndexArray(accessorIndex: Int): ShortArray {
                val acc = accessors.getJSONObject(accessorIndex)
                val count = acc.getInt("count")
                val compType = acc.getInt("componentType")
                val bvIdx = acc.getInt("bufferView")
                val accOffset = acc.optInt("byteOffset", 0)
                val bv = bufferViews.getJSONObject(bvIdx)
                val bvOffset = bv.optInt("byteOffset", 0)
                val base = bvOffset + accOffset
                val out = ShortArray(count)
                when (compType) {
                    5123 -> { // UNSIGNED_SHORT
                        for (i in 0 until count) {
                            out[i] = binBuf.getShort(base + i * 2)
                        }
                    }
                    5121 -> { // UNSIGNED_BYTE
                        for (i in 0 until count) {
                            out[i] = (binBuf.get(base + i).toInt() and 0xFF).toShort()
                        }
                    }
                    5125 -> { // UNSIGNED_INT (fallback downcast)
                        for (i in 0 until count) {
                            out[i] = binBuf.getInt(base + i * 4).toShort()
                        }
                    }
                }
                return out
            }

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
                        floatArrayOf(0.8f, 0.8f, 0.8f)
                    }
                    val metallic = pbr?.optDouble("metallicFactor", 0.0)?.toFloat() ?: 0f
                    val roughness = pbr?.optDouble("roughnessFactor", 0.6)?.toFloat() ?: 0.6f
                    val doubleSided = mat.optBoolean("doubleSided", false)
                    materialsList.add(GlbMaterial(color, metallic, roughness, doubleSided))
                }
            }

            val meshesList = mutableListOf<GlbMesh>()
            val meshesJson = root.getJSONArray("meshes")
            for (i in 0 until meshesJson.length()) {
                val meshObj = meshesJson.getJSONObject(i)
                val primsJson = meshObj.getJSONArray("primitives")
                val prims = mutableListOf<GlbPrimitive>()
                for (p in 0 until primsJson.length()) {
                    val prim = primsJson.getJSONObject(p)
                    val attrs = prim.getJSONObject("attributes")
                    val posArr = readFloatArray(attrs.getInt("POSITION"), 3)
                    val normArr = if (attrs.has("NORMAL")) {
                        readFloatArray(attrs.getInt("NORMAL"), 3)
                    } else {
                        FloatArray(posArr.size) { idx -> if (idx % 3 == 1) 1f else 0f }
                    }
                    val vertexCount = posArr.size / 3
                    val interleaved = FloatArray(vertexCount * 6)
                    for (v in 0 until vertexCount) {
                        val dst = v * 6
                        val src = v * 3
                        interleaved[dst] = posArr[src]
                        interleaved[dst + 1] = posArr[src + 1]
                        interleaved[dst + 2] = posArr[src + 2]
                        interleaved[dst + 3] = normArr[src]
                        interleaved[dst + 4] = normArr[src + 1]
                        interleaved[dst + 5] = normArr[src + 2]
                    }
                    val indicesArr = readIndexArray(prim.getInt("indices"))
                    val matIdx = prim.optInt("material", 0)
                    prims.add(GlbPrimitive(interleaved, indicesArr, matIdx))
                }
                meshesList.add(GlbMesh(prims))
            }

            val nodesList = mutableListOf<GlbNode>()
            val nodesJson = root.getJSONArray("nodes")
            for (i in 0 until nodesJson.length()) {
                val nObj = nodesJson.getJSONObject(i)
                val name = nObj.optString("name", "")
                val tArr = nObj.optJSONArray("translation")
                val translation = if (tArr != null && tArr.length() == 3) {
                    floatArrayOf(
                        tArr.getDouble(0).toFloat(),
                        tArr.getDouble(1).toFloat(),
                        tArr.getDouble(2).toFloat()
                    )
                } else {
                    floatArrayOf(0f, 0f, 0f)
                }
                val meshIdx = nObj.optInt("mesh", -1)
                val chArr = nObj.optJSONArray("children")
                val children = if (chArr != null) {
                    IntArray(chArr.length()) { chArr.getInt(it) }
                } else {
                    IntArray(0)
                }
                nodesList.add(GlbNode(name, translation, meshIdx, children))
            }

            val sceneIndex = root.optInt("scene", 0)
            val scenesJson = root.getJSONArray("scenes")
            val rootNodesArr = scenesJson.getJSONObject(sceneIndex).getJSONArray("nodes")
            val rootNodes = IntArray(rootNodesArr.length()) { rootNodesArr.getInt(it) }

            return GlbModel(rootNodes, nodesList, meshesList, materialsList)
        }
    }
}
