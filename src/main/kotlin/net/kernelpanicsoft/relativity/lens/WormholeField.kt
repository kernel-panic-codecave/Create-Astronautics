package net.kernelpanicsoft.relativity.lens

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.minecraft.resources.ResourceLocation

/**
 * Wormhole mouths ([FieldSource.WormholeMouth]) as fields (lens_fields/wormhole.glsl): each mouth's Morris–Thorne metric,
 * and its throat a portal: light that reaches it goes on from its twin. The [MAX_MOUTHS] nearest the camera (each with
 * its twin, wherever that is).
 *
 * Its share: [2i] mouth i: xyz its centre (view space), w its throat (blocks); [2i + 1] xyz its twin's centre (view space),
 * w its redshift (blocks).
 */
object WormholeField : LensFieldType {
	const val MAX_MOUTHS = 4

	override val slots = 2 * MAX_MOUTHS
	override val order = 12
	override val glsl: ResourceLocation = CreateRelativity.id("lens_fields/wormhole.glsl")

	override fun upload(frame: LensFrame, out: LensFieldWriter): Int {
		val mouths = frame.sources.filterIsInstance<FieldSource.WormholeMouth>()
			.sortedBy { it.center.distance(frame.camera) }
			.take(MAX_MOUTHS)
		for (mouth in mouths) {
			out.put(frame.toView(mouth.center), mouth.throat.toFloat())
			out.put(frame.toView(mouth.twin), mouth.redshift.toFloat())
		}
		return mouths.size
	}
}
