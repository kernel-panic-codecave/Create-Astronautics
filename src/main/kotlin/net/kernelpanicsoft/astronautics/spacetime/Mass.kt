package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.field.WeakMass
import org.joml.Vector3dc
import kotlin.math.abs
import kotlin.math.max

/**
 * A weak-field mass of [mass] (geometric, blocks: `M = G m / c²`) at [center], either sign: negative pushes matter and
 * light away. [softening] keeps it finite inside the body (blocks).
 */
data class Mass(val center: Vector3dc, val mass: Double, val softening: Double = 1.0) {
	fun source() = MassKind.of(this)
}

/** Weak masses ([Mass]). */
object MassKind : SourceKind<Mass> {
	override val name = "mass"
	override fun instances(data: Mass, frame: SourceFrame) = listOf(SourceInstance(WeakMass, frame.place(data.center), doubleArrayOf(data.mass, data.softening)))
	override fun strengthAt(data: Mass, position: Vector3dc) = abs(data.mass) / (data.center.distanceSquared(position) + data.softening * data.softening)
	override fun centre(data: Mass) = data.center
	override fun contains(data: Mass, position: Vector3dc) = position.distance(data.center) < maxOf(data.softening, 0.75)
	override fun region(data: Mass) = box(data.center, max(6.0 * data.softening, 6.0))
	override fun outline(data: Mass) = listOf(SourceOutline.Sphere(data.center, maxOf(data.softening, 0.25), 0xffa040, cross = true))
}
