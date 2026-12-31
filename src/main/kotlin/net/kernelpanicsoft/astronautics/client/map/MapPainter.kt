package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.client.lod.BlockColours
import net.kernelpanicsoft.astronautics.map.MapPicture
import net.kernelpanicsoft.astronautics.map.MapTile
import net.kernelpanicsoft.astronautics.map.MapTile.Companion.SIZE
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.pow

/** The ground's map in colour: a tile's blocks as they look from above ([paint]), and the light on a picture's slopes ([light]). */
class MapPainter(private val biomes: Registry<Biome>) {
	private data class Seen(val state: BlockState, val biome: String)

	private val holders = ConcurrentHashMap<String, Holder<Biome>>()
	private val colours = ConcurrentHashMap<Seen, Int>()

	private fun holder(name: String): Holder<Biome> = holders.computeIfAbsent(name) {
		ResourceLocation.tryParse(it)?.let { id -> biomes.getHolder(id).orElse(null) } ?: biomes.getHolderOrThrow(Biomes.PLAINS)
	}

	/** [state]'s colour from above, in [biome] (RGB). */
	fun colour(state: BlockState, biome: String): Int = colours.computeIfAbsent(Seen(state, biome)) { BlockColours.above(state, holder(biome)) }

	/** [state]'s colour at ([x], [z]) of [tile], its biome's tint eased into its neighbours' as the game does (biomes are read four blocks at a time). */
	private fun blended(tile: MapTile, state: BlockState, x: Int, z: Int): Int {
		val here = tile.biome(z * SIZE + x)
		fun near(k: Int): Int = (z + ROUND[k].second).coerceIn(0, SIZE - 1) * SIZE + (x + ROUND[k].first).coerceIn(0, SIZE - 1)
		if (ROUND.indices.all { k -> near(k).let { !tile.seen(it) || tile.biome(it) == here } }) return colour(state, here)
		var r = 0; var g = 0; var b = 0; var n = 0
		for (k in ROUND.indices) {
			val i = near(k)
			if (!tile.seen(i)) continue
			val c = colour(state, tile.biome(i))
			r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; n++
		}
		return (r / n shl 16) or (g / n shl 8) or (b / n)
	}

	fun paint(tile: MapTile): MapPicture {
		val picture = MapPicture()
		for (z in 0 until SIZE) for (x in 0 until SIZE) {
			val i = z * SIZE + x
			if (!tile.seen(i)) continue
			var c = blended(tile, tile.block(i), x, z)
			val fluid = tile.fluid(i)
			if (!fluid.isAir) {
				c = under(blended(tile, fluid, x, z), c, tile.depth(i))
			}
			picture.colours[i] = (0xFF shl 24) or c
			picture.heights[i] = tile.height(i)
		}
		return picture
	}

	/** Water of colour [over], [deep] blocks of it on a bottom of colour [c]: that shows through where it's shallow; deep, it's darker. */
	fun under(over: Int, c: Int, deep: Int): Int = mix(over, c, (0.55 * exp(-deep * 0.16)).toFloat(), (0.72 + 0.28 * exp(-deep * 0.05)).toFloat())

	private fun mix(a: Int, b: Int, t: Float, times: Float): Int {
		fun part(at: Int) = ((((a shr at) and 0xFF) * (1 - t) + ((b shr at) and 0xFF) * t) * times).toInt().coerceIn(0, 255) shl at
		return part(16) or part(8) or part(0)
	}

	companion object {
		private val ROUND = listOf(0 to 0, -3 to -3, 3 to -3, -3 to 3, 3 to 3, -3 to 0, 3 to 0, 0 to -3, 0 to 3)

		/** How strongly slopes are lit, and the most they're brightened and darkened. */
		private const val RELIEF = 0.11f
		private const val BRIGHT = 0.28f
		private const val DARK = 0.38f

		/**
		 * [picture] (of level [level]) as it's drawn (ABGR): lit from the northwest by its own slopes if [relief], those of coarser levels
		 * steepened, or a mountain range would be flat from far off.
		 */
		fun light(picture: MapPicture, level: Int, relief: Boolean): IntArray {
			val c = picture.colours; val h = picture.heights
			val k = RELIEF * 2.0.pow(-0.55 * level).toFloat()
			return IntArray(MapTile.AREA) { i ->
				val colour = c[i]
				if (colour == 0) return@IntArray 0
				var shade = 1f
				if (relief) {
					val x = i % SIZE; val z = i / SIZE
					// (Along an edge, or beside ground nobody's seen, the slope on from here.)
					fun slope(before: Int, after: Int, has: Boolean, hasAfter: Boolean): Int = when {
						has && c[before] != 0 -> h[i] - h[before]
						hasAfter && c[after] != 0 -> h[after] - h[i]
						else -> 0
					}
					val d = slope(i - 1, i + 1, x > 0, x < SIZE - 1) + slope(i - SIZE, i + SIZE, z > 0, z < SIZE - 1)
					shade += (d * k).coerceIn(-DARK, BRIGHT) + ((h[i] - 64) / 900f).coerceIn(-0.1f, 0.14f)
				}
				fun part(at: Int) = (((colour shr at) and 0xFF) * shade).toInt().coerceIn(0, 255)
				(0xFF shl 24) or (part(0) shl 16) or (part(8) shl 8) or part(16)
			}
		}
	}
}
