package net.kernelpanicsoft.astronautics.world

import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.UUID

/**
 * A planet's players' ticking areas carried round it (PlanetSurfaces: its level wraps at its square's edges). Vanilla
 * keeps the chunks round a player loaded and ticking (its simulation distance); on a planet, the part of that past an
 * edge is the far side's, so for a player near an edge, the same area is held round the player's ghosts: where the
 * player is a side's width over, across each edge (and corner) it's near. Their area reaches back in over the far edge,
 * onto the chunks the player's own would be if the world went round: those tick as the player's do, so what's there
 * moves (a mob following round the seam), and what crosses near a player comes into ticking ground.
 *
 * Anything else can hold an area the same way ([hold]: a centre and its key, as the game test does).
 */
object PlanetWrapTickets {
	/** The ghosts' tickets (by what holds them: its key). */
	val TICKET: TicketType<UUID> = TicketType.create("astronautics:planet_wrap", Comparator.naturalOrder())

	/** A ghost's ticket: in [level], at [chunk], reaching [distance] (a region ticket's). */
	private data class Ghost(val level: ResourceKey<Level>, val chunk: ChunkPos, val distance: Int)

	private data class Holder(val key: UUID, val level: ServerLevel, val centre: Vec3, val distance: Int)

	/** Each holder's ghosts' tickets as they are now. */
	private val held = HashMap<UUID, Set<Ghost>>()

	/** Each holder ([hold]) that isn't a player, by key: its level, centre and how far its area reaches (a ticket's distance). */
	private val others = HashMap<UUID, Triple<ServerLevel, Vec3, Int>>()

	/**
	 * Holds the area round [centre] in [level] carried round its planet, under [key], till [release]: as far as a
	 * player's reaches, unless [distance] (a region ticket's: ticking [distance] − 2 chunks round).
	 */
	fun hold(level: ServerLevel, centre: Vec3, key: UUID, distance: Int = level.server.playerList.simulationDistance + 2) {
		others[key] = Triple(level, centre, distance)
		update(level.server)
	}

	/** What [key]'s ghosts' tickets are now: their chunks and distances (for tests and debugging). */
	fun heldBy(key: UUID): List<Pair<ChunkPos, Int>> = held[key].orEmpty().map { it.chunk to it.distance }

	/** Lets go of what [key] held ([hold]). */
	fun release(server: MinecraftServer, key: UUID) {
		others.remove(key)
		update(server)
	}

	/**
	 * Where [centre]'s ghosts are on a planet of [shape], whose area reaches [reach] blocks round it: a side's width over
	 * across each edge (and corner) whose area would reach in over the square; over a north or south edge that folds, turned
	 * half round. None if it's nowhere near an edge.
	 */
	fun ghosts(shape: PlanetNoise.Shape, centre: Vec3, reach: Double): List<Vec3> {
		val side = shape.side.toDouble()
		val sideZ = shape.sideZ.toDouble()
		val (minX, maxX) = shape.centreX - shape.half.toDouble() to shape.centreX + shape.half.toDouble()
		val (minZ, maxZ) = shape.centreZ - shape.halfZ.toDouble() to shape.centreZ + shape.halfZ.toDouble()
		val out = ArrayList<Vec3>()
		for (i in -1..1) for (j in -1..1) {
			if (i == 0 && j == 0) continue
			val ghost = if (!shape.folded || j == 0) centre.add(i * side, 0.0, j * sideZ)
				else Vec3(shape.half + (i - (if (centre.x < 0.0) 1 else 0)) * side - centre.x, centre.y, j * sideZ - centre.z)
			// (Its area reaching in over the square.)
			if (ghost.x + reach >= minX && ghost.x - reach <= maxX && ghost.z + reach >= minZ && ghost.z - reach <= maxZ) out += ghost
		}
		return out
	}

	private fun onServerTick(event: ServerTickEvent.Post) {
		val server = event.server
		if (server.tickCount % 10 == 0) update(server)
	}

	private fun update(server: MinecraftServer) {
		// (A region ticket reaching d: level 33 − d at its centre, a chunk out one less; a player's ticking area its
		// simulation distance s, level 31 − s: the same at d = s + 2.)
		val players = server.playerList.simulationDistance + 2
		val wanted = HashMap<UUID, Set<Ghost>>()
		val holders = server.playerList.players.map { Holder(it.uuid, it.serverLevel(), it.position(), players) } +
			others.map { (key, at) -> Holder(key, at.first, at.second, at.third) }
		for ((key, level, centre, distance) in holders) {
			val shape = PlanetSurfaces.shape(level.dimension()) ?: continue
			val ghosts = ghosts(shape, centre, distance * 16.0).map {
				Ghost(level.dimension(), ChunkPos(SectionPos.blockToSectionCoord(it.x), SectionPos.blockToSectionCoord(it.z)), distance)
			}.toSet()
			if (ghosts.isNotEmpty()) wanted[key] = ghosts
		}
		for (key in held.keys + wanted.keys) {
			val had = held[key].orEmpty()
			val want = wanted[key].orEmpty()
			if (had == want) continue
			for (ghost in had - want) server.getLevel(ghost.level)?.chunkSource?.removeRegionTicket(TICKET, ghost.chunk, ghost.distance, key, true)
			for (ghost in want - had) server.getLevel(ghost.level)?.chunkSource?.addRegionTicket(TICKET, ghost.chunk, ghost.distance, key, true)
		}
		held.clear()
		held.putAll(wanted)
	}

	/** Forgets what's held (the server's levels and their tickets go with it). */
	private fun onServerStopped() {
		held.clear()
		others.clear()
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener(::onServerTick)
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { onServerStopped() }
	}
}
