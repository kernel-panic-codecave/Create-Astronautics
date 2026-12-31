package net.kernelpanicsoft.astronautics.map

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The maps of those who share a satellite made one (docs/space.md: The ground's map): while it's in orbit round the planet whose ground they're on, each gives what
 * they've seen of that and has what the others have, the later look at each chunk kept ([MapTile.merge]). The server keeps one a satellite, so they needn't be there
 * together; each player's own has the others' in it, theirs still if they're left out later. Its files are read and written on its own thread ([THREAD]).
 */
object SharedMaps {
	/** A satellite's map of one level's ground: its tiles' marks, once they've been looked through (its thread's own). */
	private class Pool(val dir: Path) {
		val marks: HashMap<MapKey, Long> by lazy { HashMap(MapTile.marks(dir)) }
		fun file(key: MapKey): Path = dir.resolve("${key.x}_${key.z}.map")
		fun read(key: MapKey): ByteArray? = if (key in marks) Files.readAllBytes(file(key)) else null
		fun write(key: MapKey, stored: ByteArray) {
			Files.createDirectories(dir)
			val fresh = dir.resolve("${key.x}_${key.z}.new")
			Files.write(fresh, stored)
			Files.move(fresh, file(key), StandardCopyOption.REPLACE_EXISTING)
			marks[key] = MapTile.mark(stored)
		}
	}

	/** A player who's sharing: the level they're in, the satellites it's by, and what's to be sent to them (their tiles, the pools they're in); the parts of a tile that's come. */
	private class Member(val level: String, val satellites: Set<UUID>) {
		val out = LinkedHashMap<MapKey, UUID>()
		val parts = ByteArrayOutputStream()
		var sending = false
	}

	private val members = HashMap<UUID, Member>()
	private val pools = HashMap<Pair<UUID, String>, Pool>()
	private val THREAD = Executors.newSingleThreadExecutor { Thread(it, "Astronautics shared maps").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

	/** How often who shares is looked at, and a tile's sent to each (ticks). */
	private const val LOOK = 40
	private const val SEND = 5

	/** The most of a tile in a packet to the server, and the most a tile may be (bytes). */
	const val PART = 24_000
	private const val MOST = 2_000_000

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { members.remove(it.entity.uuid) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> {
			members.clear()
			runCatching { THREAD.submit { pools.clear() }.get(60, TimeUnit.SECONDS) }
		}
	}

	private fun later(action: () -> Unit) = THREAD.execute { runCatching(action).onFailure { CreateAstronautics.LOGGER.warn("Shared maps: failed", it) } }

	/** [satellite]'s map of [level] (its thread's). */
	private fun pool(server: MinecraftServer, satellite: UUID, level: String): Pool = pools.getOrPut(satellite to level) {
		Pool(server.getWorldPath(LevelResource.ROOT).resolve("data/astronautics/maps/$satellite/${level.replace(':', '_').replace('/', '_')}"))
	}

	/** The satellites over the ground [player]'s on that they share with anyone. */
	private fun shared(player: ServerPlayer): Set<UUID> {
		val on = PlanetGravity.of(player.level())?.let { Satellites.Planet(it.star, it.body.path) } ?: return emptySet()
		return Satellites.data(player.server).satellites.values.filter {
			it.over == on && (it.access != Satellites.Access.CHOSEN || it.chosen.isNotEmpty()) && it.has(player.server, player.uuid, player.scoreboardName)
		}.mapTo(HashSet()) { it.id }
	}

	private fun tick(server: MinecraftServer) {
		if (server.tickCount % LOOK == 0) for (player in server.playerList.players) {
			val level = player.level().dimension().location().toString()
			val satellites = shared(player)
			val was = members[player.uuid]
			if (was?.level == level && was.satellites == satellites || was == null && satellites.isEmpty()) continue
			if (satellites.isEmpty()) members.remove(player.uuid) else members[player.uuid] = Member(level, satellites)
			AstronauticsNetwork.toPlayer(player, Sharing(level, satellites.isNotEmpty()))
		}
		if (server.tickCount % SEND == 0) for ((who, member) in members) {
			if (member.sending || member.out.isEmpty()) continue
			val player = server.playerList.getPlayer(who) ?: continue
			val (key, satellite) = member.out.entries.first().toPair()
			member.out -= key
			member.sending = true
			later {
				val stored = runCatching { pool(server, satellite, member.level).read(key) }.getOrNull()
				server.execute {
					member.sending = false
					if (stored != null && members[who] === member) AstronauticsNetwork.toPlayer(player, Tile(member.level, key.x, key.z, stored))
				}
			}
		}
	}

	/** To a player: the ground of [level] is to be shared now ([on]), so what have you of it? Or it's not any more. */
	@Serializable
	data class Sharing(val level: String, val on: Boolean) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onSharing(this)
	}

	/** To the server: the tiles there are of [level], [x], [z] and [marks] each; the [last] of them. */
	@Serializable
	data class Have(val level: String, val x: IntArray, val z: IntArray, val marks: LongArray, val last: Boolean) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val member = members[player.uuid]?.takeIf { it.level == level } ?: return
			if (x.size != z.size || x.size != marks.size) return
			val all = x.indices.associate { MapKey(0, x[it], z[it]) to marks[it] }
			val server = player.server
			later {
				val told = TOLD.getOrPut(member, ::HashMap).also { it += all }
				if (!last) return@later
				TOLD -= member
				val want = LinkedHashSet<MapKey>()
				val send = LinkedHashMap<MapKey, UUID>()
				for (satellite in member.satellites) {
					val pool = pool(server, satellite, level)
					for ((key, mark) in told) if (pool.marks[key] != mark) want += key
					for (key in pool.marks.keys) if (key !in told) send[key] = satellite
				}
				server.execute {
					if (members[player.uuid] !== member) return@execute
					member.out += send
					// (Given, what they haven't of it comes back to them: Give.)
					for (some in want.chunked(1000)) AstronauticsNetwork.toPlayer(player, Want(level, some.map { it.x }.toIntArray(), some.map { it.z }.toIntArray()))
				}
			}
		}
	}
	/** What each has told of, till that's all come (its thread's). */
	private val TOLD = HashMap<Member, HashMap<MapKey, Long>>()

	/** To a player: tiles of theirs of [level]'s ground the server's to have. */
	@Serializable
	data class Want(val level: String, val x: IntArray, val z: IntArray) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onWant(this)
	}

	/** To the server: a part of a tile of [level]'s, in order; the [last]. */
	@Serializable
	data class Give(val level: String, val x: Int, val z: Int, val data: ByteArray, val last: Boolean) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val member = members[player.uuid]?.takeIf { it.level == level } ?: return
			if (member.parts.size() + data.size > MOST) return member.parts.reset()
			member.parts.write(data)
			if (!last) return
			val stored = member.parts.toByteArray()
			member.parts.reset()
			// (Of the ground there is: a tile past its edge is nothing's.)
			val shape = PlanetGravity.of(player.level())?.shape ?: return
			val key = MapKey(0, x, z)
			if (key.blockX >= shape.half || key.blockX + key.span <= -shape.half || key.blockZ >= shape.halfZ || key.blockZ + key.span <= -shape.halfZ) return
			val server = player.server
			later {
				val given = MapTile.read(stored)
				for (satellite in member.satellites) {
					val pool = pool(server, satellite, level)
					val tile = pool.read(key)?.let { MapTile.read(it) } ?: MapTile()
					val news = tile.merge(given)
					if (news) pool.write(key, tile.write())
					val more = tile.mark != given.mark
					server.execute {
						for ((who, other) in members) if (other.level == level && satellite in other.satellites && if (who == player.uuid) more else news) other.out[key] = satellite
					}
				}
			}
		}
	}

	/** To a player: tile ([x], [z]) of [level]'s ground as those who share it have seen it ([MapTile.write]). */
	@Serializable
	data class Tile(val level: String, val x: Int, val z: Int, val data: ByteArray) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onTile(this)
	}

	/** On the client: what to do with what comes (client/map/MapSharing). */
	@JvmField
	var onSharing: (Sharing) -> Unit = {}
	@JvmField
	var onWant: (Want) -> Unit = {}
	@JvmField
	var onTile: (Tile) -> Unit = {}

	/** Tile [key] of [level]'s ground as [satellite]'s members have it, or [given] to it as another's would be (tests). */
	fun kept(server: MinecraftServer, satellite: UUID, level: String, key: MapKey): MapTile? = THREAD.submit<MapTile?> { pool(server, satellite, level).read(key)?.let { MapTile.read(it) } }.get(60, TimeUnit.SECONDS)
	fun give(server: MinecraftServer, satellite: UUID, level: String, key: MapKey, given: MapTile) {
		THREAD.submit { val pool = pool(server, satellite, level); pool.write(key, (pool.read(key)?.let { MapTile.read(it) } ?: MapTile()).also { it.merge(given) }.write()) }.get(60, TimeUnit.SECONDS)
		for (other in members.values) if (other.level == level && satellite in other.satellites) other.out[key] = satellite
	}
}
