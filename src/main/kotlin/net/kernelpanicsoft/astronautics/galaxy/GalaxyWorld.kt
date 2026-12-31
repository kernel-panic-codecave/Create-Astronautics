package net.kernelpanicsoft.astronautics.galaxy

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.LevelStorageSource
import java.nio.file.Path
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.world.PlanetClassFiles
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceKey
import net.minecraft.nbt.Tag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.saveddata.SavedData
import java.lang.Long.parseUnsignedLong
import java.lang.Long.toHexString
import java.util.concurrent.ConcurrentHashMap
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.Rifts
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.Doomed
import net.kernelpanicsoft.astronautics.space.Supernovae
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent

/**
 * A world's galaxy: what it was made from (saved in the overworld's data: chosen in Create World (GalaxyCreation), else
 * the first time it's asked for, from the config then and the world's seed; so later config changes leave it alone), the [Galaxy] built from that, and the
 * galactic clock. Galaxy work runs on worker threads ([query]), so generating stars and systems never holds up a tick.
 */
object GalaxyWorld {
	/** What a world's galaxy is made from: its preset's id, or a custom one's [design] (GalaxyDesign's text). */
	class Data(var preset: String = GalaxyPresets.MILKY_WAY.id, var stars: Double = 1e4, var seed: Long = 0L, var design: String = "", var deathsEvery: Double = GalaxyParameters.DEATHS_EVERY) : SavedData() {
		/** The stars that have died since the world began: when (play time, seconds), and how many of their planets the blast has been let loose on. */
		val dead = LinkedHashMap<Long, Pair<Double, Int>>()

		/** The stars to die that anyone's been by ([Doomed]). */
		val known = LinkedHashSet<Long>()

		/** The levels (surfaces, frames) their blasts have destroyed. */
		val gone = LinkedHashSet<String>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.putString("preset", preset)
			tag.putDouble("stars", stars)
			tag.putLong("seed", seed)
			tag.putDouble("deaths_every", deathsEvery)
			if (design.isNotEmpty()) tag.putString("design", design)
			val stars = CompoundTag()
			for ((star, died) in dead) stars.put(toHexString(star), CompoundTag().apply { putDouble("at", died.first); putInt("struck", died.second) })
			tag.put("dead", stars)
			tag.putLongArray("known", known.toLongArray())
			tag.put("gone", ListTag().apply { for (level in gone) add(StringTag.valueOf(level)) })
			return tag
		}

		/** Its galaxy's parameters. */
		fun parameters() = GalaxyParameters(seed, GalaxyPresets.of(preset, design), stars = stars, deathsEvery = deathsEvery)

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) =
				Data(tag.getString("preset"), tag.getDouble("stars"), tag.getLong("seed"), tag.getString("design"),
					if (tag.contains("deaths_every")) tag.getDouble("deaths_every") else GalaxyParameters.DEATHS_EVERY).also { data ->
					val stars = tag.getCompound("dead")
					for (star in stars.allKeys) stars.getCompound(star).let { data.dead[parseUnsignedLong(star, 16)] = it.getDouble("at") to it.getInt("struck") }
					tag.getLongArray("known").toCollection(data.known)
					tag.getList("gone", Tag.TAG_STRING.toInt()).mapTo(data.gone) { it.asString }
				}

			/** [parameters]' data: a custom preset's design with it. */
			fun of(parameters: GalaxyParameters) = Data(parameters.preset.id, parameters.stars, parameters.seed,
				if (parameters.preset.custom) parameters.preset.design.encode() else "", parameters.deathsEvery)
		}
	}

	private const val NAME = "astronautics_galaxy"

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
		// (The galaxy's mostly made as the overworld's loaded, before there's an End to find its rift's place in.)
		NeoForge.EVENT_BUS.addListener<LevelEvent.Load> { event -> (event.level as? ServerLevel)?.takeIf { it.dimension() == Level.END }?.let { end -> galaxy?.takeIf { server === end.server }?.let { rift(it, end) } } }
		// (Stars die on their day.)
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { event -> if (event.server.tickCount % 20 == 0) galaxy?.takeIf { server === event.server }?.let { advance(event.server, it) } }
		// (Joining players are told what the galaxy is made from: they build the same one themselves.)
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			val player = event.entity as? ServerPlayer ?: return@addListener
			val galaxy = of(player.server)
			val data = Data.of(galaxy.parameters)
			AstronauticsNetwork.toPlayer(player, Made(data.preset, data.stars, data.seed, data.design, data.deathsEvery, galaxy.loosed.toMap(), data(player.server).known.toList(), galaxy.wormholes.endPlace.toList()))
		}
	}

	/** To a client: what the world's galaxy is made from (it's deterministic: the client makes its own copy). */
	@Serializable
	data class Made(val preset: String, val stars: Double, val seed: Long, val design: String, val deathsEvery: Double, val loosed: Map<Long, Double>, val known: List<Long>, val rift: List<Double>) : ClientboundPacket {
		// (Made off the main thread: a galaxy takes a while to build; the client's copy till then the one before.)
		override fun handleOnClient(context: IPacketContext) {
			val classes = PlanetClassFiles.classes(context.player.registryAccess())
			val t = years(context.player.level())
			told.clear()
			told += loosed
			doomed = known.toSet()
			async {
				val galaxy = Galaxy(Data(preset, stars, seed, design, deathsEvery).parameters(), classes)
				for ((star, at) in told) galaxy.loose(star, at)
				galaxy.advance(t)
				// (Which only the server can tell: it's by the End's ground.)
				galaxy.wormholes.endPlace = rift.toDoubleArray()
				client = galaxy
				PlanetGravity.forgetClient()
				galaxy.sectors.prepareNames()
			}
		}
	}

	/** The stars dead since the world began, as the client's been told of them ([Galaxy.loosed]). */
	private val told = ConcurrentHashMap<Long, Double>()

	/** The stars to die that anyone's been by, as the client's been told of them. */
	@Volatile var doomed: Set<Long> = emptySet()
		private set

	/** To clients: the stars to die that anyone's been by. */
	@Serializable
	data class Known(val stars: List<Long>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) { doomed = stars.toSet() }
	}

	/** The stars to die that anyone's been by; and another, all told. */
	fun known(server: MinecraftServer): Set<Long> = data(server).known

	fun know(server: MinecraftServer, star: Long) {
		val data = data(server)
		if (!data.known.add(star)) return
		data.setDirty()
		AstronauticsNetwork.toPlayers(server.playerList.players, Known(data.known.toList()))
	}

	/** To clients: stars that have just died, and when (play time, seconds). */
	@Serializable
	data class Died(val loosed: Map<Long, Double>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			told += loosed
			val galaxy = client ?: return
			for ((star, at) in loosed) galaxy.loose(star, at)
			LocalTime.forget(context.player.level())
		}
	}

	/** [server]'s [galaxy]'s clock on to now: those that die let go of their planets, and their blasts go on. */
	private fun advance(server: MinecraftServer, galaxy: Galaxy) {
		val now = years(server)
		val died = galaxy.deaths.between(galaxy.years, now)
		if (died.isNotEmpty()) {
			val data = data(server)
			val at = SpaceClock.now(server)
			for (death in died) {
				CreateAstronautics.LOGGER.info("Supernova: {}", death.star)
				data.dead[death.star] = at to 0
				galaxy.loose(death.star, at)
			}
			data.setDirty()
		}
		galaxy.advance(now)
		if (died.isNotEmpty()) {
			AstronauticsNetwork.toPlayers(server.playerList.players, Died(died.associate { it.star to galaxy.loosed.getValue(it.star) }))
			for (level in server.allLevels) LocalTime.forget(level)
		}
		if (galaxy.loosed.isNotEmpty()) Supernovae.tick(server, galaxy)
		Doomed.tick(server, galaxy)
	}

	/** [level]'s destroyed: whoever was there and isn't on now is dead as they're back ([Supernovae]). */
	fun gone(server: MinecraftServer, level: ResourceKey<Level>) = data(server).run { gone += level.location().toString(); setDirty() }

	fun gone(server: MinecraftServer): Set<String> = data(server).gone

	fun isGone(server: MinecraftServer, level: String): Boolean = level in data(server).gone

	/** How many of dead star [star]'s planets its blast has been let loose on; and that it's [now] that many. */
	fun struck(server: MinecraftServer, star: Long): Int = data(server).dead[star]?.second ?: 0

	fun struck(server: MinecraftServer, star: Long, now: Int) = data(server).run {
		dead[star]?.let { dead[star] = it.first to now }
		setDirty()
	}

	/** The client's copy, from the last [Made] it was sent (null before). */
	@Volatile var client: Galaxy? = null
		private set

	/** Galaxy work on a worker thread (client or server): [work]'s future. */
	fun <T> async(work: () -> T): CompletableFuture<T> = CompletableFuture.supplyAsync({ work() }, workers)

	/** [server]'s galaxy (made, and its parameters saved, on first use). Call on the server thread. */
	fun of(server: MinecraftServer): Galaxy {
		galaxy?.takeIf { this.server === server }?.let { return it }
		val data = data(server)
		val made = Galaxy(data.parameters(), PlanetClassFiles.classes(server.registryAccess()))
		for ((star, died) in data.dead) made.loose(star, died.first)
		made.advance(years(server))
		server.getLevel(Level.END)?.let { rift(made, it) }
		async { made.sectors.prepareNames() }
		CreateAstronautics.LOGGER.info("Galaxy: {}, {} stars, radius {} ly", data.preset, "%.3g".format(data.stars), "%.0f".format(made.radius))
		galaxy = made
		this.server = server
		return made
	}

	/** [galaxy]'s tear to the End put where it is in [end]. */
	private fun rift(galaxy: Galaxy, end: ServerLevel) { galaxy.wormholes.endPlace = Rifts.place(galaxy, end) }

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(SavedData.Factory({
			// (New, and not made in Create World (GalaxyCreation writes those): from the config now and the world's seed.)
			val preset = AstronauticsConfig.Server.Galaxy.preset.takeIf { GalaxyPresets.byId(it) != null } ?: GalaxyPresets.MILKY_WAY.id
			Data(preset, AstronauticsConfig.Server.Galaxy.stars.coerceIn(1.0, GalaxyPresets.MILKY_WAY_STARS), server.worldData.worldGenOptions().seed(),
				deathsEvery = deathsEvery()).also { it.setDirty() }
		}, Data::load, null), NAME)

	/** The galactic clock: years since the world began (the overworld's game time at the configured rate). */
	fun years(server: MinecraftServer): Double = years(server.overworld())

	/** The same, as [level] has it (a client's too). */
	fun years(level: Level): Double = level.gameTime * AstronauticsConfig.Server.Galaxy.yearsPerTick

	/** How often (years) a new world's stars explode, by the config. */
	fun deathsEvery(): Double = maxOf(0.0, AstronauticsConfig.Server.Galaxy.supernovaHours) * TICKS_AN_HOUR * AstronauticsConfig.Server.Galaxy.yearsPerTick

	private const val TICKS_AN_HOUR = 72_000.0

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
