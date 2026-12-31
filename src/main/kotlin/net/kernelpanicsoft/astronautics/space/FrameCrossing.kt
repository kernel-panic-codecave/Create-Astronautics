package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import kotlin.math.sqrt

/**
 * Frames between maps (docs/space.md: frames): every sphere of influence is a map (SphereFrames), so crossing one's
 * edge is a frame's orbit changing the map it falls through, nothing in it moving. Each tick, a frame past its body's
 * reach goes out into what its map's in (a planet's map, its system), its body's place and velocity there added; one
 * within a body's reach in what it's in comes into the body's map, its place and velocity taken off. And what comes
 * into a map from a level that isn't one (up off a surface) goes into a frame there: one near ([JOIN]), or a new one
 * ([frameFor]).
 */
object FrameCrossing {
	/** How near a frame (true blocks) something coming into a map joins it instead of making its own. */
	const val JOIN = 4096.0

	/** Nor one going past it faster than this (blocks a second). */
	private const val PASSING = 1e4

	/** How many frames have changed maps (since the game started): for tests. */
	@Volatile
	var crossings = 0
		private set

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
	}

	/**
	 * A frame in [map] for a place [r] moving [v] there now (its blocks, a second): one with something in it whose
	 * origin's within [JOIN] of it (an empty one's left be: it may have fallen far from where it was left), or a new one
	 * made there; and its level.
	 */
	fun frameFor(server: MinecraftServer, map: ResourceKey<Level>, r: DoubleArray, v: DoubleArray): Pair<LocalFrames.Frame, ServerLevel> {
		val galaxy = GalaxyWorld.of(server)
		val grid = Grid.scale(galaxy, map)
		val t = LocalFrames.now(server)
		val at = DoubleArray(3)
		val going = DoubleArray(3)
		for (frame in LocalFrames.frames(server).filter { it.parent == map && it.pace == 1.0 && it.ahead == 0.0 }) {
			frame.at(t, at, going)
			if (sqrt((0..2).sumOf { (at[it] - r[it]) * (at[it] - r[it]) }) * grid >= JOIN || sqrt((0..2).sumOf { (going[it] - v[it]) * (going[it] - v[it]) }) * grid > PASSING) continue
			val level = server.getLevel(frame.key) ?: continue
			if (LocalFrames.ships(level).isNotEmpty() || LocalFrames.loose(level).isNotEmpty()) return frame to level
		}
		return LocalFrames.make(server, map, r, v)
	}

	/**
	 * A place [r] moving [v] (a second) in [map] (its blocks) in [frame] (true blocks, from its origin): its own taken
	 * off.
	 */
	fun local(galaxy: Galaxy, frame: LocalFrames.Frame, r: DoubleArray, v: DoubleArray, t: Double): Pair<Vec3, Vec3> {
		val fr = DoubleArray(3)
		val fv = DoubleArray(3)
		frame.at(t, fr, fv)
		val grid = Grid.scale(galaxy, frame.parent)
		return Vec3((r[0] - fr[0]) * grid, (r[1] - fr[1]) * grid, (r[2] - fr[2]) * grid) to
			Vec3((v[0] - fv[0]) * grid, (v[1] - fv[1]) * grid, (v[2] - fv[2]) * grid)
	}

	private fun tick(server: MinecraftServer) {
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		val fr = DoubleArray(3)
		val fv = DoubleArray(3)
		val br = DoubleArray(3)
		val bv = DoubleArray(3)
		for (frame in LocalFrames.frames(server).toList()) {
			frame.at(t, fr, fv)
			// (The bodies as they are for those in it.)
			val own = frame.own(t)
			val grid = Grid.scale(galaxy, frame.parent)
			// (Out of its body's map, past its reach, into what that's in: the body's place and velocity there added. Only
			// one crossing a tick: the next from where it is then.)
			val out = SphereFrames.body(galaxy, frame.parent)?.let { (_, body) ->
				if (sqrt(fr.sumOf { it * it }) * grid <= 1.01 * SphereFrames.reachTrue(body)) return@let false
				val outer = SphereFrames.origin(galaxy, { null }, frame.parent, own, br, bv) ?: return@let false
				val k = 1.0 / Grid.ratio(galaxy, frame.parent, outer)
				reparent(server, frame, outer, DoubleArray(3) { br[it] + fr[it] * k }, DoubleArray(3) { bv[it] + fv[it] * k })
				true
			} ?: false
			if (out) continue
			// (Into the map of a body it's come within the reach of: where it is and how it goes round the body there.)
			val (_, bodies) = SphereFrames.inside(galaxy, frame.parent) ?: continue
			val star = SphereFrames.mapOf(frame.parent)?.first ?: SystemDimensions.starOf(frame.parent) ?: continue
			for (body in bodies) {
				val key = SphereFrames.mapKey(star, body.path)
				SphereFrames.origin(galaxy, { null }, key, own, br, bv) ?: continue
				val offset = DoubleArray(3) { fr[it] - br[it] }
				if (sqrt(offset.sumOf { it * it }) * grid > SphereFrames.reachTrue(body)) continue
				val k = Grid.ratio(galaxy, key, frame.parent)
				reparent(server, frame, key, DoubleArray(3) { offset[it] * k }, DoubleArray(3) { (fv[it] - bv[it]) * k })
				break
			}
		}
	}

	private fun reparent(server: MinecraftServer, frame: LocalFrames.Frame, into: ResourceKey<Level>, r: DoubleArray, v: DoubleArray) {
		CreateAstronautics.LOGGER.info("Frames: frame {} from {} into {}", frame.id, frame.parent.location(), into.location())
		LocalFrames.reparent(server, frame, into, r, v)
		crossings++
	}
}
