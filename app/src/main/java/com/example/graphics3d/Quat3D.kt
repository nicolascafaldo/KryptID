package com.example.graphics3d

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unit quaternion representing an arbitrary 3D orientation with zero gimbal lock.
 * IDENTITY always presents the card's front face (+Z) directly toward the viewer.
 */
data class Quat3D(
    val w: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    /**
     * Applies an unconstrained screen-space 3D trackball rotation from a touch drag delta.
     * Works identically in ANY direction (horizontal, vertical, diagonal) regardless of how
     * the card is currently oriented — no gimbal lock, no axis inversion, no angle clamps.
     */
    fun rotateByScreenDrag(dxPx: Float, dyPx: Float, degPerPx: Float = 0.42f): Quat3D {
        val dist = hypot(dxPx.toDouble(), dyPx.toDouble()).toFloat()
        if (dist < 0.0001f) return this

        // Screen-space axis perpendicular to drag direction in right-handed OpenGL coords (+X right, +Y up, +Z out):
        // Drag right (+dx) rotates positively around +Y; drag down (+dy) rotates positively around +X.
        val ax = dyPx / dist
        val ay = dxPx / dist
        val halfRad = Math.toRadians((dist * degPerPx).toDouble()).toFloat() * 0.5f
        val s = sin(halfRad)
        val delta = Quat3D(w = cos(halfRad), x = ax * s, y = ay * s, z = 0f)
        return (delta * this).normalized()
    }

    /**
     * Returns true whenever the card's local front normal (+Z) is pointing away from the camera.
     */
    fun isShowingBack(): Boolean {
        val frontNormalZ = 1f - 2f * (x * x + y * y)
        return frontNormalZ < 0f
    }

    /**
     * Converts this unit quaternion to a column-major 4x4 OpenGL ES rotation matrix.
     */
    fun toRotationMatrix4x4(out: FloatArray) {
        val xx = x * x
        val yy = y * y
        val zz = z * z
        val xy = x * y
        val xz = x * z
        val yz = y * z
        val wx = w * x
        val wy = w * y
        val wz = w * z

        out[0] = 1f - 2f * (yy + zz)
        out[1] = 2f * (xy + wz)
        out[2] = 2f * (xz - wy)
        out[3] = 0f

        out[4] = 2f * (xy - wz)
        out[5] = 1f - 2f * (xx + zz)
        out[6] = 2f * (yz + wx)
        out[7] = 0f

        out[8] = 2f * (xz + wy)
        out[9] = 2f * (yz - wx)
        out[10] = 1f - 2f * (xx + yy)
        out[11] = 0f

        out[12] = 0f
        out[13] = 0f
        out[14] = 0f
        out[15] = 1f
    }

    operator fun times(other: Quat3D): Quat3D = Quat3D(
        w = w * other.w - x * other.x - y * other.y - z * other.z,
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w
    )

    fun normalized(): Quat3D {
        val len = sqrt(w * w + x * x + y * y + z * z)
        return if (len > 1e-6f) Quat3D(w / len, x / len, y / len, z / len) else IDENTITY
    }

    companion object {
        val IDENTITY = Quat3D(1f, 0f, 0f, 0f)
        val BACK_FACE = Quat3D(0f, 0f, 1f, 0f)

        /**
         * Shortest-path spherical linear interpolation between two 3D orientations.
         */
        fun slerp(start: Quat3D, end: Quat3D, t: Float): Quat3D {
            val clamped = t.coerceIn(0f, 1f)
            var dot = start.w * end.w + start.x * end.x + start.y * end.y + start.z * end.z
            var ew = end.w
            var ex = end.x
            var ey = end.y
            var ez = end.z
            if (dot < 0f) {
                dot = -dot
                ew = -ew; ex = -ex; ey = -ey; ez = -ez
            }
            if (dot > 0.9995f) {
                return Quat3D(
                    w = start.w + clamped * (ew - start.w),
                    x = start.x + clamped * (ex - start.x),
                    y = start.y + clamped * (ey - start.y),
                    z = start.z + clamped * (ez - start.z)
                ).normalized()
            }
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val theta = theta0 * clamped
            val sinTheta0 = sin(theta0)
            val s0 = cos(theta) - dot * sin(theta) / sinTheta0
            val s1 = sin(theta) / sinTheta0
            return Quat3D(
                w = s0 * start.w + s1 * ew,
                x = s0 * start.x + s1 * ex,
                y = s0 * start.y + s1 * ey,
                z = s0 * start.z + s1 * ez
            ).normalized()
        }
    }
}
