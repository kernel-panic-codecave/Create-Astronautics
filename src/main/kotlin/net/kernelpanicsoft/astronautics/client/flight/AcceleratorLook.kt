package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.content.synchrotron.Accelerator
import net.kernelpanicsoft.astronautics.content.synchrotron.AcceleratorChamberBlockEntity
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.AABB
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * An accelerator's look, all of it drawn by its chamber: the frame where its beams meet, what they make held in three rings one in another; round the ring
 * from that sets of three containment rings, afloat over their feet and touching nothing, turning slowly as it runs, or a booster where there's one; the beam
 * bare between them; and the lines beams are led into it by. With no ring laid it's the frame alone, folded up in a block. Its meshes are
 * src/main/models/flare/accel_obj.py's.
 */
object AcceleratorLook : FlightLook<AcceleratorChamberBlockEntity>() {
	override fun effect(entity: AcceleratorChamberBlockEntity) = AcceleratorEffect(entity)

	/** How many pieces apart the bunches of light going round are, about. */
	private const val APART = 8

	/** How high its beam is, and a synchrotron's (blocks). */
	private const val HIGH = 26f / 16f
	private const val LOW = 8f / 16f

	/** Folded up in its block: how many times as small. */
	private const val FOLDED = 1f / 5.6f

	/** How many lengths of a line there are to each thing it stands on. */
	private const val POSTS = 3

	private fun shining(phase: Float, base: Float = 0.1f): (FlareEffect<*>) -> Vector3f = { e ->
		val beam = e.getValue("beam")
		Shine.BLUE.at(base + 0.4f * beam + 0.5f * beam * Shine.crest(e.getValue("beat") - phase))
	}

	private val heat: (FlareEffect<*>) -> Vector3f = { e -> Shine.RED.at(0.05f + 0.8f * e.getValue("beam")) }

	/** The bead: blue as degenerate matter's, violet as exotic. */
	private val held: (FlareEffect<*>) -> Vector3f = { e -> Shine.BLUE.at(0.5f + 0.5f * e.getValue("beam")).lerp(VIOLET, e.getValue("exotic")) }
	private val VIOLET = Vector3f(0.86f, 0.62f, 1f)

	private fun moved(part: SolidPart, move: (FlareEffect<*>, Matrix4f) -> Unit) = SolidPart(part.mesh, part.tint, part.styleable, part.place, part.texture, part.glow, part.tile, part.lit, move = move)

	/** A ring of [model]'s, about its middle at [place], turned by [move]. */
	private fun turning(model: String, place: Matrix4f, lit: (FlareEffect<*>) -> Vector3f, move: (FlareEffect<*>, Matrix4f) -> Unit): List<SolidPart> =
		(DriveParts.solid(model, place) + DriveParts.lit(model, "glow", place, lit)).map { moved(it, move) }

	private fun target(at: Matrix4f): List<SolidPart> = buildList {
		addAll(DriveParts.solid("accel_frame", at))
		add(DriveParts.lit("accel_frame", "glow", at, shining(0f)))
		val middle = Matrix4f(at).translate(0.5f, HIGH, 0.5f)
		addAll(turning("accel_gyro_1", middle, shining(0f)) { e, m -> m.rotateX(e.getValue("spin") * 0.5f) })
		addAll(turning("accel_gyro_2", middle, shining(0.1f)) { e, m -> m.rotateY(e.getValue("spin") * -0.8f).rotateX(0.45f) })
		addAll(turning("accel_gyro_3", middle, shining(0.2f)) { e, m -> m.rotateZ(-0.7f).rotateX(e.getValue("spin") * 1.1f) })
		add(moved(DriveParts.lit("accel_core", "bead", middle, held)) { e, m -> m.scale(e.getValue("bead")) })
	}

	private fun parts(radius: Int, boosters: Int, fed: List<Accelerator.Feed>, facing: Direction): List<SolidPart> {
		val out = ArrayList<SolidPart>()
		if (radius == 0) {
			out += target(Matrix4f().translate(0.5f * (1f - FOLDED), 0f, 0.5f * (1f - FOLDED)).scale(FOLDED))
			return out.filter { it.mesh in FlightMeshes.meshes }
		}
		out += target(Matrix4f())
		val pieces = Accelerator.pieces(radius)
		val waves = (pieces / APART).coerceAtLeast(1)
		val step = 2f * PI.toFloat() / pieces
		val long = 2f * radius * tan(step / 2f)
		for (piece in 1 until pieces) {
			val here = Matrix4f().translate(radius + 0.5f, 0f, 0.5f).rotateY(step * piece).translate(-radius - 0.5f, 0f, -0.5f)
			val phase = waves * piece / pieces.toFloat()
			out += DriveParts.lit("accel_beam", "glow", Matrix4f(here).translate(0f, 0f, 0.5f).scale(1f, 1f, long).translate(0f, 0f, -0.5f), shining(phase, 0.12f))
			if (piece % (pieces / Accelerator.PLACES) == 0 && boosters and (1 shl (piece / (pieces / Accelerator.PLACES) - 1)) != 0) {
				out += DriveParts.solid("accel_booster", here)
				out += DriveParts.lit("accel_booster", "heat_coil", here, heat)
				continue
			}
			out += DriveParts.solid("accel_foot", here)
			out += DriveParts.lit("accel_foot", "glow", here, shining(phase, 0.3f))
			out += DriveParts.solid("accel_pipe", here)
			for ((along, model, way) in SET) out += turning(model, Matrix4f(here).translate(0.5f, HIGH, 0.5f + along), shining(phase + 0.5f * along / pieces)) { e, m -> m.rotateZ(e.getValue("spin") * way) }
		}
		for (feed in fed) line(feed, facing, radius, out)
		return out.filter { it.mesh in FlightMeshes.meshes }
	}

	/** The rings of a set: how far along the beam each is (blocks), its mesh, and which way it turns. */
	private val SET = listOf(Triple(-0.5f, "accel_ring", 1f), Triple(-0.03f, "accel_ring_large", -0.6f), Triple(0.5f, "accel_ring", 1f))

	/** The line [feed]'s beam comes by, on posts. */
	private fun line(feed: Accelerator.Feed, facing: Direction, radius: Int, out: MutableList<SolidPart>) {
		val line = Accelerator.line(feed, facing, radius) ?: return
		val aside = facing.clockWise
		fun local(x: Double, z: Double, y: Float) = Vector3f((facing.stepX * x + facing.stepZ * z).toFloat() + 0.5f, y, (aside.stepX * x + aside.stepZ * z).toFloat() + 0.5f)
		val from = local(line.fromX, line.fromZ, if (feed.accelerator) HIGH else LOW)
		val way = local(line.toX, line.toZ, HIGH).sub(from)
		val count = way.length().roundToInt().coerceAtLeast(1)
		val flat = hypot(way.x, way.z)
		val turned = Matrix4f().translate(from).rotateY(atan2(way.x, way.z)).rotateX(-atan2(way.y, flat)).scale(1f, 1f, way.length() / count)
		for (k in 0 until count) {
			val here = Matrix4f(turned).translate(0f, 0f, k.toFloat())
			out += DriveParts.solid("accel_line", here)
			out += DriveParts.lit("accel_line", "glow", here, shining(k / APART.toFloat()))
			if (k % POSTS != 1) continue
			val at = Vector3f(way).mul((k + 0.5f) / count).add(from)
			out += DriveParts.solid("accel_post", Matrix4f().translate(at.x, 0f, at.z).scale(1f, at.y, 1f))
		}
	}

	private data class Key(val meshes: Map<ResourceLocation, SolidMesh>, val radius: Int, val boosters: Int, val fed: List<Accelerator.Feed>, val facing: Direction)

	override fun parts(entity: AcceleratorChamberBlockEntity): List<SolidPart> {
		kept?.takeIf { (key, _) -> key.meshes === FlightMeshes.meshes && key.radius == entity.radius && key.boosters == entity.fitted && key.fed == entity.fed && key.facing == entity.facing }?.let { return it.second }
		return parts(entity.radius, entity.fitted, entity.fed, entity.facing).also { kept = Key(FlightMeshes.meshes, entity.radius, entity.fitted, entity.fed, entity.facing) to it }
	}

	/** The last worked out, for its renderer: it asks each frame. */
	private var kept: Pair<Key, List<SolidPart>>? = null

	override fun key(entity: AcceleratorChamberBlockEntity): Any = listOf(entity.radius, entity.fitted, entity.fed, entity.facing)

	override val still = true

	override fun lit(entity: AcceleratorChamberBlockEntity): Collection<BlockPos> = entity.cells() + entity.blockPos

	override fun orient(entity: AcceleratorChamberBlockEntity, matrix: Matrix4f) {
		matrix.rotateY(-(entity.facing.toYRot() + 90f) * PI.toFloat() / 180f)
	}
}

/**
 * An accelerator's values: `beam` (0..1: how far it's up), `beat` (0..1 over and over, faster with that: the light going round), `spin` (radians: how far
 * its rings have turned), `bead` (0..1: how big what's being made is; whole while there's any to take out), `exotic` (1 if that's exotic matter).
 */
class AcceleratorEffect(entity: AcceleratorChamberBlockEntity) : FlareEffect<AcceleratorChamberBlockEntity>(entity) {
	private var beam = 0f
	private var beat = 0f
	private var spin = 0f
	private var bead = 0f

	override fun advance(dt: Float, partialTick: Float) {
		beam += (entity.beam - beam) * (1f - exp(-dt / EASES))
		beat = (beat + (IDLE + beam * BEATS) * dt) % 1f
		// (Each ring by a tenth of it so many times: whole turns of all of them.)
		spin = (spin + beam * TURNS * dt) % (20f * PI.toFloat())
		val made = (AcceleratorChamberBlockEntity.BEADS..AcceleratorChamberBlockEntity.EXOTIC).any { !entity.items.getStackInSlot(it).isEmpty }
		val size = if (made) 1f else entity.progress.let { if (it > 0f) LEAST + (1f - LEAST) * it else 0f }
		bead += (size - bead) * (1f - exp(-dt / EASES))
	}

	override fun value(name: String): Float = when (name) {
		"beam" -> beam
		"beat" -> beat
		"spin" -> spin
		"bead" -> bead
		"exotic" -> if (entity.exotic || !entity.items.getStackInSlot(AcceleratorChamberBlockEntity.EXOTIC).isEmpty) 1f else 0f
		else -> 0f
	}

	private companion object {
		const val EASES = 0.5f
		const val IDLE = 0.1f
		const val BEATS = 2f
		const val LEAST = 0.25f
		const val TURNS = 0.7f
	}
}

/** An accelerator drawn, by its chamber: its look ([AcceleratorLook]); it has no other effects. */
class AcceleratorRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<AcceleratorChamberBlockEntity>(AcceleratorLook) {
	override fun template(entity: AcceleratorChamberBlockEntity): ResourceLocation? = null

	override fun getRenderBoundingBox(entity: AcceleratorChamberBlockEntity): AABB =
		AABB(entity.blockPos.relative(entity.facing, entity.radius)).inflate(entity.radius + 4.0 + Accelerator.REACH, 5.0, entity.radius + 4.0 + Accelerator.REACH)

	override fun getViewDistance(): Int = 2 * Accelerator.MOST + 128
}
