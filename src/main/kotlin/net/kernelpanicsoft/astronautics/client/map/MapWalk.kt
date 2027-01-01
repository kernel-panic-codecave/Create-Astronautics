package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.MapTile
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.kernelpanicsoft.astronautics.world.MapMove
import net.minecraft.tags.BlockTags
import net.minecraft.tags.FluidTags
import kotlin.math.floor
import kotlin.math.roundToInt

/** A tile of the map as ground to walk over, a cell every [cell] blocks: how high it is under what grows on it, and what it is ([Walk]'s kinds). */
class MapWalk(tile: MapTile, val cell: Int) {
	val side = MapTile.SIZE / cell
	val heights = ShortArray(side * side)
	val kinds = ByteArray(side * side)

	init {
		// (What each of its blocks is: 0 not seen, 1 ground, 2 a tree's, 3 water, 4 lava.)
		val states = HashMap<Any, Int>()
		fun of(i: Int): Int {
			val over = tile.fluid(i)
			if (!over.isAir) return if (over.fluidState.`is`(FluidTags.LAVA)) 4 else if (tile.depth(i) > 1) 3 else 1
			val top = tile.block(i)
			return states.getOrPut(top) { if (top.`is`(BlockTags.LEAVES) || top.`is`(BlockTags.LOGS)) 2 else if (top.fluidState.`is`(FluidTags.LAVA)) 4 else 1 }
		}
		val ground = IntArray(cell * cell)
		val hidden = BooleanArray(side * side)
		val step = maxOf(1, cell / FINE)
		for (c in kinds.indices) {
			var n = 0; var trees = 0; var water = 0; var lava = 0; var seen = 0; var low = Int.MAX_VALUE
			for (z in 0 until cell step step) for (x in 0 until cell step step) {
				val i = (c / side * cell + z) * MapTile.SIZE + c % side * cell + x
				if (!tile.seen(i)) continue
				seen++
				val h = tile.height(i).toInt()
				when (of(i)) {
					2 -> { trees++; low = minOf(low, h) }
					3 -> { water++; ground[n++] = h }
					4 -> { lava++; ground[n++] = h }
					else -> ground[n++] = h
				}
			}
			if (seen == 0) continue
			kinds[c] = if (lava * 4 > seen) Walk.LAVA else if (water * 2 > seen) Walk.WATER else if (trees * 2 > seen) Walk.WOODS else Walk.LAND
			if (n == 0) { hidden[c] = true; heights[c] = (low - TREE).toShort() } else { ground.sort(0, n); heights[c] = ground[n / 2].toShort() }
		}
		// (Under trees alone: as high as the ground round it.)
		repeat(side) {
			val known = ArrayList<Pair<Int, Int>>()
			for (c in kinds.indices) {
				if (!hidden[c]) continue
				var sum = 0; var n = 0
				val x = c % side; val z = c / side
				if (x > 0 && !hidden[c - 1] && kinds[c - 1] != Walk.UNSEEN) { sum += heights[c - 1]; n++ }
				if (x < side - 1 && !hidden[c + 1] && kinds[c + 1] != Walk.UNSEEN) { sum += heights[c + 1]; n++ }
				if (z > 0 && !hidden[c - side] && kinds[c - side] != Walk.UNSEEN) { sum += heights[c - side]; n++ }
				if (z < side - 1 && !hidden[c + side] && kinds[c + side] != Walk.UNSEEN) { sum += heights[c + side]; n++ }
				if (n > 0) known += c to sum / n
			}
			if (known.isEmpty()) return@repeat
			for ((c, h) in known) { heights[c] = h.toShort(); hidden[c] = false }
		}
	}

	/** Tiles' cells put together into those of [walk]: the mean of their heights, and what most of them are. */
	class Sum(private val walk: Walk) {
		private val height = IntArray(walk.kinds.size)
		private val count = IntArray(walk.kinds.size)
		private val of = Array(5) { IntArray(walk.kinds.size) }

		/** What [lie] of tile [key] is like, moved there by [move]. */
		fun add(key: MapKey, lie: MapWalk, move: MapMove) {
			// (Bigger cells than it's walked by: each of those it covers.)
			val parts = maxOf(1, lie.cell / walk.cell)
			val part = lie.cell / parts.toDouble()
			for (c in lie.kinds.indices) {
				val kind = lie.kinds[c]
				if (kind == Walk.UNSEEN) continue
				for (p in 0 until parts * parts) {
					val x = key.blockX + (c % lie.side) * lie.cell + (p % parts + 0.5) * part; val z = key.blockZ + (c / lie.side) * lie.cell + (p / parts + 0.5) * part
					val i = floor((move.x(x) - walk.x0) / walk.cell).toInt(); val j = floor((move.z(z) - walk.z0) / walk.cell).toInt()
					if (i !in 0 until walk.wide || j !in 0 until walk.high) continue
					val at = j * walk.wide + i
					height[at] += lie.heights[c]; count[at]++; of[kind.toInt()][at]++
				}
			}
		}

		fun done() {
			for (i in count.indices) {
				val n = count[i]
				if (n == 0) continue
				walk.heights[i] = (height[i] / n.toDouble()).roundToInt().toShort()
				walk.kinds[i] = if (of[4][i] * 4 >= n) Walk.LAVA else if (of[3][i] * 2 > n) Walk.WATER else if (of[2][i] * 2 > n) Walk.WOODS else Walk.LAND
			}
		}
	}

	companion object {
		const val FINE = 4
		const val COARSE = 16
		/** About how high a tree's lowest leaves are seen over the ground. */
		private const val TREE = 5
	}
}
