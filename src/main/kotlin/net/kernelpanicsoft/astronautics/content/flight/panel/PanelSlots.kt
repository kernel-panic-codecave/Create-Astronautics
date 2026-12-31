package net.kernelpanicsoft.astronautics.content.flight.panel

import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.StairsShape
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.minecraft.core.Direction
import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A quarter of a panel, seen by whoever sits at it: [right] and [near] (−1 or 1) which side of its middle it's on. In the
 * panel's own frame they sit toward +Z, their right +X.
 */
enum class PanelSlot(val right: Int, val near: Int) { FAR_LEFT(-1, -1), FAR_RIGHT(1, -1), NEAR_LEFT(-1, 1), NEAR_RIGHT(1, 1) }

/** How a quarter's top lies: sloped one way; two slopes meeting in a valley (inside a corner) or on a ridge (outside one). */
enum class PanelTop { SLOPE, VALLEY, RIDGE }

/** One of a panel's slots as it's shaped: its top, and which way it's turned ([turn], degrees about up, 0 facing the sitter). */
class PanelPlace(val slot: PanelSlot, val top: PanelTop, val turn: Float)

/**
 * A panel's shape: which quarters have a sloping top, as a stair's have a step (its corners are a stair's, worked out the
 * same way), and where a module on one, or across two side by side, is.
 */
object PanelSlots {
	/** The top's near and far edges, and its middle, above the floor (sixteenths). */
	private const val LOW = 10.0
	private const val HIGH = 14.0
	const val MIDDLE = 12f

	/** How a slope leans, and a corner's, across its middle (radians). */
	val LEAN = atan(0.5f)
	val CORNER_LEAN = atan(0.5f / sqrt(2f))

	private val PLACES: Map<StairsShape, List<PanelPlace>> = mapOf(
		StairsShape.STRAIGHT to listOf(PanelPlace(PanelSlot.FAR_LEFT, PanelTop.SLOPE, 0f), PanelPlace(PanelSlot.FAR_RIGHT, PanelTop.SLOPE, 0f)),
		StairsShape.INNER_LEFT to listOf(PanelPlace(PanelSlot.FAR_LEFT, PanelTop.VALLEY, 45f), PanelPlace(PanelSlot.FAR_RIGHT, PanelTop.SLOPE, 0f), PanelPlace(PanelSlot.NEAR_LEFT, PanelTop.SLOPE, 90f)),
		StairsShape.INNER_RIGHT to listOf(PanelPlace(PanelSlot.FAR_LEFT, PanelTop.SLOPE, 0f), PanelPlace(PanelSlot.FAR_RIGHT, PanelTop.VALLEY, -45f), PanelPlace(PanelSlot.NEAR_RIGHT, PanelTop.SLOPE, -90f)),
		StairsShape.OUTER_LEFT to listOf(PanelPlace(PanelSlot.FAR_LEFT, PanelTop.RIDGE, 45f)),
		StairsShape.OUTER_RIGHT to listOf(PanelPlace(PanelSlot.FAR_RIGHT, PanelTop.RIDGE, -45f)),
	)

	fun places(shape: StairsShape): List<PanelPlace> = PLACES.getValue(shape)

	fun place(shape: StairsShape, slot: PanelSlot): PanelPlace? = places(shape).firstOrNull { it.slot == slot }

	/** How far what's on a corner stands off its top, on a plinth (sixteenths). */
	const val PLINTH = 1f

	/** Whether [slot] is a corner's middle one, where the top bends under it. */
	fun bent(shape: StairsShape, slot: PanelSlot): Boolean = place(shape, slot).let { it != null && it.top != PanelTop.SLOPE }

	/**
	 * Where a module on [slot] is, in the panel's frame (its block's, facing north; blocks): from the module's own, its origin
	 * the middle of the top under it, Y out of it, +Z down the slope toward who's using it. A [wide] one's is between its slot
	 * and the next on the right, on this panel or the one beside it.
	 */
	fun frame(shape: StairsShape, slot: PanelSlot, wide: Boolean): Matrix4f {
		val bent = bent(shape, slot)
		val m = Matrix4f().translate(0.5f + slot.right / 4f, MIDDLE / 16f, 0.5f + slot.near / 4f)
			.rotateY((place(shape, slot)?.turn ?: 0f) * (PI / 180).toFloat()).translate(if (wide) 0.25f else 0f, 0f, 0f).rotateX(if (bent) CORNER_LEAN else LEAN)
		return if (bent) m.translate(0f, PLINTH / 16f, 0f) else m
	}

	/** Where ([x], [z]) on a panel of [shape] (its own frame, sixteenths from its middle) is for a module on [slot]: along its own X and Z. */
	fun local(shape: StairsShape, slot: PanelSlot, wide: Boolean, x: Double, z: Double): Pair<Double, Double> {
		val a = (place(shape, slot)?.turn ?: 0f) * PI / 180
		val dx = x - slot.right * 4; val dz = z - slot.near * 4
		val lean = if (bent(shape, slot)) CORNER_LEAN else LEAN
		return (dx * cos(a) - dz * sin(a) - if (wide) 4 else 0) to (dx * sin(a) + dz * cos(a)) / cos(lean.toDouble())
	}

	/** A slot of the panel at [pos]. */
	class Spot(val pos: BlockPos, val slot: PanelSlot)

	/**
	 * The slot next to [slot] of the panel at [pos] ([state]), on its [right] or its left, as whoever uses it has it: on this panel or
	 * the one beside it, facing the same way. None at a corner's middle, nor beside one: a wide module goes on neither (the user's rule).
	 */
	fun beside(level: BlockGetter, pos: BlockPos, state: BlockState, slot: PanelSlot, right: Boolean): Spot? {
		val way = way(state, slot) ?: return null
		val facing = state.getValue(ControlPanelBlock.FACING)
		// (Quarters of blocks, over the whole level.)
		val step = if (right) way.clockWise else way.counterClockWise
		val x = pos.x * 2 + (if (-facing.stepZ * slot.right - facing.stepX * slot.near > 0) 1 else 0) + step.stepX
		val z = pos.z * 2 + (if (facing.stepX * slot.right - facing.stepZ * slot.near > 0) 1 else 0) + step.stepZ
		val there = BlockPos(x.floorDiv(2), pos.y, z.floorDiv(2))
		val its = if (there == pos) state else level.getBlockState(there)
		if (its.block !is ControlPanelBlock) return null
		val dx = x.mod(2) * 2 - 1; val dz = z.mod(2) * 2 - 1
		val f = its.getValue(ControlPanelBlock.FACING)
		val r = -f.stepZ * dx + f.stepX * dz; val n = -f.stepX * dx - f.stepZ * dz
		val next = PanelSlot.entries.first { it.right == r && it.near == n }
		return Spot(there, next).takeIf { way(its, next) == way }
	}

	/** Which way whoever uses [slot] looks, on a panel as [state]; null where there's none, or it's a corner's middle. */
	private fun way(state: BlockState, slot: PanelSlot): Direction? {
		val place = place(state.getValue(ControlPanelBlock.SHAPE), slot)?.takeIf { it.top == PanelTop.SLOPE } ?: return null
		val facing = state.getValue(ControlPanelBlock.FACING)
		return if (place.turn > 0f) facing.counterClockWise else if (place.turn < 0f) facing.clockWise else facing
	}

	/** A place on a panel facing [facing], ([x], [z]) from its block's corner (0 to 1), in the panel's own frame (sixteenths from its middle). */
	fun own(facing: Direction, x: Double, z: Double): Pair<Double, Double> {
		val dx = (x - 0.5) * 16; val dz = (z - 0.5) * 16
		// (Its right, and toward the sitter: away from its facing.)
		return (-facing.stepZ * dx + facing.stepX * dz) to (-facing.stepX * dx - facing.stepZ * dz)
	}

	/** The slot a place ([x], [z]) in the panel's own frame is over, or null for none (the bare foot). */
	fun at(shape: StairsShape, x: Double, z: Double): PanelSlot? =
		places(shape).map { it.slot }.firstOrNull { (x >= 0) == (it.right > 0) && (z >= 0) == (it.near > 0) }

	/** What stands [tall] on [place] (a slot's own frame: from [x0] to [x1] across, 3 either way in depth), to be clicked. */
	fun standing(facing: Direction, place: PanelPlace, x0: Double, x1: Double, tall: Double): VoxelShape {
		val a = place.turn * PI / 180
		fun turned(x: Double, z: Double) = (x * cos(a) + z * sin(a) + place.slot.right * 4) to (-x * sin(a) + z * cos(a) + place.slot.near * 4)
		val (ax, az) = turned(x0, -3.0); val (bx, bz) = turned(x1, 3.0)
		return box(facing, min(ax, bx), min(az, bz), max(ax, bx), max(az, bz), 9.0, MIDDLE + tall)
	}

	/** How high the top is ([x], [z]) into a place's quarter (from its middle, sixteenths). */
	private fun height(place: PanelPlace, x: Double, z: Double): Double {
		// (How far up each slope: away from the sitter in front of it, and in a corner from the one at its side too.)
		fun up(turn: Float): Double { val a = turn * PI / 180; return (4 - (x * sin(a) + z * cos(a))) / 8 }
		val rise = when (place.top) {
			PanelTop.SLOPE -> up(place.turn)
			PanelTop.VALLEY -> max(up(0f), up(place.turn * 2))
			PanelTop.RIDGE -> min(up(0f), up(place.turn * 2))
		}
		return LOW + (HIGH - LOW) * rise
	}

	/** The panel's solid shape: its foot, and each quarter's top in steps a sixteenth deep. */
	fun outline(facing: Direction, shape: StairsShape): VoxelShape {
		var all = Shapes.box(0.0, 0.0, 0.0, 1.0, 1.0 / 16, 1.0)
		for (place in places(shape)) for (i in 0 until 8) {
			// (Along rows with one height, where it's sloped one way.)
			val across = place.turn == 90f || place.turn == -90f
			val cells = if (place.top == PanelTop.SLOPE) listOf(0.0 to 8.0) else (0 until 8).map { it.toDouble() to it + 1.0 }
			for ((from, to) in cells) {
				val x0 = (if (across) i.toDouble() else from) - 4; val x1 = (if (across) i + 1.0 else to) - 4
				val z0 = (if (across) from else i.toDouble()) - 4; val z1 = (if (across) to else i + 1.0) - 4
				val h = height(place, (x0 + x1) / 2, (z0 + z1) / 2)
				all = Shapes.joinUnoptimized(all, box(facing, x0 + place.slot.right * 4, z0 + place.slot.near * 4, x1 + place.slot.right * 4, z1 + place.slot.near * 4, 0.0, h), BooleanOp.OR)
			}
		}
		return all.optimize()
	}

	/** A box in the panel's own frame (sixteenths from its middle, and up from the floor), for one facing [facing]. */
	fun box(facing: Direction, x0: Double, z0: Double, x1: Double, z1: Double, y0: Double, y1: Double): VoxelShape {
		fun turned(x: Double, z: Double) = (8 - facing.stepZ * x - facing.stepX * z) / 16 to (8 + facing.stepX * x - facing.stepZ * z) / 16
		val (ax, az) = turned(x0, z0); val (bx, bz) = turned(x1, z1)
		return Shapes.box(min(ax, bx), y0 / 16, min(az, bz), max(ax, bx), y1 / 16, max(az, bz))
	}
}
