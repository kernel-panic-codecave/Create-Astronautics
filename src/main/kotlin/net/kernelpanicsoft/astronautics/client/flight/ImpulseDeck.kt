package net.kernelpanicsoft.astronautics.client.flight

import net.minecraft.core.Direction
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.ImpulseEngineBlock
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/** What's shone by a drive ([Shine]) has in it, and what its solid parts are made of (src/main/models/flare/drive_obj.py's LOOKS). */
internal object DriveParts {
	private val WHITE = Vector3f(1f)
	private val LIT = CreateAstronautics.id("block/drive_glow")
	private val MADE = listOf(
		"casing" to CreateAstronautics.id("block/inconel_casing"),
		"metal" to CreateAstronautics.id("block/inconel_block"),
		"coil" to CreateAstronautics.id("block/aresite_coil"),
		"copper" to ResourceLocation.fromNamespaceAndPath("create", "block/copper/copper_roof_top"),
		"dark" to ResourceLocation.fromNamespaceAndPath("create", "block/dark_metal_block"),
	)

	/** [model]'s solid parts, put at [place]; its casing [styleable] or not, and joined to the next block's on [joins]' sides. */
	fun solid(model: String, place: Matrix4f? = null, styleable: Boolean = false, joins: Set<Direction> = emptySet()): List<SolidPart> =
		MADE.map { (part, texture) -> SolidPart(CreateAstronautics.id("$model/$part"), WHITE, styleable && part == "casing", place, texture, joins = joins) }.filter { it.mesh in FlightMeshes.meshes }

	/** [model]'s lit [part], as bright and of the colour [lit] has it by its effect's values. */
	fun lit(model: String, part: String, place: Matrix4f? = null, lit: (FlareEffect<*>) -> Vector3f): SolidPart =
		SolidPart(CreateAstronautics.id("$model/$part"), WHITE, place = place, texture = LIT, glow = true, lit = lit)
}

/** A light's colours from out to its brightest: [dark], [mid] at a half, [bright]. */
internal class Shine(private val dark: Vector3f, private val mid: Vector3f, private val bright: Vector3f) {
	/** Its colour at [level] (0..1). */
	fun at(level: Float): Vector3f {
		val l = level.coerceIn(0f, 1f) * 2f
		return if (l < 1f) Vector3f(dark).lerp(mid, l) else Vector3f(mid).lerp(bright, l - 1f)
	}

	companion object {
		/** Blue-white, as what's held in aresite's field shines. */
		val BLUE = Shine(Vector3f(0.05f, 0.11f, 0.2f), Vector3f(0.22f, 0.62f, 1f), Vector3f(0.86f, 0.97f, 1f))

		/** Red to orange: an impulse deck's back. */
		val RED = Shine(Vector3f(0.13f, 0.035f, 0.03f), Vector3f(0.95f, 0.24f, 0.06f), Vector3f(1f, 0.68f, 0.32f))

		/** Violet, as end stone's lift shines. */
		val VIOLET = Shine(Vector3f(0.09f, 0.04f, 0.14f), Vector3f(0.55f, 0.24f, 0.95f), Vector3f(0.92f, 0.76f, 1f))

		/** Amber, as a field of a ship's own pull does. */
		val AMBER = Shine(Vector3f(0.13f, 0.07f, 0.03f), Vector3f(1f, 0.52f, 0.12f), Vector3f(1f, 0.82f, 0.48f))

		/** A crest passing at [phase] (whole turns), 0..1. */
		fun crest(phase: Float): Float = cos(phase * 2f * PI.toFloat()).coerceAtLeast(0f).pow(4)
	}
}

/**
 * An impulse engine's look: a section of a deck, closed at an end or running on into the next one's
 * ([ImpulseEngineBlock.LEFT], [ImpulseEngineBlock.RIGHT]). Its back shines behind its slats as hard as it's run; the bead of fuel in the
 * windows on its long sides, if it has any, always a little, beating faster with it.
 */
internal object ImpulseDeck {
	private const val DECK = "impulse_deck"

	/** Half round, for its other end. */
	private val OVER = Matrix4f().translate(0.5f, 0.5f, 0.5f).rotateY(PI.toFloat()).translate(-0.5f, -0.5f, -0.5f)

	fun parts(state: BlockState): List<SolidPart> {
		fun end(joined: Boolean, place: Matrix4f?) = DriveParts.solid(if (joined) "${DECK}_join" else "${DECK}_end", place, styleable = true)
		val joins = setOfNotNull(Direction.WEST.takeIf { state.getValue(ImpulseEngineBlock.LEFT) }, Direction.EAST.takeIf { state.getValue(ImpulseEngineBlock.RIGHT) })
		return DriveParts.solid(DECK, styleable = true, joins = joins) + end(state.getValue(ImpulseEngineBlock.LEFT), null) + end(state.getValue(ImpulseEngineBlock.RIGHT), OVER) +
			DriveParts.lit(DECK, "grille") { e -> Shine.RED.at(e.getValue("throttle").coerceAtLeast(0f).pow(0.6f) * (0.94f + 0.06f * Shine.crest(e.getValue("beat")))) } +
			DriveParts.lit(DECK, "window") { e -> Shine.BLUE.at(e.getValue("fuel") * (0.42f + 0.38f * e.getValue("throttle") + 0.2f * Shine.crest(e.getValue("beat")))) }
	}
}
