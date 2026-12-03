package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import org.joml.Vector3dc
import kotlin.math.abs
import kotlin.math.max
import net.kernelpanicsoft.astronautics.physics.field.WormholeMouth as WormholeMouthField

/**
 * One mouth of a Morris–Thorne wormhole at [center]: its throat a sphere of [throat] blocks, its redshift [redshift]
 * (blocks: it pulls like a mass of that much and slows clocks near it). Whatever reaches the throat heading in comes out
 * of its [twin] mouth (Wormholes), at the same place round it, heading out; the twin in [twinLevel] (null: this level).
 */
data class WormholeMouth(
	val center: Vector3dc, val throat: Double, val redshift: Double, val twin: Vector3dc,
	val twinLevel: ResourceKey<Level>? = null,
) {
	fun source() = WormholeMouthKind.of(this)
}

/** Wormhole mouths ([WormholeMouth]). */
object WormholeMouthKind : SourceKind<WormholeMouth> {
	override val name = "wormhole mouth"
	override fun instances(data: WormholeMouth, frame: SourceFrame) = listOf(SourceInstance(WormholeMouthField, frame.place(data.center), doubleArrayOf(data.throat, data.redshift)))

	// (Its pull, as a mass's: the redshift's; and its shape's bend of light and paths, about the throat's area / r².)
	override fun strengthAt(data: WormholeMouth, position: Vector3dc): Double {
		val r2 = maxOf(data.center.distanceSquared(position), data.throat * data.throat)
		return (abs(data.redshift) + data.throat) / r2
	}

	// (Its field never evaluated at or inside the throat: what reaches it has gone through.)
	override fun excludes(data: WormholeMouth, position: Vector3dc) = data.center.distance(position) <= data.throat
	override fun centre(data: WormholeMouth) = data.center
	override fun contains(data: WormholeMouth, position: Vector3dc) = position.distance(data.center) < 1.05 * data.throat
	override fun region(data: WormholeMouth) = box(data.center, max(6.0 * data.throat, 6.0))
	override fun outline(data: WormholeMouth) = listOf(SourceOutline.Sphere(data.center, data.throat, 0x40ffb0))
}
