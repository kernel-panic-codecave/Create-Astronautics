package net.kernelpanicsoft.astronautics.space

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.world.Craters
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.Vulkan
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeManager
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.RandomState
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
 * how high (if any), its biome, and the blocks its surface rules put there (top, filler, below: SurfaceProbe): read from the surface level's own generator without making a chunk
 * (ColumnSampler), and what stands on it (FarFeatures: trees and the like), on low-priority threads, kept in the world's folder, and sent to a client that asks for it (one in
 * that level: LodTerrain draws them; or in space where its globe's seen, whether its level's made or not: Globes). Sampled where the planet wraps, round it: a tile past its edge is the far side's.
 */
object LodTiles {
	/** A tile's cells a side, and its samples (its corners: one more). */
	const val CELLS = 32
	const val SAMPLES = CELLS + 1

	/** A cell's side at level 0 (blocks): a block, next to the loaded chunks. */
	const val BASE = 1

	/** The highest level (a tile some 33 million blocks across: past any planet's surface). */
	const val TOP = 20

	/** How the kept tiles are laid out (one kept in an older one is made again: 2, level 0 a block a cell; 3, surface blocks; 4, features; 9, caves). */
	private const val FORMAT = 10

	/** The highest level whose features are each where they'll be ([Run]s); coarser, each cell's drawn from its biome's ([Samples.canopy]). */
	const val FEATURES_EXACT = 1

	/** The highest level that has what's hollow under its ground ([FarCaves]). */
	const val HOLLOW = 1

	/** A tile's side (blocks) at [level]. */
	fun span(level: Int): Long = CELLS.toLong() * BASE shl level

	/** A cell's side (blocks) at [level]. */
	fun cell(level: Int): Long = BASE.toLong() shl level

	/**
	 * A tile as sent: its level ([dimension]), its [level] and place ([tx], [tz]: its lowest corner at tx, tz times its
	 * span); its biomes' names ([palette]), fluids' ([fluids]) and surface blocks' state ids ([blocks]); and its samples,
	 * deflated, [SAMPLES] squared of them row by row (z, then x), each its ground's height and its fluid's top (two bytes
	 * each), its biome, its fluid (one past its index; 0 none), its top, filler and lower blocks (one past theirs; 0 none
	 * known), what stands on it (how high, and of what block: one past its index; 0 nothing); then how many [Run]s, and
	 * those; and how many [FarCaves.Hollow]s, and those. [size] bytes in all, before.
	 */
	@Serializable
	data class Tile(val dimension: String, val level: Int, val tx: Long, val tz: Long, val palette: List<String>, val fluids: List<String>,
			val blocks: List<Int>, val size: Int, val data: ByteArray) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			received(this)
		}

		/** Its samples inflated. */
		fun samples(): Samples {
			val n = SAMPLES * SAMPLES
			val out = ByteArray(size)
			Inflater().also { it.setInput(data); it.inflate(out); it.end() }
			val b = ByteBuffer.wrap(out)
			val heights = ShortArray(n) { b.getShort() }
			val tops = ShortArray(n) { b.getShort() }
			val biomes = ByteArray(n) { b.get() }
			val fluid = ByteArray(n) { b.get() }
			val surface = Array(3) { ByteArray(n) { b.get() } }
			val canopyHeights = ByteArray(n) { b.get() }
			val canopy = ByteArray(n) { b.get() }
			val runs = List(b.getInt()) { Run(b.getShort().toInt(), b.getShort().toInt(), b.get().toInt(), b.get().toInt(), b.getShort().toInt() and 0xFFFF) }
			val hollows = List(b.getInt()) { FarCaves.Hollow(b.getShort().toInt(), b.getShort().toInt(), b.get().toInt(), b.get().toInt()) }
			return Samples(heights, tops, biomes, fluid, surface, canopyHeights, canopy, runs, hollows)
		}
	}

	/**
	 * A tile's samples: heights, fluid tops, biomes, fluids, and its surface blocks (top, filler, below: indices one past
	 * [Tile.blocks]'); what stands on each, so high over its ground (or fluid) and topped by a block ([canopy], as
	 * [surface]; 0 nothing), where features aren't each in their place; and where they are, [runs]; and what's hollow under its ground, [hollows].
	 */
	class Samples(val heights: ShortArray, val fluidTops: ShortArray, val biomes: ByteArray, val fluids: ByteArray, val surface: Array<ByteArray>,
		val canopyHeights: ByteArray, val canopy: ByteArray, val runs: List<Run>, val hollows: List<FarCaves.Hollow>)

	/**
	 * Voxels of a feature one over another in cell [column] ([CELLS] a row): from [y] (in voxels of the tile's level) up,
	 * [length] of them, each filled so high ([fill], as LodFormat's), of the tile's block [block].
	 */
	class Run(val column: Int, val y: Int, val length: Int, val fill: Int, val block: Int)

	/** What the client's been sent, as LodTerrain takes it. */
	@Volatile
	var received: (Tile) -> Unit = {}

	/** How soon a client wants a tile it's asked for before ([Ask]), now that it's moved or turned. */
	@Serializable
	data class Sooner(val dimension: String, val level: Int, val tx: Long, val tz: Long, val soon: Double) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			// (Only of one it's asked for, and that's still to be made.)
			synchronized(jobs) { jobs[keyOf(dimension, level, tx, tz)]?.soon?.computeIfPresent(player.uuid) { _, _ -> soon } }
		}
	}

	/** A client's request for a tile of the level it's in, or of a globe it sees; how [soon] it wants it, against its others (least first). */
	@Serializable
	data class Ask(val dimension: String, val level: Int, val tx: Long, val tz: Long, val soon: Double = 0.0) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val level = player.serverLevel()
			if (this.level !in 0..TOP) return
			// (The surface it's on, or one it may see the globe of.)
			val ground = if (level.dimension().location().toString() == dimension) { if (PlanetGravity.of(level) == null) return; ground(level) }
				else {
					val key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.tryParse(dimension) ?: return)
					val (star, body) = PlanetSurfaces.bodyOf(player.server, key) ?: return
					if (star != starOf(player)) return
					ground(player.server, star, body) ?: return
				}
			tile(player.server, ground, this.level, tx, tz, player.uuid to soon) { tile -> player.server.execute { if (!player.hasDisconnected()) AstronauticsNetwork.toPlayer(player, tile) } }
		}
	}

	/** The star whose system [player]'s in, out in space or on one of its planets (null: in none). */
	private fun starOf(player: ServerPlayer): Long? = PlanetSurfaces.bodyOf(player.server, player.level().dimension())?.first ?:
		SphereFrames.outward(player.serverLevel(), SystemBodies.seconds(player.serverLevel()), doubleArrayOf(player.x, player.y, player.z))
			?.let { (key, _) -> SystemDimensions.starOf(key) }

	/** A client's request, in its system, for what planet [path] of star [star]'s surface is ([Surface]), to draw its globe from. */
	@Serializable
	data class Find(val star: Long, val path: String) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			if (star != starOf(player)) return
			val server = player.server
			val galaxy = GalaxyWorld.of(server)
			val body = galaxy.system(galaxy.star(star) ?: return).body(path) ?: return
			val ground = ground(server, star, body) ?: return
			AstronauticsNetwork.toPlayer(player, Surface(star, path, ground.name, BiomeManager.obfuscateSeed(server.overworld().seed),
				ground.bottom, ground.top, server.overworld().seaLevel, ground.shape != null))
		}
	}

	/**
	 * Planet [path] of star [star]'s surface, as its globe's drawn from it: its level ([dimension]; made or not), the
	 * (hashed) seed its clients know it by, its build height from [bottom] up to [top], its [sea], whether it [wraps].
	 */
	@Serializable
	data class Surface(val star: Long, val path: String, val dimension: String, val seed: Long, val bottom: Int, val top: Int, val sea: Int, val wraps: Boolean) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) { surfaces[star to path] = this }
	}

	/** On the client: the surfaces it's been told of, and those it's asked for. */
	private val surfaces = ConcurrentHashMap<Pair<Long, String>, Surface>()
	private val asked = ConcurrentHashMap<Pair<Long, String>, Long>()

	/** How long before a surface not told of is asked for again (nanoseconds). */
	private const val ASK_AGAIN = 5_000_000_000L

	/** On the client: planet [path] of star [star]'s surface, asked for if it isn't known yet; and again now and then, for it isn't told of from another star's system (the map looks at those too). */
	fun clientSurface(star: Long, path: String): Surface? {
		surfaces[star to path]?.let { return it }
		val now = System.nanoTime()
		if (asked[star to path]?.let { now - it > ASK_AGAIN } != false) {
			asked[star to path] = now
			AstronauticsNetwork.toServer(Find(star, path))
		}
		return null
	}

	/** On the client: forgets the surfaces it was told of (a world left). */
	fun forgetClient() { surfaces.clear(); asked.clear() }

	/**
	 * Where tiles are made: as many threads as the server's config says (a quarter of the cores at first), at low
	 * priority (the server and the game come first); resized as it's changed.
	 */
	private val workers = ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) {
		Thread(it, "Astronautics far terrain").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
	}

	/** [workers] sized as the config has it now. */
	private fun sized(): ThreadPoolExecutor {
		val n = runCatching { AstronauticsConfig.Server.FarTerrain.tileThreads }.getOrDefault(1).coerceAtLeast(1)
		if (n != workers.maximumPoolSize) {
			// (Growing, the most first; shrinking, the core first: never the core past the most.)
			if (n > workers.maximumPoolSize) { workers.maximumPoolSize = n; workers.corePoolSize = n }
			else { workers.corePoolSize = n; workers.maximumPoolSize = n }
		}
		return workers
	}

	/**
	 * A planet's ground to make tiles of: its surface level's [name], and the level if it's made ([level]); its generator
	 * and noise ([sampler]), its map if it goes round ([shape]), its features (null: none to be read), its build height.
	 */
	class Ground(val name: String, val level: ServerLevel?, val sampler: ColumnSampler, val shape: PlanetNoise.Shape?,
		val features: FarFeatures?, val bottom: Int, val top: Int, seeds: ServerLevel) {
		/** What's hollow in it, by [seeds]' seed (its own level's, or any of the world's). */
		val caves: FarCaves? = features?.let { FarCaves(seeds, sampler, it) }
	}

	/** Each surface's ground, by its level's name (made on the server's thread). */
	private val grounds = ConcurrentHashMap<String, Ground>()

	/** [surface]'s ground: its generator and noise as its level has them. */
	fun ground(surface: ServerLevel): Ground {
		val name = surface.dimension().location().toString()
		val shape = PlanetGravity.of(surface)?.shape?.takeIf { PlanetSurfaces.wraps(surface) }
		// (Asked for before its edges were joined, made again once they are.)
		grounds[name]?.let { if (it.level === surface && it.shape == shape) return it }
		val sampler = ColumnSampler(surface.chunkSource.generator, surface.chunkSource.randomState())
		return Ground(name, surface, sampler, shape, FarFeatures.of(surface, sampler), surface.minBuildHeight, surface.maxBuildHeight, surface).also { grounds[name] = it }
	}

	/**
	 * Star [star]'s [body]'s surface's ground: its level's, if that's made; else as it will be made (its plan: PlanetSurfaces),
	 * so a planet's globe can be drawn without its level. Null if it has no surface.
	 */
	fun ground(server: MinecraftServer, star: Long, body: Body): Ground? {
		if (body.overworld) return ground(server.overworld())
		if (body.nether) return server.getLevel(Level.NETHER)?.let(::ground)
		val plan = PlanetSurfaces.plan(server, star, body) ?: return null
		val key = PlanetSurfaces.key(plan.name)
		server.getLevel(key)?.let { return ground(it) }
		val name = key.location().toString()
		grounds[name]?.let { if (it.level == null) return it }
		val generator = PlanetSurfaces.surfaceGenerator(server, body) ?: return null
		val settings = (generator as? NoiseBasedChunkGenerator)?.generatorSettings()?.value()
			?: NoiseGeneratorSettings.dummy()
		val state = PlanetSurfaces.shape(RandomState.create(Vulkan.surfaced(settings, server.registryAccess()),
			server.registryAccess().lookupOrThrow(Registries.NOISE), plan.seed), plan.shape, plan.seed)
		val sampler = ColumnSampler(generator, state)
		val type = PlanetSurfaces.world(server, plan.style.value().generator).type().value()
		return Ground(name, null, sampler, plan.shape, FarFeatures.of(server.overworld(), sampler), type.minY(), type.minY() + type.height(), server.overworld()).also { grounds[name] = it }
	}

	/**
	 * A tile to be made, and its making: how soon each of those who've asked for it wants it (theirs to say, least first:
	 * LodGenerated.rank), the soonest of them counting.
	 */
	private class Job(val make: () -> Unit) {
		val soon = HashMap<UUID, Double>()
		val rank: Double get() = soon.values.minOrNull() ?: 0.0
	}

	/** Tiles to be made, by their keys, in the order they came. */
	private val jobs = LinkedHashMap<String, Job>()

	/** The one wanted soonest now taken off [jobs] and made (on a worker: as many of these are run as there are jobs). */
	private fun next() {
		val job = synchronized(jobs) { jobs.minByOrNull { it.value.rank }?.also { jobs.remove(it.key) } }?.value ?: return
		job.make()
	}

	private fun keyOf(name: String, level: Int, tx: Long, tz: Long) = "$name/$level/$tx/$tz"

	/** Tiles being made, so one asked for twice is made once (and each waiting asker sent it). */
	private val making = ConcurrentHashMap<String, MutableList<(Tile) -> Unit>>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppingEvent> {
			grounds.clear()
			making.clear()
			synchronized(jobs) { jobs.clear() }
		}
	}

	/**
	 * Tile [level] at [tx], [tz] of [surface] (a planet's surface level), to [then] (off the server's thread): kept, or
	 * made and kept.
	 */
	fun tile(surface: ServerLevel, level: Int, tx: Long, tz: Long, then: (Tile) -> Unit) = tile(surface.server, ground(surface), level, tx, tz, then = then)

	/** [tile] of [ground]'s; [asker]: who's asked for it, and how soon they want it. */
	fun tile(server: MinecraftServer, ground: Ground, level: Int, tx: Long, tz: Long, asker: Pair<UUID, Double>? = null, then: (Tile) -> Unit) {
		val name = ground.name
		val key = keyOf(name, level, tx, tz)
		val waiting = synchronized(making) {
			making[key]?.let { all ->
				all += then
				asker?.let { (who, soon) -> synchronized(jobs) { jobs[key]?.soon?.put(who, soon) } }
				return
			}
			mutableListOf(then).also { making[key] = it }
		}
		val file = server.getWorldPath(LevelResource.ROOT).resolve("data/astronautics/far/${name.replace(':', '_').replace('/', '_')}/$level/${tx}_$tz.bin")
		val biomes = server.registryAccess().registryOrThrow(Registries.BIOME)
		val job = Job {
			val tile = runCatching {
				read(file, name, level, tx, tz) ?: run {
					val start = System.nanoTime()
					Craters.over(cell(level).toDouble()) { make(ground, level, tx, tz, biomes) }.also { write(file, it); timed(System.nanoTime() - start) }
				}
			}
				.onFailure { CreateAstronautics.LOGGER.warn("Far terrain: couldn't make {}", key, it) }.getOrNull()
			val all = synchronized(making) { making.remove(key) } ?: waiting
			if (tile != null) for (each in all) each(tile)
		}
		asker?.let { (who, soon) -> job.soon[who] = soon }
		synchronized(jobs) { jobs[key] = job }
		sized().execute(::next)
	}

	/** Tiles made, and how long they took (nanoseconds; logged every hundred). */
	private val madeCount = AtomicLong()
	private val madeTime = AtomicLong()
	private val probeTime = AtomicLong()
	private val featureTime = AtomicLong()
	private val caveTime = AtomicLong()

	private fun timed(nanos: Long) {
		val n = madeCount.incrementAndGet()
		val total = madeTime.addAndGet(nanos)
		if (n % 100 == 0L) CreateAstronautics.LOGGER.info("Far terrain: {} tiles made, {} ms each ({} of it the surface rules, {} features, {} caves)",
			n, total / n / 1_000_000, probeTime.get() / n / 1_000_000, featureTime.get() / n / 1_000_000, caveTime.get() / n / 1_000_000)
	}

	private fun make(ground: Ground, level: Int, tx: Long, tz: Long, biomeRegistry: Registry<Biome>): Tile {
		val sampler = ground.sampler
		val features = ground.features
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
		val guess = intArrayOf(sampler.generator.seaLevel + 32)
		// (Fine tiles (cells within worldgen's lattice) from its lattice, as worldgen makes them; coarser, column by column.)
		val said = arrayOfNulls<SurfaceProbe.Layers>(n)
		val grid = if (cell <= 4) sampler.sampleGrid(x0, z0, cell.toInt(), SAMPLES) else null
		for (j in 0 until SAMPLES) for (i in 0 until SAMPLES) {
			val column = grid?.get(j * SAMPLES + i) ?: sampler.sample((x0 + i * cell).toInt(), (z0 + j * cell).toInt(), guess)
			val k = j * SAMPLES + i
			heights[k] = column.top.toShort()
			said[k] = column.layers
			tops[k] = column.fluidTop.toShort()
			biomes[k] = palette.getOrPut(column.biome) { palette.size }.toByte()
			fluids[k] = (column.fluid?.let { 1 + fluidNames.getOrPut(BuiltInRegistries.BLOCK.getKey(it.block).toString()) { fluidNames.size } } ?: 0).toByte()
		}
		// (The surface rules' blocks at each sample, its slope from its neighbours: a block a block.)
		val surface = Array(3) { ByteArray(n) }
		val blocks = LinkedHashMap<Int, Int>()
		val probing = System.nanoTime()
		val apart = cell >= 16
		val probe = SurfaceProbe.of(sampler, biomeRegistry, apart)
		fun block(state: BlockState): Int = blocks.getOrPut(Block.getId(state)) { blocks.size }
		fun lay(k: Int, layers: SurfaceProbe.Layers) {
			for ((l, state) in listOf(layers.top, layers.under, layers.deep).withIndex()) {
				val at = block(state)
				surface[l][k] = if (at < 255) (at + 1).toByte() else 0
			}
		}
		// (Or its own generator's, if it has no rules: a flat world's.)
		if (probe == null) for (k in 0 until n) said[k]?.let { lay(k, it) }
		probe?.let {
			for (j in 0 until SAMPLES) for (i in 0 until SAMPLES) {
				val k = j * SAMPLES + i
				val east = heights[j * SAMPLES + minOf(i + 1, SAMPLES - 1)] - heights[j * SAMPLES + maxOf(i - 1, 0)]
				val south = heights[minOf(j + 1, SAMPLES - 1) * SAMPLES + i] - heights[maxOf(j - 1, 0) * SAMPLES + i]
				val span = 2.0 * cell
				val layers = runCatching {
					probe.layers((x0 + i * cell).toInt(), (z0 + j * cell).toInt(), heights[k].toInt(), fluids[k] != 0.toByte(), tops[k].toInt(), east / span, south / span, cell.toDouble())
				}.getOrNull() ?: continue
				lay(k, layers)
			}
		}
		probeTime.addAndGet(System.nanoTime() - probing)
		// (What stands on it. Near: each feature where it is, and the ground's top as they've changed it (snow, podzol). Far:
		// each cell's drawn from its biome's, the ground white and water ice where it's cold enough.)
		val canopyHeights = ByteArray(n)
		val canopy = ByteArray(n)
		var runs: List<Run> = emptyList()
		val placing = System.nanoTime()
		if (features != null && probe != null) {
			val names = palette.keys.toList()
			if (level <= FEATURES_EXACT) runs = exact(features, probe, level, x0, z0, ::block) { k, state -> val at = block(state); if (at < 255) surface[0][k] = (at + 1).toByte() }
			else {
				val places = names.indices.map { ArrayList<Pair<Int, Int>>() }
				// (Features are tried a whole chunk at a time: its columns aren't apart.)
				val standing = if (apart) SurfaceProbe.of(sampler, biomeRegistry) ?: probe else probe
				for (k in 0 until n) places[biomes[k].toInt() and 0xFF] += (x0 + (k % SAMPLES) * cell).toInt() to (z0 + (k / SAMPLES) * cell).toInt()
				for ((b, at) in places.withIndex()) features.prepare(names[b], at, standing)
				val snow = Blocks.SNOW_BLOCK.defaultBlockState()
				for (k in 0 until n) {
					val x = (x0 + (k % SAMPLES) * cell).toInt(); val z = (z0 + (k / SAMPLES) * cell).toInt()
					val biome = names[biomes[k].toInt() and 0xFF]
					val wet = fluids[k] != 0.toByte()
					val top = if (wet) maxOf(tops[k], heights[k]).toInt() else heights[k].toInt()
					features.canopy(biome, x, z, wet)?.let { c ->
						val at = block(c.state)
						if (at < 255) { canopyHeights[k] = c.height.toByte(); canopy[k] = (at + 1).toByte() }
					}
					if (!features.frozen(biome, x, top + 1, z)) continue
					if (!wet) { val at = block(snow); if (at < 255) surface[0][k] = (at + 1).toByte() }
					else if (fluidNames.entries.first { it.value == fluids[k] - 1 }.key == "minecraft:water") fluids[k] = (1 + fluidNames.getOrPut("minecraft:ice") { fluidNames.size }).toByte()
				}
			}
		}
		featureTime.addAndGet(System.nanoTime() - placing)
		val hollowing = System.nanoTime()
		val hollows = if (level > HOLLOW) emptyList() else ground.caves?.hollows(x0.toInt(), z0.toInt(), CELLS, cell.toInt(), level == HOLLOW,
			{ k -> heights[k / CELLS * SAMPLES + k % CELLS].toInt() }) { k -> fluids[k / CELLS * SAMPLES + k % CELLS] != 0.toByte() } ?: emptyList()
		// (Nothing grows over a hole.)
		if (hollows.isNotEmpty() && runs.isNotEmpty()) {
			val tops = IntArray(CELLS * CELLS) { k -> heights[k / CELLS * SAMPLES + k % CELLS].toInt().floorDiv(cell.toInt()) }
			val holes = hollows.filter { it.light == 15 && it.y + it.length > tops[it.column] }.mapTo(HashSet()) { it.column }
			runs = runs.filterNot { it.column in holes && it.y <= tops[it.column] + 1 }
		}
		caveTime.addAndGet(System.nanoTime() - hollowing)
		val raw = ByteBuffer.allocate(n * 11 + 4 + runs.size * 8 + 4 + hollows.size * 6)
		heights.forEach { raw.putShort(it) }
		tops.forEach { raw.putShort(it) }
		raw.put(biomes)
		raw.put(fluids)
		surface.forEach { raw.put(it) }
		raw.put(canopyHeights)
		raw.put(canopy)
		raw.putInt(runs.size)
		for (r in runs) { raw.putShort(r.column.toShort()); raw.putShort(r.y.toShort()); raw.put(r.length.toByte()); raw.put(r.fill.toByte()); raw.putShort(r.block.toShort()) }
		raw.putInt(hollows.size)
		for (h in hollows) { raw.putShort(h.column.toShort()); raw.putShort(h.y.toShort()); raw.put(h.length.toByte()); raw.put(h.light.toByte()) }
		return Tile(ground.name, level, tx, tz, palette.keys.toList(), fluidNames.keys.toList(), blocks.keys.toList(), raw.capacity(), deflate(raw.array()))
	}

	/**
	 * The features over a tile of [level] from ([x0], [z0]), each where its chunk's puts it (those of the chunks round it
	 * reaching in too), in the tile's voxels ([block]: a state's place in the tile's blocks): a coarser one the mip of its
	 * eight, as what's been seen is (LodFormat.mip). Where the ground's top is changed at a sample, [ground] told.
	 */
	private fun exact(features: FarFeatures, probe: SurfaceProbe, level: Int, x0: Long, z0: Long, block: (BlockState) -> Int,
			ground: (Int, BlockState) -> Unit): List<Run> {
		val side = span(level).toInt()
		val format = LodFormat
		// (A voxel by its place: its column's z and x, then y, so a column's come one after another.)
		fun key(x: Int, y: Int, z: Int): Int = (((z shl 6) or x) shl 13) or (y + 4096)
		var voxels = Int2LongOpenHashMap()
		for (cz in z0.floorDiv(16L).toInt() - 1..(z0 + side).floorDiv(16L).toInt() + 1)
			for (cx in x0.floorDiv(16L).toInt() - 1..(x0 + side).floorDiv(16L).toInt() + 1) {
				val d = features.decoration(cx, cz, probe)
				val ox = (cx * 16L - x0).toInt(); val oz = (cz * 16L - z0).toInt()
				for (i in d.at.indices) {
					val x = ox + FarFeatures.xOf(d.at[i]); val z = oz + FarFeatures.zOf(d.at[i])
					if (x !in 0 until side || z !in 0 until side) continue
					val state = Block.stateById(d.state[i])
					voxels.put(key(x, FarFeatures.yOf(d.at[i]), z), format.voxel(block(state) + 1, 0, 0, 0))
				}
				for (i in d.surfaceAt.indices) {
					val x = ox + FarFeatures.xOf(d.surfaceAt[i]); val z = oz + FarFeatures.zOf(d.surfaceAt[i])
					val cell = cell(level).toInt()
					if (x !in 0..side || z !in 0..side || x % cell != 0 || z % cell != 0) continue
					ground(z / cell * SAMPLES + x / cell, Block.stateById(d.surfaceState[i]))
				}
			}
		repeat(level) {
			val up = Int2LongOpenHashMap()
			val eight = LongArray(8)
			for (k in voxels.keys.iterator()) {
				val x = (k shr 13) and 63; val z = (k shr 19) and 63; val y = (k and 0x1FFF) - 4096
				val to = key(x shr 1, y shr 1, z shr 1)
				if (up.containsKey(to)) continue
				for (dx in 0..1) for (dy in 0..1) for (dz in 0..1) eight[dx * 4 + dy * 2 + dz] = voxels.get(key((x and 1.inv()) + dx, (y and 1.inv()) + dy, (z and 1.inv()) + dz))
				up.put(to, format.mip(eight) { 1 })
			}
			voxels = up
		}
		val out = ArrayList<Run>()
		val keys = voxels.keys.toIntArray().also { it.sort() }
		var i = 0
		while (i < keys.size) {
			val v = voxels.get(keys[i])
			var n = 1
			// (One short of its voxel's top ends its run.)
			if (format.fill(v) == 0) while (i + n < keys.size && n < 127 && keys[i + n] == keys[i] + n && voxels.get(keys[i + n]) == v) n++
			val x = (keys[i] shr 13) and 63; val z = (keys[i] shr 19) and 63
			out += Run(z * CELLS + x, (keys[i] and 0x1FFF) - 4096, n, format.fill(v), format.block(v) - 1)
			i += n
		}
		return out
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

	private fun write(file: Path, tile: Tile) {
		try {
			Files.createDirectories(file.parent)
			val out = ByteArrayOutputStream()
			DataOutputStream(out).use { o ->
				o.writeInt(FORMAT)
				o.writeInt(tile.palette.size); tile.palette.forEach(o::writeUTF)
				o.writeInt(tile.fluids.size); tile.fluids.forEach(o::writeUTF)
				o.writeInt(tile.blocks.size); tile.blocks.forEach(o::writeInt)
				o.writeInt(tile.size); o.writeInt(tile.data.size); o.write(tile.data)
			}
			Files.write(file, out.toByteArray())
		} catch (e: Exception) {
			CreateAstronautics.LOGGER.warn("Far terrain: couldn't keep {}", file, e)
		}
	}

	private fun read(file: Path, name: String, level: Int, tx: Long, tz: Long): Tile? {
		if (!Files.exists(file)) return null
		return try {
			DataInputStream(Files.newInputStream(file)).use { i ->
				check(i.readInt() == FORMAT)
				val palette = List(i.readInt()) { i.readUTF() }
				val fluids = List(i.readInt()) { i.readUTF() }
				val blocks = List(i.readInt()) { i.readInt() }
				val size = i.readInt()
				val data = ByteArray(i.readInt()).also { i.readFully(it) }
				Tile(name, level, tx, tz, palette, fluids, blocks, size, data)
			}
		} catch (e: Exception) {
			null
		}
	}
}
