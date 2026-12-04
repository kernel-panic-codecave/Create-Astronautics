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
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.QuartPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.storage.LevelResource
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.stream.IntStream
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.roundToInt

/**
 * Rocky worlds' maps, made on the server from each planet's own generator (as its surface will be generated:
 * PlanetSurfaces, PlanetNoise) and sent to the clients that ask (Globes paints them): longitude across, latitude down
 * ([WIDE] by [HIGH]), each texel its biome (by a palette) and the ground's height there, without generating a chunk: the
 * climate sampler's biome and the height where the terrain's final density turns solid (searched down from the
 * air above). Made on worker threads, kept in the world's folder, once each.
 */
object GlobeMaps {
	const val WIDE = 512
	const val HIGH = 256

	/** An Earth-sized planet's surface level's width (blocks); others in proportion to their radii. */
	const val EARTH_SIDE = 4_000_000.0

	/** Heights kept from this up, two blocks a step, in a byte. */
	const val LOWEST = -64

	/** The sea's level: water fills up to the block under it. */
	const val SEA = 63

	/**
	 * Whether ground at [top] (a texel's height: two blocks a step, so the top block's or the one under it) is under
	 * the sea: below the sea's top block, either way.
	 */
	fun wet(top: Int): Boolean = top < SEA - 1

	/** A map as sent: the planet ([star], [path]), its biomes' names, and its texels (deflated: biome, height pairs). */
	@Serializable
	data class Map(val star: Long, val path: String, val width: Int, val height: Int, val palette: List<String>, val data: ByteArray) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			received[star to path] = this
		}

		/** Its texels: biome index and height step pairs, row by row. */
		fun texels(): ByteArray {
			val inflater = Inflater()
			inflater.setInput(data)
			val out = ByteArray(width * height * 2)
			inflater.inflate(out)
			inflater.end()
			return out
		}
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

	/** Whether [body] gets a map made from a generator (for now: Earth-like worlds, whose generator is the overworld's). */
	fun mapped(body: Body): Boolean = !body.build.giant && body.planetClass.letter == 'M'

	private val made = ConcurrentHashMap<Pair<Long, String>, CompletableFuture<Map>>()
	private val workers = Executors.newFixedThreadPool(1) { Thread(it, "Astronautics globe maps").apply { isDaemon = true } }

	/** Star [star]'s planet [path]'s map: kept, or made (off thread); null if there's no such planet, or it has none. */
	fun map(server: MinecraftServer, star: Long, path: String): CompletableFuture<Map>? {
		made[star to path]?.let { return it }
		val galaxy = GalaxyWorld.of(server)
		val system = galaxy.system(galaxy.star(star) ?: return null)
		val body = system.planets.flatMap { listOf(it) + it.moons }.firstOrNull { it.path == path } ?: return null
		if (!mapped(body)) return null
		val file = server.getWorldPath(LevelResource.ROOT).resolve("data/create_astronautics/globes/${java.lang.Long.toHexString(star)}_$path.map")
		// (The generator and its noise state made here, on the server thread: the registries.)
		val overworld = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).getOrThrow(LevelStem.OVERWORLD)
		val generator = PlanetSurfaces.generator(server, overworld.generator()) as NoiseBasedChunkGenerator
		val seed = if (body.overworld) server.overworld().seed else server.overworld().seed xor (star * 31 + path.hashCode())
		val shape = shapeOf(body)
		val state = PlanetSurfaces.shape(RandomState.create(generator.generatorSettings().value(), server.registryAccess().lookupOrThrow(Registries.NOISE), seed), shape)
		return CompletableFuture.supplyAsync({
			read(file, star, path) ?: make(star, path, generator, state, shape).also { write(file, it) }
		}, workers).also { made[star to path] = it }
	}

	/** A planet's surface's shape: its width in proportion to its radius, its climate scaled to fit four continents' swings round. */
	fun shapeOf(body: Body): PlanetNoise.Shape {
		val side = ((EARTH_SIDE * body.radius / 32.0).roundToInt() * 32).coerceAtLeast(1024)
		return PlanetNoise.Shape(0, 0, side / 2, maxOf(256, side / 64 / 16 * 16), climateScale = 8192.0 / side)
	}

	private fun make(star: Long, path: String, generator: NoiseBasedChunkGenerator, state: RandomState, shape: PlanetNoise.Shape): Map {
		val start = System.nanoTime()
		val palette = ConcurrentHashMap<String, Int>()
		val texels = ByteArray(WIDE * HIGH * 2)
		val density = state.router().finalDensity()
		val sampler = state.sampler()
		val biomes = generator.biomeSource
		IntStream.range(0, HIGH).parallel().forEach { v ->
			var guess = 96
			for (u in 0 until WIDE) {
				val x = shape.centreX - shape.half + ((u + 0.5) / WIDE * shape.side).toInt()
				val z = shape.centreZ - shape.half + ((v + 0.5) / HIGH * shape.side).toInt()
				// (The ground: from air above the last column's (up in long strides while it's solid: past any cave), down
				// to the first solid, then to the block. Down from the air, a cave can't be met before the ground.)
				fun solid(y: Int) = density.compute(DensityFunction.SinglePointContext(x, y, z)) > 0.0
				var y = guess + 40
				while (y < 320 && solid(y)) y += 40
				while (y > LOWEST && !solid(y)) y -= 8
				var top = y
				for (k in 1..7) if (solid(y + k)) top = y + k
				guess = top
				val biome = biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(maxOf(top, 63)), QuartPos.fromBlock(z), sampler)
					.unwrapKey().map { it.location().toString() }.orElse("minecraft:plains")
				val index = palette.computeIfAbsent(biome) { synchronized(palette) { palette.size } }
				texels[(v * WIDE + u) * 2] = index.toByte()
				texels[(v * WIDE + u) * 2 + 1] = ((top - LOWEST) / 2).coerceIn(0, 255).toByte()
			}
		}
		val names = palette.entries.sortedBy { it.value }.map { it.key }
		// (How much of it is under water, and how much is ocean: the rest of the water is rivers, lakes, flooded shores.)
		var wet = 0; var oceans = 0
		for (i in 0 until WIDE * HIGH) {
			if (wet(LOWEST + 2 * (texels[i * 2 + 1].toInt() and 0xFF))) wet++
			if ("ocean" in names[texels[i * 2].toInt() and 0xFF]) oceans++
		}
		CreateAstronautics.LOGGER.info("Globe map of {}: {} under water, {} ocean", path,
			"%.2f".format(wet / (WIDE * HIGH).toDouble()), "%.2f".format(oceans / (WIDE * HIGH).toDouble()))
		val deflater = Deflater(Deflater.BEST_COMPRESSION)
		deflater.setInput(texels)
		deflater.finish()
		val out = ByteArrayOutputStream()
		val buffer = ByteArray(65536)
		while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
		deflater.end()
		CreateAstronautics.LOGGER.info("Globe map of {} made in {} ms: {} biomes, {} KB", path, (System.nanoTime() - start) / 1_000_000, names.size, out.size() / 1024)
		return Map(star, path, WIDE, HIGH, names, out.toByteArray())
	}

	private fun write(file: java.nio.file.Path, map: Map) {
		try {
			Files.createDirectories(file.parent)
			val out = ByteArrayOutputStream()
			java.io.DataOutputStream(out).use { o ->
				o.writeInt(map.width); o.writeInt(map.height)
				o.writeInt(map.palette.size); map.palette.forEach(o::writeUTF)
				o.writeInt(map.data.size); o.write(map.data)
			}
			Files.write(file, out.toByteArray())
		} catch (e: Exception) {
			CreateAstronautics.LOGGER.warn("Couldn't keep the globe map {}", file, e)
		}
	}

	private fun read(file: java.nio.file.Path, star: Long, path: String): Map? {
		if (!Files.exists(file)) return null
		return try {
			java.io.DataInputStream(Files.newInputStream(file)).use { i ->
				val w = i.readInt(); val h = i.readInt()
				val palette = List(i.readInt()) { i.readUTF() }
				val data = ByteArray(i.readInt()).also { i.readFully(it) }
				Map(star, path, w, h, palette, data)
			}
		} catch (e: Exception) {
			null
		}
	}
}
