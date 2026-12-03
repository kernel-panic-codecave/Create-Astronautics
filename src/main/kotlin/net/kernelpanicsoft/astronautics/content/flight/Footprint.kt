package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import org.joml.Vector3d

/**
 * The spaces a multiblock (one block taking up several, its mesh drawn whole by its main block) fills, besides its main
 * block's: as offsets (right, up, back) in the frame of a block facing [Direction.NORTH]'s way, turned to each facing
 * ([at]). "Back" is the way the block faces (a thruster's nozzle). The [passable] ones are taken but don't collide (a
 * small thruster's nozzle, as Space Engineers' overhangs its block): nothing's placed there, things pass through. Its
 * [standoff]: how far its main block is placed out from the face clicked, so the whole sits against it (1 for a cube
 * round its main block; MultiblockItem).
 */
class Footprint(private val offsets: List<Triple<Int, Int, Int>>, private val passable: Set<Triple<Int, Int, Int>> = emptySet(), val standoff: Int = 0) {
	/** Whether each of [at]'s spaces collides, in its order. */
	val solid: List<Boolean> get() = offsets.map { it !in passable }

	/** The spaces it fills for a block at [main] facing [facing], its main block's excluded. */
	fun at(main: BlockPos, facing: Direction): List<BlockPos> {
		val (right, up) = axes(facing)
		return offsets.map { (r, u, b) ->
			main.offset(right.stepX * r + up.stepX * u + facing.stepX * b, right.stepY * r + up.stepY * u + facing.stepY * b,
				right.stepZ * r + up.stepZ * u + facing.stepZ * b)
		}
	}

	/** Its centre against its main block's centre, for a block facing [facing] (blocks). */
	fun centre(facing: Direction): Vector3d {
		val all = at(BlockPos.ZERO, facing) + BlockPos.ZERO
		return Vector3d(all.sumOf { it.x }.toDouble(), all.sumOf { it.y }.toDouble(), all.sumOf { it.z }.toDouble()).div(all.size.toDouble())
	}

	/**
	 * The box it fills in its model's frame (a block facing up, pixels from the main block's corner): from and to,
	 * for a placeholder model over all of it.
	 */
	fun modelBox(): Pair<FloatArray, FloatArray> {
		// (Facing up: right is x, back (the facing) y, and up (north) −z.)
		val all = offsets + Triple(0, 0, 0)
		val x = all.map { it.first }; val y = all.map { it.third }; val z = all.map { -it.second }
		return floatArrayOf(16f * x.min(), 16f * y.min(), 16f * z.min()) to floatArrayOf(16f * (x.max() + 1), 16f * (y.max() + 1), 16f * (z.max() + 1))
	}

	companion object {
		/** One block alone. */
		val SINGLE = Footprint(emptyList())

		/** Two long: the block and one behind it (a small thruster's nozzle, passable). */
		val PAIR = Footprint(listOf(Triple(0, 0, 1)), passable = setOf(Triple(0, 0, 1)))

		/**
		 * A control seat: its chair's block and the one above (the pilot's head: passable), the console's ahead and the
		 * one above it (its holograms: passable).
		 */
		val CONTROL_SEAT = Footprint(listOf(Triple(0, 1, 0), Triple(0, 0, 1), Triple(0, 1, 1)), passable = setOf(Triple(0, 1, 0), Triple(0, 1, 1)))

		/**
		 * A cockpit (a one-seat fighter's): 1 wide, 2 tall, 3 deep, its seat in the middle (the nose ahead, the fairing
		 * behind); the space over the seat (the pilot's head) passable.
		 */
		val COCKPIT = Footprint((0..1).flatMap { u -> (-1..1).map { b -> Triple(0, u, b) } }.filter { it != Triple(0, 0, 0) },
			passable = setOf(Triple(0, 1, 0)))

		/** Two long, both solid (a small turbine: it fills both). */
		val SOLID_PAIR = Footprint(listOf(Triple(0, 0, 1)))

		/** A 3 x 3 x 3 cube round the main block (a large thruster). */
		val CUBE = Footprint((-1..1).flatMap { r -> (-1..1).flatMap { u -> (-1..1).map { b -> Triple(r, u, b) } } }.filter { it != Triple(0, 0, 0) }, standoff = 1)

		/** Right and up for a block facing [facing] (up is north for blocks facing up or down). */
		private fun axes(facing: Direction): Pair<Direction, Direction> {
			val up = if (facing.axis == Direction.Axis.Y) Direction.NORTH else Direction.UP
			// (Right: up × back, as a direction.)
			val r = Vector3d(up.stepX.toDouble(), up.stepY.toDouble(), up.stepZ.toDouble())
				.cross(facing.stepX.toDouble(), facing.stepY.toDouble(), facing.stepZ.toDouble())
			return Direction.getNearest(r.x, r.y, r.z) to up
		}
	}
}
