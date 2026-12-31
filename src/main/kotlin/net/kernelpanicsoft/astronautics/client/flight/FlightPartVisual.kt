package net.kernelpanicsoft.astronautics.client.flight

import dev.engine_room.flywheel.api.instance.Instance
import dev.engine_room.flywheel.api.material.CardinalLightingMode
import dev.engine_room.flywheel.api.model.Model
import dev.engine_room.flywheel.api.vertex.VertexList
import dev.engine_room.flywheel.api.visual.BlockEntityVisual
import dev.engine_room.flywheel.api.visual.DynamicVisual
import dev.engine_room.flywheel.api.visual.SectionTrackedVisual
import dev.engine_room.flywheel.api.visual.ShaderLightVisual
import dev.engine_room.flywheel.api.visualization.VisualizationContext
import dev.engine_room.flywheel.lib.instance.InstanceTypes
import dev.engine_room.flywheel.lib.instance.TransformedInstance
import dev.engine_room.flywheel.lib.material.LightShaders
import dev.engine_room.flywheel.lib.material.Materials
import dev.engine_room.flywheel.lib.material.SimpleMaterial
import dev.engine_room.flywheel.lib.model.SimpleQuadMesh
import dev.engine_room.flywheel.lib.model.SingleMeshModel
import dev.engine_room.flywheel.lib.visual.AbstractVisual
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix4f
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer

/**
 * A flight part's solid parts on Flywheel (its [look]): an instance each, of its mesh in its texture (FlightMeshes,
 * SolidParts' texture and tint), lit by the world's light where each fragment is (smooth: shader light from the
 * sections round it) and shaded as blocks are; moved each frame by its effect's values (FlightEffects, shared with its
 * renderer, which draws its Flare effects). Rebuilt when it's styled otherwise (Copycat).
 */
class FlightPartVisual<T : FlightPartBlockEntity>(context: VisualizationContext, private val entity: T, partialTick: Float, private val look: FlightLook<T>) :
	AbstractVisual(context, entity.level!!, partialTick), BlockEntityVisual<T>, ShaderLightVisual, SimpleDynamicVisual {
	private val visualPos = entity.blockPos.subtract(context.renderOrigin())
	private var instances: List<Pair<SolidPart, TransformedInstance>> = emptyList()
	private var builtFor: BlockState? = null
	private var builtBy: Any? = null
	private var built = false

	init {
		build()
	}

	private fun build() {
		instances.forEach { it.second.delete() }
		builtFor = entity.material
		builtBy = look.key(entity)
		built = true
		val light = LevelRenderer.getLightColor(level, entity.blockPos)
		// (None where its renderer draws them: SolidParts.)
		val parts = if (SolidParts.drawnByRenderer(entity)) emptyList() else look.parts(entity)
		instances = parts.mapNotNull { part ->
			val mesh = FlightMeshes.meshes[part.mesh] ?: return@mapNotNull null
			val instance = instancerProvider().instancer(InstanceTypes.TRANSFORMED, model(part.mesh, mesh, SolidParts.sprite(entity, part), part.glow)).createInstance()
			val tint = SolidParts.tint(entity, part)
			instance.color((tint.x * 255).toInt(), (tint.y * 255).toInt(), (tint.z * 255).toInt())
			instance.light(if (part.glow) LightTexture.FULL_BRIGHT else light)
			part to instance
		}
	}

	override fun beginFrame(context: DynamicVisual.Context) {
		if (!built || entity.material != builtFor || look.key(entity) != builtBy) build()
		val effect = FlightEffects.of(entity, look)
		effect.step(1f, context.partialTick())
		for ((part, instance) in instances) {
			val mesh = FlightMeshes.meshes[part.mesh] ?: continue
			instance.setTransform(Matrix4f().translate(visualPos.x.toFloat(), visualPos.y.toFloat(), visualPos.z.toFloat())
				.mul(SolidParts.placement(entity, look, part, mesh, effect)))
			instance.setChanged()
		}
	}

	// (Lit from the sections round it: its footprint reaches a block or more past its own.)
	override fun setSectionCollector(collector: SectionTrackedVisual.SectionCollector) {
		val sections = LongOpenHashSet()
		val pos = entity.blockPos
		for (dx in -2..2) for (dy in -2..2) for (dz in -2..2) sections.add(SectionPos.asLong(pos.offset(dx, dy, dz)))
		collector.sections(sections)
	}

	override fun update(partialTick: Float) {}

	override fun collectCrumblingInstances(consumer: Consumer<Instance?>) {
		instances.forEach { consumer.accept(it.second) }
	}

	override fun _delete() {
		instances.forEach { it.second.delete() }
		instances = emptyList()
	}

	companion object {
		/** Solid as blocks are, lit per fragment from the world's light. */
		private val MATERIAL = SimpleMaterial.builderOf(Materials.SOLID_BLOCK).light(LightShaders.SMOOTH).build()

		/** The same, lit from within: as bright whichever way it faces, and in the dark. */
		private val GLOWING = SimpleMaterial.builderOf(Materials.SOLID_BLOCK).cardinalLightingMode(CardinalLightingMode.OFF).build()

		/** Each mesh in each texture, as a model (made once; let go when resources reload: FlightMeshes). */
		private val models = ConcurrentHashMap<Triple<ResourceLocation, ResourceLocation, Boolean>, Model>()

		private fun model(id: ResourceLocation, mesh: SolidMesh, sprite: TextureAtlasSprite, glow: Boolean): Model =
			models.computeIfAbsent(Triple(id, sprite.contents().name(), glow)) { SingleMeshModel(SimpleQuadMesh(Vertices(mesh, sprite), id.toString()), if (glow) GLOWING else MATERIAL) }

		fun forget() {
			models.clear()
		}
	}

	/** A mesh's corners as Flywheel reads them: in its part's frame, uv into [sprite], white, its faces' normals. */
	private class Vertices(private val mesh: SolidMesh, private val sprite: TextureAtlasSprite) : VertexList {
		private fun quad(i: Int) = mesh.quads[i / 4]

		override fun x(index: Int) = quad(index).corners[index % 4].x
		override fun y(index: Int) = quad(index).corners[index % 4].y
		override fun z(index: Int) = quad(index).corners[index % 4].z
		override fun r(index: Int) = 1f
		override fun g(index: Int) = 1f
		override fun b(index: Int) = 1f
		override fun a(index: Int) = 1f
		override fun u(index: Int) = sprite.getU(quad(index).uvs[(index % 4) * 2])
		override fun v(index: Int) = sprite.getV(quad(index).uvs[(index % 4) * 2 + 1])
		override fun overlay(index: Int) = OverlayTexture.NO_OVERLAY
		override fun light(index: Int) = 0
		override fun normalX(index: Int) = quad(index).normal.x
		override fun normalY(index: Int) = quad(index).normal.y
		override fun normalZ(index: Int) = quad(index).normal.z
		override fun vertexCount() = mesh.quads.size * 4
	}
}
