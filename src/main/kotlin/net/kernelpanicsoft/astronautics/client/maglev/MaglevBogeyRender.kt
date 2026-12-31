package net.kernelpanicsoft.astronautics.client.maglev

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.content.trains.bogey.BogeyRenderer
import com.simibubi.create.content.trains.bogey.BogeyStyle
import com.simibubi.create.content.trains.bogey.BogeyVisual
import com.simibubi.create.content.trains.bogey.BogeyVisualizer
import dev.engine_room.flywheel.api.instance.Instance
import dev.engine_room.flywheel.lib.instance.InstanceTypes
import dev.engine_room.flywheel.lib.instance.TransformedInstance
import dev.engine_room.flywheel.api.material.CardinalLightingMode
import dev.engine_room.flywheel.lib.material.LightShaders
import dev.engine_room.flywheel.lib.material.SimpleMaterial
import dev.engine_room.flywheel.lib.model.ModelUtil
import dev.engine_room.flywheel.lib.model.baked.BakedModelBuilder
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import java.util.function.Consumer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The maglev bogey below its top (models/block/maglev_bogey_top): two inconel skids, blocks of aresite clamped in them by
 * copper bands, hovering in the guideway 2 px over its ladder; beams across to a pivot under the top; and at each end a
 * drawbar box, where Create's coupling between carriages takes hold. Coordinates as Create's bogeys': x across, z along,
 * from the bottom of the track's block, in pixels. Within 15 px of the middle: that's the track's room for it.
 */
object MaglevBogeyRender {
	/** The bogey's quads (once the textures are baked). */
	private val quads: List<BakedQuad> by lazy { ArrayList<BakedQuad>().apply(::build) }

	private fun build(out: MutableList<BakedQuad>) {
		for (side in listOf(-1.0, 1.0)) {
			// The skids: a shoe turned up at its ends, a rail, and what they hold.
			prism(out, Direction.Axis.X, side * 8.4, side * 14.6, PartSkin.INCONEL, 1.0, -17.0 to 5.4, -14.5 to 3.0, 14.5 to 3.0, 17.0 to 5.4, 17.0 to 6.4, -17.0 to 6.4)
			prism(out, Direction.Axis.X, side * 8.4, side * 14.6, PartSkin.INCONEL, 1.0, -17.0 to 10.6, 17.0 to 10.6, 16.0 to 12.6, -16.0 to 12.6)
			for (z in listOf(-10.6, 0.0, 10.6)) {
				box(out, side * 8.8, 6.4, z - 4.1, side * 14.2, 10.6, z + 4.1, PartSkin.ARESITE)
				for (band in listOf(z - 3.0, z + 1.6)) box(out, side * 8.35, 6.1, band, side * 14.8, 10.9, band + 1.4, PartSkin.COPPER)
			}
			for (z in listOf(-16.2, -5.95, 4.65, 14.9)) box(out, side * 9.6, 6.4, z, side * 13.4, 10.6, z + 1.3, PartSkin.DARK)
			for (z in listOf(-9.0, 9.0)) {
				prism(out, Direction.Axis.Z, z * 0.28 - 1, z * 0.28 + 1, PartSkin.STEEL, 0.0, side * 9.0 to 11.0, side * 9.0 to 12.6, side * 3.0 to 17.4, side * 3.0 to 15.6)
			}
			// The drawbar box, its pin on it.
			fun end(x: Double, y0: Double, z0: Double, y1: Double, z1: Double, skin: PartSkin, row: Double = 0.0) = box(out, -x, y0, side * z0, x, y1, side * z1, skin, row)
			end(4.5, 6.0, 12.4, 13.0, 21.7, PartSkin.DARK)
			for (z in listOf(12.8, 19.6)) end(5.0, 5.6, z, 13.4, z + 1.8, PartSkin.INCONEL, 1.0)
			end(1.8, 8.0, 21.7, 11.0, 22.2, PartSkin.STEEL)
			end(2.4, 13.0, 14.2, 13.8, 18.2, PartSkin.COPPER)
			end(1.8, 13.8, 14.8, 17.0, 17.6, PartSkin.STEEL)
		}
		for (z in listOf(-10.5, 10.5)) box(out, -8.6, 8.0, z - 2, 8.6, 11.0, z + 2, PartSkin.INCONEL, 1.0)
		box(out, -3.0, 8.4, -8.5, 3.0, 11.0, 8.5, PartSkin.DARK)
		// The pivot, up to the top.
		drum(out, 5.7, 11.0, 12.6, PartSkin.INCONEL)
		drum(out, 4.5, 12.6, 14.2, PartSkin.COPPER)
		drum(out, 3.7, 14.2, 19.4, PartSkin.DARK)
		drum(out, 5.7, 19.4, 21.0, PartSkin.STEEL)
	}

	private fun box(out: MutableList<BakedQuad>, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, skin: PartSkin, row: Double = 0.0) =
		prism(out, Direction.Axis.Z, z0, z1, skin, row, x0 to y0, x1 to y0, x1 to y1, x0 to y1)

	/** An eight-sided drum about the middle. */
	private fun drum(out: MutableList<BakedQuad>, radius: Double, y0: Double, y1: Double, skin: PartSkin) = prism(
		out, Direction.Axis.Y, y0, y1, skin, 0.0,
		*Array(8) { k -> (radius * cos((k + 0.5) * PI / 4)) to (radius * sin((k + 0.5) * PI / 4)) },
	)

	/**
	 * A convex [outline] (across [axis]: z and y for X, x and z for Y, x and y for Z), from [a] to [b] along it. The
	 * texture's from [row] at its low corner and its edges.
	 */
	private fun prism(out: MutableList<BakedQuad>, axis: Direction.Axis, a: Double, b: Double, skin: PartSkin, row: Double, vararg outline: Pair<Double, Double>) {
		fun at(p: Pair<Double, Double>, w: Double, u: Double, v: Double) = when (axis) {
			Direction.Axis.X -> PartQuads.Corner(w / 16, p.second / 16, p.first / 16, u, v)
			Direction.Axis.Y -> PartQuads.Corner(p.first / 16, w / 16, p.second / 16, u, v)
			Direction.Axis.Z -> PartQuads.Corner(p.first / 16, p.second / 16, w / 16, u, v)
		}
		fun way(p: Double, q: Double, w: Double) = when (axis) {
			Direction.Axis.X -> doubleArrayOf(w, q, p)
			Direction.Axis.Y -> doubleArrayOf(p, w, q)
			Direction.Axis.Z -> doubleArrayOf(p, q, w)
		}
		val low = outline.minOf { it.first }
		val bottom = outline.minOf { it.second }
		val middle = outline.sumOf { it.first } / outline.size to outline.sumOf { it.second } / outline.size
		for ((end, out1) in listOf(a to a - b, b to b - a)) {
			PartQuads.face(outline.map { at(it, end, it.first - low + row, it.second - bottom + row) }, way(0.0, 0.0, out1), skin, out)
		}
		for ((k, p) in outline.withIndex()) {
			val q = outline[(k + 1) % outline.size]
			val dx = q.first - p.first
			val dy = q.second - p.second
			val length = hypot(dx, dy)
			val outward = if (dy * (p.first - middle.first) - dx * (p.second - middle.second) < 0) -1.0 else 1.0
			val along = abs(b - a)
			PartQuads.face(
				listOf(at(p, a, 0.0, row), at(q, a, 0.0, row + length), at(q, b, along, row + length), at(p, b, along, row)),
				way(dy * outward, -dx * outward, 0.0), skin, out,
			)
		}
	}

	/** The style's renderers: straight into a buffer, or as a Flywheel instance. */
	@JvmStatic
	fun sizeRenderer(): BogeyStyle.SizeRenderer = BogeyStyle.SizeRenderer(
		{ _, _, _, pose, buffers, light, overlay, _ ->
			val buffer = buffers.getBuffer(RenderType.solid())
			for (quad in quads) buffer.putBulkData(pose.last(), quad, 1f, 1f, 1f, 1f, light, overlay)
		},
		{ context, _, _ ->
			// Lit flat by the light Create gives it (as its bogeys are): below a train, the contraption's own light
			// volume doesn't reach, and smooth lighting read it black there.
			val model = BakedModelBuilder(QuadsModel(quads)).materialFunc { renderType, shaded, ao ->
				SimpleMaterial.builderOf(ModelUtil.getMaterial(renderType, shaded, ao)).light(LightShaders.FLAT)
					.cardinalLightingMode(if (shaded) CardinalLightingMode.CHUNK else CardinalLightingMode.OFF).build()
			}.build()
			Visual(context.instancerProvider().instancer(InstanceTypes.TRANSFORMED, model).createInstance())
		},
	)

	private class Visual(private val instance: TransformedInstance) : BogeyVisual {
		override fun update(data: CompoundTag, wheelAngle: Float, pose: PoseStack) {
			instance.setTransform(pose).setChanged()
		}

		override fun hide() {
			instance.setZeroTransform().setChanged()
		}

		override fun updateLight(light: Int) {
			instance.light(light).setChanged()
		}

		override fun collectCrumblingInstances(consumer: Consumer<Instance?>) = consumer.accept(instance)

		override fun delete() = instance.delete()
	}
}
