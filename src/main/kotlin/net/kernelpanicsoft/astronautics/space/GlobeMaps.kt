package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.world.Craters
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.floor
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.QuartPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.levelgen.GenerationStep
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
 * will be generated: PlanetSurfaces), and sent to the clients that ask (Globes paints them): the globe's six faces
 * ([GlobeFaces], one under another: [WIDE] by [HIGH]), each texel the ground's at its place on the globe, as the terrain's own is:
 * its biome (by a palette), its height there (for its relief), the block its surface rules put on top (SurfaceProbe; snow
 * where it's cold enough), and the fluid lying on it, if any, and how high (water only where the generator puts it: a dry world's basins stay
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
	private const val FORMAT = 7

	const val WIDE = GlobeFaces.SIZE
	const val HIGH = GlobeFaces.SIZE * GlobeFaces.FACES

	/**
	 * An Earth-sized planet's surface level's width east-west (blocks; half that north-south, as its projection
	 * has it: GuyouMap); others in proportion to their radii. Its edges ±4 000 000
	 * east-west and ±2 000 000 north-south: ships move there on our f64 physics library (PhysicsLibrary, bundled;
	 * Immersive Portals' own f32 one freezes them past about ±500 000). Its globe in its sphere of influence is as big
	 * (SphereFrames: its width over 2π, some 1 270 000 blocks round), so crossing between them scales nothing.
	 */
	const val EARTH_SIDE = 8_000_000.0

	/** A texel's bytes: its biome, its ground's height, its fluid (0 none, else one past its index), the fluid's top, the block on top (as its fluid). */
	const val TEXEL = 5

	/**
	 * A map as sent: the planet ([star], [path]); its biomes' names ([palette]); the fluids lying on its ground, by
	 * their blocks' names ([fluids]), and those its ground's topped by ([blocks]); its texels (deflated: [TEXEL] bytes each, heights in [step]s of blocks up from
	 * [minY], to fit a byte); and its generator's [seaLevel].
	 */
	@Serializable
	data class Map(
		val star: Long, val path: String, val width: Int, val height: Int, val palette: List<String>, val fluids: List<String>, val blocks: List<String>,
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
	private val generation = AtomicInteger()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppingEvent> { cancelAll() }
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
		val file = server.getWorldPath(LevelResource.ROOT).resolve("data/astronautics/globes/${star.toULong().toString(16)}_$path.map")
		// (Its noise state made here, on the server thread (the registries), as its level's would be: a noise generator's
		// from its settings, any other's from none (as ChunkMap does).)
		// (Its surface's plan, as its level's made of it: PlanetSurfaces.plan.)
		val plan = PlanetSurfaces.plan(server, star, body) ?: return null
		val seed = plan.seed
		val shape = plan.shape
		val settings = (generator as? NoiseBasedChunkGenerator)?.generatorSettings()?.value() ?: NoiseGeneratorSettings.dummy()
		val state = PlanetSurfaces.shape(RandomState.create(settings, server.registryAccess().lookupOrThrow(Registries.NOISE), seed), shape, seed)
		val biomes = server.registryAccess().registryOrThrow(Registries.BIOME)
		val mine = generation.get()
		val key = planKey(plan, generator)
		return CompletableFuture.supplyAsync({
			if (generation.get() != mine) throw CancellationException("its server's stopped")
			read(file, star, path, key) ?: make(star, path, generator, state, shape, biomes, mine).also { write(file, it, key) }
		}, workers).also { made[star to path] = it }
	}

	/**
	 * A planet's surface's shape: twice as wide (east-west) as high (north-south), as its globe's map is; its width round
	 * its globe at its true size, its system's globe's radius in true blocks (its system's grid: SphereFrames.SYSTEM_GRID;
	 * Earth's [EARTH_SIDE]), its continents to its size, its biomes in broad climates ([PlanetNoise.biomes]). Earth's a multiple of 512 blocks;
	 * the nether's (Vulkan's) not its own but an eighth of Earth's, the nether's coordinate scale, so a nether portal on
	 * one side of the seam leads to the matching side of the other's and the two wrap together.
	 */
	fun shapeOf(play: PlayBody): PlanetNoise.Shape {
		val body = requireNotNull(play.body) { "${play.name} is a star: no surface" }
		val earth = (EARTH_SIDE / 512.0).roundToInt() * 512
		val side = if (body.nether) earth / NETHER_SCALE
			else if (body.overworld) earth
			else ((2.0 * PI * play.radius * SphereFrames.SYSTEM_GRID / 64.0).roundToInt() * 64).coerceAtLeast(1024)
		return PlanetNoise.Shape(0, 0, side / 2, maxOf(256, side / 64 / 16 * 16), climateScale = 8192.0 / side, halfZ = side / 4,
			biomeScale = PlanetNoise.biomes(side).first, split = true, whole = true, regions = PlanetNoise.biomes(side).second, ranges = PlanetNoise.ranges(side), warmth = body.warmth,
			folded = true, faces = SphereFrames.faces(play))
	}

	/** Whether any map's kept or being made (for tests). */
	fun anyKept(): Boolean = made.isNotEmpty()

	private fun make(star: Long, path: String, generator: ChunkGenerator, state: RandomState, shape: PlanetNoise.Shape, registry: Registry<Biome>, mine: Int): Map {
		val start = System.nanoTime()
		val palette = ConcurrentHashMap<String, Int>()
		val texels = ByteArray(WIDE * HIGH * TEXEL)
		val fluids = ConcurrentHashMap<String, Int>()
		fun fluid(state: BlockState): Int = 1 + fluids.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(state.block).toString()) { synchronized(fluids) { fluids.size } }
		val blocks = ConcurrentHashMap<String, Int>()
		val freezing = ConcurrentHashMap<String, Boolean>()
		/** Whether [biome]'s ground whitens and its water freezes where it's cold (FarFeatures.frozen: where its features have it). */
		fun freezes(biome: String): Boolean = freezing.computeIfAbsent(biome) {
			val holder = registry.getHolderOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(it)))
			holder.value().hasPrecipitation() &&
				(generator.getBiomeGenerationSettings(holder).features().getOrNull(GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal)?.size() ?: 0) > 0
		}
		val columns = ColumnSampler(generator, state)
		val minY = columns.minY
		val step = (generator.genDepth + 255) / 256
		// (Row by row on its own threads ([rows]); each row first checks its server's still running ([generation]).)
		// (Craters less than a texel left out: seen every so many blocks, they'd be specks.)
		val texel = shape.side / 4.0 / GlobeFaces.SIZE
		val all = (0 until HIGH).map { v -> CompletableFuture.runAsync({ Craters.over(texel) {
			if (generation.get() != mine) return@over
			val guess = intArrayOf(generator.seaLevel + 32)
			val out = DoubleArray(3)
			val at = DoubleArray(2)
			val probe = SurfaceProbe.of(columns, registry)
			for (u in 0 until WIDE) {
				GlobeFaces.out(v / GlobeFaces.SIZE, GlobeFaces.middle(u), GlobeFaces.middle(v % GlobeFaces.SIZE), out)
				// (The planet's axes to its ground's globe's: x out through the ground's middle, y east, z north.)
				shape.globe!!.toGround(-out[0], out[2], out[1], at)
				val x = floor(at[0]).toInt()
				val z = floor(at[1]).toInt()
				val column = columns.sample(x, z, guess)
				val wet = column.fluid != null
				val top = if (wet) maxOf(column.top, column.fluidTop) else column.top
				val cold = freezes(column.biome) && registry.get(ResourceLocation.parse(column.biome))!!.coldEnoughToSnow(BlockPos(x, top + 1, z))
				val index = palette.computeIfAbsent(column.biome) { synchronized(palette) { palette.size } }
				val t = (v * WIDE + u) * TEXEL
				texels[t] = index.toByte()
				texels[t + 1] = ((column.top - minY) / step).coerceIn(0, 255).toByte()
				texels[t + 2] = (column.fluid?.let { fluid(if (cold && it.`is`(Blocks.WATER)) Blocks.ICE.defaultBlockState() else it) } ?: 0).toByte()
				texels[t + 3] = ((column.fluidTop - minY) / step).coerceIn(0, 255).toByte()
				if (wet) continue
				// (Texels lie blocks by the thousand apart: its slope isn't theirs, so none's told.)
				val block = if (cold) Blocks.SNOW_BLOCK.defaultBlockState() else runCatching { probe?.layers(x, z, column.top, false, 0, 0.0, 0.0, texel)?.top }.getOrNull() ?: continue
				val kind = blocks.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(block.block).toString()) { synchronized(blocks) { blocks.size } }
				if (kind < 255) texels[t + 4] = (kind + 1).toByte()
			}
		} }, rows) }
		CompletableFuture.allOf(*all.toTypedArray()).join()
		if (generation.get() != mine) throw CancellationException("its server's stopped")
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
		return Map(star, path, WIDE, HIGH, names, fluidNames, blocks.entries.sortedBy { it.value }.map { it.key }, minY, step, generator.seaLevel, out.toByteArray())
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

	private fun write(file: Path, map: Map, key: Long) {
		try {
			Files.createDirectories(file.parent)
			val out = ByteArrayOutputStream()
			DataOutputStream(out).use { o ->
				o.writeInt(FORMAT)
				o.writeLong(key)
				o.writeInt(map.width); o.writeInt(map.height)
				o.writeInt(map.palette.size); map.palette.forEach(o::writeUTF)
				o.writeInt(map.fluids.size); map.fluids.forEach(o::writeUTF)
				o.writeInt(map.blocks.size); map.blocks.forEach(o::writeUTF)
				o.writeInt(map.minY); o.writeInt(map.step); o.writeInt(map.seaLevel)
				o.writeInt(map.data.size); o.write(map.data)
			}
			Files.write(file, out.toByteArray())
		} catch (e: Exception) {
			CreateAstronautics.LOGGER.warn("Couldn't keep the globe map {}", file, e)
		}
	}

	private fun read(file: Path, star: Long, path: String, key: Long): Map? {
		if (!Files.exists(file)) return null
		return try {
			DataInputStream(Files.newInputStream(file)).use { i ->
				check(i.readInt() == FORMAT)
				check(i.readLong() == key)
				val w = i.readInt(); val h = i.readInt()
				val palette = List(i.readInt()) { i.readUTF() }
				val fluids = List(i.readInt()) { i.readUTF() }
				val blocks = List(i.readInt()) { i.readUTF() }
				val minY = i.readInt(); val step = i.readInt(); val sea = i.readInt()
				val data = ByteArray(i.readInt()).also { i.readFully(it) }
				Map(star, path, w, h, palette, fluids, blocks, minY, step, sea, data)
			}
		} catch (e: Exception) {
			null
		}
	}
}
