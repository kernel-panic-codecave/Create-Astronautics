package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.NativeImage
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.MapPicture
import net.kernelpanicsoft.astronautics.map.MapTile
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.roundToInt

/** What satellites have seen for the player ([Satellites]) of the planets whose maps they look at: where, and the pictures of it (render thread). */
object Surveyed {
	class Layer(val map: SurveyMap) {
		val textures = MapTextures(map)
		var survey: Survey = Survey()
		internal var taken = 0L
	}

	private val layers = LinkedHashMap<Satellites.Planet, Layer>(4, 0.75f, true)
	private const val KEPT = 2

	/** [planet]'s (null: nothing's been seen of it, or it's not known yet). */
	fun of(planet: Satellites.Planet, shape: PlanetNoise.Shape): Layer? {
		val survey = Satellites.client(planet)
		if (survey == null) { layers.remove(planet)?.close(); return null }
		val layer = layers[planet] ?: run {
			val surface = LodTiles.clientSurface(planet.star, planet.path) ?: return null
			val biomes = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME) ?: return null
			Layer(SurveyMap(surface.dimension, shape, MapPainter(biomes))).also { new ->
				layers[planet] = new
				while (layers.size > KEPT) layers.entries.first().let { (key, old) -> old.close(); layers.remove(key) }
			}
		}
		if (layer.survey !== survey) { layer.survey = survey; layer.map.now(survey) }
		layer.map.relief(AstronauticsConfig.Client.Map.relief)
		val frame = System.nanoTime()
		if (frame - layer.taken > 4_000_000L) { layer.taken = frame; layer.textures.take() }
		return layer
	}

	/** A tile of far terrain come (any thread); whether it was wanted here. */
	fun arrived(tile: LodTiles.Tile): Boolean = synchronized(open) { open.toList() }.count { it.arrived(tile) } > 0

	/** What's at ([x], [z]) of [planet]'s ground, as finely as it's been seen from orbit (null: it hasn't, or it's not come). */
	fun spot(planet: Satellites.Planet, x: Int, z: Int): MapSpot? = layers[planet]?.map?.spot(x, z)

	/** How many pictures' ground is still to come (tests). */
	val coming: Int get() = layers.values.sumOf { it.map.coming }

	private fun Layer.close() { textures.close(); map.close() }

	fun forget() { layers.values.forEach { it.close() }; layers.clear() }

	/** Those there are, for what comes for them. */
	internal val open = HashSet<SurveyMap>()
}

/**
 * The pictures of a planet's ground as it's been surveyed from orbit: made from its far terrain's tiles (LodTiles, of level [dimension]: read from its
 * generator, no chunk made), as finely as each place has been seen ([Survey]), coarse ones first. A pixel of a picture has [SHARE] tiles' samples a side to
 * its tile. Made on a thread of its own.
 */
class SurveyMap(private val dimension: String, private val shape: PlanetNoise.Shape, private val painter: MapPainter) : MapPictures {
	private data class At(val level: Int, val x: Int, val z: Int) {
		fun over(by: Int) = At(level + by, x shr by, z shr by)
	}

	/** A tile's samples in colour: [LodTiles.SAMPLES] a side. */
	private class Ground(val colours: IntArray, val heights: ShortArray, val blocks: Array<BlockState>, val biomes: Array<String>, val floors: ShortArray, val kinds: ByteArray)

	override val ready = ConcurrentLinkedQueue<MapPictures.Ready>()
	private val wanted = ConcurrentHashMap.newKeySet<MapKey>()
	@Volatile private var survey = Survey()
	@Volatile private var relief = true
	@Volatile private var closed = false

	/** Tiles here, those asked of the server, and those to be; and which pictures want each. */
	private val here: MutableMap<At, Ground> = ConcurrentHashMap<At, Ground>()
	private val used = LinkedHashMap<At, Unit>(256, 0.75f, true)
	private val asked = ConcurrentHashMap.newKeySet<At>()
	private val toAsk = LinkedHashSet<At>()
	private val waiting = HashMap<At, HashSet<MapKey>>()

	val coming: Int get() = asked.size

	init { synchronized(Surveyed.open) { Surveyed.open += this } }

	fun close() {
		closed = true
		synchronized(Surveyed.open) { Surveyed.open -= this }
		THREAD.execute { while (true) (ready.poll() ?: break).image?.close() }
	}

	private fun later(action: () -> Unit) {
		if (!closed) THREAD.execute { if (!closed) runCatching(action).onFailure { CreateAstronautics.LOGGER.warn("Map: a survey's picture failed in {}", dimension, it) } }
	}

	override fun want(key: MapKey) { if (wanted.add(key)) later { draw(key) } }
	override fun unwant(key: MapKey) { wanted -= key }
	fun relief(on: Boolean) { if (relief != on) { relief = on; later { wanted.forEach(::draw) } } }

	/** What's been seen is now [new]: pictures of what that changes made again. */
	fun now(new: Survey) {
		val old = survey
		survey = new
		later {
			for (key in wanted) {
				val (i, j) = cells(key.blockX, key.span, shape.half, Survey.WIDE) to cells(key.blockZ, key.span, shape.halfZ, Survey.HIGH)
				if (j.any { z -> i.any { x -> new.cells[z * Survey.WIDE + x] != old.cells[z * Survey.WIDE + x] } }) draw(key)
			}
		}
	}

	/** Which of [of] cells across the ground, [half] blocks from its middle to its edge, [span] blocks from [from] are over (and one more each side). */
	private fun cells(from: Long, span: Long, half: Int, of: Int): IntRange {
		fun cell(at: Double) = floor((at + half) / (2.0 * half) * of).toInt().coerceIn(-1, of)
		return maxOf(0, cell(from.toDouble()) - 1)..minOf(of - 1, cell((from + span).toDouble()) + 1)
	}

	/** A tile come from the server (any thread); whether it was asked for here. */
	fun arrived(tile: LodTiles.Tile): Boolean {
		if (tile.dimension != dimension) return false
		val at = At(tile.level, tile.tx.toInt(), tile.tz.toInt())
		if (at !in asked) return false
		later {
			here[at] = ground(tile)
			used[at] = Unit
			asked -= at
			ask()
			waiting.remove(at)?.forEach(::draw)
			if (needed.remove(at) && needed.isEmpty()) walked++
			while (used.size > KEPT) used.keys.first().let { used -= it; here -= it }
		}
		return true
	}

	private fun ground(tile: LodTiles.Tile): Ground {
		val s = tile.samples()
		val n = LodTiles.SAMPLES * LodTiles.SAMPLES
		val fluids = tile.fluids.map { BuiltInRegistries.BLOCK.get(ResourceLocation.parse(it)).defaultBlockState() }
		val blocks = tile.blocks.map(Block::stateById)
		val stone = Blocks.STONE.defaultBlockState()
		val heights = ShortArray(n)
		val tops = Array(n) { stone }
		val biomes = Array(n) { tile.palette[s.biomes[it].toInt() and 0xFF] }
		val floors = ShortArray(n)
		val kinds = ByteArray(n)
		val colours = IntArray(n) { k ->
			val top = blocks.getOrNull((s.surface[0][k].toInt() and 0xFF) - 1) ?: stone
			val over = blocks.getOrNull((s.canopy[k].toInt() and 0xFF) - 1)
			val fluid = fluids.getOrNull((s.fluids[k].toInt() and 0xFF) - 1)
			val floor = s.heights[k].toInt(); val level = s.fluidTops[k].toInt()
			val wet = fluid != null && level > floor
			floors[k] = (if (wet) level else floor).toShort()
			kinds[k] = if (wet) (if (fluid!!.fluidState.`is`(FluidTags.LAVA)) Walk.LAVA else if (level - floor > 1) Walk.WATER else Walk.LAND) else if (over != null) Walk.WOODS else Walk.LAND
			tops[k] = over ?: if (wet) fluid!! else top
			heights[k] = (if (wet) level else floor + if (over != null) s.canopyHeights[k].toInt() / 2 else 0).toShort()
			val c = painter.colour(top, biomes[k])
			if (over != null) painter.colour(over, biomes[k]) else if (wet) painter.under(painter.colour(fluid!!, biomes[k]), c, level - floor) else c
		}
		return Ground(colours, heights, tops, biomes, floors, kinds)
	}

	/** How finely what's at ([x], [z]) has been seen (null: it hasn't), its edges as they're drawn, and no finer than there are pictures of (any thread). */
	fun seenAt(x: Long, z: Long): Int? {
		if (Profile.cover(survey, (x + shape.half) / shape.side.toDouble(), (z + shape.halfZ) / shape.sideZ.toDouble()) < 0.5) return null
		return finest(x, z, 1L)?.coerceAtLeast(LEVELS.first)
	}

	/** How finely the ground from ([x], [z]), [span] blocks a side, has been seen at its best (null: none of it has). */
	private fun finest(x: Long, z: Long, span: Long): Int? {
		val seen = survey.cells
		var best = 127
		for (j in cells(z, span, shape.halfZ, Survey.HIGH)) for (i in cells(x, span, shape.half, Survey.WIDE)) {
			val c = seen[j * Survey.WIDE + i].toInt()
			if (c in 1 until best) best = c
		}
		return if (best == 127) null else best - 1
	}

	// --- The thread's ---

	private fun draw(key: MapKey) {
		if (key !in wanted) return
		val picture = MapPicture()
		val part = MapTile.SIZE / SHARE
		var any = false
		for (bz in 0 until SHARE) for (bx in 0 until SHARE) {
			val span = key.span / SHARE
			val finest = finest(key.blockX + bx * span, key.blockZ + bz * span, span) ?: continue
			// (Two pixels a sample, or as finely as it's been seen, if that's coarser.)
			val at = At(key.level + 1, key.x * SHARE + bx, key.z * SHARE + bz).let { it.over(maxOf(0, finest - it.level)) }
			var from = at
			while (from.level < TOP_TILE && from !in here) from = from.over(1)
			val ground = here[from]
			// (Not here: a coarse one first, to be shown till it is.)
			if (from != at || ground == null) {
				val first = at.over(minOf(COARSE, TOP_TILE - at.level).coerceAtLeast(0))
				for (want in if (ground == null) listOf(first, at) else listOf(at)) if (want !in here) {
					waiting.getOrPut(want, ::HashSet) += key
					if (want !in asked) toAsk += want
				}
			}
			if (ground == null) continue
			any = true
			used[from] = Unit
			// (Where in it this part is, in its samples.)
			val up = from.level - key.level - 1
			val scale = 1.0 / (2 shl up)
			val x0 = ((key.x * SHARE + bx) - (from.x shl up)) * part * scale; val z0 = ((key.z * SHARE + bz) - (from.z shl up)) * part * scale
			for (pz in 0 until part) for (px in 0 until part) {
				val i = (bz * part + pz) * MapTile.SIZE + bx * part + px
				blend(ground, x0 + (px + 0.5) * scale, z0 + (pz + 0.5) * scale, picture, i)
			}
		}
		ask()
		if (!any) { ready += MapPictures.Ready(key, null); return }
		val pixels = MapPainter.light(picture, key.level, relief)
		val image = NativeImage(MapTile.SIZE, MapTile.SIZE, false)
		val step = key.span.toDouble() / MapTile.SIZE
		for (j in 0 until MapTile.SIZE) for (i in 0 until MapTile.SIZE) {
			val c = pixels[j * MapTile.SIZE + i]
			val a = if (c == 0) 0 else (255 * Profile.cover(survey, (key.blockX + (i + 0.5) * step + shape.half) / shape.side, (key.blockZ + (j + 0.5) * step + shape.halfZ) / shape.sideZ)).roundToInt()
			image.setPixelRGBA(i, j, (a shl 24) or (c and 0xFFFFFF))
		}
		ready += MapPictures.Ready(key, image)
	}

	/** Pixel [i] of [picture] what's at ([x], [z]) in [ground]'s samples, between those round it. */
	private fun blend(ground: Ground, x: Double, z: Double, picture: MapPicture, i: Int) {
		val n = LodTiles.SAMPLES
		val x0 = x.toInt().coerceIn(0, n - 2); val z0 = z.toInt().coerceIn(0, n - 2)
		val fx = x - x0; val fz = z - z0
		var r = 0.0; var g = 0.0; var b = 0.0; var h = 0.0
		for (k in 0 until 4) {
			val at = (z0 + (k shr 1)) * n + x0 + (k and 1)
			val by = (if (k and 1 == 0) 1 - fx else fx) * (if (k shr 1 == 0) 1 - fz else fz)
			val c = ground.colours[at]
			r += by * ((c shr 16) and 0xFF); g += by * ((c shr 8) and 0xFF); b += by * (c and 0xFF); h += by * ground.heights[at]
		}
		picture.colours[i] = (0xFF shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
		picture.heights[i] = h.roundToInt().toShort()
	}

	/** The next few asked of the server: the coarsest first, and of those the last wanted. */
	private fun ask() {
		if (asked.size >= ASKED) return
		toAsk.removeIf { at -> at in here || at !in needed && waiting[at]?.any { it in wanted } != true }
		while (asked.size < ASKED) {
			val most = toAsk.maxOfOrNull { it.level } ?: return
			val at = toAsk.last { it.level == most }
			toAsk -= at
			asked += at
			AstronauticsNetwork.toServer(LodTiles.Ask(dimension, at.level, at.x.toLong(), at.z.toLong(), -at.level.toDouble()))
		}
	}

	/** Tiles a way over the ground still needs, and how many times all that were have come. */
	private val needed = HashSet<At>()
	@Volatile var walked = 0
		private set

	/** What's been seen from orbit of [walk]'s ground put in it, as finely as that's here and it takes, where nothing is yet; [done] once it is (on this map's thread). */
	fun walk(walk: Walk, done: () -> Unit) {
		if (closed) return done()
		THREAD.execute {
			runCatching {
				needed.clear()
				val by = 31 - Integer.numberOfLeadingZeros(walk.cell)
				for (i in walk.kinds.indices) {
					if (walk.kinds[i] != Walk.UNSEEN) continue
					val wx = walk.x(i); val wz = walk.z(i)
					val move = shape.onto(floor(wx).toLong(), floor(wz).toLong())
					val x = move.x(wx); val z = move.z(wz)
					val finest = finest(x.toLong(), z.toLong(), 1L) ?: continue
					fun on(level: Int) = At(level, floor(x / LodTiles.span(level)).toInt(), floor(z / LodTiles.span(level)).toInt())
					val want = on(maxOf(finest, by, LEVELS.first).coerceAtMost(TOP_TILE))
					if (want !in here) needed += want
					var from = want
					while (from.level < TOP_TILE && from !in here) from = from.over(1)
					val ground = here[from] ?: continue
					used[from] = Unit
					val n = LodTiles.SAMPLES
					val cell = LodTiles.cell(from.level)
					val sx = x / cell - from.x.toLong() * LodTiles.CELLS; val sz = z / cell - from.z.toLong() * LodTiles.CELLS
					val i0 = sx.toInt().coerceIn(0, n - 2); val j0 = sz.toInt().coerceIn(0, n - 2)
					val fx = (sx - i0).coerceIn(0.0, 1.0); val fz = (sz - j0).coerceIn(0.0, 1.0)
					val f = ground.floors; val k = j0 * n + i0
					walk.heights[i] = ((f[k] * (1 - fx) + f[k + 1] * fx) * (1 - fz) + (f[k + n] * (1 - fx) + f[k + n + 1] * fx) * fz).roundToInt().toShort()
					walk.kinds[i] = ground.kinds[(j0 + fz.roundToInt()) * n + i0 + fx.roundToInt()]
				}
				for (at in needed) if (at !in asked) toAsk += at
				ask()
			}.onFailure { CreateAstronautics.LOGGER.warn("Map: a way's ground failed in {}", dimension, it) }
			done()
		}
	}

	/** What's at ([x], [z]), by the finest that's here of what's been seen (any thread). */
	fun spot(x: Int, z: Int): MapSpot? {
		val finest = finest(x.toLong(), z.toLong(), 1L) ?: return null
		for (level in maxOf(finest, LEVELS.first)..TOP_TILE) {
			val span = LodTiles.span(level); val cell = LodTiles.cell(level)
			val tx = x.toLong().floorDiv(span); val tz = z.toLong().floorDiv(span)
			val ground = here[At(level, tx.toInt(), tz.toInt())] ?: continue
			val k = ((z - tz * span).toDouble() / cell).roundToInt() * LodTiles.SAMPLES + ((x - tx * span).toDouble() / cell).roundToInt()
			return MapSpot(x, z, ground.heights[k].toInt(), ground.blocks[k], ground.biomes[k])
		}
		return null
	}

	companion object {
		/** The pictures' levels: nothing's seen finer than the first, and what's coarser than the last is all in the whole ground's (Profile.land). */
		val LEVELS = 5..11

		/** How many tiles a side a picture's made from, how much coarser one's asked for first, and the coarsest there are. */
		private const val SHARE = 4
		private const val COARSE = 3
		private const val TOP_TILE = 15

		/** How many are asked for at once, and kept. */
		private const val ASKED = 24
		private const val KEPT = 3000

		private val THREAD = Executors.newSingleThreadExecutor { Thread(it, "Astronautics survey map").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
	}
}
