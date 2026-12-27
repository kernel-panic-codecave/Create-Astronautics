package net.kernelpanicsoft.astronautics.space

import kotlin.math.floor
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudDrift
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.PI

/**
 * The weather at a place on a planet (docs/space.md: weather by region): its [WeatherField]'s there, by the space clock.
 * Where the game asks a level how hard it rains or thunders, it's told that of the place that's asking (LocalTime's), so
 * fires, crops, creatures and lightning have their own; a client's sky and sounds, its camera's. /weather sets a whole
 * planet's for as long as it says ([give]), and with the weather's gamerule off it stands still. The levels that have
 * it are those whose places have their own time ([LocalTime.has]); others keep the game's.
 */
object Weather {
	/** Weather given by command over a planet's own, from and until a game time: raining, thundering, or neither. */
	@Serializable
	data class Given(val rain: Boolean, val thunder: Boolean, val from: Long, val until: Long)

	/** What's told to clients, and kept with the world: levels' given weather by their names; when all weather was [stopped] (play time), or below zero if it goes on. */
	@Serializable
	data class Told(val given: Map<String, Given> = emptyMap(), val stopped: Double = GOES_ON) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			told = this
		}
	}

	private const val GOES_ON = -1.0

	/** The client's, as the server last told it. */
	@Volatile
	private var told = Told()

	private class Data(@Volatile var now: Told = Told()) : SavedData() {
		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag = tag.apply {
			putDouble("Stopped", now.stopped)
			put("Given", CompoundTag().also { all ->
				for ((name, given) in now.given) all.put(name, CompoundTag().apply {
					putBoolean("Rain", given.rain)
					putBoolean("Thunder", given.thunder)
					putLong("From", given.from)
					putLong("Until", given.until)
				})
			})
		}
	}

	private val FACTORY = SavedData.Factory(::Data, { tag, _ ->
		val all = tag.getCompound("Given")
		Data(Told(all.allKeys.associateWith { name ->
			all.getCompound(name).run { Given(getBoolean("Rain"), getBoolean("Thunder"), getLong("From"), getLong("Until")) }
		}, tag.getDouble("Stopped")))
	}, null)

	/** The server's, found once for each server (asked for many times a tick). */
	@Volatile
	private var kept: Pair<MinecraftServer, Data>? = null

	private fun data(server: MinecraftServer): Data {
		kept?.let { (of, data) -> if (of === server) return data }
		return server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_weather").also { kept = server to it }
	}

	private fun now(level: Level): Told = if (level is ServerLevel) data(level.server).now else told

	private fun change(server: MinecraftServer, now: Told) {
		data(server).run {
			this.now = now
			setDirty()
		}
		AstronauticsNetwork.toPlayers(server.playerList.players, now)
	}

	/** A level's planet and its weather; and what it was at the chunks last asked about. */
	private class Sky(val planet: PlanetGravity.Planet, val field: WeatherField, val clouds: CloudField) {
		val chunks = arrayOfNulls<Chunk>(CHUNKS)
	}

	/** The weather at chunk ([x], [z])'s middle at play time [t]. */
	private class Chunk(val x: Int, val z: Int, val t: Double, val state: WeatherField.State)

	private const val CHUNKS = 2048

	/** How far apart (seconds of play) a chunk's weather is looked at again. */
	private const val STEP = 1.0

	private val skies = Collections.synchronizedMap(WeakHashMap<Level, Sky>())

	private fun sky(level: Level): Sky? {
		val planet = LocalTime.planet(level) ?: return null
		skies[level]?.let { if (it.planet === planet) return it }
		val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client ?: return null
		val climate = climate(level, planet.body)
		val seed = seed(galaxy, planet.star, planet.body)
		val field = WeatherField(seed, planet.shape.side.toDouble(), climate)
		return Sky(planet, field, clouds(seed, planet.shape, field)).also { skies[level] = it }
	}

	/** Whether [level]'s places each have their own weather. */
	@JvmStatic
	fun has(level: Level): Boolean = LocalTime.has(level)

	/** The weather in [level] at ([x], [z]) at play time [t], by its planet alone (no command's), or null if it has the game's. */
	fun at(level: Level, x: Double, z: Double, t: Double): WeatherField.State? = sky(level)?.let { at(it, x, z, t) }

	private fun at(sky: Sky, x: Double, z: Double, t: Double): WeatherField.State {
		return sky.field.at(sky.planet.latitude(x, z), PI + sky.planet.longitude(x, z), t)
	}

	/** The weather in [level] at ([x], [z]) now, a command's over its planet's, or null if it has the game's. */
	fun now(level: Level, x: Double, z: Double): WeatherField.State? {
		val sky = sky(level) ?: return null
		return over(level) { at(sky, x, z, time(level)) }
	}

	/** The clouds of [level]'s planet, or null if it has the game's. */
	fun clouds(level: Level): CloudField? = sky(level)?.clouds

	/** [body]'s weather and [clouds] over all its map, from off it: [at] each place by its planet's own, under what's been given its surface [dimension] (if it's known). */
	class Above internal constructor(val clouds: CloudField, private val dimension: String?, private val at: (Double, Double, Double) -> WeatherField.State) {
		/** The weather as it is now, by [level]'s clock: that at (x, z) on the map, to be asked anywhere. */
		fun now(level: Level): (Double, Double) -> WeatherField.State {
			val t = time(level)
			val much = given(level, dimension)
			return { x, z -> over(much) { at(x, z, t) } }
		}
	}

	/** The weather over [star]'s [body], its map's [shape], as [level]'s side knows it; null if it hasn't any. */
	fun above(level: Level, star: Long, body: PlayBody, shape: PlanetNoise.Shape, dimension: String?): Above? {
		val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client ?: return null
		val climate = climate(level, body)
		if (climate.cloud <= 0.0) return null
		val seed = seed(galaxy, star, body)
		val field = WeatherField(seed, shape.side.toDouble(), climate)
		return Above(clouds(seed, shape, field), dimension) { x, z, t ->
			field.at(PlanetNoise.latitude(shape, x, z), PI + PlanetNoise.longitude(shape, x, z), t)
		}
	}

	/** The clouds over a map's [shape], from its middle, carried by its [field]'s winds. */
	private fun clouds(seed: Long, shape: PlanetNoise.Shape, field: WeatherField): CloudField {
		val side = shape.side.toDouble(); val sideZ = shape.sideZ.toDouble()
		return CloudField(seed, side, sideZ, CloudDrift(side, sideZ, field.winds) { x, z ->
			PlanetNoise.latitude(shape, shape.centreX + x, shape.centreZ + z) to PI + PlanetNoise.longitude(shape, shape.centreX + x, shape.centreZ + z)
		})
	}

	private fun climate(level: Level, body: PlayBody): WeatherField.Climate =
		body.body?.planetClass?.let { PlanetStyles.of(level.registryAccess(), it) }?.value()?.weather ?: WeatherField.Climate.NONE

	private fun seed(galaxy: Galaxy, star: Long, body: PlayBody): Long = Hash.of(galaxy.seed, star, body.path.hashCode().toLong())

	private fun time(level: Level): Double = now(level).stopped.let { if (it >= 0.0) it else SpaceClock.seconds(level) }

	/** [now] for all of the chunk ([x], [z]) is in: kept a second, as every chunk asks each tick. */
	private fun chunk(level: Level, sky: Sky, x: Double, z: Double): WeatherField.State {
		val cx = floor(x / 16.0).toInt()
		val cz = floor(z / 16.0).toInt()
		val t = floor(time(level) / STEP) * STEP
		val i = (cx * 31 + cz) and (CHUNKS - 1)
		sky.chunks[i]?.let { if (it.x == cx && it.z == cz && it.t == t) return it.state }
		return at(sky, cx * 16.0 + 8.0, cz * 16.0 + 8.0, t).also { sky.chunks[i] = Chunk(cx, cz, t, it) }
	}

	/** Weather given a level's planet, and how much of it there is yet (0 to 1). */
	private class Over(val given: Given, val on: Double)

	/** What's been given the level named [dimension], as [level]'s clock has it, coming on and going off as the game's does; null if nothing. */
	private fun given(level: Level, dimension: String?): Over? {
		val now = now(level)
		val given = now.given[dimension ?: return null] ?: return null
		return Over(given, minOf(level.gameTime - given.from, if (now.stopped >= 0.0) TURNS else given.until - level.gameTime).coerceIn(0L, TURNS) / TURNS.toDouble())
	}

	/** [own], or [level]'s given weather over it. */
	private inline fun over(level: Level, own: () -> WeatherField.State): WeatherField.State = over(given(level, level.dimension().location().toString()), own)

	private inline fun over(over: Over?, own: () -> WeatherField.State): WeatherField.State {
		val given = over?.given ?: return own()
		val on = over.on
		if (on <= 0.0) return own()
		val rain = if (given.rain) 1.0 else 0.0
		val thunder = if (given.thunder) 1.0 else 0.0
		if (on >= 1.0 && given.rain) return WeatherField.State(rain, rain, thunder)
		val was = own()
		// (Clear's fair: less cloud than there'd be, thick and thin where it was.)
		val cloud = if (given.rain) 1.0 else was.cloud * FAIR
		return WeatherField.State(was.cloud + (cloud - was.cloud) * on, was.rain + (rain - was.rain) * on, was.thunder + (thunder - was.thunder) * on)
	}

	/** How much of its cloud there is where it's been said to be clear. */
	private const val FAIR = 0.6

	/** How long given weather takes to come on, and to go (ticks: the game's own). */
	private const val TURNS = 100L

	/** Over these heights a client's camera is rising out of the weather, and is out of it (blocks). */
	private const val IN_IT = 256.0
	private const val OUT_OF_IT = 512.0

	/** The weather where [level]'s being asked from, or null if it has the game's. */
	private fun here(level: Level): WeatherField.State? {
		val sky = sky(level) ?: return null
		LocalTime.asker(level)?.let { return over(level) { chunk(level, sky, it.x, it.z) } }
		val camera = (if (level.isClientSide) LocalTime.camera() else null)
		if (camera == null) {
			val spawn = level.levelData.spawnPos
			return over(level) { chunk(level, sky, spawn.x.toDouble(), spawn.z.toDouble()) }
		}
		val state = over(level) { at(sky, camera.x, camera.z, time(level)) }
		val under = ((OUT_OF_IT - camera.y) / (OUT_OF_IT - IN_IT)).coerceIn(0.0, 1.0)
		return if (under >= 1.0) state else WeatherField.State(state.cloud, state.rain * under, state.thunder * under)
	}

	/** How hard it rains in [level] for whoever's asking (Level.getRainLevel), or the game's [own]. */
	@JvmStatic
	fun rain(level: Level, own: Float): Float = here(level)?.rain?.toFloat() ?: own

	/** How hard it thunders in [level] for whoever's asking (Level.getThunderLevel: with its rain), or the game's [own]. */
	@JvmStatic
	fun thunder(level: Level, own: Float): Float = here(level)?.let { it.thunder * it.rain }?.toFloat() ?: own

	/** Whether there's a storm in [level] at ([x], [z]) at play time [t] dark enough to sleep through (its planet's own). */
	fun storms(level: Level, x: Double, z: Double, t: Double): Boolean =
		now(level).stopped < 0.0 && at(level, x, z, t)?.let { it.thunder * it.rain > THUNDERING } == true

	private const val THUNDERING = 0.9

	/** /weather, or another mod's: [level]'s whole planet has this for [ticks]; whether it's one with its own weather. */
	@JvmStatic
	fun give(level: ServerLevel, rain: Boolean, thunder: Boolean, ticks: Int): Boolean {
		if (!has(level)) return false
		val server = level.server
		val name = level.dimension().location().toString()
		val now = data(server).now
		val time = level.gameTime
		// (In place of what was given before, at once.)
		val from = now.given[name]?.takeIf { it.until > time }?.let { minOf(it.from, time - TURNS) } ?: time
		change(server, now.copy(given = now.given + (name to Given(rain, rain && thunder, from, time + (if (ticks > 0) ticks else LASTS)))))
		return true
	}

	/** How long given weather lasts if it isn't said (ticks). */
	private const val LASTS = 12_000

	/** [level]'s planet has its own weather again, if a command's was over it. */
	@JvmStatic
	fun ungive(level: ServerLevel): Boolean {
		if (!has(level)) return false
		val now = data(level.server).now
		val name = level.dimension().location().toString()
		if (name in now.given) change(level.server, now.copy(given = now.given - name))
		return true
	}

	private fun tick(server: MinecraftServer) {
		val now = data(server).now
		val goes = server.gameRules.getBoolean(GameRules.RULE_WEATHER_CYCLE)
		if (!goes) {
			if (now.stopped < 0.0) change(server, now.copy(stopped = SpaceClock.now(server)))
			// (What's given lasts while it's stopped.)
			else if (now.given.isNotEmpty()) data(server).run { this.now = now.copy(given = now.given.mapValues { it.value.copy(until = it.value.until + 1) }); setDirty() }
			return
		}
		val time = server.overworld().gameTime
		val left = now.given.filterValues { it.until > time }
		if (now.stopped >= 0.0 || left.size != now.given.size) change(server, Told(left))
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Pre> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			(event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, data(it.server).now) }
		}
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> {
			kept = null
			told = Told()
		}
	}
}
