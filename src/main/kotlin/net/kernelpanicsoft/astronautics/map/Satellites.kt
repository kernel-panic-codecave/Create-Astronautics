package net.kernelpanicsoft.astronautics.map

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.ShipOrbits
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.Ores
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

/**
 * Satellites: ships with a survey scanner or a GPS transmitter on them, and whoever each is for; GPS ones only their places ([Gps] has the rest).
 * Survey satellites (docs/space.md: Survey satellites): ships with a survey scanner on them (content/survey), each mapping the ground of the
 * planet it's in orbit round, a strip under its way as wide as it's high ([Survey]). Worked out from its orbit, so it goes on with nobody near
 * and nothing loaded. What one's seen is told to whoever its owner says; and one who's no longer told keeps what they had ([Data.kept]).
 */
object Satellites {
	/** Who has what a satellite sees, besides its owner: those chosen, those of the owner's team, or everyone. */
	enum class Access { CHOSEN, TEAM, EVERYONE }

	/** What one's for: mapping what it passes over, or saying where those in sight of it are ([Gps]). */
	enum class Kind { SURVEY, GPS }

	/** A planet or moon: its star, and its path in that one's system. */
	data class Planet(val star: Long, val path: String)

	/** What's been seen of a planet, and how many times that's been added to. */
	class Seen(val survey: Survey = Survey(), var revision: Int = 0) {
		private var packed: Pair<Int, ByteArray>? = null
		fun packed(): ByteArray = (packed?.takeIf { it.first == revision } ?: (revision to LodFormat.compress(survey.cells)).also { packed = it }).second
	}

	/** One of them, by its scanner's [id]. */
	class Satellite(val id: UUID) {
		var kind = Kind.SURVEY
		var owner: UUID? = null
		var ownerName = ""
		var access = Access.CHOSEN
		var chosen: Map<UUID, String> = emptyMap()

		/** The ship its scanner's on (null: none, or it's no more), the planet it's in orbit round, and how high over it (blocks). */
		var ship: UUID? = null
		var over: Planet? = null
		var high = 0.0
		/** The play time its way's been worked out to. */
		var until = 0.0
		val seen = HashMap<Planet, Seen>()

		/** Whoever's been told what it's seen, by their names. */
		val had = HashMap<UUID, String>()
		/** How long its ship's been loaded with no word of its scanner (ticks). */
		var silent = 0
		/** The constellation it's one of ([Constellations]): who has it is as that says. */
		var plan: UUID? = null

		fun has(server: MinecraftServer, who: UUID, name: String): Boolean = has(server, owner, ownerName, access, chosen.keys, who, name)
	}

	/** Whether [who] has what's [owner]'s and for [access] and the [chosen]. */
	fun has(server: MinecraftServer, owner: UUID?, ownerName: String, access: Access, chosen: Collection<UUID>, who: UUID, name: String): Boolean = who == owner || when (access) {
		Access.CHOSEN -> who in chosen
		Access.TEAM -> server.scoreboard.getPlayersTeam(ownerName)?.let { it === server.scoreboard.getPlayersTeam(name) } == true
		Access.EVERYONE -> true
	}

	class Data : SavedData() {
		val satellites = LinkedHashMap<UUID, Satellite>()
		/** What players had from satellites that are no longer theirs. */
		val kept = HashMap<UUID, HashMap<Planet, Seen>>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Satellites", ListTag().apply {
				for (each in satellites.values) add(CompoundTag().apply {
					putUUID("Id", each.id)
					putString("Kind", each.kind.name)
					each.owner?.let { putUUID("Owner", it) }
					putString("OwnerName", each.ownerName)
					putString("Access", each.access.name)
					put("Chosen", names(each.chosen))
					put("Had", names(each.had))
					each.ship?.let { putUUID("Ship", it) }
					each.plan?.let { putUUID("Plan", it) }
					each.over?.let { putLong("Star", it.star); putString("Over", it.path) }
					putDouble("Until", each.until)
					put("Seen", seen(each.seen))
				})
			})
			tag.put("Kept", ListTag().apply { for ((who, seen) in kept) add(CompoundTag().apply { putUUID("Who", who); put("Seen", seen(seen)) }) })
			return tag
		}

		companion object {
			private fun names(all: Map<UUID, String>) = ListTag().apply { for ((id, name) in all) add(CompoundTag().apply { putUUID("Id", id); putString("Name", name) }) }
			private fun names(tag: CompoundTag, key: String): Map<UUID, String> = tag.getList(key, Tag.TAG_COMPOUND.toInt()).associate { (it as CompoundTag).getUUID("Id") to it.getString("Name") }
			private fun seen(all: Map<Planet, Seen>) = ListTag().apply {
				for ((planet, seen) in all) add(CompoundTag().apply { putLong("Star", planet.star); putString("Path", planet.path); putInt("Revision", seen.revision); putByteArray("Cells", seen.packed()) })
			}
			private fun seen(tag: CompoundTag, to: HashMap<Planet, Seen>) {
				for (each in tag.getList("Seen", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let {
					to[Planet(it.getLong("Star"), it.getString("Path"))] = Seen(Survey(LodFormat.decompress(it.getByteArray("Cells"), Survey.WIDE * Survey.HIGH)), it.getInt("Revision"))
				}
			}

			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply {
				for (each in tag.getList("Satellites", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let {
					val satellite = Satellite(it.getUUID("Id")).also { made -> satellites[made.id] = made }
					satellite.kind = Kind.valueOf(it.getString("Kind"))
					if (it.hasUUID("Owner")) satellite.owner = it.getUUID("Owner")
					satellite.ownerName = it.getString("OwnerName")
					satellite.access = Access.valueOf(it.getString("Access"))
					satellite.chosen = names(it, "Chosen")
					satellite.had += names(it, "Had")
					if (it.hasUUID("Plan")) satellite.plan = it.getUUID("Plan")
					if (it.hasUUID("Ship")) satellite.ship = it.getUUID("Ship")
					if (it.contains("Over")) satellite.over = Planet(it.getLong("Star"), it.getString("Over"))
					satellite.until = it.getDouble("Until")
					seen(it, satellite.seen)
				}
				for (each in tag.getList("Kept", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let { seen(it, kept.getOrPut(it.getUUID("Who"), ::HashMap)) }
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_satellites")

	/** How often they're moved on (ticks); and how long a ship's there with no scanner on it before it's no satellite. */
	private const val EVERY = 40
	private const val SILENT = 200

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { if (it.server.tickCount % EVERY == 0) tick(it.server) }
	}

	/** Told by a scanner that's loaded, now and then: it's on [ship] (null: on none), and whose it is. */
	fun heard(server: MinecraftServer, id: UUID, kind: Kind, ship: UUID?, owner: UUID?, ownerName: String, access: Access, chosen: Map<UUID, String>) {
		val data = data(server)
		val it = data.satellites[id] ?: if (ship == null) return else Satellite(id).also { made -> data.satellites[id] = made; made.kind = kind; made.until = LocalFrames.now(server) }
		it.silent = 0
		if (it.kind == kind && it.ship == ship && it.owner == owner && it.ownerName == ownerName && it.access == access && it.chosen == chosen) return
		it.kind = kind; it.ship = ship; it.owner = owner; it.ownerName = ownerName; it.access = access; it.chosen = chosen
		if (ship == null) it.over = null
		data.setDirty()
	}

	private fun tick(server: MinecraftServer) {
		val data = data(server)
		if (data.satellites.isEmpty()) return
		val now = LocalFrames.now(server)
		for (each in data.satellites.values) {
			val news = move(server, each, now)
			for (player in server.playerList.players) if (each.has(server, player.uuid, player.scoreboardName) && each.had.put(player.uuid, player.scoreboardName) == null) data.setDirty()
			// (No longer theirs: what it had seen by now, they keep.)
			for ((who, name) in each.had.toList()) if (!each.has(server, who, name)) {
				each.had -= who
				val kept = data.kept.getOrPut(who, ::HashMap)
				for ((planet, seen) in each.seen) kept.getOrPut(planet) { Seen() }.let { if (it.survey.merge(seen.survey)) it.revision++ }
				data.setDirty()
			}
			if (news) data.setDirty()
		}
	}

	/** [satellite] followed along its orbit to play time [now]; whether it's seen anything new. */
	private fun move(server: MinecraftServer, satellite: Satellite, now: Double): Boolean {
		val from = satellite.until
		val was = satellite.over
		satellite.until = now
		satellite.over = null
		val id = satellite.ship ?: return false
		val (level, ships) = FarShips.data(server).known.entries.firstOrNull { id in it.value.by } ?: run { satellite.ship = null; return true }
		val ship = ships.by[id]!!
		if (server.tickCount - ship.loaded <= EVERY) { satellite.silent += EVERY; if (satellite.silent > SILENT) { satellite.ship = null; return true } }
		val (star, orbit) = ShipOrbits.find(server, level, ships.sea, ship, now) ?: return false
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return false))
		val body = play.body(orbit.round) ?: return false
		if (satellite.kind == Kind.SURVEY && body.body?.let(GlobeMaps::mapped) != true || !SphereFrames.hasGround(server, star, body)) return false
		val r = orbit.r.toDoubleArray()
		satellite.high = (sqrt(r.sumOf { it * it }) - body.radius) * SphereFrames.SYSTEM_GRID
		val planet = Planet(star, body.path).also { satellite.over = it }
		if (satellite.kind == Kind.GPS) return false
		// (Just come there: from now on.)
		if (was != planet) return false
		val seen = satellite.seen.getOrPut(planet) { Seen() }
		return seen.survey.sweep(Conic(r, orbit.v.toDoubleArray(), body.gm, now), body.radius, SphereFrames.SYSTEM_GRID, from, now) { SphereFrames.spin(play, body, it) }.also { if (it) seen.revision++ }
	}

	/** All that [player] has of [planet]: what each satellite that's theirs has seen, and what they've kept. */
	private fun known(player: ServerPlayer, planet: Planet): List<Pair<UUID, Seen>> {
		val data = data(player.server)
		return data.satellites.values.filter { it.has(player.server, player.uuid, player.scoreboardName) }.mapNotNull { each -> each.seen[planet]?.let { each.id to it } } +
			listOfNotNull(data.kept[player.uuid]?.get(planet)?.let { player.uuid to it })
	}

	/** All that's been seen of [planet] for [player]. */
	fun seen(player: ServerPlayer, planet: Planet): List<Survey> = known(player, planet).map { it.second.survey }

	/** How common each ore is on [planet]. */
	fun ores(server: MinecraftServer, planet: Planet): List<Ores.Amount> {
		val galaxy = GalaxyWorld.of(server)
		return Ores.common(server, planet.star, galaxy.system(galaxy.star(planet.star) ?: return emptyList()).body(planet.path) ?: return emptyList())
	}

	/** To the server: what's there of planet [path] of [star]'s that's news since [stamp]? */
	@Serializable
	data class Ask(val star: Long, val path: String, val stamp: Long) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val all = known(player, Planet(star, path))
			val now = all.fold(0L) { hash, (id, seen) -> (hash * 31 + id.hashCode()) * 31 + seen.revision }
			if (now == stamp) return
			val cells = when (all.size) {
				0 -> ByteArray(0)
				1 -> all.single().second.packed()
				else -> LodFormat.compress(Survey().also { for ((_, seen) in all) it.merge(seen.survey) }.cells)
			}
			AstronauticsNetwork.toPlayer(player, Told(star, path, now, cells, if (all.isEmpty()) emptyList() else ores(player.server, Planet(star, path))))
		}
	}

	/** To a player: what they've got of planet [path] of [star]'s from satellites, by [stamp] ([cells]: a [Survey]'s, packed; none: nothing), and the [ores] that's found. */
	@Serializable
	data class Told(val star: Long, val path: String, val stamp: Long, val cells: ByteArray, val ores: List<Ores.Amount>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			here[Planet(star, path)] = Here(stamp, if (cells.isEmpty()) null else Survey(LodFormat.decompress(cells, Survey.WIDE * Survey.HIGH)), ores)
		}
	}

	// --- The client's ---

	private class Here(val stamp: Long, val survey: Survey?, val ores: List<Ores.Amount>)
	private val here = ConcurrentHashMap<Planet, Here>()
	private val asked = ConcurrentHashMap<Planet, Long>()
	private const val ASK_AGAIN = 3_000_000_000L

	/** On the client: what the player has of [planet] from satellites (null: nothing, as far as is known; a new one each time there's news), asked after now and then. */
	fun client(planet: Planet): Survey? {
		val now = System.nanoTime()
		val last = here[planet]
		if (asked[planet]?.let { now - it > ASK_AGAIN } != false) {
			asked[planet] = now
			AstronauticsNetwork.toServer(Ask(planet.star, planet.path, last?.stamp ?: 0L))
		}
		return last?.survey
	}

	/** On the client: how common each ore is on [planet], as satellites have found ([client]); none if they haven't. */
	fun clientOres(planet: Planet): List<Ores.Amount> = here[planet]?.ores ?: emptyList()

	/** On the client: forgets it all (a world left). */
	fun forgetClient() { here.clear(); asked.clear() }
}
