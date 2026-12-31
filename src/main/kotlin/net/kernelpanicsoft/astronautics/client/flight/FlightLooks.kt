package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.DirectionalBlock
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI

/**
 * A solid part of a flight part's look: its [mesh] (FlightMeshes), its colour ([tint], over the metal texture), whether
 * the block its part's styled as (Copycat) takes its place ([styleable]: casings), and how it moves ([move]: turns
 * [transform], about its pivot, by its effect's values). A part of something fitted to a block is put where that is
 * ([place]: the frame its pivot's in, from the block's). It may have a [texture] of its own (a block atlas sprite, or a [tile] of one), and be lit
 * from within ([glow]: a lamp, a screen).
 */
class SolidPart(val mesh: ResourceLocation, val tint: Vector3f, val styleable: Boolean = false, val place: Matrix4f? = null, val texture: ResourceLocation? = null,
	val glow: Boolean = false, val tile: SheetTile? = null, val move: (FlareEffect<*>, Matrix4f) -> Unit = { _, _ -> }) {
	fun transform(effect: FlareEffect<*>?, into: Matrix4f): Matrix4f {
		if (effect != null) move(effect, into)
		return into
	}
}

/** One of the eight by eight tiles of a sheet of connected textures (Create's casings'): the [x]th across, the [y]th down. */
data class SheetTile(val x: Int, val y: Int)

/** What a mesh is drawn in: a block atlas [sprite], or a [tile] of it. */
data class Skin(val sprite: TextureAtlasSprite, val tile: SheetTile?) {
	fun u(u: Float): Float = sprite.getU(if (tile == null) u else (tile.x + u.coerceIn(INSET, 1f - INSET)) / 8f)
	fun v(v: Float): Float = sprite.getV(if (tile == null) v else (tile.y + v.coerceIn(INSET, 1f - INSET)) / 8f)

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
abstract class FlightLook<T : FlightPartBlockEntity> {
	abstract fun parts(entity: T): List<SolidPart>

	/** What [entity]'s parts are by, besides what it's styled as: they're made anew when it's another. */
	open fun key(entity: T): Any? = null

	/** A new effect host for [entity] (its values: FlightEffects keeps one each). */
	abstract fun effect(entity: T): FlareEffect<T>

	/** Turns [matrix] from the look's frame to [entity]'s block's (about the block's centre: translated there). */
	abstract fun orient(entity: T, matrix: Matrix4f)

	protected fun mesh(model: String, part: String): ResourceLocation = CreateAstronautics.id("$model/$part")

	companion object {
		val CASING_METAL = Vector3f(0.5f, 0.53f, 0.57f)
		val DARK_METAL = Vector3f(0.32f, 0.33f, 0.36f)
		val ROTOR_METAL = Vector3f(0.7f, 0.62f, 0.42f)
		private const val DEGREES = (PI / 180.0).toFloat()

		/** Rotates [m] by the effect's [x], [y], [z] values (degrees, by name; none: 0) as Flare's XYZ. */
		fun turn(effect: FlareEffect<*>, m: Matrix4f, x: String? = null, y: String? = null, z: String? = null) {
			m.rotateXYZ((x?.let(effect::getValue) ?: 0f) * DEGREES, (y?.let(effect::getValue) ?: 0f) * DEGREES, (z?.let(effect::getValue) ?: 0f) * DEGREES)
		}
	}
}

/** A thruster: its casing (styleable), its nozzle (a bell, a jet, a duct), a turbine's fan (spun). */
object ThrusterLook : FlightLook<ThrusterBlockEntity>() {
	override fun effect(entity: ThrusterBlockEntity) = ThrusterEffect(entity)

	override fun parts(entity: ThrusterBlockEntity): List<SolidPart> {
		val model = entity.kind.model ?: return emptyList()
		val colour = entity.kind.propulsion.look.casing.let { Vector3f(it) }
		val parts = mutableListOf(SolidPart(mesh(model, "casing"), colour, styleable = true), SolidPart(mesh(model, "nozzle"), colour))
		if (FlightMeshes.meshes.containsKey(mesh(model, "fan"))) parts += SolidPart(mesh(model, "fan"), colour) { e, m -> turn(e, m, y = "spin") }
		return parts
	}

	override fun orient(entity: ThrusterBlockEntity, matrix: Matrix4f) {
		matrix.rotate(entity.blockState.getValue(DirectionalBlock.FACING).rotation)
	}
}

/** A gyroscope: its base (styleable), its gimbal (swung about Y), its rotor (swung with it, spinning about Z). */
object GyroscopeLook : FlightLook<GyroscopeBlockEntity>() {
	override fun effect(entity: GyroscopeBlockEntity) = GyroscopeEffect(entity)

	private val parts = listOf(
		SolidPart(mesh("gyroscope", "casing"), CASING_METAL, styleable = true),
		SolidPart(mesh("gyroscope", "gimbal"), DARK_METAL) { e, m -> turn(e, m, y = "gimbal") },
		SolidPart(mesh("gyroscope", "rotor"), ROTOR_METAL) { e, m -> turn(e, m, y = "gimbal", z = "spin") },
	)

	override fun parts(entity: GyroscopeBlockEntity): List<SolidPart> = parts

	override fun orient(entity: GyroscopeBlockEntity, matrix: Matrix4f) {}
}
