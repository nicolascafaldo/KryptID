package com.example.graphics3d

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Interleaved 3D triangle mesh ready for OpenGL ES rendering.
 * Vertex layout (stride = 8 floats = 32 bytes):
 *   [px, py, pz, nx, ny, nz, u, v]
 */
data class Mesh3D(
    val vertexData: FloatArray,
    val vertexCount: Int
) {
    fun toFloatBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(vertexData.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(vertexData)
                position(0)
            }
}

/**
 * Loads genuine Wavefront .obj 3D model assets from app/src/main/assets/models/.
 */
object ObjMeshLoader {

    fun loadFromAssets(context: Context, assetPath: String): Mesh3D? {
        return runCatching {
            val positions = ArrayList<FloatArray>()
            val uvs = ArrayList<FloatArray>()
            val normals = ArrayList<FloatArray>()
            val out = ArrayList<Float>()

            context.assets.open(assetPath).use { stream ->
                BufferedReader(InputStreamReader(stream)).useLines { lines ->
                    for (rawLine in lines) {
                        val line = rawLine.trim()
                        if (line.isEmpty() || line.startsWith("#")) continue
                        val parts = line.split(Regex("\\s+"))
                        when (parts[0]) {
                            "v" -> if (parts.size >= 4) {
                                positions.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                            }
                            "vt" -> if (parts.size >= 3) {
                                uvs.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat()))
                            }
                            "vn" -> if (parts.size >= 4) {
                                normals.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                            }
                            "f" -> if (parts.size >= 4) {
                                // Fan triangulate polygons (supports triangles and quads)
                                val verts = parts.drop(1).map { parseFaceVertex(it) }
                                for (i in 1 until verts.size - 1) {
                                    emitVertex(verts[0], positions, uvs, normals, out)
                                    emitVertex(verts[i], positions, uvs, normals, out)
                                    emitVertex(verts[i + 1], positions, uvs, normals, out)
                                }
                            }
                        }
                    }
                }
            }

            if (out.isEmpty()) return null
            val arr = FloatArray(out.size) { out[it] }
            Mesh3D(vertexData = arr, vertexCount = arr.size / 8)
        }.getOrNull()
    }

    private fun parseFaceVertex(token: String): IntArray {
        val segs = token.split("/")
        val vIdx = segs.getOrNull(0)?.toIntOrNull()?.minus(1) ?: 0
        val vtIdx = segs.getOrNull(1)?.toIntOrNull()?.minus(1) ?: -1
        val vnIdx = segs.getOrNull(2)?.toIntOrNull()?.minus(1) ?: -1
        return intArrayOf(vIdx, vtIdx, vnIdx)
    }

    private fun emitVertex(
        idx: IntArray,
        positions: List<FloatArray>,
        uvs: List<FloatArray>,
        normals: List<FloatArray>,
        out: MutableList<Float>
    ) {
        val p = positions.getOrNull(idx[0]) ?: floatArrayOf(0f, 0f, 0f)
        val t = if (idx[1] >= 0) uvs.getOrNull(idx[1]) ?: floatArrayOf(0f, 0f) else floatArrayOf(0f, 0f)
        val n = if (idx[2] >= 0) normals.getOrNull(idx[2]) ?: floatArrayOf(0f, 0f, 1f) else floatArrayOf(0f, 0f, 1f)
        out.add(p[0]); out.add(p[1]); out.add(p[2])
        out.add(n[0]); out.add(n[1]); out.add(n[2])
        out.add(t[0]); out.add(t[1])
    }
}
