package net.kernelpanicsoft.relativity.lens

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.minecraft.resources.ResourceLocation
import org.joml.Vector3d

/**
 * Black holes ([BlackHole]) as fields (lens_fields/hole.glsl): each bends light by its exact acceleration (Kerr, spin
 * and all), the nearest [MAX_HOLES].
 *
 * Its share: [2i] hole i: xyz its centre (view space), w its mass M (blocks); [2i + 1] xyz its spin a (blocks, along its
 * axis, game up: Kerr's +z), view space.
 */
object HoleField : LensFieldType {
	const val MAX_HOLES = 4

	override val slots = 2 * MAX_HOLES
	override val order = 10
	override val glsl: ResourceLocation = CreateRelativity.id("lens_fields/hole.glsl")

	override fun upload(frame: LensFrame, out: LensFieldWriter): Int {
		val holes = frame.sources.filterIsInstance<BlackHole>()
			.sortedBy { Vector3d(it.x, it.y, it.z).distance(frame.camera) }
			.take(MAX_HOLES)
		for (hole in holes) {
			out.put(frame.toView(Vector3d(hole.x, hole.y, hole.z)), hole.mass.toFloat())
			out.put(frame.toViewDirection(Vector3d(0.0, hole.spin * hole.mass, 0.0)), 0f)
		}
		return holes.size
	}
}
