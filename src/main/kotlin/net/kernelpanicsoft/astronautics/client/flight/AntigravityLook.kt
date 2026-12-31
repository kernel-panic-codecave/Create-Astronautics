package net.kernelpanicsoft.astronautics.client.flight

import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDrive
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDriveBlockEntity
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * An antigravity drive's look, one block or whole: a wheel of end stone turned with its shaft between two octagons of casing. The light round its rim comes up
 * as it's spun, and shines as it's carrying its ship, running round. Its meshes are src/main/models/flare/antigrav_obj.py's: along Y, up from its shaft's end.
 */
object AntigravityLook : FlightLook<AntigravityDriveBlockEntity>() {
	override fun effect(entity: AntigravityDriveBlockEntity) = AntigravityEffect(entity)

	private val WHITE = Vector3f(1f)
	private val TURNED = listOf(
		"stone" to ResourceLocation.withDefaultNamespace("block/end_stone"),
		"shaft" to ResourceLocation.fromNamespaceAndPath("create", "block/axis"),
		"shaft_end" to ResourceLocation.fromNamespaceAndPath("create", "block/axis_top"),
	)

	private val turn: (FlareEffect<*>, Matrix4f) -> Unit = { effect, matrix -> matrix.rotateY(effect.getValue("turn")) }
	private val shine: (FlareEffect<*>) -> Vector3f = { e -> Shine.VIOLET.at(0.06f + 0.34f * e.getValue("spun") + 0.6f * e.getValue("effort")) }

	private fun parts(model: String): List<SolidPart> {
		val out = ArrayList<SolidPart>()
		out += DriveParts.solid("${model}_frame")
		out += DriveParts.lit("${model}_frame", "glow", lit = shine)
		for (part in DriveParts.solid("${model}_wheel")) out += SolidPart(part.mesh, part.tint, texture = part.texture, move = turn)
		for ((part, texture) in TURNED) out += SolidPart(CreateAstronautics.id("${model}_wheel/$part"), WHITE, texture = texture, move = turn)
		val band = DriveParts.lit("${model}_wheel", "glow", lit = shine)
		out += SolidPart(band.mesh, band.tint, texture = band.texture, glow = true, lit = shine, move = turn)
		return out.filter { it.mesh in FlightMeshes.meshes }
	}

	override fun parts(entity: AntigravityDriveBlockEntity): List<SolidPart> = parts(if (entity.compact) "antigrav_compact" else "antigrav")

	override fun key(entity: AntigravityDriveBlockEntity): Any? = entity.blockState

	override fun orient(entity: AntigravityDriveBlockEntity, matrix: Matrix4f) {
		(entity.blockState.block as? AntigravityDrive)?.let { matrix.rotate(it.up(entity.blockState).rotation) }
	}
}

/**
 * An antigravity drive's values: `turn` (how far round its wheel is, radians: with the shafts it's on), `spun` (0..1: how fast that's turned) and `effort`
 * (0..1: how much of what it can it's carrying).
 */
class AntigravityEffect(entity: AntigravityDriveBlockEntity) : FlareEffect<AntigravityDriveBlockEntity>(entity) {
	private var turn = 0f
	private var spun = 0f
	private var effort = 0f

	override fun advance(dt: Float, partialTick: Float) {
		val up = (entity.blockState.block as? AntigravityDrive)?.up(entity.blockState) ?: Direction.UP
		// (Create's angle's about the axis's positive way; the model's up may be its other.)
		turn = KineticBlockEntityRenderer.getAngleForBe(entity, entity.blockPos, up.axis) * up.axisDirection.step
		val eases = 1f - exp(-dt / EASES)
		spun += (min(1f, abs(entity.speed) / FAST) - spun) * eases
		effort += (entity.effort - effort) * eases
	}

	override fun value(name: String): Float = when (name) {
		"turn" -> turn % (2f * PI.toFloat())
		"spun" -> spun
		"effort" -> effort
		else -> 0f
	}

	private companion object {
		const val EASES = 0.6f

		/** Turned this fast (turns a minute) it's lit as well as it is by that alone. */
		const val FAST = 128f
	}
}

/** An antigravity drive drawn: its look ([AntigravityLook]); it has no other effects. */
class AntigravityRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<AntigravityDriveBlockEntity>(AntigravityLook) {
	override fun template(entity: AntigravityDriveBlockEntity): ResourceLocation? = null
}
