package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.NativeImage
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.MapPicture
import net.kernelpanicsoft.astronautics.map.MapTile
import net.kernelpanicsoft.astronautics.map.MapTile.Companion.SIZE
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.kernelpanicsoft.astronautics.world.MapMove
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import java.lang.Long.toHexString
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** A chunk's columns as the map has them, by their place in it (z then x): read on the client's thread, put in the map on its own. */
class ChunkColumns(val chunkX: Int, val chunkZ: Int, val time: Int) {
	val tops = arrayOfNulls<BlockState>(256)
	val fluids = arrayOfNulls<BlockState>(256)
	val depths = IntArray(256)
	val heights = IntArray(256)
	val biomes = arrayOfNulls<String>(256)
}

/** What's at a place on the map: its height, its top block and its biome. */
class MapSpot(val x: Int, val z: Int, val height: Int, val block: BlockState, val biome: String)

/** Where a map's pictures come from, tile by tile ([MapTextures]): those asked for, now and whenever they change. */
interface MapPictures {
	/** A picture to put on the graphics card (null: there's nothing there), and what it's of. */
	class Ready(val key: MapKey, val image: NativeImage?)

	val ready: ConcurrentLinkedQueue<Ready>

	/** Asks for [key]'s picture, now and whenever it changes, till it's no longer [unwant]ed. */
	fun want(key: MapKey)
	fun unwant(key: MapKey)
}

/**
 * One level's ground as this player's seen it (docs/space.md: The ground's map), in [dir]: its tiles (`0/<x>_<z>.map`) and the pyramid of
 * pictures over them (`<level>/<x>_<z>.pic`). All of its own is done on the map's thread ([THREAD]); from others, [add] and
 * the pictures asked for ([want]) that come back through [ready].
 */
class GroundMap(val dir: Path, private val painter: MapPainter) : MapPictures {
	override val ready = ConcurrentLinkedQueue<MapPictures.Ready>()

	// The map's thread's own.
	private class Held(val tile: MapTile) { var unsaved = false }
	private class HeldPicture(val picture: MapPicture) { var unsaved = false }
	private val tiles = LinkedHashMap<MapKey, Held>(64, 0.75f, true)
	private val pictures = LinkedHashMap<MapKey, HeldPicture>(64, 0.75f, true)
	/** Tiles changed since the pyramid over them was last made, and since they were last drawn. */
	private val stale = LinkedHashSet<MapKey>()
	private val redraw = LinkedHashSet<MapKey>()

	/** What's drawn now: made again as it changes. */
	private val wanted = ConcurrentHashMap.newKeySet<MapKey>()
	@Volatile private var relief = true
	@Volatile private var closed = false
	private var beats = 0

	/** How many columns have been put in it that were news (tests). */
	@Volatile var learned = 0L
		private set

	private val beat = THREAD.scheduleWithFixedDelay({ guarded("beat") { beat() } }, BEAT, BEAT, TimeUnit.MILLISECONDS)

	private inline fun guarded(what: String, action: () -> Unit) {
		try { action() } catch (e: Throwable) { CreateAstronautics.LOGGER.warn("Map: {} failed in {}", what, dir, e) }
	}

	private fun later(what: String, action: () -> Unit) { if (!closed) THREAD.execute { if (!closed) guarded(what, action) } }

	fun add(columns: ChunkColumns) = later("a chunk") {
		val key = MapKey(0, columns.chunkX shr 4, columns.chunkZ shr 4)
		val held = tileAt(key) ?: Held(MapTile()).also { keep(key, it) }
		val x0 = (columns.chunkX and 15) * 16; val z0 = (columns.chunkZ and 15) * 16
		var news = 0
		for (i in 0 until 256) {
			val top = columns.tops[i] ?: continue
			if (held.tile.set((z0 + (i shr 4)) * SIZE + x0 + (i and 15), top, columns.fluids[i]!!, columns.depths[i], columns.heights[i], columns.biomes[i]!!)) news++
		}
		if (news > 0) {
			learned += news
			held.tile.seen(columns.chunkX and 15, columns.chunkZ and 15, columns.time)
			unshared += key
			held.unsaved = true
			stale += key
			redraw += key
			fine -= key; coarse -= key
		}
	}

	override fun want(key: MapKey) { if (wanted.add(key)) later("a picture") { draw(key) } }
	override fun unwant(key: MapKey) { wanted -= key }

	/** Tiles with something new in them of this player's own since they were last taken to be shared ([share]). */
	private val unshared = LinkedHashSet<MapKey>()

	/** Every tile there is and its mark ([MapTile.mark]), told to [answer] (on the map's thread). */
	fun marks(answer: (Map<MapKey, Long>) -> Unit) = later("its tiles' marks") {
		save()
		unshared.clear()
		answer(MapTile.marks(dir.resolve("0")))
	}

	/** Tile [key] as it's kept (null: there's none), told to [answer] (on the map's thread). */
	fun tile(key: MapKey, answer: (ByteArray?) -> Unit) = later("a tile") { answer(tileAt(key)?.tile?.write()) }

	/** A tile with news in it, if there's one that wasn't among the [last] told of, told to [answer] (on the map's thread). */
	fun share(last: Set<MapKey>, answer: (MapKey, ByteArray) -> Unit) = later("a tile to share") {
		val key = unshared.firstOrNull { it !in last } ?: return@later
		unshared -= key
		tileAt(key)?.let { answer(key, it.tile.write()) }
	}

	/** Someone else's tile [key] ([stored]), put in it where that's seen later. */
	fun merge(key: MapKey, stored: ByteArray) = later("another's tile") {
		val held = tileAt(key) ?: Held(MapTile()).also { keep(key, it) }
		if (!held.tile.merge(MapTile.read(stored))) return@later
		held.unsaved = true
		stale += key
		redraw += key
		fine -= key; coarse -= key
	}

	/** Whether slopes are lit: what's drawn is made again if that's news. */
	fun relief(on: Boolean) {
		if (relief == on) return
		relief = on
		later("relief") { redraw += wanted }
	}

	/** What's at block ([x], [z]), told to [answer] (on the map's thread; null if it's not been seen). */
	fun ask(x: Int, z: Int, answer: (MapSpot?) -> Unit) = later("a place") {
		val tile = tileAt(MapKey(0, x shr 8, z shr 8))?.tile
		val i = (z and 255) * SIZE + (x and 255)
		answer(if (tile == null || !tile.seen(i)) null
			else MapSpot(x, z, tile.height(i).toInt(), tile.fluid(i).takeIf { !it.isAir } ?: tile.block(i), tile.biome(i)))
	}

	// (Tiles to walk over: every one that's kept anywhere, and what each is like, the finest few and all of them coarsely. The map's thread's.)
	private var all: HashSet<MapKey>? = null
	private val fine = LinkedHashMap<MapKey, MapWalk>(64, 0.75f, true)
	private val coarse = HashMap<MapKey, MapWalk>()

	private fun everyTile(): Set<MapKey> = all ?: HashSet<MapKey>(tiles.keys).also { set ->
		val folder = dir.resolve("0")
		if (Files.isDirectory(folder)) Files.newDirectoryStream(folder, "*.map").use { files ->
			for (file in files) file.fileName.toString().removeSuffix(".map").split('_').mapNotNull(String::toIntOrNull).takeIf { it.size == 2 }?.let { (x, z) -> set += MapKey(0, x, z) }
		}
		all = set
	}

	/** The ground that's been seen of [walk]'s put in it, where [shape] has it nearest there; [done] once it all is (on the map's thread). */
	fun walk(walk: Walk, shape: PlanetNoise.Shape?, done: () -> Unit) = later("a way's ground") {
		val midX = walk.x0 + walk.wide * walk.cell / 2.0; val midZ = walk.z0 + walk.high * walk.cell / 2.0
		val reachX = (walk.wide * walk.cell + SIZE) / 2.0; val reachZ = (walk.high * walk.cell + SIZE) / 2.0
		val near = ArrayDeque<Pair<MapKey, MapMove>>()
		for (key in everyTile()) {
			val x = key.blockX + SIZE / 2.0; val z = key.blockZ + SIZE / 2.0
			val move = shape?.near(x, z, midX, midZ) ?: MapMove.NONE
			if (abs(move.x(x) - midX) < reachX && abs(move.z(z) - midZ) < reachZ) near += key to move
		}
		val sum = MapWalk.Sum(walk)
		fun some() {
			repeat(WALKED) {
				val (key, move) = near.removeFirstOrNull() ?: run { sum.done(); done(); return }
				val of = if (walk.cell < MapWalk.COARSE) fine else coarse
				val lie = of[key] ?: MapWalk(tileAt(key)?.tile ?: return@repeat, if (walk.cell < MapWalk.COARSE) MapWalk.FINE else MapWalk.COARSE).also { of[key] = it }
				sum.add(key, lie, move)
			}
			while (fine.size > LIES) fine.remove(fine.keys.first())
			trim()
			// (A few at a time: pictures asked for meanwhile come between.)
			later("a way's ground") { some() }
		}
		some()
	}

	/** Everything written, and nothing more taken; [wait]ed for, or on its own time (one opened after it reads it as it's left). */
	fun close(wait: Boolean) {
		beat.cancel(false)
		val done = THREAD.submit {
			if (closed) return@submit
			guarded("closing") { build(); save() }
			closed = true
			while (true) (ready.poll() ?: break).image?.close()
		}
		if (wait) runCatching { done.get(60, TimeUnit.SECONDS) }.onFailure { CreateAstronautics.LOGGER.warn("Map: {} not closed in time", dir, it) }
	}

	// --- The map's thread ---

	private fun beat() {
		if (closed) return
		val now = redraw.filter { it in wanted }
		redraw.clear()
		for (key in now) draw(key)
		if (++beats % BUILD_EVERY == 0) build()
		if (beats % SAVE_EVERY == 0) save()
		trim()
	}

	private fun draw(key: MapKey) {
		if (key !in wanted) return
		val picture = pictureAt(key)
		if (picture == null) { ready += MapPictures.Ready(key, null); return }
		val pixels = MapPainter.light(picture, key.level, relief)
		val image = NativeImage(SIZE, SIZE, false)
		for (i in pixels.indices) image.setPixelRGBA(i % SIZE, i / SIZE, pixels[i])
		ready += MapPictures.Ready(key, image)
	}

	/** The pyramid over what's changed, made again from the bottom up. */
	private fun build() {
		var changed: Set<MapKey> = LinkedHashSet(stale)
		stale.clear()
		for (level in 1..TOP) {
			val over = LinkedHashSet<MapKey>()
			for (key in changed) {
				val child = pictureAt(key) ?: continue
				val parent = key.parent
				val held = pictures[parent] ?: HeldPicture(readPicture(parent) ?: MapPicture()).also { pictures[parent] = it }
				held.picture.shrink(child, key.x and 1, key.z and 1)
				held.unsaved = true
				over += parent
			}
			for (key in over) if (key in wanted) draw(key)
			changed = over
			trim()
		}
	}

	private fun pictureAt(key: MapKey): MapPicture? =
		if (key.level == 0) tileAt(key)?.let { painter.paint(it.tile) }
		else pictures[key]?.picture ?: readPicture(key)?.also { pictures[key] = HeldPicture(it) }

	private fun tileAt(key: MapKey): Held? {
		tiles[key]?.let { return it }
		val stored = stored(key) ?: return null
		val tile = runCatching { MapTile.read(stored) }.onFailure { CreateAstronautics.LOGGER.warn("Map: tile {} unreadable, made again", file(key), it) }.getOrNull() ?: return null
		return Held(tile).also { keep(key, it) }
	}

	private fun keep(key: MapKey, held: Held) { tiles[key] = held; all?.add(key) }

	private fun readPicture(key: MapKey): MapPicture? = stored(key)?.let { runCatching { MapPicture.read(it) }.getOrNull() }

	private fun file(key: MapKey): Path = dir.resolve(key.level.toString()).resolve("${key.x}_${key.z}.${if (key.level == 0) "map" else "pic"}")
	private fun stored(key: MapKey): ByteArray? = file(key).takeIf { Files.exists(it) }?.let { Files.readAllBytes(it) }

	/** [bytes] as [key]'s file, whole or not at all: written beside it, then put in its place. */
	private fun write(key: MapKey, bytes: ByteArray) {
		val file = file(key)
		Files.createDirectories(file.parent)
		val fresh = file.resolveSibling("${file.fileName}.new")
		Files.write(fresh, bytes)
		Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING)
	}

	private fun save() {
		for ((key, held) in tiles) save(key, held)
		for ((key, held) in pictures) save(key, held)
	}
	private fun save(key: MapKey, held: Held) { if (held.unsaved) { write(key, held.tile.write()); held.unsaved = false } }
	private fun save(key: MapKey, held: HeldPicture) { if (held.unsaved) { write(key, held.picture.write()); held.unsaved = false } }

	/** The longest unasked for let go, written first. */
	private fun trim() {
		while (tiles.size > TILES) tiles.entries.first().let { (key, held) -> save(key, held); tiles.remove(key) }
		while (pictures.size > PICTURES) pictures.entries.first().let { (key, held) -> save(key, held); pictures.remove(key) }
	}

	companion object {
		/** The pyramid's top: a pixel of it 1024 blocks. */
		const val TOP = 10

		/** How often (ms) what's changed is drawn again; and every how many of those the pyramid's made again and all of it saved. */
		private const val BEAT = 400L
		private const val BUILD_EVERY = 6
		private const val SAVE_EVERY = 50

		/** How many tiles and pictures are kept in memory (some 600 and 400 KB each). */
		private const val TILES = 48
		private const val PICTURES = 48

		/** How many tiles of a way's ground are read at a time, and kept as finely as it's walked. */
		private const val WALKED = 6
		private const val LIES = 400

		private val THREAD = Executors.newSingleThreadScheduledExecutor { Thread(it, "Astronautics map").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

		/** Where [level]'s map is kept, or that of the same world's [dimension]: its world's folder, or for a server's the game's, by which world of it this is (its seed, hashed). */
		fun folder(level: ClientLevel, dimension: ResourceKey<Level> = level.dimension()): Path {
			val base = VoxelLod.storeBase("map").let { if (Minecraft.getInstance().singleplayerServer != null) it else it.resolve(toHexString(VoxelLod.biomeSeed(level))) }
			return base.resolve(dimension.location().toString().replace(':', '_').replace('/', '_'))
		}

		fun open(level: ClientLevel): GroundMap = GroundMap(folder(level), MapPainter(level.registryAccess().registryOrThrow(Registries.BIOME)))
	}
}
