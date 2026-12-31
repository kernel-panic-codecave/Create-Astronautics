package net.kernelpanicsoft.astronautics.client.flight

import com.mojang.blaze3d.vertex.PoseStack
import dev.engine_room.flywheel.api.visualization.VisualizationManager
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.render.dynamic_shade.SableDynamicDirectionalShading
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.pack.PackSun
import net.kernelpanicsoft.astronautics.client.space.SpaceLight
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.floor

/**
 * Flight parts' solid parts drawn as the block entity renders, when Flywheel isn't drawing them (FlightPartVisual):
 * as blocks are, in the solid block layer, shaded by the way each face faces on its block (vanilla's: top 1,
 * north/south 0.8, east/west 0.6, bottom 0.5; baked in, as for blocks; on a ship, by the way it faces in the world if
 * Sable's dynamic shading is on, else on its ship, as Sable's blocks are) and lit
 * from the block it faces into (in space, by the star as each face is turned to it: SpaceLight), in the metal texture tinted (or a casing in the block it's styled as: Copycat).
 */
object SolidParts {
	private val METAL = CreateAstronautics.id("block/flight_metal")

	/**
	 * Whether [entity]'s solid parts are drawn here, by its renderer: when Flywheel isn't on, or on a ship Sable shades
	 * dynamically (Flywheel would shade them on their ship, Sable its blocks as they face in the world).
	 */
	fun drawnByRenderer(entity: BlockEntity): Boolean =
		!VisualizationManager.supportsVisualization(entity.level) || ship(entity) != null

	/** The ship [entity]'s on, if Sable shades its blocks dynamically (by the way they face in the world). */
	private fun ship(entity: BlockEntity): ClientSubLevel? =
		(Sable.HELPER.getContaining(entity) as? ClientSubLevel)?.takeIf { SableDynamicDirectionalShading.isEnabled() }

	/** [part]'s texture on [entity], as [look] has it: the block it's styled as, if it takes it, or the metal. */
	fun <T : BlockEntity> skin(entity: T, look: FlightLook<T>, part: SolidPart): Skin {
		val minecraft = Minecraft.getInstance()
		val material = styled(entity).takeIf { part.styleable }
		val mesh = FlightMeshes.meshes[part.mesh]
		if (material == null && mesh != null && part.texture == JoinedCasing.PLAIN) return Skin(minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(JoinedCasing.JOINED), null, mesh.joined(part.joins))
		if (material != null) return JoinedStyle.skin(entity, look, part) ?: Skin(minecraft.blockRenderer.blockModelShaper.getParticleIcon(material), null)
		return Skin(minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(part.texture ?: METAL), part.tile)
	}

	/** The block [entity]'s styled as, if it's something that may be, and is. */
	fun styled(entity: BlockEntity): BlockState? = (entity as? FlightPartBlockEntity)?.material

	/** [part]'s colour on [entity] (white when styled: the block's own), by [effect]'s values if it's lit by them. */
	fun tint(entity: BlockEntity, part: SolidPart, effect: FlareEffect<*>?): Vector3f =
		if (effect != null && part.lit != null) part.lit.invoke(effect) else if (part.styleable && styled(entity) != null) WHITE else part.tint

	/** Where [part] is in its block's frame: turned to the block, at its pivot, moved by [effect]. */
	fun <T : BlockEntity> placement(entity: T, look: FlightLook<T>, part: SolidPart, mesh: SolidMesh, effect: FlareEffect<*>?): Matrix4f {
		val m = Matrix4f().translate(0.5f, 0.5f, 0.5f)
		look.orient(entity, m)
		m.translate(-0.5f, -0.5f, -0.5f)
		part.place?.let(m::mul)
		m.translate(mesh.pivot)
		return part.transform(effect, m)
	}

	fun <T : BlockEntity> draw(entity: T, look: FlightLook<T>, effect: FlareEffect<*>, poseStack: PoseStack, buffers: MultiBufferSource) {
		val level = entity.level ?: return
		val buffer = buffers.getBuffer(RenderType.solid())
		val pose = poseStack.last()
		val lights = HashMap<Long, Int>()
		// (On a ship with Sable's dynamic shading, its blocks are shaded by the way they face in the world, not on their
		// ship: as theirs, then. Its shader does it for chunks only, so here it's baked.)
		val turn = ship(entity)?.renderPose()?.orientation()?.let { Quaternionf(it.x().toFloat(), it.y().toFloat(), it.z().toFloat(), it.w().toFloat()) }
		val world = Vector3f()
		// (In space: where their star is, if it's ours to light them by.)
		val star = SpaceLight.star()?.let { PackSun.way() }
		val n = Vector3f()
		val centre = Vector3f()
		val p = Vector3f()
		for (part in look.parts(entity)) {
			val mesh = FlightMeshes.meshes[part.mesh] ?: continue
			val local = placement(entity, look, part, mesh, effect)
			val toView = Matrix4f(pose.pose()).mul(local)
			val normals = Matrix3f(pose.normal()).mul(Matrix3f(local))
			val skin = skin(entity, look, part)
			val tint = tint(entity, part, effect)
			for ((face, quad) in mesh.quads.withIndex()) {
				local.transformDirection(n.set(quad.normal)).normalize()
				val facing = turn?.transform(world.set(n)) ?: world.set(n)
				var shade = shade(facing)
				// (Lit from the block it faces into: as a block's face is.)
				centre.set(0f)
				for (c in quad.corners) centre.add(local.transformPosition(p.set(c)))
				centre.div(quad.corners.size.toFloat()).add(n.x * 0.5f, n.y * 0.5f, n.z * 0.5f)
				val at = entity.blockPos.offset(floor(centre.x).toInt(), floor(centre.y).toInt(), floor(centre.z).toInt())
				var light = lights.getOrPut(at.asLong()) { LevelRenderer.getLightColor(level, at) }
				if (part.glow) { shade = 1f; light = LightTexture.FULL_BRIGHT } else if (star != null) {
					// (A vertex has one place in the lightmap: the star's light or the lamps', whichever's more.)
					val lamps = LightTexture.block(light)
					val sunny = SpaceLight.facing(facing, star)
					if (sunny * 15f >= lamps) { shade = sunny; light = SpaceLight.packed(0, SpaceLight.SUN) } else light = SpaceLight.packed(lamps, SpaceLight.SHADE)
				}
				val view = normals.transform(Vector3f(quad.normal)).normalize()
				for ((i, c) in quad.corners.withIndex()) {
					buffer.addVertex(toView, c.x, c.y, c.z)
						.setColor(tint.x * shade, tint.y * shade, tint.z * shade, 1f)
						.setUv(skin.u(mesh, face, i), skin.v(mesh, face, i))
						.setLight(light)
						.setNormal(view.x, view.y, view.z)
				}
			}
		}
	}

	/** Vanilla's shade for a face facing [n] (its block's frame): top 1, north/south 0.8, east/west 0.6, bottom 0.5. */
	fun shade(n: Vector3f): Float = n.x * n.x * 0.6f + n.z * n.z * 0.8f + n.y * n.y * (if (n.y > 0f) 1f else 0.5f)

	private val WHITE = Vector3f(1f)
}
