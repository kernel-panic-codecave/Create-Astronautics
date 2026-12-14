package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * A planet's far terrain (docs/space.md: from orbit, LOD; the planet ↔ space boundary: no chunks raced high up), in a
 * pyramid of tiles: each [CELLS] cells square, sampled at its corners ([SAMPLES] a side: neighbours share their edges),
 * a cell [BASE] block at level 0 and twice as big each level up. Each sample its ground's height, the fluid on it and
 * how high (if any), and its biome: read from the surface level's own generator without making a chunk
 * (ColumnSampler), on low-priority threads, kept in the world's folder, and sent to a client that asks for it (one in
 * that level: LodTerrain draws them). Sampled where the planet wraps, round it: a tile past its edge is the far side's.
 */
object LodTiles {
	/** A tile's cells a side, and its samples (its corners: one more). */
	const val CELLS = 32
	const val SAMPLES = CELLS + 1

	/** A cell's side at level 0 (blocks): a block, next to the loaded chunks. */
	const val BASE = 1

	/** The highest level (a tile some 33 million blocks across: past any planet's surface). */
	const val TOP = 20

	/** How the kept tiles are laid out (one kept in an older one is made again: 2, level 0 a block a cell). */
	private const val FORMAT = 2

	/** A tile's side (blocks) at [level]. */
	fun span(level: Int): Long = CELLS.toLong() * BASE shl level

	/** A cell's side (blocks) at [level]. */
	fun cell(level: Int): Long = BASE.toLong() shl level

	/**
	 * A tile as sent: its level ([dimension]), its [level] and place ([tx], [tz]: its lowest corner at tx, tz times its
	 * span); its biomes' names ([palette]) and fluids' ([fluids]); and its samples, deflated, [SAMPLES] squared of them row
	 * by row (z, then x), each its ground's height and its fluid's top (two bytes each), its biome and its fluid (one past
	 * its index; 0 none).
	 */
	@Serializable
	data class Tile(val dimension: String, val level: Int, val tx: Long, val tz: Long, val palette: List<String>, val fluids: List<String>, val data: ByteArray) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			received(this)
		}

		/** Its samples inflated: heights, fluid tops, biomes, fluids. */
		fun samples(): Samples {
			val n = SAMPLES * SAMPLES
			val out = ByteArray(n * 6)
			Inflater().also { it.setInput(data); it.inflate(out); it.end() }
			val b = ByteBuffer.wrap(out)
			val heights = ShortArray(n) { b.getShort() }
			val tops = ShortArray(n) { b.getShort() }
			val biomes = ByteArray(n) { b.get() }
			val fluid = ByteArray(n) { b.get() }
			return Samples(heights, tops, biomes, fluid)
		}
	}

	class Samples(val heights: ShortArray, val fluidTops: ShortArray, val biomes: ByteArray, val fluids: ByteArray)

	/** What the client's been sent, as LodTerrain takes it. */
	@Volatile
	var received: (Tile) -> Unit = {}

	/** A client's request for a tile of the level it's in. */
	@Serializable
	data class Ask(val dimension: String, val level: Int, val tx: Long, val tz: Long) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val level = player.serverLevel()
			if (level.dimension().location().toString() != dimension || this.level !in 0..TOP) return
			if (PlanetGravity.of(level) == null) return
			tile(level, this.level, tx, tz) { tile -> player.server.execute { if (!player.hasDisconnected()) AstronauticsNetwork.toPlayer(player, tile) } }
		}
	}

	/** Where tiles are made: a quarter of the cores, at low priority (the server and the game come first). */
	private val workers = Executors.newFixedThreadPool(maxOf(1, Runtime.getRuntime().availableProcessors() / 4)) {
		Thread(it, "Astronautics far terrain").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
	}

	/** Each surface's sampler (made on the server thread: its generator and noise as its level has them). */
	private val samplers = ConcurrentHashMap<ServerLevel, ColumnSampler>()

	/** Tiles being made, so one asked for twice is made once (and each waiting asker sent it). */
	private val making = ConcurrentHashMap<String, MutableList<(Tile) -> Unit>>()

	fun init() {
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.server.ServerStoppingEvent> {
			samplers.clear()
			making.clear()
		}
	}

	/**
	 * Tile [level] at [tx], [tz] of [surface] (a planet's surface level), to [then] (off the server's thread): kept, or
	 * made and kept.
	 */
	fun tile(surface: ServerLevel, level: Int, tx: Long, tz: Long, then: (Tile) -> Unit) {
		val name = surface.dimension().location().toString()
		val key = "$name/$level/$tx/$tz"
		val waiting = synchronized(making) {
			making[key]?.let { it += then; return }
			mutableListOf(then).also { making[key] = it }
		}
		val sampler = samplers.getOrPut(surface) { ColumnSampler(surface.chunkSource.generator, surface.chunkSource.randomState()) }
		val file = surface.server.getWorldPath(LevelResource.ROOT).resolve("data/astronautics/far/${name.replace(':', '_').replace('/', '_')}/$level/${tx}_$tz.bin")
		val planet = PlanetGravity.of(surface)
		workers.execute {
			val tile = runCatching { read(file, name, level, tx, tz) ?: make(sampler, planet, name, level, tx, tz).also { write(file, it) } }
				.onFailure { CreateAstronautics.LOGGER.warn("Far terrain: couldn't make {}", key, it) }.getOrNull()
			val all = synchronized(making) { making.remove(key) } ?: waiting
			if (tile != null) for (each in all) each(tile)
		}
	}

	private fun make(sampler: ColumnSampler, planet: PlanetGravity.Planet?, name: String, level: Int, tx: Long, tz: Long): Tile {
		val n = SAMPLES * SAMPLES
		val heights = ShortArray(n)
		val tops = ShortArray(n)
		val biomes = ByteArray(n)
		val fluids = ByteArray(n)
		val palette = LinkedHashMap<String, Int>()
		val fluidNames = LinkedHashMap<String, Int>()
		val cell = cell(level)
		val x0 = tx * span(level)
		val z0 = tz * span(level)
		// (Round the planet: its surface wraps both ways.)
		val shape = planet?.shape
		fun wrapX(x: Long): Int = shape?.let { (Math.floorMod(x - (it.centreX - it.half), it.side.toLong()) + (it.centreX - it.half)).toInt() } ?: x.toInt()
		fun wrapZ(z: Long): Int = shape?.let { (Math.floorMod(z - (it.centreZ - it.halfZ), it.sideZ.toLong()) + (it.centreZ - it.halfZ)).toInt() } ?: z.toInt()
		val guess = intArrayOf(sampler.generator.seaLevel + 32)
		for (j in 0 until SAMPLES) for (i in 0 until SAMPLES) {
			val column = sampler.sample(wrapX(x0 + i * cell), wrapZ(z0 + j * cell), guess)
			val k = j * SAMPLES + i
			heights[k] = column.top.toShort()
			tops[k] = column.fluidTop.toShort()
			biomes[k] = palette.getOrPut(column.biome) { palette.size }.toByte()
			fluids[k] = (column.fluid?.let { 1 + fluidNames.getOrPut(BuiltInRegistries.BLOCK.getKey(it.block).toString()) { fluidNames.size } } ?: 0).toByte()
		}
		val raw = ByteBuffer.allocate(n * 6)
		heights.forEach { raw.putShort(it) }
		tops.forEach { raw.putShort(it) }
		raw.put(biomes)
		raw.put(fluids)
		return Tile(name, level, tx, tz, palette.keys.toList(), fluidNames.keys.toList(), deflate(raw.array()))
	}

	private fun deflate(bytes: ByteArray): ByteArray {
		val deflater = Deflater(Deflater.BEST_SPEED)
		deflater.setInput(bytes)
		deflater.finish()
		val out = ByteArrayOutputStream()
		val buffer = ByteArray(16384)
		while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
		deflater.end()
		return out.toByteArray()
	}

	private fun write(file: java.nio.file.Path, tile: Tile) {
		try {
			Files.createDirectories(file.parent)
			val out = ByteArrayOutputStream()
			java.io.DataOutputStream(out).use { o ->
				o.writeInt(FORMAT)
				o.writeInt(tile.palette.size); tile.palette.forEach(o::writeUTF)
				o.writeInt(tile.fluids.size); tile.fluids.forEach(o::writeUTF)
				o.writeInt(tile.data.size); o.write(tile.data)
			}
			Files.write(file, out.toByteArray())
		} catch (e: Exception) {
			CreateAstronautics.LOGGER.warn("Far terrain: couldn't keep {}", file, e)
		}
	}

	private fun read(file: java.nio.file.Path, name: String, level: Int, tx: Long, tz: Long): Tile? {
		if (!Files.exists(file)) return null
		return try {
			java.io.DataInputStream(Files.newInputStream(file)).use { i ->
				check(i.readInt() == FORMAT)
				val palette = List(i.readInt()) { i.readUTF() }
				val fluids = List(i.readInt()) { i.readUTF() }
				val data = ByteArray(i.readInt()).also { i.readFully(it) }
				Tile(name, level, tx, tz, palette, fluids, data)
			}
		} catch (e: Exception) {
			null
		}
	}
}
