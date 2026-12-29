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

/**
 * Going through a tear in space (physics-core galaxy.Rift): a flat sheet, the same place at both its ends, stood the same way.
 * What crosses it inside its edge is by its other end the same tick, just where it was by this one and moving as it was: there's
 * no way through between. A ship goes as who's aboard sees it go (Throats.eyes), all that's aboard with it, if it fits;
 * one that doesn't flies on past, on this side.
 */
object Rifts {
	/** Where something by a tear was last: in which level, where by the tear's axes, and which side of it it's taken to be on. */
	private class Was(val level: ResourceKey<Level>, val place: DoubleArray, val side: Boolean)

	private val was = HashMap<UUID, Was>()

	/** How much of a ship's box may be past the edge where it goes through (blocks): its corners are mostly empty. */
	private const val SLACK = 3.0

	/** How soon (seconds) before a thing's there its chunks at the other end are loaded. */
	private const val AHEAD = 5.0

	fun clear() = was.clear()

	/** What's crossed [rift], its middle at [centre] in [from], in the tick past: put by its other end, at [there] in [to]. Whether anything has. */
	fun cross(from: ServerLevel, centre: Vec3, to: () -> ServerLevel?, there: Vec3, rift: Rift): Boolean {
		val ships = LocalFrames.ships(from).filter { place(it).distanceTo(centre) < 2.0 * rift.reach }
		val loose = from.getEntities(null as Entity?, AABB.ofSize(centre, 4.0 * rift.reach, 4.0 * rift.reach, 4.0 * rift.reach)) {
			LocalFrames.isLoose(it) && it !is EnderDragon && it !is PartEntity<*>
		}
		if (ships.isEmpty() && loose.isEmpty()) return false
		fun at(p: Vec3) = rift.place(p.x - centre.x, p.y - centre.y, p.z - centre.z)
		for (ship in ships) {
			val now = at(Throats.eyes(from, ship, place(ship)))
			val hit = moved(ship.uniqueId, from, rift, now)
			if (hit == null) {
				RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d())?.let { near(ship, from, to, there.subtract(centre), rift, now, Vec3(it.x, it.y, it.z)) }
				continue
			}
			if (!fits(ship, ::at, rift, hit, now)) continue
			// (What's touching it, docked say, with it.)
			val box = IPSableBridge.worldAabb(ship).inflate(0.5)
			val going = ships.filter { it === ship || IPSableBridge.worldAabb(it).intersects(box) }
			return go(from, centre, to() ?: return false, there, going, loose.filter { Throats.shipOf(it) in going }, now, ::at)
		}
		for (entity in loose) {
			val now = at(if (entity is ServerPlayer) entity.eyePosition else entity.position().add(0.0, entity.bbHeight / 2.0, 0.0))
			moved(entity.uuid, from, rift, now) ?: continue
			// (Aboard a ship: with it, or not at all.)
			if (Throats.shipOf(entity) != null) continue
			return go(from, centre, to() ?: return false, there, emptyList(), listOf(entity), now, ::at)
		}
		return false
	}

	/** Where in its plane [id], now at [now] by [rift]'s axes, went through it since it was last seen; null if it hasn't. */
	private fun moved(id: UUID, level: ServerLevel, rift: Rift, now: DoubleArray): DoubleArray? {
		val before = was[id]?.takeIf { it.level == level.dimension() }
		val side = now[2] > 0.0
		// (Come through with something ahead of it, it's on that side already as it follows.)
		val hit = before?.let { rift.crossed(it.place, now) }
		was[id] = Was(level.dimension(), now, if (before != null && hit == null && before.place[2] > 0.0 == side) before.side else side)
		return hit?.takeIf { before.side != side }
	}

	/** Whether [ship], through at [hit] in the plane with its middle at [now], is inside the edge all round there. */
	private fun fits(ship: ServerSubLevel, at: (Vec3) -> DoubleArray, rift: Rift, hit: DoubleArray, now: DoubleArray): Boolean {
		val box = IPSableBridge.worldAabb(ship)
		return listOf(box.minX, box.maxX).all { x -> listOf(box.minY, box.maxY).all { y -> listOf(box.minZ, box.maxZ).all { z ->
			val corner = at(Vec3(x, y, z))
			rift.clearance(hit[0] + corner[0] - now[0], hit[1] + corner[1] - now[1]) > -SLACK
		} } }
	}

	/** Loads where [ship], at [now] going [v], will be at the other end ([shift] from here), if it's soon through. */
	private fun near(ship: ServerSubLevel, from: ServerLevel, to: () -> ServerLevel?, shift: Vec3, rift: Rift, now: DoubleArray, v: Vec3) {
		if (from.dimension() == Level.END) return
		val going = rift.place(v.x, v.y, v.z)
		if (now[2] * going[2] >= 0.0 || -now[2] / going[2] > AHEAD) return
		val s = -now[2] / going[2]
		if (rift.clearance(now[0] + s * going[0], now[1] + s * going[1]) < 0.0) return
		Throats.warmRound(to() ?: return, place(ship).add(v.scale(s)).add(shift), wait = false)
	}

	private fun go(from: ServerLevel, centre: Vec3, to: ServerLevel, there: Vec3, ships: List<ServerSubLevel>, loose: List<Entity>, now: DoubleArray, at: (Vec3) -> DoubleArray): Boolean {
		val side = now[2] > 0.0
		// (All of it's on the far side from here on, what's yet to cross too.)
		for (ship in ships) was[ship.uniqueId] = Was(to.dimension(), at(place(ship)), side)
		for (entity in loose) was[entity.uuid] = Was(to.dimension(), at(entity.position()), side)
		LocalFrames.carry(from, to, ships, loose, there.subtract(centre), Vec3.ZERO)
		CreateAstronautics.LOGGER.info("Rift: {} ships and {} others from {} into {}, {} up and {} across from its middle", ships.size, loose.size,
			from.dimension().location(), to.dimension().location(), now[1], now[0])
		return true
	}

	private fun place(ship: ServerSubLevel): Vec3 = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }
}
