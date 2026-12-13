package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.QuartPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.storage.LevelResource
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.roundToInt

/**
 * Rocky worlds' biome maps, made on the server from each planet's own generator, whatever kind it is (as its surface
 * will be generated: PlanetSurfaces), and sent to the clients that ask (Globes paints them by biome): longitude across,
 * latitude down ([WIDE] by [HIGH]), each texel its biome (by a palette) and the ground's height there (for its relief),
 * and the fluid lying on it, if any, and how high (water only where the generator puts it: a dry world's basins stay
 * dry), without generating a chunk. Biomes from the generator's biome source; ground and fluid from the generator's
 * own column (ChunkGenerator.getBaseColumn), or for a noise generator the same found faster: the ground where its
 * final density turns solid, searched down from the air above, and over it the fluid its picker puts there. Made on a
 * worker thread when a client first asks (its globe near enough to show it: Globes), and kept in the world's folder.
 */
object GlobeMaps {
	/**
	 * The kept maps' format (a map kept in an older one is made again). Each's also kept with its plan's [planKey]: a
	 * map of what its planet was planned as before (another seed, shape or style) is made again too. (What the plan
	 * can't say, a change to how worlds are generated, needs this raised.)
	 */
	private const val FORMAT = 4

	const val WIDE = 512
	const val HIGH = 256

	/**
	 * An Earth-sized planet's surface level's width east-west (blocks; half that north-south: its map's equirectangular,
	 * so its ground's in proportion both ways at its equator); others in proportion to their radii. Its edges ±4 000 000
	 * east-west and ±2 000 000 north-south: ships move there on our f64 physics library (PhysicsLibrary, bundled;
	 * Immersive Portals' own f32 one freezes them past about ±500 000). Its globe in its sphere of influence is as big
	 * (SphereFrames: its width over 2π, some 1 270 000 blocks round), so crossing between them scales nothing.
	 */
	const val EARTH_SIDE = 8_000_000.0

	/** A texel's bytes: its biome, its ground's height, its fluid (0 none, else one past its index), the fluid's top. */
	const val TEXEL = 4

	/**
	 * A map as sent: the planet ([star], [path]); its biomes' names ([palette]); the fluids lying on its ground, by
	 * their blocks' names ([fluids]); its texels (deflated: [TEXEL] bytes each, heights in [step]s of blocks up from
	 * [minY], to fit a byte); and its generator's [seaLevel].
	 */
	@Serializable
	data class Map(
		val star: Long, val path: String, val width: Int, val height: Int, val palette: List<String>, val fluids: List<String>,
		val minY: Int, val step: Int, val seaLevel: Int, val data: ByteArray,
	) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			received[star to path] = this
		}

		/** Its texels, row by row ([TEXEL] bytes each). */
		fun texels(): ByteArray {
			val inflater = Inflater()
			inflater.setInput(data)
			val out = ByteArray(width * height * TEXEL)
			inflater.inflate(out)
			inflater.end()
			return out
		}

		/** The height a texel's byte [stored] stands for. */
		fun y(stored: Byte): Int = minY + step * (stored.toInt() and 0xFF)
	}

	/** A client's request for planet [path] of star [star]'s map. */
	@Serializable
	data class Ask(val star: Long, val path: String) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			map(player.server, star, path)?.thenAccept { map -> player.server.execute { AstronauticsNetwork.toPlayer(player, map) } }
		}
	}

	/** On the client: the maps it's been sent; and those it's asked for. */
	val received = ConcurrentHashMap<Pair<Long, String>, Map>()
	private val asked = ConcurrentHashMap.newKeySet<Pair<Long, String>>()

	/** On the client: planet [path] of star [star]'s map, asked for (once) if it isn't here yet. */
	fun clientMap(star: Long, path: String): Map? {
		received[star to path]?.let { return it }
		if (asked.add(star to path)) AstronauticsNetwork.toServer(Ask(star, path))
		return null
	}

	/** The nether's coordinate scale against the overworld's (vanilla's: a nether block is eight of the overworld's). */
	const val NETHER_SCALE = 8

	/** Whether [body] may have a map (a world with a surface; whether it has a generator yet, the server knows). */
	fun mapped(body: Body): Boolean = !body.build.giant

	private val made = ConcurrentHashMap<Pair<Long, String>, CompletableFuture<Map>>()
	private val workers = Executors.newFixedThreadPool(1) { Thread(it, "Astronautics globe maps").apply { isDaemon = true } }

	/**
	 * Where a map's rows are sampled: half the cores, at low priority, so a planet's map never takes the whole machine
	 * (the server saving, the game drawing), as the common pool's every core did.
	 */
	private val rows = Executors.newFixedThreadPool(maxOf(1, Runtime.getRuntime().availableProcessors() / 2)) {
		Thread(it, "Astronautics globe map rows").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
	}

	/**
	 * Which server's maps are being made: moved on as a server stops, so its maps waiting are dropped and one being made
	 * stops at its next row (a world left mustn't wait on them, nor the next one get them).
	 */
	private val generation = java.util.concurrent.atomic.AtomicInteger()

	fun init() {
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.server.ServerStoppingEvent> { cancelAll() }
	}

	/** Lets go of the server's maps (it's stopping): those kept, those waiting, and the one being made. */
	fun cancelAll() {
		generation.incrementAndGet()
		made.clear()
	}

	/** On the client: forgets the maps it was sent and asked for (a world left: the next one's are its own). */
	fun forgetClient() {
		received.clear()
		asked.clear()
	}

	/** Star [star]'s planet [path]'s map: kept, or made (off thread); null if there's no such planet, or it has none. */
	fun map(server: MinecraftServer, star: Long, path: String): CompletableFuture<Map>? {
		made[star to path]?.let { return it }
		val galaxy = GalaxyWorld.of(server)
		val system = galaxy.system(galaxy.star(star) ?: return null)
		val body = system.planets.flatMap { listOf(it) + it.moons }.firstOrNull { it.path == path } ?: return null
		if (!mapped(body)) return null
		val generator = PlanetSurfaces.surfaceGenerator(server, body) ?: return null
		val file = server.getWorldPath(LevelResource.ROOT).resolve("data/astronautics/globes/${java.lang.Long.toHexString(star)}_$path.map")
		// (Its noise state made here, on the server thread (the registries), as its level's would be: a noise generator's
		// from its settings, any other's from none (as ChunkMap does).)
		// (Its surface's plan, as its level's made of it: PlanetSurfaces.plan.)
		val plan = PlanetSurfaces.plan(server, star, body) ?: return null
		val seed = plan.seed
		val shape = plan.shape
		val settings = (generator as? NoiseBasedChunkGenerator)?.generatorSettings()?.value() ?: NoiseGeneratorSettings.dummy()
		val state = PlanetSurfaces.shape(RandomState.create(settings, server.registryAccess().lookupOrThrow(Registries.NOISE), seed), shape, seed)
		val mine = generation.get()
		val key = planKey(plan, generator)
		return CompletableFuture.supplyAsync({
			if (generation.get() != mine) throw java.util.concurrent.CancellationException("its server's stopped")
			read(file, star, path, key) ?: make(star, path, generator, state, shape, mine).also { write(file, it, key) }
		}, workers).also { made[star to path] = it }
	}

	/**
	 * A planet's surface's shape: twice as wide (east-west) as high (north-south), as its globe's map is; its width round
	 * its globe at its true size, its system's globe's radius in true blocks (its system's grid: SphereFrames.SYSTEM_GRID;
	 * Earth's [EARTH_SIDE]), its climate scaled to fit four continents' swings round. Earth's a multiple of 512 blocks;
	 * the nether's (Vulkan's) not its own but an eighth of Earth's, the nether's coordinate scale, so a nether portal on
	 * one side of the seam leads to the matching side of the other's and the two wrap together.
	 */
	fun shapeOf(play: net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody): PlanetNoise.Shape {
		val body = requireNotNull(play.body) { "${play.name} is a star: no surface" }
		val earth = (EARTH_SIDE / 512.0).roundToInt() * 512
		val side = if (body.nether) earth / NETHER_SCALE
			else if (body.overworld) earth
			else ((2.0 * Math.PI * play.radius * SphereFrames.SYSTEM_GRID / 64.0).roundToInt() * 64).coerceAtLeast(1024)
		return PlanetNoise.Shape(0, 0, side / 2, maxOf(256, side / 64 / 16 * 16), climateScale = 8192.0 / side, halfZ = side / 4)
	}

	/** Whether any map's kept or being made (for tests). */
	fun anyKept(): Boolean = made.isNotEmpty()

	private fun make(star: Long, path: String, generator: ChunkGenerator, state: RandomState, shape: PlanetNoise.Shape, mine: Int): Map {
		val start = System.nanoTime()
		val palette = ConcurrentHashMap<String, Int>()
		val texels = ByteArray(WIDE * HIGH * TEXEL)
		val fluids = ConcurrentHashMap<String, Int>()
		fun fluid(state: BlockState): Int = 1 + fluids.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(state.block).toString()) { synchronized(fluids) { fluids.size } }
		// (A noise generator's fluids where nothing else is (its aquifers near the ground leave it so, as
		// NoiseBasedChunkGenerator's own picker has it): its default fluid up to the sea, lava deep down. A world
		// whose default fluid is air has no seas, and its basins are dry.)
		val settings = (generator as? NoiseBasedChunkGenerator)?.generatorSettings()?.value()
		val minY = generator.minY
		val maxY = minY + generator.genDepth - 1
		val step = (generator.genDepth + 255) / 256
		val heights = LevelHeightAccessor.create(minY, generator.genDepth)
		val density = (generator as? NoiseBasedChunkGenerator)?.let { state.router().finalDensity() }
		val sampler = state.sampler()
		val biomes = generator.biomeSource
		val netherAug = generator.genDepth == 256 && generator.seaLevel == 144
		// (Row by row on its own threads ([rows]); each row first checks its server's still running ([generation]).)
		val all = (0 until HIGH).map { v -> CompletableFuture.runAsync({
			if (generation.get() != mine) return@runAsync
			var guess = generator.seaLevel + 32
			for (u in 0 until WIDE) {
				val x = shape.centreX - shape.half + ((u + 0.5) / WIDE * shape.side).toInt()
				val z = shape.centreZ - shape.halfZ + ((v + 0.5) / HIGH * shape.sideZ).toInt()
				var fluid = 0
				var fluidTop = 0
				val top = if (density != null) {
					// (The ground: from air above the last column's (up in long strides while it's solid: past any cave),
					// down to the first solid, then to the block. Down from the air, a cave can't be met before the ground.)
					fun solid(y: Int) = density.compute(DensityFunction.SinglePointContext(x, y, z)) > 0.0
					var y = guess + 40
					while (y < maxY && solid(y)) y += 40
					while (y > minY && !solid(y)) y -= 8
					var top = y
					for (k in 1..7) if (solid(y + k)) top = y + k
					guess = top
					val sea = if (netherAug) {
						if (top >= 127) Blocks.LAVA.defaultBlockState() to 144 else Blocks.LAVA.defaultBlockState() to -54
					} else {
						val lavaLevel = minOf(-54, generator.seaLevel)
						if (top + 1 < lavaLevel) Blocks.LAVA.defaultBlockState() to lavaLevel else settings!!.defaultFluid() to generator.seaLevel
					}
					if (top + 1 < sea.second && !sea.first.isAir) { fluid = fluid(sea.first); fluidTop = sea.second - 1 }
					top
				} else {
					// (Any other generator: its column as it would make it, down from the top: through a fluid to the ground.)
					val column = generator.getBaseColumn(x, z, heights, state)
					var y = maxY
					while (y > minY && column.getBlock(y).isAir) y--
					val surface = column.getBlock(y)
					if (!surface.fluidState.isEmpty) {
						fluid = fluid(surface); fluidTop = y
						while (y > minY && (!column.getBlock(y).fluidState.isEmpty || column.getBlock(y).isAir)) y--
					}
					y
				}
				val biome = biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(maxOf(top, generator.seaLevel)), QuartPos.fromBlock(z), sampler)
					.unwrapKey().map { it.location().toString() }.orElse("minecraft:plains")
				val index = palette.computeIfAbsent(biome) { synchronized(palette) { palette.size } }
				val t = (v * WIDE + u) * TEXEL
				texels[t] = index.toByte()
				texels[t + 1] = ((top - minY) / step).coerceIn(0, 255).toByte()
				texels[t + 2] = fluid.toByte()
				texels[t + 3] = ((fluidTop - minY) / step).coerceIn(0, 255).toByte()
			}
		}, rows) }
		CompletableFuture.allOf(*all.toTypedArray()).join()
		if (generation.get() != mine) throw java.util.concurrent.CancellationException("its server's stopped")
		val names = palette.entries.sortedBy { it.value }.map { it.key }
		val fluidNames = fluids.entries.sortedBy { it.value }.map { it.key }
		val wet = (0 until WIDE * HIGH).count { texels[it * TEXEL + 2].toInt() != 0 }
		CreateAstronautics.LOGGER.info("Globe map of {}: {} under {}", path, "%.2f".format(wet / (WIDE * HIGH).toDouble()), fluidNames)
		val deflater = Deflater(Deflater.BEST_COMPRESSION)
		deflater.setInput(texels)
		deflater.finish()
		val out = ByteArrayOutputStream()
		val buffer = ByteArray(65536)
		while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
		deflater.end()
		CreateAstronautics.LOGGER.info("Globe map of {} made in {} ms: {} biomes, {} KB", path, (System.nanoTime() - start) / 1_000_000, names.size, out.size() / 1024)
		return Map(star, path, WIDE, HIGH, names, fluidNames, minY, step, generator.seaLevel, out.toByteArray())
	}

	/** What a planet's map is made from, as a number (64-bit FNV-1a): its plan's seed, shape and style, its generator's kind, and the map's size. */
	private fun planKey(plan: PlanetSurfaces.Plan, generator: ChunkGenerator): Long {
		val what = listOf(plan.seed, plan.shape, plan.style.unwrapKey().map { it.location().toString() }.orElse("?"),
			generator.javaClass.name, WIDE, HIGH, TEXEL).joinToString("|")
		var hash = -0x340d631b7bdddcdbL
		for (c in what) {
			hash = hash xor c.code.toLong()
			hash *= 0x100000001b3L
		}
		return hash
	}

	private fun write(file: java.nio.file.Path, map: Map, key: Long) {
		try {
			Files.createDirectories(file.parent)
			val out = ByteArrayOutputStream()
			java.io.DataOutputStream(out).use { o ->
				o.writeInt(FORMAT)
				o.writeLong(key)
				o.writeInt(map.width); o.writeInt(map.height)
				o.writeInt(map.palette.size); map.palette.forEach(o::writeUTF)
				o.writeInt(map.fluids.size); map.fluids.forEach(o::writeUTF)
				o.writeInt(map.minY); o.writeInt(map.step); o.writeInt(map.seaLevel)
				o.writeInt(map.data.size); o.write(map.data)
			}
			Files.write(file, out.toByteArray())
		} catch (e: Exception) {
			CreateAstronautics.LOGGER.warn("Couldn't keep the globe map {}", file, e)
		}
	}

	private fun read(file: java.nio.file.Path, star: Long, path: String, key: Long): Map? {
		if (!Files.exists(file)) return null
		return try {
			java.io.DataInputStream(Files.newInputStream(file)).use { i ->
				check(i.readInt() == FORMAT)
				check(i.readLong() == key)
				val w = i.readInt(); val h = i.readInt()
				val palette = List(i.readInt()) { i.readUTF() }
				val fluids = List(i.readInt()) { i.readUTF() }
				val minY = i.readInt(); val step = i.readInt(); val sea = i.readInt()
				val data = ByteArray(i.readInt()).also { i.readFully(it) }
				Map(star, path, w, h, palette, fluids, minY, step, sea, data)
			}
		} catch (e: Exception) {
			null
		}
	}
}
