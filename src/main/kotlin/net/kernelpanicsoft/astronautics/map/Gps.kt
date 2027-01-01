package net.kernelpanicsoft.astronautics.map

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.Elsewhere
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.floor

/**
 * GPS (docs/space.md: GPS): ships with a transmitter on them, in orbit ([Satellites]). Whoever has some in sight, with no world between, is told where the others
 * they're for and those ones' ships are: exactly, if [EXACT] of those satellites are in sight of what's told of (a place is the crossing of its distances from
 * three); by fewer only that it's somewhere in a circle. (No fourth, real GPS's, for the clocks.)
 */
object Gps {
	/** How many have to be in sight for an exact place. */
	const val EXACT = 3

	/** How far off a place may be by one satellite, and by two (blocks). */
	private val ROUGH = doubleArrayOf(0.0, 1500.0, 400.0)

	/** How often it's told (ticks), as often as the client's to go from one to the next. */
	const val EVERY = 10

	/** Somewhere told of: a player, or a [ship]; in [level] at [x], [y], [z], or within [rough] of there (0: just there). */
	@Serializable
	data class Mark(@Serializable(with = UuidSerializer::class) val id: UUID, val name: String, val ship: Boolean, val level: String, val x: Double, val y: Double, val z: Double, val rough: Double)

	/** To a player: how many satellites are in sight of them, and where the others are. */
	@Serializable
	data class Told(val sight: Int, val marks: List<Mark>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onTold(this)
	}

	/** On the client: what to do with what's told (client/map/Guide). */
	@JvmField
	var onTold: (Told) -> Unit = {}

	/** Those who've been told of any. */
	private val told = HashSet<UUID>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { if (it.server.tickCount % EVERY == 0) tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { told.remove(it.entity.uuid) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { told.clear() }
	}

	/** The GPS satellites there are, those in orbit. */
	private fun all(server: MinecraftServer) = Satellites.data(server).satellites.values.filter { it.kind == Satellites.Kind.GPS && it.ship != null && it.over != null }

	/** Those [player] has. */
	fun of(player: ServerPlayer): List<Satellites.Satellite> = all(player.server).filter { it.has(player.server, player.uuid, player.scoreboardName) }

	/**
	 * Whether [player] and [other] are to know where each other is: they're on a team, or share a satellite that's not for just anyone. One that is
	 * tells whoever's by it where they are themself, and nothing of who else is.
	 */
	fun together(player: ServerPlayer, other: UUID, name: String): Boolean {
		if (player.uuid == other) return true
		val board = player.server.scoreboard
		return board.getPlayersTeam(player.scoreboardName)?.let { it === board.getPlayersTeam(name) } == true ||
			of(player).any { it.access != Satellites.Access.EVERYONE && it.has(player.server, other, name) }
	}

	/** Whether [ship]'s owner has enough of them in sight of it for its exact place. */
	fun exact(server: MinecraftServer, ship: UUID): Boolean {
		val place = FarShips.data(server).known.values.firstNotNullOfOrNull { it.by[ship] }?.place ?: return false
		val owner = ShipOwners.of(server, ship)
		return Sky(server).over(place).count { if (owner == null) it.access == Satellites.Access.EVERYONE else it.has(server, owner.id, owner.name) } >= EXACT
	}

	/** Where [id], a player or a ship, is as [player] has it told by their satellites; null if it isn't. */
	fun find(player: ServerPlayer, id: UUID): Mark? {
		val server = player.server
		val sky = Sky(server)
		if (sky.place(player)?.let { sky.over(it) }.orEmpty().none { it.has(server, player.uuid, player.scoreboardName) }) return null
		val thing = server.playerList.getPlayer(id)?.let { player(sky, it) } ?: FarShips.data(server).known.entries.firstNotNullOfOrNull { (level, ships) -> ships.by[id]?.let { ship(sky, level, it) } } ?: return null
		return if (together(player, thing.owner, thing.ownerName)) mark(thing, by(player, thing)) else null
	}

	/** How much of [planet] one [high] over it (blocks) is in sight of, 0 to a half. */
	fun share(server: MinecraftServer, planet: Satellites.Planet, high: Double): Double {
		val galaxy = GalaxyWorld.of(server)
		val body = SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return 0.0)).body(planet.path) ?: return 0.0
		val radius = SphereFrames.trueRadius(body)
		return if (high <= 0.0) 0.0 else 0.5 * (1.0 - radius / (radius + high))
	}

	/** What's in sight of which satellites, now. */
	private class Sky(val server: MinecraftServer) {
		private val galaxy = GalaxyWorld.of(server)
		private val t = LocalFrames.now(server)
		private val frames = { key: ResourceKey<Level> -> LocalFrames.frame(server, key) }
		private val systems = HashMap<Long, PlaySystem?>()
		private val places = all(server).mapNotNull { each -> FarShips.data(server).known.values.firstNotNullOfOrNull { it.by[each.ship] }?.place?.let { each to it } }

		fun place(player: ServerPlayer) = Elsewhere.of(galaxy, frames, player.level().dimension(), player.level().seaLevel, Vector3d(player.x, player.eyeY, player.z), t)

		/** Those of the satellites in sight of [place]. */
		fun over(place: Elsewhere.Place): List<Satellites.Satellite> {
			val play = systems.getOrPut(place.star) { galaxy.star(place.star)?.let { SystemDimensions.play(galaxy.system(it)) } } ?: return emptyList()
			val round = play.dominant(place.at, t).path
			return places.filter { (each, at) -> at.star == place.star && each.over?.path == round && !Elsewhere.hidden(play, t, place.at, at.at) }.map { it.first }
		}
	}

	private class Thing(val id: UUID, val name: String, val ship: Boolean, val owner: UUID, val ownerName: String, val level: String, val at: Vector3d, val over: List<Satellites.Satellite>)

	private fun player(sky: Sky, it: ServerPlayer): Thing? = sky.place(it)?.let { at -> Thing(it.uuid, it.scoreboardName, false, it.uuid, it.scoreboardName, it.level().dimension().location().toString(), Vector3d(it.x, it.y, it.z), sky.over(at)) }

	private fun ship(sky: Sky, level: ResourceKey<Level>, it: FarShips.Known): Thing? {
		val owner = ShipOwners.of(sky.server, it.id) ?: return null
		return Thing(it.id, it.name ?: "", true, owner.id, owner.name, level.location().toString(), Vector3d(it.at), sky.over(it.place ?: return null))
	}

	/** How many of those in sight of [thing] tell [player] of it: theirs, and its owner's. */
	private fun by(player: ServerPlayer, thing: Thing) = thing.over.count { it.has(player.server, player.uuid, player.scoreboardName) && it.has(player.server, thing.owner, thing.ownerName) }

	private fun tick(server: MinecraftServer) {
		if (all(server).isEmpty()) {
			for (id in told) server.playerList.getPlayer(id)?.let { AstronauticsNetwork.toPlayer(it, Told(0, emptyList())) }
			told.clear()
			return
		}
		val sky = Sky(server)
		val players = server.playerList.players.mapNotNull { player -> player(sky, player)?.let { player to it } }.toMap()
		val things = players.filter { !it.key.isSpectator }.values + FarShips.data(server).known.flatMap { (level, ships) -> ships.by.values.mapNotNull { ship(sky, level, it) } }
		for (player in server.playerList.players) {
			val sight = players[player]?.over?.count { it.has(server, player.uuid, player.scoreboardName) } ?: 0
			if (sight == 0) {
				if (told.remove(player.uuid)) AstronauticsNetwork.toPlayer(player, Told(0, emptyList()))
				continue
			}
			told += player.uuid
			val on = Throats.shipOf(player)?.uniqueId
			val knows = HashMap<UUID, Boolean>()
			AstronauticsNetwork.toPlayer(player, Told(sight, things.mapNotNull { thing ->
				if (thing.id == player.uuid || thing.id == on || !knows.getOrPut(thing.owner) { together(player, thing.owner, thing.ownerName) }) return@mapNotNull null
				mark(thing, by(player, thing))
			}))
		}
	}

	/** [thing] by [by] satellites in sight of it; null by none. */
	private fun mark(thing: Thing, by: Int): Mark? {
		if (by == 0) return null
		if (by >= EXACT) return Mark(thing.id, thing.name, thing.ship, thing.level, thing.at.x, thing.at.y, thing.at.z, 0.0)
		// (The middle of a square it's in, its corners in the circle: however often it's told, it tells no more than that.)
		val side = ROUGH[by] * 1.4
		fun near(at: Double) = (floor(at / side) + 0.5) * side
		return Mark(thing.id, thing.name, thing.ship, thing.level, near(thing.at.x), 64.0, near(thing.at.z), ROUGH[by])
	}
}
