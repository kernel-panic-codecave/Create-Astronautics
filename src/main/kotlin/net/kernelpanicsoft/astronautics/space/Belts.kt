package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.BeltFields
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.concurrent.ConcurrentHashMap

/**
 * Belts of asteroids and of ice as things to fly to (docs/space.md: asteroids): each a great many fields of rocks (physics-core's
 * BeltFields), far apart, each on its own orbit. A frame come within [NaturalWormholes.JOIN] of one stays by it, the field's middle at
 * its origin and its orbit the frame's (LocalFrames.Frame.field), till all that's in it is [NaturalWormholes.LEAVE] off; its rocks are
 * Debris', as those round a wormhole's mouth are.
 */
object Belts {
	/** How near a field (true blocks) a frame's watched, to come to stay by it, and how often who's near is looked at (ticks). */
	private const val WATCHED = 1.0e7
	private const val EVERY = 10

	/** By galaxy: the server's and the client's are two, in one game. */
	private val belts = ConcurrentHashMap<Pair<Galaxy, Long>, List<BeltFields>>()
	private const val KEPT = 16

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { near.clear(); belts.clear() }
	}

	/** [star]'s system's belts, as [galaxy] has them. */
	fun of(galaxy: Galaxy, star: Long): List<BeltFields> {
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return emptyList()))
		// (Others once its star's died and its planets are debris.)
		belts[galaxy to star]?.takeIf { it.size == play.system.belts.size && it.firstOrNull()?.play === play }?.let { return it }
		if (play.system.belts.isEmpty()) return emptyList()
		if (belts.size > KEPT) belts.clear()
		return play.system.belts.indices.map { BeltFields(play, it) }.also { belts[galaxy to star] = it }
	}

	fun of(galaxy: Galaxy, star: Long, belt: Int): BeltFields? = of(galaxy, star).getOrNull(belt)

	/** Each frame near enough a field to come up to it soon, that field, and its orbit. */
	private val near = HashMap<Long, Pair<LocalFrames.Field, Conic>>()

	private fun tick(server: MinecraftServer) {
		if (server.tickCount % EVERY == 0) look(server)
		if (near.isEmpty() && LocalFrames.frames(server).none { it.field != null }) return
		val t = LocalFrames.now(server)
		for (frame in LocalFrames.frames(server).toList()) {
			val level = server.getLevel(frame.key) ?: continue
			if (frame.field != null) {
				if (server.tickCount % EVERY == 0) stay(server, frame, level)
			} else near[frame.id]?.let { (field, orbit) -> come(server, frame, level, field, orbit, t) }
		}
	}

	/** Finds which frames are near a field. */
	private fun look(server: MinecraftServer) {
		near.clear()
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		val r = DoubleArray(3)
		for (frame in LocalFrames.frames(server)) {
			// (Run fast, it's past them before they'd be there.)
			if (frame.beside != null || frame.passage != null || frame.pace != 1.0 || NaturalWormholes.isView(server, frame.id)) continue
			val star = SystemDimensions.starOf(frame.parent) ?: continue
			val level = server.getLevel(frame.key) ?: continue
			if (level.players().isEmpty() && LocalFrames.ships(level).isEmpty()) continue
			frame.at(t, r, null)
			val (belt, found) = of(galaxy, star).mapNotNull { belt -> belt.near(r, WATCHED / SphereFrames.SYSTEM_GRID, frame.own(t)).firstOrNull()?.let { belt to it } }.minByOrNull { it.second.second } ?: continue
			near[frame.id] = LocalFrames.Field(star, belt.index, found.first) to belt.orbit(found.first)
		}
	}

	/** [frame], if it's come within reach of [field]: by it from now on, all that's in it where it was. */
	private fun come(server: MinecraftServer, frame: LocalFrames.Frame, level: ServerLevel, field: LocalFrames.Field, orbit: Conic, t: Double) {
		if (frame.beside != null || frame.pace != 1.0 || frame.parent != SystemDimensions.key(field.star)) return
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val m = DoubleArray(3)
		val u = DoubleArray(3)
		frame.at(t, r, v)
		orbit.at(frame.own(t), m, u)
		fun apart(a: DoubleArray, b: DoubleArray) = Vector3d(a[0] - b[0], a[1] - b[1], a[2] - b[2]).mul(SphereFrames.SYSTEM_GRID)
		val from = apart(m, r)
		if (from.length() >= NaturalWormholes.JOIN) return
		LocalFrames.shift(level, from, Vector3d(), Quaterniond(), apart(v, u))
		LocalFrames.settled(frame)
		frame.fall = orbit
		frame.field = field
		LocalFrames.changed(server)
		CreateAstronautics.LOGGER.info("Frames: {} by {}, {} from it", frame.id, field, from)
	}

	/** [frame], by a field: falling on its own again once all in it's gone from there. */
	private fun stay(server: MinecraftServer, frame: LocalFrames.Frame, level: ServerLevel) {
		if (LocalFrames.loose(level).any { it.position().length() < NaturalWormholes.LEAVE } || LocalFrames.ships(level).any { it.logicalPose().position().length() < NaturalWormholes.LEAVE }) return
		frame.field = null
		LocalFrames.changed(server)
	}

	/** A frame by [field], for something to be put in: one there with someone or something in it, or a new one; null if there's no such field. */
	fun by(server: MinecraftServer, field: LocalFrames.Field): ServerLevel? {
		LocalFrames.frames(server).firstOrNull { it.field == field && server.getLevel(it.key)?.let { level -> level.players().isNotEmpty() || LocalFrames.ships(level).isNotEmpty() } == true }
			?.let { return server.getLevel(it.key) }
		val orbit = of(GalaxyWorld.of(server), field.star, field.belt)?.takeIf { it.has(field.id) }?.orbit(field.id) ?: return null
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		orbit.at(LocalFrames.now(server), r, v)
		val (frame, level) = LocalFrames.make(server, SystemDimensions.key(field.star), r, v)
		frame.fall = orbit
		frame.field = field
		LocalFrames.changed(server)
		return level
	}
}
