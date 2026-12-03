package net.kernelpanicsoft.astronautics.galaxy

import dev.nyon.klf.MOD_BUS
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.LevelStorageSource
import java.nio.file.Path
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent

/**
 * A world's galaxy: what it was made from (saved in the overworld's data: chosen in Create World (GalaxyCreation), else
 * the first time it's asked for, from the config then and the world's seed; so later config changes leave it alone), the [Galaxy] built from that, and the
 * galactic clock. Galaxy work runs on worker threads ([query]), so generating stars and systems never holds up a tick.
 */
object GalaxyWorld {
	/** What a world's galaxy is made from: its preset's id, or a custom one's [design] (GalaxyDesign's text). */
	class Data(var preset: String = GalaxyPresets.MILKY_WAY.id, var stars: Double = 1e4, var seed: Long = 0L, var design: String = "") : SavedData() {
		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.putString("preset", preset)
			tag.putDouble("stars", stars)
			tag.putLong("seed", seed)
			if (design.isNotEmpty()) tag.putString("design", design)
			return tag
		}

		/** Its galaxy's parameters. */
		fun parameters() = GalaxyParameters(seed, GalaxyPresets.of(preset, design), stars = stars)

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) =
				Data(tag.getString("preset"), tag.getDouble("stars"), tag.getLong("seed"), tag.getString("design"))

			/** [parameters]' data: a custom preset's design with it. */
			fun of(parameters: GalaxyParameters) = Data(parameters.preset.id, parameters.stars, parameters.seed,
				if (parameters.preset.custom) parameters.preset.design.encode() else "")
		}
	}

	private const val NAME = "create_astronautics_galaxy"

	/** The longest a custom design's text may be (in a packet). */
	private const val DESIGN_LENGTH = 32767

	/** Where a world's galaxy data is ([access]'s overworld data, as its data storage keeps it). */
	fun dataFile(access: LevelStorageSource.LevelStorageAccess): Path =
		access.getDimensionPath(Level.OVERWORLD).resolve("data").resolve("$NAME.dat")

	@Volatile private var galaxy: Galaxy? = null
	@Volatile private var server: MinecraftServer? = null

	private val threads = AtomicInteger()
	/** The galaxy's workers: daemon threads, a few (generation is pure; queries don't share state). */
	private val workers: ExecutorService = Executors.newFixedThreadPool(2) { work ->
		Thread(work, "Relativity galaxy ${threads.incrementAndGet()}").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { galaxy = null; server = null }
		MOD_BUS.addListener(::registerPayloads)
		// (Joining players are told what the galaxy is made from: they build the same one themselves.)
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			val player = event.entity as? ServerPlayer ?: return@addListener
			val galaxy = of(player.server)
			val data = Data.of(galaxy.parameters)
			PacketDistributor.sendToPlayer(player, Made(data.preset, data.stars, data.seed, data.design))
		}
	}

	/** To a client: what the world's galaxy is made from (it's deterministic: the client makes its own copy). */
	data class Made(val preset: String, val stars: Double, val seed: Long, val design: String) : CustomPacketPayload {
		override fun type() = TYPE
	}

	val TYPE = CustomPacketPayload.Type<Made>(CreateAstronautics.id("galaxy"))

	private val CODEC: StreamCodec<FriendlyByteBuf, Made> = StreamCodec.of(
		{ buf, made -> buf.writeUtf(made.preset); buf.writeDouble(made.stars); buf.writeLong(made.seed); buf.writeUtf(made.design, DESIGN_LENGTH) },
		{ buf -> Made(buf.readUtf(), buf.readDouble(), buf.readLong(), buf.readUtf(DESIGN_LENGTH)) },
	)

	/** The client's copy, from the last [Made] it was sent (null before). */
	@Volatile var client: Galaxy? = null
		private set

	private fun registerPayloads(event: RegisterPayloadHandlersEvent) {
		event.registrar("1").playToClient(TYPE, CODEC) { made, context ->
			val galaxy = Galaxy(Data(made.preset, made.stars, made.seed, made.design).parameters())
			async { galaxy.sectors.prepareNames() }
			context.enqueueWork { client = galaxy }
		}
	}

	/** Galaxy work on a worker thread (client or server): [work]'s future. */
	fun <T> async(work: () -> T): CompletableFuture<T> = CompletableFuture.supplyAsync({ work() }, workers)

	/** [server]'s galaxy (made, and its parameters saved, on first use). Call on the server thread. */
	fun of(server: MinecraftServer): Galaxy {
		galaxy?.takeIf { this.server === server }?.let { return it }
		val storage = server.overworld().dataStorage
		val data = storage.computeIfAbsent(SavedData.Factory({
			// (New, and not made in Create World (GalaxyCreation writes those): from the config now and the world's seed.)
			val preset = AstronauticsConfig.Server.Galaxy.preset.takeIf { GalaxyPresets.byId(it) != null } ?: GalaxyPresets.MILKY_WAY.id
			Data(preset, AstronauticsConfig.Server.Galaxy.stars.coerceIn(1.0, GalaxyPresets.MILKY_WAY_STARS), server.worldData.worldGenOptions().seed()).also { it.setDirty() }
		}, Data::load, null), NAME)
		val made = Galaxy(data.parameters())
		async { made.sectors.prepareNames() }
		CreateAstronautics.LOGGER.info("Galaxy: {}, {} stars, radius {} ly", data.preset, "%.3g".format(data.stars), "%.0f".format(made.radius))
		galaxy = made
		this.server = server
		return made
	}

	/** The galactic clock: years since the world began (the overworld's game time at the configured rate). */
	fun years(server: MinecraftServer): Double = server.overworld().gameTime * AstronauticsConfig.Server.Galaxy.yearsPerTick

	/**
	 * [work] on [server]'s galaxy on a worker thread, then [done] with its result back on the server thread (or
	 * [failed], with what went wrong). The galaxy itself is fetched on the calling (server) thread first.
	 */
	fun <T> query(server: MinecraftServer, work: (Galaxy) -> T, done: (T) -> Unit, failed: (Throwable) -> Unit = {}) {
		val galaxy = of(server)
		CompletableFuture.supplyAsync({ work(galaxy) }, workers).whenComplete { result, error ->
			server.execute {
				if (error != null) {
					CreateAstronautics.LOGGER.error("Galaxy query failed", error)
					failed(error)
				} else done(result)
			}
		}
	}
}
