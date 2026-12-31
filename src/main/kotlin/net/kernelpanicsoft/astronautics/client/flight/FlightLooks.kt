package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ImpulseEngineBlock
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI

/**
 * A solid part of a flight part's look: its [mesh] (FlightMeshes), its colour ([tint], over the metal texture), whether
 * the block its part's styled as (Copycat) takes its place ([styleable]: casings), and how it moves ([move]: turns
 * [transform], about its pivot, by its effect's values). A part of something fitted to a block is put where that is
 * ([place]: the frame its pivot's in, from the block's). It may have a [texture] of its own (a block atlas sprite, or a [tile] of one), and be lit
 * from within ([glow]: a lamp, a screen), its light changing by its effect's values ([lit]: its colour now, in [tint]'s place). Inconel casing's joined over it (JoinedCasing), and with
 * the next block's on the sides (its mesh's) it [joins].
 */
class SolidPart(val mesh: ResourceLocation, val tint: Vector3f, val styleable: Boolean = false, val place: Matrix4f? = null, val texture: ResourceLocation? = null,
	val glow: Boolean = false, val tile: SheetTile? = null, val lit: ((FlareEffect<*>) -> Vector3f)? = null, val joins: Set<Direction> = emptySet(), val move: ((FlareEffect<*>, Matrix4f) -> Unit)? = null) {
	fun transform(effect: FlareEffect<*>?, into: Matrix4f): Matrix4f {
		if (effect != null) move?.invoke(effect, into)
		return into
	}
}

/** One of the eight by eight tiles of a sheet of connected textures (Create's casings'): the [x]th across, the [y]th down. */
data class SheetTile(val x: Int, val y: Int)

/** What a mesh is drawn in: a block atlas [sprite], or a [tile] of it; or, a sheet of joined textures, the tile that goes with each face, running on past its block on [joins]' sides. */
data class Skin(val sprite: TextureAtlasSprite, val tile: SheetTile?, val joins: Set<Direction>? = null) {
	/** Where in the atlas corner [corner] of [mesh]'s [n]th face is. */
	fun u(mesh: SolidMesh, n: Int, corner: Int): Float = mesh.quads[n].uvs[corner * 2].let { u -> tile(mesh, n)?.let { sprite.getU((it.x + u.coerceIn(INSET, 1f - INSET)) / 8f) } ?: sprite.getU(u) }
	fun v(mesh: SolidMesh, n: Int, corner: Int): Float = mesh.quads[n].uvs[corner * 2 + 1].let { v -> tile(mesh, n)?.let { sprite.getV((it.y + v.coerceIn(INSET, 1f - INSET)) / 8f) } ?: sprite.getV(v) }

	private fun tile(mesh: SolidMesh, n: Int): SheetTile? = joins?.let { mesh.joined(it)[n] } ?: tile

	private companion object {
		/** How far in from a tile's edge it's kept: never its neighbour's. */
		const val INSET = 0.01f
	}
}

/**
 * How a kind of flight part looks, solid: its [parts] (for its block entity: its kind, its model), each where its pivot
 * is, all turned to its block's facing ([orient], about its block's centre). Drawn by FlightPartVisual (Flywheel) or
 * SolidParts (without); its effects are Flare's (FlareBlockRenderer).
 */
abstract class FlightLook<T : BlockEntity> {
	abstract fun parts(entity: T): List<SolidPart>

	/** What [entity]'s parts are by, besides what it's styled as: they're made anew when it's another. */
	open fun key(entity: T): Any? = null

	/** How far [entity]'s drawn from its block (blocks): what it's lit from. */
	open fun reach(entity: T): Int = 2

	/** Where it's lit from, for one drawn farther from its block than that's any good for: the places its parts are; null for [reach]. */
	open fun lit(entity: T): Collection<BlockPos>? = null

	/** Whether all it has that moves is moved by its parts' own values, or lit by them: the rest are put in their places once. */
	open val still: Boolean = false

	/** A new effect host for [entity] (its values: FlightEffects keeps one each). */
	abstract fun effect(entity: T): FlareEffect<T>

	/** Turns [matrix] from the look's frame to [entity]'s block's (about the block's centre: translated there). */
	abstract fun orient(entity: T, matrix: Matrix4f)

	protected fun mesh(model: String, part: String): ResourceLocation = CreateAstronautics.id("$model/$part")

	companion object {
		val DARK_METAL = Vector3f(0.32f, 0.33f, 0.36f)
		private const val DEGREES = (PI / 180.0).toFloat()

		/** Rotates [m] by the effect's [x], [y], [z] values (degrees, by name; none: 0) as Flare's XYZ. */
		fun turn(effect: FlareEffect<*>, m: Matrix4f, x: String? = null, y: String? = null, z: String? = null) {
			m.rotateXYZ((x?.let(effect::getValue) ?: 0f) * DEGREES, (y?.let(effect::getValue) ?: 0f) * DEGREES, (z?.let(effect::getValue) ?: 0f) * DEGREES)
		}
	}
}

/**
 * A thruster: machinery in the open on a plate of casing, its nozzle standing clear, a turbine's fan (spun); styled as a
 * block (Copycat), closed: in a casing of that block, only its nozzle out. An RCS block, a hub of casing with its four
 * nozzles round it, either way. Its meshes, a part a texture (and its items, the same), are
 * src/main/models/flare/thruster_obj.py's, their textures and colours as there.
 */
object ThrusterLook : FlightLook<ThrusterBlockEntity>() {
	override fun effect(entity: ThrusterBlockEntity) = ThrusterEffect(entity)

	private val WHITE = Vector3f(1f)
	private val INCONEL = CreateAstronautics.id("block/inconel_block")
	private val CASING = CreateAstronautics.id("block/inconel_casing")
	private val COPPER = create("copper/copper_roof_top")
	private val DARK = create("dark_metal_block")

	/** The parts, those it has, of [open], a thruster's model: open, or closed in [material]. */
	fun parts(open: String, material: BlockState?): List<SolidPart> {
		val closed = "${open}_closed"
		val model = if (material != null && FlightMeshes.meshes.containsKey(mesh(closed, "casing"))) closed else open
		// (A large one's casing, if it's inconel's, is framed round the whole of it; another block's is that block's face
		// on each block of it.)
		val inconel = material == null || BuiltInRegistries.BLOCK.getKey(material.block) == CreateAstronautics.id("inconel_casing")
		val panel = inconel && FlightMeshes.meshes.containsKey(mesh(model, "panel"))
		return listOf(
			if (panel) SolidPart(mesh(model, "panel"), WHITE, texture = CASING) else SolidPart(mesh(model, "casing"), WHITE, styleable = true, texture = CASING),
			SolidPart(mesh(model, "metal"), WHITE, texture = INCONEL),
			// (A bell or jet pipe, all of it tilting on its gimbal.)
			SolidPart(mesh(model, "nozzle"), Vector3f(0.9f), texture = INCONEL, move = ::gimbal),
			SolidPart(mesh(model, "nozzle_metal"), WHITE, texture = INCONEL, move = ::gimbal),
			SolidPart(mesh(model, "nozzle_copper"), WHITE, texture = COPPER, move = ::gimbal),
			SolidPart(mesh(model, "nozzle_dark"), WHITE, texture = DARK, move = ::gimbal),
			SolidPart(mesh(model, "fan"), WHITE, texture = INCONEL) { e, m -> turn(e, m, y = "spin") },
			SolidPart(mesh(model, "copper"), WHITE, texture = COPPER),
			SolidPart(mesh(model, "vessel"), WHITE, texture = create("fluid_tank")),
			SolidPart(mesh(model, "frame"), WHITE, texture = create("industrial_iron_block")),
			SolidPart(mesh(model, "dark"), WHITE, texture = DARK),
			SolidPart(mesh(model, "plasma"), Vector3f(0.45f, 0.28f, 0.6f), texture = ResourceLocation.withDefaultNamespace("block/smooth_stone")),
		).filter { FlightMeshes.meshes.containsKey(it.mesh) }
	}

	private fun gimbal(effect: FlareEffect<*>, m: Matrix4f) = turn(effect, m, x = "gimbal_pitch", z = "gimbal_yaw")

	private fun create(texture: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath("create", "block/$texture")

	override fun parts(entity: ThrusterBlockEntity): List<SolidPart> =
		if (entity.blockState.block is ImpulseEngineBlock) ImpulseDeck.parts(entity.blockState) else parts(entity.kind.model, entity.material)

	override fun key(entity: ThrusterBlockEntity): Any? = entity.blockState

	override fun orient(entity: ThrusterBlockEntity, matrix: Matrix4f) {
		matrix.rotate(entity.blockState.getValue(DirectionalBlock.FACING).rotation)
		if (entity.blockState.block is ImpulseEngineBlock && entity.blockState.getValue(ImpulseEngineBlock.TURNED)) matrix.rotateY(PI.toFloat() / 2f)
	}
}

/**
 * A gyroscope (a reaction wheel): its casing (styleable), a window in each face, and in them a pair of flywheels on a
 * shaft for each axis it turns its ship about, each spun by the turn it's giving about it. In inconel, on Create's dark
 * metal; its meshes (and its item, the same) are src/main/models/flare/reaction_wheel_obj.py's.
 */
object GyroscopeLook : FlightLook<GyroscopeBlockEntity>() {
	override fun effect(entity: GyroscopeBlockEntity) = GyroscopeEffect(entity)

	private val WHITE = Vector3f(1f)
	private val DARK = ResourceLocation.fromNamespaceAndPath("create", "block/dark_metal_block")

	private val parts = listOf(
		SolidPart(mesh("reaction_wheel", "casing"), WHITE, styleable = true, texture = CreateAstronautics.id("block/inconel_casing")),
		SolidPart(mesh("reaction_wheel", "core"), Vector3f(0.62f, 0.62f, 0.68f), texture = DARK),
	) + Direction.Axis.entries.flatMap { axis ->
		listOf(
			SolidPart(mesh("reaction_wheel", "rim"), WHITE, texture = CreateAstronautics.id("block/inconel_block")) { e, m -> wheel(e, m, axis) },
			SolidPart(mesh("reaction_wheel", "weights"), WHITE, texture = DARK) { e, m -> wheel(e, m, axis) },
			SolidPart(mesh("reaction_wheel", "spokes"), Vector3f(0.7f, 0.74f, 0.78f)) { e, m -> wheel(e, m, axis) },
		)
	}

	/** Turns [m] from the wheels' own frame (their shaft on Y) to [axis], spun about it. */
	private fun wheel(effect: FlareEffect<*>, m: Matrix4f, axis: Direction.Axis) {
		when (axis) {
			Direction.Axis.X -> m.rotateZ(-PI.toFloat() / 2f)
			Direction.Axis.Y -> {}
			Direction.Axis.Z -> m.rotateX(PI.toFloat() / 2f)
		}
		turn(effect, m, y = GyroscopeEffect.spin(axis))
	}

	override fun parts(entity: GyroscopeBlockEntity): List<SolidPart> = parts

	/** The meshes it's drawn with. */
	fun meshes(): Set<ResourceLocation> = parts.mapTo(HashSet()) { it.mesh }

	override fun orient(entity: GyroscopeBlockEntity, matrix: Matrix4f) {}
}
