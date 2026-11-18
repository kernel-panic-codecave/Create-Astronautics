package net.kernelpanicsoft.relativity.spacetime

import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc

/**
 * Morris–Thorne wormholes (FieldSource.WormholeMouth): two mouths, in one level or two, each a field source (its pull and
 * redshift, its throat's shape: the physics' own), and what reaches one's throat heading in comes out of the other's
 * opposite side going on the same way (players carried by the mouths' portals, anything else by [pass]; both to
 * WormholePortal.exit).
 * Natural and artificial wormholes alike (they differ in how they're made). Clocks either side stay together (world time:
 * no time difference builds between the mouths). Placed by command (`relativity wormhole`); not saved yet.
 */
object Wormholes {
	/**
	 * A wormhole: its mouths [a] (in [levelA]) and [b] (in [levelB]), its throat (blocks) and redshift (blocks: each
	 * mouth's pull). A level left null is the one it's added in ([add]).
	 */
	data class Wormhole(
		val a: Vector3dc, val b: Vector3dc, val throat: Double, val redshift: Double,
		val levelA: ResourceKey<Level>? = null, val levelB: ResourceKey<Level>? = null,
	) {
		/** Its mouths in [level]. */
		fun mouthsIn(level: ResourceKey<Level>): List<FieldSource.WormholeMouth> {
			val other = if (levelA != levelB) levelB else null
			val back = if (levelA != levelB) levelA else null
			return listOfNotNull(
				if (levelA == level) FieldSource.WormholeMouth(a, throat, redshift, b, other) else null,
				if (levelB == level) FieldSource.WormholeMouth(b, throat, redshift, a, back) else null,
			)
		}

		fun touches(level: ResourceKey<Level>) = levelA == level || levelB == level
	}

	private val all = java.util.concurrent.CopyOnWriteArrayList<Wormhole>()

	init {
		SpacetimeField.addProvider { level -> all.flatMap { it.mouthsIn(level.dimension()) } }
	}

	/** Each wormhole's portals (one at each mouth, showing the other's side: WormholePortal), on the server. */
	private val portals = java.util.concurrent.ConcurrentHashMap<Wormhole, List<net.minecraft.world.entity.Entity>>()

	/** Adds [wormhole] (its unset levels [level]'s), and on the server its mouths' portals. */
	fun add(level: Level, wormhole: Wormhole) {
		val placed = wormhole.copy(levelA = wormhole.levelA ?: level.dimension(), levelB = wormhole.levelB ?: level.dimension())
		all += placed
		val server = (level as? net.minecraft.server.level.ServerLevel)?.server ?: return
		val made = ArrayList<net.minecraft.world.entity.Entity>()
		fun portal(at: Vector3dc, here: ResourceKey<Level>, to: Vector3dc, there: ResourceKey<Level>) {
			val world = server.getLevel(here) ?: return
			val portal = net.kernelpanicsoft.relativity.entity.RelativityEntities.WORMHOLE_PORTAL.get().create(world) ?: return
			portal.setOriginPos(Vec3(at.x(), at.y(), at.z()))
			portal.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), 2.0 * placed.throat, 2.0 * placed.throat)
			portal.setDestinationDimension(there)
			portal.setDestination(Vec3(to.x(), to.y(), to.z()))
			qouteall.imm_ptl.core.api.PortalAPI.spawnServerEntity(portal)
			made += portal
		}
		portal(placed.a, placed.levelA!!, placed.b, placed.levelB!!)
		portal(placed.b, placed.levelB!!, placed.a, placed.levelA!!)
		portals[placed] = made
	}

	/** The wormholes with a mouth in [level]. */
	fun list(level: Level): List<Wormhole> = all.filter { it.touches(level.dimension()) }

	/** Every wormhole. */
	fun all(): List<Wormhole> = all.toList()

	/** Removes the wormholes with a mouth in [level]; how many. */
	fun clear(level: Level): Int {
		val gone = list(level)
		all.removeAll(gone.toSet())
		for (w in gone) portals.remove(w)?.forEach { it.discard() }
		return gone.size
	}

	/**
	 * Whether the straight path [from] → [to] (the entity's centre this tick) went in through a mouth (its passing radius,
	 * heading in); if so, [entity] is moved through to its exit (WormholePortal.exit: out of the twin's opposite side),
	 * going on the same way. True if it went through. Not players: the mouths' portals carry them (seamlessly, the
	 * client moving them).
	 */
	fun pass(level: Level, entity: Entity, from: Vector3dc, to: Vector3dc, halfHeight: Double): Boolean {
		if (entity is net.minecraft.world.entity.player.Player) return false
		for (mouth in all.flatMap { it.mouthsIn(level.dimension()) }) {
			val radius = net.kernelpanicsoft.relativity.portal.SpherePortalShape.passRadius(2.0 * mouth.throat)
			val seg = Vector3d(to).sub(from)
			val rel = Vector3d(mouth.center).sub(from)
			val len2 = seg.lengthSquared()
			val t = if (len2 > 0.0) (rel.dot(seg) / len2).coerceIn(0.0, 1.0) else 1.0
			val closest = Vector3d(from).fma(t, seg)
			if (closest.distance(mouth.center) >= radius) continue
			// (Heading in only: on its way out it's been through already.)
			val n = Vector3d(closest).sub(mouth.center)
			val velocity = entity.deltaMovement
			if (n.lengthSquared() > 1e-12 && Vector3d(velocity.x, velocity.y, velocity.z).dot(n) >= 0.0 && seg.dot(n) >= 0.0) continue
			// (Where it is, if it's inside; else, through in one tick, where its path came closest.)
			val inside = if (to.distance(mouth.center) < radius) Vector3d(to) else closest
			val here = Vec3(mouth.center.x(), mouth.center.y(), mouth.center.z())
			val centre = Vec3(inside.x, inside.y, inside.z)
			val out = net.kernelpanicsoft.relativity.portal.WormholeCrossing.exit(here, Vec3(mouth.twin.x(), mouth.twin.y(), mouth.twin.z()), mouth.throat, centre)
			val v = net.kernelpanicsoft.relativity.portal.WormholeCrossing.exitVelocity(here, mouth.throat, centre, velocity)
			val x = out.x
			val y = out.y - halfHeight
			val z = out.z
			// (Into another level: there, by Immersive Portals' crossing: the client already holds the level it goes into.)
			if (mouth.twinLevel != null) {
				val twinLevel = (level as? net.minecraft.server.level.ServerLevel)?.server?.getLevel(mouth.twinLevel) ?: return false
				val moved = qouteall.imm_ptl.core.api.PortalAPI.teleportEntity(entity, twinLevel, Vec3(x, y, z))
				moved.deltaMovement = v
				moved.hurtMarked = true
				return true
			}
			entity.teleportTo(x, y, z)
			entity.deltaMovement = v
			entity.hurtMarked = true
			// (No interpolation across the gap: it came out there, it didn't travel between.)
			entity.xo = x
			entity.yo = y
			entity.zo = z
			return true
		}
		return false
	}
}
