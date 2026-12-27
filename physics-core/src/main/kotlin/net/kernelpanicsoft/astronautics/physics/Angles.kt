package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI

/** [radians] in degrees (kotlin.math has neither of these). */
fun toDegrees(radians: Double): Double = radians * (180.0 / PI)

/** [degrees] in radians. */
fun toRadians(degrees: Double): Double = degrees * (PI / 180.0)
