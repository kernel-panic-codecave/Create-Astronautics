package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.sublevel.ServerSubLevel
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
 * Going into a tear in space (physics-core galaxy.Rift): a solid shape, and inside its faces its throat (RiftThroat), jagged, to its other
 * end. What comes to any of its faces goes in there ([entered]); where from there's [NaturalWormholes]' to see to, as with any other
 * wormhole. A ship goes as who's aboard sees it go (Throats.eyes), all that's aboard with it, if it fits; one that doesn't flies on
 * past, on this side.
 */
object Rifts {
	/** Where something by a tear was last tick: in which level, where by the tear's axes. */
	private class Was(val level: ResourceKey<Level>, val place: DoubleArray)

	/** What's come to a tear's face: at [hit] (by its axes), itself at [at] in its level, going [v] (blocks a second); and all that goes with it. */
	class Entered(val hit: DoubleArray, val at: Vec3, val v: Vec3, val ships: List<ServerSubLevel>, val loose: List<Entity>)

	private val was = HashMap<UUID, Was>()

	/** Ships just out of one, till when (their level's time) their way on's kept loaded. */
	private val out = HashMap<UUID, Long>()
	private const val KEPT = 200L

	/** How much of a ship's box may be outside it where it goes in (blocks): its corners are mostly empty. */
	private const val SLACK = 3.0

	/** Farther than this in a tick (blocks), and than it's going, a ship's been put where it is. */
	private const val JUMP = 4.0

	fun clear() {
		was.clear()
		out.clear()
	}

	/** [entity]'s been put somewhere else (a command, a pearl): it's not come there past what's between, and through no face there. */
	fun jumped(entity: Entity) {
		was.remove(entity.uuid)
	}

	/** [ship]'s come out of a tear in [level]: its way on's kept loaded a while, or it'd be put away as it left what was loaded for it, whoever's aboard's own chunks still to come. */
	fun left(level: ServerLevel, ship: ServerSubLevel) {
		out[ship.uniqueId] = level.gameTime + KEPT
	}

	/** What's come to a face of [rift], its middle at [centre] in [level], in the tick past, from outside it; null if nothing has. */
	fun entered(level: ServerLevel, centre: Vec3, rift: Rift): Entered? {
		val ships = LocalFrames.ships(level).filter { place(it).distanceTo(centre) < 2.0 * rift.reach }
		// (All its entities, not those of loaded sections only: what's aboard a fast ship may be in one still loading.)
		val by = AABB.ofSize(centre, 4.0 * rift.reach, 4.0 * rift.reach, 4.0 * rift.reach)
		val loose = level.allEntities.filter { by.contains(it.position()) && it !is EnderDragon && it !is PartEntity<*> && LocalFrames.isLoose(it) }
		fun at(p: Vec3) = rift.place(p.x - centre.x, p.y - centre.y, p.z - centre.z)
		for (ship in ships) {
			val v = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d())?.let { Vec3(it.x, it.y, it.z) } ?: continue
			out[ship.uniqueId]?.let { until ->
				if (level.gameTime > until) out.remove(ship.uniqueId)
				else for (s in 0..1) Throats.warmRound(level, place(ship).add(v.scale(s.toDouble())), wait = false)
			}
			val eyes = Throats.eyes(level, ship, place(ship))
			val now = at(eyes)
			val before = moved(ship.uniqueId, level, now) ?: continue
			val way = DoubleArray(3) { now[it] - before[it] }
			val length = sqrt(way.sumOf { it * it })
			// (Farther than it could have flown: it's been put there, not come past what's between.)
			if (length > JUMP + 3.0 * v.length() / 20.0) continue
			val hit = rift.entered(before, now) ?: continue
			if (!fits(ship, ::at, rift, hit, DoubleArray(3) { way[it] / length }, now)) continue
			// (What's touching it, docked say, with it.)
			val box = IPSableBridge.worldAabb(ship).inflate(0.5)
			val going = ships.filter { it === ship || IPSableBridge.worldAabb(it).intersects(box) }
			return Entered(hit, eyes, v, going, loose.filter { Throats.shipOf(it) in going })
		}
		for (entity in loose) {
			val middle = if (entity is ServerPlayer) entity.eyePosition else entity.position().add(0.0, entity.bbHeight / 2.0, 0.0)
			val now = at(middle)
			val before = moved(entity.uuid, level, now) ?: continue
			val hit = rift.entered(before, now) ?: continue
			// (Aboard a ship: with it, or not at all.)
			if (Throats.shipOf(entity) != null) continue
			return Entered(hit, middle, NaturalWormholes.velocity(entity), emptyList(), listOf(entity))
		}
		return null
	}

	/** Where [id], now at [now], was last tick in [level]; null if it wasn't there. */
	private fun moved(id: UUID, level: ServerLevel, now: DoubleArray): DoubleArray? = was.put(id, Was(level.dimension(), now))?.takeIf { it.level == level.dimension() }?.place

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

	private fun place(ship: ServerSubLevel): Vec3 = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }
}
