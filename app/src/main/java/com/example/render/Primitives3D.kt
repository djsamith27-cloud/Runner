package com.example.render

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class MeshBuffer(
    vertexData: FloatArray, // interleaved [px, py, pz, nx, ny, nz]
    indexData: ShortArray
) {
    val vboId: Int
    val iboId: Int
    val indexCount: Int = indexData.size

    init {
        val buffers = IntArray(2)
        GLES20.glGenBuffers(2, buffers, 0)
        vboId = buffers[0]
        iboId = buffers[1]

        val vBuf = ByteBuffer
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

        val iBuf = ByteBuffer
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

    companion object {
        fun createUnitCube(): MeshBuffer {
            // 24 vertices (4 per face) with crisp face normals
            val vertices = floatArrayOf(
                // Front (+Z)
                -0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
                 0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
                 0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
                -0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
                // Back (-Z)
                 0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
                -0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
                -0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
                 0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
                // Left (-X)
                -0.5f, -0.5f, -0.5f, -1f,  0f,  0f,
                -0.5f, -0.5f,  0.5f, -1f,  0f,  0f,
                -0.5f,  0.5f,  0.5f, -1f,  0f,  0f,
                -0.5f,  0.5f, -0.5f, -1f,  0f,  0f,
                // Right (+X)
                 0.5f, -0.5f,  0.5f,  1f,  0f,  0f,
                 0.5f, -0.5f, -0.5f,  1f,  0f,  0f,
                 0.5f,  0.5f, -0.5f,  1f,  0f,  0f,
                 0.5f,  0.5f,  0.5f,  1f,  0f,  0f,
                // Top (+Y)
                -0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
                 0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
                 0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
                -0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
                // Bottom (-Y)
                -0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
                 0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
                 0.5f, -0.5f,  0.5f,  0f, -1f,  0f,
                -0.5f, -0.5f,  0.5f,  0f, -1f,  0f
            )
            val indices = shortArrayOf(
                0, 1, 2, 0, 2, 3,
                4, 5, 6, 4, 6, 7,
                8, 9, 10, 8, 10, 11,
                12, 13, 14, 12, 14, 15,
                16, 17, 18, 16, 18, 19,
                20, 21, 22, 20, 22, 23
            )
            return MeshBuffer(vertices, indices)
        }

        fun createCylinder(radius: Float, height: Float, segments: Int = 16): MeshBuffer {
            val verts = ArrayList<Float>()
            val inds = ArrayList<Short>()
            val halfH = height * 0.5f

            fun addVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Short {
                val idx = (verts.size / 6).toShort()
                verts.add(x); verts.add(y); verts.add(z)
                verts.add(nx); verts.add(ny); verts.add(nz)
                return idx
            }

            // Top cap center
            val topCenter = addVertex(0f, halfH, 0f, 0f, 1f, 0f)
            val topRing = ShortArray(segments + 1)
            for (i in 0..segments) {
                val a = (2.0 * PI * i / segments).toFloat()
                topRing[i] = addVertex(cos(a) * radius, halfH, sin(a) * radius, 0f, 1f, 0f)
            }
            for (i in 0 until segments) {
                inds.add(topCenter)
                inds.add(topRing[i + 1])
                inds.add(topRing[i])
            }

            // Bottom cap center
            val botCenter = addVertex(0f, -halfH, 0f, 0f, -1f, 0f)
            val botRing = ShortArray(segments + 1)
            for (i in 0..segments) {
                val a = (2.0 * PI * i / segments).toFloat()
                botRing[i] = addVertex(cos(a) * radius, -halfH, sin(a) * radius, 0f, -1f, 0f)
            }
            for (i in 0 until segments) {
                inds.add(botCenter)
                inds.add(botRing[i])
                inds.add(botRing[i + 1])
            }

            // Side wall
            val sideTop = ShortArray(segments + 1)
            val sideBot = ShortArray(segments + 1)
            for (i in 0..segments) {
                val a = (2.0 * PI * i / segments).toFloat()
                val nx = cos(a)
                val nz = sin(a)
                sideTop[i] = addVertex(nx * radius, halfH, nz * radius, nx, 0f, nz)
                sideBot[i] = addVertex(nx * radius, -halfH, nz * radius, nx, 0f, nz)
            }
            for (i in 0 until segments) {
                inds.add(sideTop[i])
                inds.add(sideTop[i + 1])
                inds.add(sideBot[i])

                inds.add(sideTop[i + 1])
                inds.add(sideBot[i + 1])
                inds.add(sideBot[i])
            }

            return MeshBuffer(verts.toFloatArray(), inds.toShortArray())
        }

        fun createSphere(radius: Float = 0.5f, stacks: Int = 10, slices: Int = 14): MeshBuffer {
            val verts = ArrayList<Float>()
            val inds = ArrayList<Short>()
            for (i in 0..stacks) {
                val phi = PI * i / stacks
                val sinPhi = sin(phi).toFloat()
                val cosPhi = cos(phi).toFloat()
                for (j in 0..slices) {
                    val theta = 2.0 * PI * j / slices
                    val nx = (cos(theta) * sinPhi).toFloat()
                    val ny = cosPhi
                    val nz = (sin(theta) * sinPhi).toFloat()
                    verts.add(nx * radius); verts.add(ny * radius); verts.add(nz * radius)
                    verts.add(nx); verts.add(ny); verts.add(nz)
                }
            }
            val row = slices + 1
            for (i in 0 until stacks) {
                for (j in 0 until slices) {
                    val a = (i * row + j).toShort()
                    val b = (a + row).toShort()
                    val c = (a + 1).toShort()
                    val d = (b + 1).toShort()
                    inds.add(a); inds.add(b); inds.add(c)
                    inds.add(c); inds.add(b); inds.add(d)
                }
            }
            return MeshBuffer(verts.toFloatArray(), inds.toShortArray())
        }

        fun createCone(radius: Float = 0.3f, height: Float = 0.7f, segments: Int = 8): MeshBuffer {
            val verts = ArrayList<Float>()
            val inds = ArrayList<Short>()
            fun addVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Short {
                val idx = (verts.size / 6).toShort()
                verts.add(x); verts.add(y); verts.add(z)
                verts.add(nx); verts.add(ny); verts.add(nz)
                return idx
            }
            val tip = addVertex(0f, height, 0f, 0f, 1f, 0f)
            val baseCenter = addVertex(0f, 0f, 0f, 0f, -1f, 0f)
            val ring = ShortArray(segments + 1)
            val baseRing = ShortArray(segments + 1)
            for (i in 0..segments) {
                val a = (2.0 * PI * i / segments).toFloat()
                val nx = cos(a)
                val nz = sin(a)
                ring[i] = addVertex(nx * radius, 0f, nz * radius, nx * 0.85f, 0.45f, nz * 0.85f)
                baseRing[i] = addVertex(nx * radius, 0f, nz * radius, 0f, -1f, 0f)
            }
            for (i in 0 until segments) {
                inds.add(tip); inds.add(ring[i + 1]); inds.add(ring[i])
                inds.add(baseCenter); inds.add(baseRing[i]); inds.add(baseRing[i + 1])
            }
            return MeshBuffer(verts.toFloatArray(), inds.toShortArray())
        }
    }
}
