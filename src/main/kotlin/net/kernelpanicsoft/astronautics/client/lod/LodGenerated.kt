package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.LodMapper
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.space.FarCaves
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.world.MapMove
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import org.joml.Vector3f
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The voxel LOD where nothing's been seen, made from the planet's own generator (docs/space.md: voxels all the way out):
 * a section at any level from the far-terrain tile of the same place and level (LodTiles: its 33 × 33 samples, a cell
 * a voxel), each voxel column the highest ground of its cell's corners (as Voxy's mip keeps the most solid), the blocks
 * the dimension's surface rules put there (its top, filler, below; stone where they weren't asked), the fluid over it,
 * lit by the sky (less with water's depth), and what stands on it: near, its features' own voxels where they are; far,
 * a column so high of its tops' block (a wood's leaves), or past [CANOPY_TOP] only the ground's top that block. Tiles are asked for from the server (a few at a time) and kept (the least
 * lately used let go past [KEPT]).
 */
class LodGenerated(private val dimension: String) {
	private data class TileKey(val level: Int, val tx: Int, val tz: Int)

	/** A tile as it's drawn from: its samples, and per voxel column (32 × 32) what's there, in [mapper]'s ids. */
	private class Gen(val samples: LodTiles.Samples, val tile: LodTiles.Tile) {
		@Volatile var columns: Columns? = null
		@Volatile var sampled: Sampled? = null
		@Volatile var used = 0L
	}

	/** Voxels of a feature in a column: from [y] (in voxels) up, [length] of [block], filled so high ([fill]). */
	private class Run(val y: Int, val length: Int, val fill: Int, val block: Int)

	/**
	 * A tile's voxel columns: ground top, fluid top (wet or not), the fluid's block, biome, top/filler/below blocks; what
	 * stands on each (how high over it, its block: 0 nothing), its features' voxels (null none), and what's hollow under it (null nothing).
	 */
	private class Columns(val top: IntArray, val fluidTop: IntArray, val fluid: IntArray, val biome: IntArray, val blocks: Array<IntArray>,
			val canopy: IntArray, val canopyBlock: IntArray, val runs: Array<List<Run>?>, val hollows: Array<List<FarCaves.Hollow>?>) {
		constructor() : this(IntArray(SIZE * SIZE), IntArray(SIZE * SIZE), IntArray(SIZE * SIZE), IntArray(SIZE * SIZE), Array(3) { IntArray(SIZE * SIZE) },
			IntArray(SIZE * SIZE), IntArray(SIZE * SIZE), arrayOfNulls(SIZE * SIZE), arrayOfNulls(SIZE * SIZE))

		/** Column [n]'s surface: its fluid's, or its ground's. */
		fun surface(n: Int): Int = if (fluid[n] != 0) maxOf(top[n], fluidTop[n]) else top[n]
	}

	/** A tile's samples ([LodTiles.SAMPLES] a side) in a mapper's ids: how high each's surface is (its fluid's, or its ground's) and its ground, its fluid (0: dry), biome, and blocks as [Columns] has them. */
	private class Sampled(val surface: IntArray, val floor: IntArray, val fluid: IntArray, val biome: IntArray, val blocks: Array<IntArray>)

	private val tiles = ConcurrentHashMap<TileKey, Gen>()
	/** Tiles wanted, not yet asked for: asked for the nearest first (see [tick]), not as they came. */
	private val wanted = ConcurrentHashMap.newKeySet<TileKey>()
	private val asked = ConcurrentHashMap.newKeySet<TileKey>()
	private val inFlight = AtomicInteger()
	@Volatile private var clock = 0L
	private var lastHere: Pair<Long, Long>? = null
	/**
	 * The planet's map ([tick]'s; none, not a planet): it goes on at its edges as they join (MapMove), so a section past one (or across
	 * it) is made of the map's own tiles, a column at a time, each from where it really is. Only the map's tiles are made.
	 */
	@Volatile
	var shape: PlanetNoise.Shape? = null

	/** Where the camera was at the last [tick] (blocks), what's wanted's ranked from. */
	private var camX = 0.0
	private var camZ = 0.0
	private var camHeight = 0.0

	/** The planet's radius, and the way the camera's looking, along the map's east, up and south. */
	private var radius = 1.0e9
	private var lookX = 0.0
	private var lookY = -1.0
	private var lookZ = 0.0

	/** Tiles asked for, and how soon the server's been told each is wanted. */
	private val told = HashMap<TileKey, Double>()

	/** How many tiles are here, and wanted or on their way (for tests). */
	val count: Int get() = tiles.size
	val pending: Int get() = wanted.size + inFlight.get()

	fun awaits(tile: LodTiles.Tile): Boolean = TileKey(tile.level, tile.tx.toInt(), tile.tz.toInt()) in asked

	/** A tile come from the server. */
	fun arrived(tile: LodTiles.Tile) {
		val key = TileKey(tile.level, tile.tx.toInt(), tile.tz.toInt())
		if (asked.remove(key)) inFlight.decrementAndGet()
		// (As if used now: else, once there are [KEPT], it'd be the least lately used, and let go of before it's drawn, and asked for again without end.)
		tiles[key] = Gen(tile.samples(), tile).also { it.used = clock }
	}

	/** Whether it's a globe seen from space: made by how coarse it looks, wherever that is ([rank]). */
	private var space = false

	/** Tiles' middles on their planet's globe (its radius 1), for [rank]: where they are doesn't change. */
	private val middles = HashMap<TileKey, DoubleArray>()
	private val under = DoubleArray(3)

	/**
	 * Tiles wanted asked for (render thread), a few at a time, the nearest first (from the camera over
	 * [cx], [cz] on the map, [height] over its sea: [rank], so the ground by the player isn't left behind those far off asked for
	 * before); the least lately used let go past [KEPT]. Those under the camera at every level from [least] up to [top] (and round
	 * it, up to level 4) wanted at once, before the tree
	 * comes down to them: its walk down is a tile a level, and this way they're there as it comes.
	 */
	fun tick(cx: Double, cz: Double, top: Int, height: Double, least: Int, radius: Double, look: Vector3f, space: Boolean = false) {
		this.space = space
		if (middles.size > MIDDLES) middles.clear()
		clock++
		this.radius = radius
		lookX = look.x.toDouble(); lookY = look.y.toDouble(); lookZ = look.z.toDouble()
		camX = cx; camZ = cz; camHeight = maxOf(0.0, height)
		shape?.globe?.toGlobe(cx, cz, under)
		val here = cx.toLong().floorDiv(SIZE.toLong()) to cz.toLong().floorDiv(SIZE.toLong())
		if (here != lastHere) {
			lastHere = here
			for (level in top downTo least) {
				val span = SIZE.toLong() shl level
				val tx = cx.toLong().floorDiv(span).toInt(); val tz = cz.toLong().floorDiv(span).toInt()
				val r = if (level <= 4) 1 else 0
				for (dx in -r..r) for (dz in -r..r) {
					val k = TileKey(level, tx + dx, tz + dz)
					if (!tiles.containsKey(k) && k !in asked && onMap(k)) wanted += k
				}
			}
		}
		val room = IN_FLIGHT - inFlight.get()
		if (room > 0 && wanted.isNotEmpty()) {
			val nearest = wanted.sortedBy(::rank)
			// (Far more than there's time for (flown over fast): the least of them let go, asked for again if they're still to be drawn.)
			if (nearest.size > WANTED) for (key in nearest.subList(WANTED / 2, nearest.size)) wanted -= key
			for (key in nearest.take(room)) {
				wanted -= key
				if (tiles.containsKey(key) || !asked.add(key)) continue
				inFlight.incrementAndGet()
				AstronauticsNetwork.toServer(LodTiles.Ask(dimension, key.level, key.tx.toLong(), key.tz.toLong(), rank(key).also { told[key] = it }))
			}
		}
		// (Those on their way wanted sooner or later than they were, as it's moved and turned: the server's told.)
		if (clock % AGAIN == 0L) {
			told.keys.retainAll(asked)
			for ((key, was) in told) {
				val now = rank(key)
				if (abs(now - was) <= CHANGED * was) continue
				told[key] = now
				AstronauticsNetwork.toServer(LodTiles.Sooner(dimension, key.level, key.tx.toLong(), key.tz.toLong(), now))
			}
		}
		if (tiles.size > KEPT) {
			// (When each was last used, as it stands now: they're used on other threads while this sorts.)
			val used = tiles.entries.map { it.key to it.value.used }
			used.sortedBy { it.second }.take(tiles.size - KEPT).forEach { tiles.remove(it.first) }
		}
	}

	/** Where [key]'s tile is (for tests): here, asked for, wanted (how many wanted are asked for before it, of how many), or none of these. */
	fun state(key: LodKey): String {
		val tk = TileKey(key.level, key.x, key.z)
		return when {
			tiles.containsKey(tk) -> "here"
			tk in asked -> "asked (${inFlight.get()} out)"
			tk in wanted -> "wanted, ${wanted.count { rank(it) < rank(tk) }} before it of ${wanted.size}"
			else -> "not asked"
		}
	}

	/** What the level-[level] far terrain has at block column ([x], [z]) (for tests): its biome, surface block and ground's top; null if its tile isn't here. */
	fun columnAt(level: Int, x: Int, z: Int, mapper: LodMapper): String? {
		val span = SIZE shl level
		val key = LodKey(dimension, level, x.floorDiv(span), 0, z.floorDiv(span))
		val c = columnsOf(key, mapper, false) ?: return null
		val n = (z.mod(span) shr level) * SIZE + (x.mod(span) shr level)
		return "${mapper.biomeName(c.biome[n])}, ${mapper.state(c.blocks[0][n])}, top ${c.top[n]}${if (c.fluid[n] != 0) ", fluid to ${c.fluidTop[n]}" else ""}"
	}

	/**
	 * How soon [key]'s tile is wanted, least first: the nearest (to its nearest edge, the short way round where the map
	 * wraps), a coarser one before the finer ones as near, since those are only drawn once it's there; and what's looked at
	 * before what's off to the side, or behind, or past the planet's edge. By its distance over its width's root: by its size
	 * on screen alone, ground far off would come as soon as the ground by the player, and leave a gap there. From space there's none by the
	 * player: by its size on screen alone, on the globe itself (by a folded map's corners what's near on it is far on the map), so what
	 * looks coarsest is made finer first, and its edges aren't left till last.
	 */
	private fun rank(key: TileKey): Double {
		val span = (SIZE.toLong() shl key.level).toDouble()
		val mx = (key.tx + 0.5) * span; val mz = (key.tz + 0.5) * span
		val globe = shape?.globe
		if (space && globe != null) {
			val middle = middles.getOrPut(key) { DoubleArray(3).also { globe.toGlobe(mx, mz, it) } }
			val up = radius + camHeight
			val x = radius * middle[0] - up * under[0]; val y = radius * middle[1] - up * under[1]; val z = radius * middle[2] - up * under[2]
			return maxOf(sqrt(x * x + y * y + z * z) - span / 2, camHeight, 1.0) / span
		}
		// (Where the four of them are that make up the next coarser: they're only drawn together (LodTree's children), so each as soon
		// as the nearest. Each by itself, one behind or past the horizon would be left till last, and what's underfoot stay coarse with it.)
		val wide = 2.0 * span
		val fx = (key.tx.floorDiv(2) + 0.5) * wide; val fz = (key.tz.floorDiv(2) + 0.5) * wide
		val move = shape?.near(fx, fz, camX, camZ) ?: MapMove.NONE
		val ox = move.x(fx) - camX; val oz = move.z(fz) - camZ
		val dx = maxOf(0.0, abs(ox) - wide / 2); val dz = maxOf(0.0, abs(oz) - wide / 2)
		val near = sqrt((dx * dx + dz * dz + camHeight * camHeight) / span)
		// (Under the camera, or round it: wherever it's looking.)
		if (dx == 0.0 && dz == 0.0 && camHeight < span) return near
		// (Its middle from the camera, on the planet's sphere, as it's drawn: voxels.vsh.)
		val lambda = ox / radius; val phi = -oz / radius
		val x = radius * cos(phi) * sin(lambda); val z = -radius * sin(phi)
		val y = radius * cos(phi) * cos(lambda) - radius - camHeight
		val cos = (x * lookX + y * lookY + z * lookZ) / sqrt(x * x + y * y + z * z).coerceAtLeast(1.0e-6)
		val aside = 1.0 + 2.0 * sqrt(((1.0 - cos) / 2.0).coerceIn(0.0, 1.0))
		// (Wholly past the horizon, and any mountain over it.)
		val edge = acos((radius / (radius + camHeight)).coerceIn(-1.0, 1.0)) + acos(radius / (radius + PEAKS)) + wide / radius
		return near * aside * if (sqrt(lambda * lambda + phi * phi) > edge) UNSEEN else 1.0
	}

	/** Whether tile [k] has any of the map in it (all of it, not a planet). */
	private fun onMap(k: TileKey): Boolean {
		val span = SIZE.toLong() shl k.level
		return shape?.touches(k.tx * span, k.tz * span, span) != false
	}

	/** Whether tile [k] is wholly on the map (all of it, not a planet): its columns all its own. */
	private fun withinMap(k: TileKey): Boolean {
		val span = SIZE.toLong() shl k.level
		return shape?.within(k.tx * span, k.tz * span, span) != false
	}

	private fun gen(key: LodKey, ask: Boolean): Gen? = gen(TileKey(key.level, key.x, key.z), ask)

	private fun gen(tk: TileKey, ask: Boolean): Gen? {
		val g = tiles[tk]
		if (g == null) { if (ask && tk !in asked) wanted += tk; return null }
		g.used = clock
		return g
	}

	/**
	 * [key]'s voxels as seen from orbit ([finest]: how finely what's at a place has been, null: it hasn't; [skip]: columns not wanted), however fine it is itself: each
	 * column's from the tile of the level it's been seen at, its height between its samples' (a slope, not steps as wide as they're apart), all else the
	 * nearest's. Its child mask what's to be seen of it, none past the level [SMOOTH] (nothing more to see). Null if a tile's not here yet (asked for, if [ask]);
	 * no voxels if none of it's been seen.
	 */
	fun surveyed(key: LodKey, mapper: LodMapper, ask: Boolean, skip: BooleanArray?, finest: (Long, Long) -> Int?): Surveyed? {
		val v = 1L shl key.level
		val span = SIZE * v
		val c = Columns()
		val known = BooleanArray(SIZE * SIZE)
		var missing = false
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val k = j * SIZE + i
			if (skip != null && skip[k]) continue
			val bx = key.x * span + i * v + v / 2; val bz = key.z * span + j * v + v / 2
			val move = shape?.onto(bx, bz) ?: MapMove.NONE
			val x = move.blockX(bx); val z = move.blockZ(bz)
			val level = maxOf(finest(x, z) ?: continue, key.level)
			val wide = SIZE.toLong() shl level
			val tk = TileKey(level, x.floorDiv(wide).toInt(), z.floorDiv(wide).toInt())
			val s = gen(tk, ask)?.let { sampled(it, mapper) }
			if (s == null) { missing = true; continue }
			known[k] = true
			val fx = x.mod(wide).toDouble() / (1L shl level); val fz = z.mod(wide).toDouble() / (1L shl level)
			val ix = fx.toInt(); val iz = fz.toInt()
			val at = iz * LodTiles.SAMPLES + ix
			val near = at + (if (fx - ix >= 0.5) 1 else 0) + if (fz - iz >= 0.5) LodTiles.SAMPLES else 0
			val north = s.surface[at] + (s.surface[at + 1] - s.surface[at]) * (fx - ix)
			val south = s.surface[at + LodTiles.SAMPLES] + (s.surface[at + LodTiles.SAMPLES + 1] - s.surface[at + LodTiles.SAMPLES]) * (fx - ix)
			c.fluid[k] = s.fluid[near]
			if (s.fluid[near] != 0) { c.fluidTop[k] = s.surface[near]; c.top[k] = s.floor[near] } else c.top[k] = (north + (south - north) * (fz - iz)).roundToInt()
			c.biome[k] = s.biome[near]
			for (l in 0 until 3) c.blocks[l][k] = s.blocks[l][near]
		}
		if (missing) return null
		if (known.none { it }) return Surveyed(null, known, 0)
		val y0 = key.y * span
		val voxels = LongArray(LodFormat.VOLUME) { LodFormat.OPEN_AIR }
		var lowest = Int.MAX_VALUE
		for (k in known.indices) if (known[k]) {
			lowest = minOf(lowest, c.top[k])
			for (y in 0 until SIZE) voxels[LodFormat.index(k % SIZE, y, k / SIZE)] = voxel(c, k, y0 + y * v, v.toInt())
		}
		// (What's not known as low as the lowest beside it: its children there, if any, are those of what's seen.)
		for (k in known.indices) if (!known[k]) c.top[k] = lowest
		return Surveyed(voxels, known, if (key.level > SMOOTH || skip != null) mask(c, key.level, y0, v.toInt()) else 0)
	}

	/** A section as [surveyed]: its voxels (null: none of it's been), which of its columns have, and its child mask. */
	class Surveyed(val voxels: LongArray?, val known: BooleanArray, val mask: Int)

	private fun sampled(g: Gen, mapper: LodMapper): Sampled {
		g.sampled?.let { return it }
		val s = g.samples
		val n = LodTiles.SAMPLES * LodTiles.SAMPLES
		val fluids = g.tile.fluids.map { mapper.block(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(it)).defaultBlockState()) }
		val states = g.tile.blocks.map { mapper.block(Block.stateById(it)) }
		val biomes = g.tile.palette.map { mapper.biome(it) }
		val fluid = IntArray(n) { k -> if (s.fluidTops[k] > s.heights[k]) fluids.getOrElse((s.fluids[k].toInt() and 0xFF) - 1) { 0 } else 0 }
		val blocks = Array(3) { l -> IntArray(n) { k ->
			val stands = if (l == 0 && fluid[k] == 0) s.canopy[k].toInt() and 0xFF else 0
			val at = if (stands != 0) stands else s.surface[l][k].toInt() and 0xFF
			if (at != 0) states[at - 1] else mapper.block(fallback(l, fluid[k] != 0))
		} }
		return Sampled(IntArray(n) { (if (fluid[it] != 0) s.fluidTops[it] else s.heights[it]).toInt() }, IntArray(n) { s.heights[it].toInt() }, fluid,
			IntArray(n) { biomes.getOrElse(s.biomes[it].toInt() and 0xFF) { 0 } }, blocks).also { g.sampled = it }
	}

	/** [key]'s generated voxels and child mask, in [mapper]'s ids; null if its tile isn't here yet (asked for, if [ask]). */
	fun section(key: LodKey, mapper: LodMapper, ask: Boolean = true): Pair<LongArray, Int>? {
		val c = columnsOf(key, mapper, ask) ?: return null
		val v = 1 shl key.level
		val y0 = key.y.toLong() * SIZE * v
		val voxels = LongArray(LodFormat.VOLUME)
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val n = j * SIZE + i
			for (k in 0 until SIZE) voxels[LodFormat.index(i, k, j)] = voxel(c, n, y0 + k.toLong() * v, v)
			// (Caves cut into it, whole voxels of dark air; its rock, never its water.)
			c.hollows[n]?.forEach { h ->
				for (y in maxOf(h.y - key.y * SIZE, 0) until minOf(h.y + h.length - key.y * SIZE, SIZE)) {
					val at = LodFormat.index(i, y, j)
					if (LodFormat.block(voxels[at]) != 0 && LodFormat.block(voxels[at]) != c.fluid[n]) voxels[at] = LodFormat.voxel(0, 0, h.light, 0)
				}
			}
			c.runs[n]?.let { stand(voxels, it, i, j, key.y * SIZE, c.biome[n]) }
		}
		return voxels to mask(c, key.level, y0, v)
	}

	/**
	 * A column's features ([runs]) put into a section's [voxels] at ([i], [j]), its lowest voxel the [first]: where there's
	 * air, or a fluid (ice), or ground not so high in its voxel; lit by the sky themselves (one with gaps is lit by its own
	 * light), the air under them shaded a little.
	 */
	private fun stand(voxels: LongArray, runs: List<Run>, i: Int, j: Int, first: Int, biome: Int) {
		var under = SIZE
		for (r in runs) for (y in maxOf(r.y - first, 0) until minOf(r.y + r.length - first, SIZE)) {
			val at = LodFormat.index(i, y, j)
			val was = voxels[at]
			val fill = LodFormat.fill(was)
			val over = LodFormat.block(was) == 0 || LodFormat.sky(was) != 0 || (fill != 0 && (r.fill == 0 || r.fill > fill))
			if (over) voxels[at] = LodFormat.withFill(LodFormat.voxel(r.block, biome, 15, 0), r.fill)
			under = minOf(under, y)
		}
		// (Nothing here nor over it: they're all below.)
		if (under == SIZE && runs.none { it.y >= first + SIZE }) return
		for (y in 0 until under) { val at = LodFormat.index(i, y, j); if (LodFormat.block(voxels[at]) == 0) voxels[at] = LodFormat.voxel(0, 0, SHADED, 0) }
	}

	/**
	 * [key]'s columns: its tile's, if it's wholly on the map; else (past an edge, or across one) each column the one
	 * really there, from the map's own tiles (the one its middle's in, where the map's width isn't a whole number of
	 * them), what stands on it turned as it is past a fold. Null if any tile's not here yet (asked for, if [ask]).
	 */
	private fun columnsOf(key: LodKey, mapper: LodMapper, ask: Boolean): Columns? {
		val own = TileKey(key.level, key.x, key.z)
		val m = shape
		if (m == null || withinMap(own)) return gen(own, ask)?.let { columns(it, mapper, key.level) }
		val span = SIZE.toLong() shl key.level
		val v = 1L shl key.level
		val from = HashMap<TileKey, Columns?>()
		val out = Columns()
		var missing = false
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val bx = key.x * span + i * v + v / 2; val bz = key.z * span + j * v + v / 2
			val move = m.onto(bx, bz)
			val wx = move.blockX(bx); val wz = move.blockZ(bz)
			val tk = TileKey(key.level, wx.floorDiv(span).toInt(), wz.floorDiv(span).toInt())
			val c = from.getOrPut(tk) { gen(tk, ask)?.let { columns(it, mapper, key.level) } }
			if (c == null) { missing = true; continue }
			val at = ((wz - tk.tz * span) / v).toInt() * SIZE + ((wx - tk.tx * span) / v).toInt()
			val k = j * SIZE + i
			out.top[k] = c.top[at]; out.fluidTop[k] = c.fluidTop[at]; out.fluid[k] = c.fluid[at]; out.biome[k] = c.biome[at]
			for (l in 0 until 3) out.blocks[l][k] = c.blocks[l][at]
			out.canopy[k] = c.canopy[at]; out.canopyBlock[k] = c.canopyBlock[at]
			out.runs[k] = if (move.turned) c.runs[at]?.map { Run(it.y, it.length, it.fill, mapper.turned(it.block)) } else c.runs[at]
			out.hollows[k] = c.hollows[at]
		}
		return if (missing) null else out
	}

	/**
	 * Column [n]'s voxel from [yb], [v] blocks tall, its top where the column's is ([LodFormat.fill]: a voxel's 32nds, a
	 * block or finer up to 32-block voxels, so a plain lies at one height at every level; coarser, its height rounded
	 * down to a 32nd, the same for every column: to the nearest, a low plain could be hundreds of blocks up, over whoever's on it). Under the ground's surface, ground (its surface block if its top's
	 * the surface, its filler just under, rock further down); over it, a fluid's surface higher (the sea, a lake) makes it
	 * fluid up to there (so a coarse voxel holding the sea's floor and the water over it is the water, seen from above
	 * as it is: the floor's under it), lit by how deep it is; over that, what stands on it, as high as it does; else air.
	 */
	private fun voxel(c: Columns, n: Int, yb: Long, v: Int): Long {
		val q = maxOf(1, v / 32).toLong()
		fun quantized(y: Long) = y.floorDiv(q) * q
		// (Wet or not decided before rounding: rounded alike, shallow water and its floor would meet and the coast go.)
		val fluid = if (c.fluid[n] != 0 && c.fluidTop[n] > c.top[n]) quantized(c.fluidTop[n] + 1L) else null
		val ground = quantized(c.top[n] + 1L).let { if (fluid != null) minOf(it, fluid - q) else it }
		val yt = yb + v
		val canopy = if (c.canopy[n] != 0) quantized(c.surface(n) + 1L + c.canopy[n]) else Long.MIN_VALUE
		if (canopy > yb && yt > (fluid ?: ground)) {
			return LodFormat.withFill(LodFormat.voxel(c.canopyBlock[n], c.biome[n], 15, 0), if (canopy >= yt) 0 else ((canopy - yb) * 32 / v).toInt())
		}
		return when {
			yt <= ground -> {
				// (Ground above this voxel's top: its surface block where that's the surface, filler just under, rock below.)
				val over = ground - yt
				val block = when {
					over == 0L -> c.blocks[0][n]
					over < (if (v >= 4) v / 2 else 0) + 3 -> c.blocks[1][n]
					else -> c.blocks[2][n]
				}
				LodFormat.voxel(block, c.biome[n], 0, 0)
			}
			fluid != null && yb < fluid -> {
				val fill = if (fluid >= yt) 0 else ((fluid - yb) * 32 / v).toInt()
				LodFormat.withFill(LodFormat.voxel(c.fluid[n], c.biome[n], (16 - (fluid - yb)).toInt().coerceIn(0, 15), 0), fill)
			}
			yb < ground -> LodFormat.withFill(LodFormat.voxel(c.blocks[0][n], c.biome[n], 0, 0), ((ground - yb) * 32 / v).toInt())
			else -> LodFormat.OPEN_AIR
		}
	}

	/**
	 * Which of a level-[level] section's children (from [y0], voxels [v] blocks) can be seen, at their size or any finer
	 * (a column's top at every level where it is, but for rounding to a 32nd of a coarse voxel): those whose height comes within that of
	 * the span from some column's surface down to the lowest of its and its neighbours' (a cliff's face, or just its top),
	 * its floor's under a fluid (seen through it); and half a voxel more either way (one at the section's sides), for what's finer than this level has it, or past its side.
	 * None wholly buried or empty. (What stands on it reckoned in: finer, its features are each in their place, so up to
	 * [STANDING] over it wherever any does.)
	 */
	private fun mask(c: Columns, level: Int, y0: Long, v: Int): Int {
		if (level == 0) return 0
		val grounds = LongArray(SIZE * SIZE) { n -> c.surface(n).toLong() }
		val stood = c.canopyBlock.any { it != 0 }
		val tops = LongArray(SIZE * SIZE) { n -> maxOf(grounds[n] + maxOf(c.canopy[n], if (stood) STANDING else 0), c.runs[n]?.maxOf { (it.y + it.length) * v.toLong() } ?: Long.MIN_VALUE) }
		var mask = 0
		for (slot in 0 until 8) {
			val dx = slot and 1; val dz = (slot shr 1) and 1; val dy = (slot shr 2) and 1
			val bottom = y0 + dy * 16L * v
			val top = bottom + 16L * v - 1
			search@ for (j in dz * 16 until dz * 16 + 16) for (i in dx * 16 until dx * 16 + 16) {
				val n = j * SIZE + i
				var low = grounds[n]
				if (i > 0) low = minOf(low, grounds[n - 1]); if (i < SIZE - 1) low = minOf(low, grounds[n + 1])
				if (j > 0) low = minOf(low, grounds[n - SIZE]); if (j < SIZE - 1) low = minOf(low, grounds[n + SIZE])
				if (c.fluid[n] != 0) low = minOf(low, c.top[n].toLong())
				// (Down to the bottom of what's hollow under it; as far as that might be, where only what's finer knows.)
				else if (level > LodTiles.HOLLOW) low -= FarCaves.DEEP
				c.hollows[n]?.let { low = minOf(low, it.first().y * v.toLong()) }
				val slack = if (i == 0 || j == 0 || i == SIZE - 1 || j == SIZE - 1) v.toLong() else maxOf(1L, v / 2L)
				if (tops[n] + slack >= bottom && low - slack <= top) { mask = mask or (1 shl slot); break@search }
			}
		}
		return mask
	}

	/**
	 * [g]'s voxel columns in [mapper]'s ids (made once). Each column all one sample's, never a blend (so its contours,
	 * coast and palette agree: a plain stays at its height, a cliff's foot and top stay where they are with no ledge made
	 * halfway, the shore's sand where the shore is): at level 0 its own block's (its cell's first corner is its block);
	 * coarser, its cell's corner whose ground's nearest their mean (what's over most of it), the lower of two as near (so
	 * hills and coasts don't grow level by level). Its ground, fluid (and its top), biome and surface blocks that one's.
	 */
	private fun columns(g: Gen, mapper: LodMapper, level: Int): Columns {
		g.columns?.let { return it }
		val s = g.samples
		val t = g.tile
		val n = LodTiles.SAMPLES
		val out = Columns()
		val top = out.top; val fluidTop = out.fluidTop; val fluid = out.fluid; val biome = out.biome; val blocks = out.blocks
		val fluids = t.fluids.map { mapper.block(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(it)).defaultBlockState()) }
		val states = t.blocks.map { Block.stateById(it) }
		val ids = HashMap<BlockState, Int>()
		fun id(s: BlockState) = ids.getOrPut(s) { mapper.block(s) }
		val biomes = t.palette.map { mapper.biome(it) }
		val heights = floored(s, LodTiles.cell(level).toInt())
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val k = j * SIZE + i
			val corners = intArrayOf(j * n + i, j * n + i + 1, (j + 1) * n + i, (j + 1) * n + i + 1)
			val here = if (level == 0) corners[0] else {
				val mean = corners.sumOf { heights[it] } / 4.0
				corners.sortedWith(compareBy({ abs(heights[it] - mean) }, { heights[it] })).first()
			}
			top[k] = heights[here]
			val wet = s.fluids[here] != 0.toByte()
			if (wet) { fluid[k] = fluids[(s.fluids[here].toInt() and 0xFF) - 1]; fluidTop[k] = s.fluidTops[here].toInt() }
			biome[k] = biomes.getOrElse(s.biomes[here].toInt() and 0xFF) { 0 }
			for (l in 0 until 3) {
				val at = s.surface[l][here].toInt() and 0xFF
				blocks[l][k] = id(if (at != 0) states[at - 1] else fallback(l, wet))
			}
			val stands = s.canopy[here].toInt() and 0xFF
			if (stands != 0) {
				out.canopyBlock[k] = id(states[stands - 1])
				if (level <= CANOPY_TOP) out.canopy[k] = s.canopyHeights[here].toInt() and 0xFF
				else if (!wet) blocks[0][k] = out.canopyBlock[k]
			}
		}
		for ((column, runs) in s.runs.groupBy { it.column }) out.runs[column] = runs.map { Run(it.y, it.length, it.fill, id(states[it.block])) }
		for ((column, hollows) in s.hollows.groupBy { it.column }) out.hollows[column] = hollows
		return out.also { g.columns = it }
	}

	/**
	 * [s]'s grounds' heights, those under a fluid falling away from the ones beside them no steeper than [STEEPEST] (its
	 * samples [cell] blocks apart): a cave's mouth in a sea's floor, tens of blocks straight down and a few across, is a
	 * dip, as deep at every level (a coarser one, sampled past it, wouldn't have what's at its bottom, and it'd be seen
	 * through to the sky).
	 */
	private fun floored(s: LodTiles.Samples, cell: Int): IntArray {
		val n = LodTiles.SAMPLES
		val out = IntArray(n * n) { s.heights[it].toInt() }
		if (s.fluids.all { it == 0.toByte() }) return out
		val fall = STEEPEST * cell
		fun from(k: Int, beside: Int) {
			// (Beside land, from the shore at its foot, not from its top.)
			if (s.fluids[k] != 0.toByte()) out[k] = maxOf(out[k], minOf(out[beside], s.fluidTops[k].toInt()) - fall)
		}
		for (j in 0 until n) for (i in 0 until n) { if (i > 0) from(j * n + i, j * n + i - 1); if (j > 0) from(j * n + i, j * n + i - n) }
		for (j in n - 1 downTo 0) for (i in n - 1 downTo 0) { if (i < n - 1) from(j * n + i, j * n + i + 1); if (j < n - 1) from(j * n + i, j * n + i + n) }
		return out
	}

	/** Where the surface rules weren't asked (another generator): grass (sand under a fluid), dirt, stone. */
	private fun fallback(layer: Int, wet: Boolean): BlockState = when (layer) {
		0 -> if (wet) Blocks.SAND.defaultBlockState() else Blocks.GRASS_BLOCK.defaultBlockState()
		1 -> if (wet) Blocks.SAND.defaultBlockState() else Blocks.DIRT.defaultBlockState()
		else -> Blocks.STONE.defaultBlockState()
	}

	companion object {
		/** Tiles kept, and asked for at once. */
		val KEPT: Int = Integer.getInteger("astronautics.lod.tiles", 6000)
		const val IN_FLIGHT = 48

		/** How often (frames) those on their way are ranked again, and by how much of itself a rank's to have changed for the server to be told. */
		private const val AGAIN = 20L
		private const val CHANGED = 0.25

		/** The highest ground reckoned to show over a horizon (blocks), and how many times as long what's past it waits. */
		private const val PEAKS = 1500.0
		private const val UNSEEN = 10.0

		/** The finest level what's been [surveyed] is drawn at: voxels of 4 blocks, its slopes' steps. */
		private const val SMOOTH = 2

		/** How many tiles' middles are kept at most. */
		private const val MIDDLES = 20_000

		/** The most tiles left wanted (not yet asked for): past it, half of it kept. */
		private const val WANTED = 4000

		/** The highest level (voxels of 8 blocks) what stands on the ground stands up from it: coarser, it's lower than a voxel's worth, only its colour's seen. */
		const val CANOPY_TOP = 3

		/** The steepest a floor under a fluid falls (blocks a block). */
		private const val STEEPEST = 3

		/** The highest most of what stands on the ground stands (blocks). */
		private const val STANDING = 32

		/** The sky's light under a tree. */
		private const val SHADED = 12
	}
}
