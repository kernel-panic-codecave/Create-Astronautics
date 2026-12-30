package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.entity.PartEntity
import org.joml.Vector3d
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import java.util.UUID
import kotlin.math.sqrt

/**
 * Going through a tear in space (physics-core galaxy.Rift): a solid shape, the same place at both its ends, stood the same
 * way. What goes in at any of its faces is by its other end the same tick, just where it was by this one and moving as it was, so
 * inside that one, and flies on out of it; one that turns round in it and comes out the way it went in is back where it was. So it's
 * a way both ways, as a wormhole's mouth is. A ship goes as who's aboard sees it go (Throats.eyes), all that's aboard with it, if it fits;
 * one that doesn't flies on past, on this side.
 */
object Rifts {
	/**
	 * Where something by a tear was last: in which level, where by the tear's axes, till when (its level's time) it's not to be
	 * taken, and, come through and not out yet, which way it was going as it went in.
	 */
	private class Was(val level: ResourceKey<Level>, val place: DoubleArray, val left: Long, val way: DoubleArray?)

	/** Something gone across: in at [at] (null: back out the way it came in), going [way]. */
	private class Crossing(val at: DoubleArray?, val way: DoubleArray)

	/** How long (ticks) what's come through isn't taken back: what followed it, a ship docked behind say, is outside yet, and goes in after it. */
	private const val LEFT = 200L

	private val was = HashMap<UUID, Was>()

	/** How much of a ship's box may be outside it where it goes in (blocks): its corners are mostly empty. */
	private const val SLACK = 3.0

	/** How soon (seconds) before a thing's there its chunks at the other end are loaded. */
	private const val AHEAD = 5.0

	fun clear() = was.clear()

	/** What's crossed [rift], its middle at [centre] in [from], in the tick past: put by its other end, at [there] in [to]. Whether anything has. */
	fun cross(from: ServerLevel, centre: Vec3, to: () -> ServerLevel?, there: Vec3, rift: Rift): Boolean {
		val ships = LocalFrames.ships(from).filter { place(it).distanceTo(centre) < 2.0 * rift.reach }
		// (All its entities, not those of loaded sections only: what's aboard a fast ship may be in one still loading.)
		val by = AABB.ofSize(centre, 4.0 * rift.reach, 4.0 * rift.reach, 4.0 * rift.reach)
		val loose = from.allEntities.filter { by.contains(it.position()) && it !is EnderDragon && it !is PartEntity<*> && LocalFrames.isLoose(it) }
		if (ships.isEmpty() && loose.isEmpty()) return false
		fun at(p: Vec3) = rift.place(p.x - centre.x, p.y - centre.y, p.z - centre.z)
		for (ship in ships) {
			val now = at(Throats.eyes(from, ship, place(ship)))
			val hit = moved(ship.uniqueId, from, rift, now)
			if (hit == null) {
				RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d())?.let {
					val v = Vec3(it.x, it.y, it.z)
					// (Come through, and in it still: its way on kept loaded, or it'd be put away as it left what was loaded for it, whoever's aboard's own chunks still to come.)
					if (was[ship.uniqueId]?.way != null) for (s in 0..1) Throats.warmRound(from, place(ship).add(v.scale(s.toDouble())), wait = false)
					else near(ship, from, to, there.subtract(centre), rift, now, v)
				}
				continue
			}
			if (hit.at != null && !fits(ship, ::at, rift, hit.at, hit.way, now)) continue
			// (What's touching it, docked say, with it.)
			val box = IPSableBridge.worldAabb(ship).inflate(0.5)
			val going = ships.filter { it === ship || IPSableBridge.worldAabb(it).intersects(box) }
			return go(from, centre, to() ?: return false, there, going, loose.filter { Throats.shipOf(it) in going }, rift, hit, now, ::at)
		}
		for (entity in loose) {
			val now = at(if (entity is ServerPlayer) entity.eyePosition else entity.position().add(0.0, entity.bbHeight / 2.0, 0.0))
			val hit = moved(entity.uuid, from, rift, now) ?: continue
			// (Aboard a ship: with it, or not at all.)
			if (Throats.shipOf(entity) != null) continue
			return go(from, centre, to() ?: return false, there, emptyList(), listOf(entity), rift, hit, now, ::at)
		}
		return false
	}

	/** How [id], now at [now] by [rift]'s axes, has gone across since it was last seen; null if it hasn't. */
	private fun moved(id: UUID, level: ServerLevel, rift: Rift, now: DoubleArray): Crossing? {
		val before = was[id]?.takeIf { it.level == level.dimension() }
		val inside = rift.clearance(now) >= 0.0
		// (In it, it's followed: it may go in again once it's out.)
		val left = if (before == null || inside) 0L else before.left
		val held = level.gameTime < left
		was[id] = Was(level.dimension(), now, left, before?.way?.takeIf { inside || held })
		if (before == null) return null
		val way = DoubleArray(3) { now[it] - before.place[it] }
		val length = sqrt(way.sumOf { it * it })
		if (length < 1e-9) return null
		for (i in 0..2) way[i] /= length
		if (before.way != null) {
			// (Come through: only out the way it came is anything.)
			val out = !inside && rift.clearance(before.place) >= 0.0
			return if (out && (0..2).sumOf { way[it] * before.way[it] } < 0.0) Crossing(null, way) else null
		}
		if (held) return null
		return rift.entered(before.place, now)?.let { Crossing(it, way) }
	}

	/** Whether [ship], in at [hit] going [way] with its middle at [now], is inside it all round where it's thickest that way. */
	private fun fits(ship: ServerSubLevel, at: (Vec3) -> DoubleArray, rift: Rift, hit: DoubleArray, way: DoubleArray, now: DoubleArray): Boolean {
		val box = IPSableBridge.worldAabb(ship)
		val deep = rift.deepest(hit, way)
		return listOf(box.minX, box.maxX).all { x -> listOf(box.minY, box.maxY).all { y -> listOf(box.minZ, box.maxZ).all { z ->
			val corner = at(Vec3(x, y, z)).let { c -> DoubleArray(3) { c[it] - now[it] } }
			// (Square to the way it's going: how long it is doesn't matter.)
			val along = (0..2).sumOf { corner[it] * way[it] }
			rift.clearance(DoubleArray(3) { deep[it] + corner[it] - along * way[it] }) > -SLACK
		} } }
	}

	/** Loads where [ship], at [now] going [v], will be at the other end ([shift] from here), if it's soon in. */
	private fun near(ship: ServerSubLevel, from: ServerLevel, to: () -> ServerLevel?, shift: Vec3, rift: Rift, now: DoubleArray, v: Vec3) {
		if (from.dimension() == Level.END) return
		val going = rift.place(v.x, v.y, v.z)
		val hit = rift.entered(now, DoubleArray(3) { now[it] + going[it] * AHEAD }) ?: return
		val s = sqrt((0..2).sumOf { (hit[it] - now[it]) * (hit[it] - now[it]) }) / v.length()
		Throats.warmRound(to() ?: return, place(ship).add(v.scale(s)).add(shift), wait = false)
	}

	private fun go(from: ServerLevel, centre: Vec3, to: ServerLevel, there: Vec3, ships: List<ServerSubLevel>, loose: List<Entity>, rift: Rift, hit: Crossing, now: DoubleArray, at: (Vec3) -> DoubleArray): Boolean {
		// (Gone in, and what's with it goes in after it; out the way it came, or right through in a tick, it's done with it.)
		val within = hit.at != null && rift.clearance(now) >= 0.0
		fun was(place: DoubleArray) = Was(to.dimension(), place, if (within) to.gameTime + LEFT else 0L, if (within) hit.way else null)
		for (ship in ships) was[ship.uniqueId] = was(at(Throats.eyes(from, ship, place(ship))))
		for (entity in loose) was[entity.uuid] = was(at(if (entity is ServerPlayer) entity.eyePosition else entity.position().add(0.0, entity.bbHeight / 2.0, 0.0)))
		LocalFrames.carry(from, to, ships, loose, there.subtract(centre), Vec3.ZERO)
		CreateAstronautics.LOGGER.info("Rift: {} ships and {} others from {} into {}, at {}, {}, {} by its axes", ships.size, loose.size,
			from.dimension().location(), to.dimension().location(), now[0], now[1], now[2])
		return true
	}

	private fun place(ship: ServerSubLevel): Vec3 = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }
}
