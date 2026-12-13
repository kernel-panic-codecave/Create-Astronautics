package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import org.joml.Vector3d
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge

/**
 * Out of a sphere of influence into a coarser grid, and back (docs/space.md: frames): everything physical's at true size,
 * so what leaves a planet's sphere (into its system's map) or a moon's round a giant (into the giant's coarse sphere)
 * goes into a ship's frame there (LocalFrames: true size, its orbit through that map), never into the map itself: where
 * it'd be there, moving as it'd move there (its place and velocity in the map's grid, its body's added), a nearby frame
 * joined ([JOIN]) so a ship and its crew stay together. A frame whose orbit comes into a sphere brings everything in it
 * there (its place and velocity in the sphere's grid, its body's taken off), and goes. Both sides true size: nothing's
 * scaled, whatever its size (a capital ship comes into orbit as big as it is).
 *
 * (Where both grids are 1, a moon's sphere in a rocky planet's, SphereEdges' portals carry what crosses.)
 */
object FrameCrossing {
	/** How near a frame (true blocks) something leaving a sphere joins it instead of making its own. */
	private const val JOIN = 4096.0

	/** How far inside its body's reach a frame's orbit has to come before it's brought into the sphere (true blocks). */
	private const val IN_MARGIN = 64.0

	/** How many things have gone out into a frame, and frames come in (since the game started): for tests. */
	@Volatile
	var outs = 0
		private set

	@Volatile
	var ins = 0
		private set

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
	}

	/** Whether [sphere]'s grid differs from the one it's in (its edge crossed through a frame, not a portal), and that one. */
	fun coarserOutside(galaxy: Galaxy, sphere: ResourceKey<Level>, t: Double): ResourceKey<Level>? {
		val outer = SphereFrames.origin(galaxy, { null }, sphere, t, null, null) ?: return null
		return outer.takeIf { Grid.ratio(galaxy, sphere, it) != 1.0 }
	}

	/** [body]'s sphere's reach in its own (true) blocks: its sphere of influence, or short of its map's edge. */
	private fun reach(@Suppress("UNUSED_PARAMETER") galaxy: Galaxy, body: PlayBody, @Suppress("UNUSED_PARAMETER") sphere: ResourceKey<Level>): Double =
		SphereFrames.sphereReach(body)

	private fun tick(server: MinecraftServer) {
		val galaxy = GalaxyWorld.of(server)
		for (level in server.allLevels.toList()) {
			val (_, body) = SphereFrames.body(galaxy, level.dimension()) ?: continue
			val t = SystemBodies.seconds(level)
			val outer = coarserOutside(galaxy, level.dimension(), t) ?: continue
			val reach = reach(galaxy, body, level.dimension())
			val ships = SubLevelContainer.getContainer(level)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
			for (ship in ships.map { it as ServerSubLevel }) {
				val p = ship.logicalPose().position()
				if (Vec3(p.x(), p.y(), p.z()).length() > reach) out(level, outer, ship)
			}
			for (entity in level.allEntities.toList()) {
				if (entity.isRemoved || entity.isPassenger || entity is qouteall.imm_ptl.core.portal.Portal) continue
				if (Sable.HELPER.getContaining(level, entity.x, entity.z) != null) continue
				if (entity.position().length() > reach) out(level, outer, entity)
			}
		}
		comeIn(server, galaxy)
	}

	/** A place and velocity ([r], [v]: [grid]'s blocks, a second) in [outer], to a frame there: one near, or a new one. */
	private fun frameFor(server: MinecraftServer, galaxy: Galaxy, outer: ResourceKey<Level>, r: DoubleArray, v: DoubleArray, t: Double): LocalFrames.Frame {
		val grid = Grid.scale(galaxy, outer)
		val at = DoubleArray(3)
		LocalFrames.frames(server).filter { it.parent == outer }.firstOrNull { frame ->
			frame.at(t, at, null)
			Math.sqrt((0..2).sumOf { (at[it] - r[it]) * (at[it] - r[it]) }) * grid < JOIN
		}?.let { return it }
		return LocalFrames.make(server, outer, r, v).first
	}

	/** Where [inner]'s [pos] moving [vel] (a second) is in [outer], and how it moves there: its body's place and velocity added. */
	private fun outward(galaxy: Galaxy, inner: ResourceKey<Level>, outer: ResourceKey<Level>, t: Double, pos: Vec3, vel: Vec3): Pair<DoubleArray, DoubleArray> {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		SphereFrames.origin(galaxy, { null }, inner, t, r, v)
		val k = 1.0 / Grid.ratio(galaxy, inner, outer)
		return DoubleArray(3) { r[it] + pos[it] * k } to DoubleArray(3) { v[it] + vel[it] * k }
	}

	private operator fun Vec3.get(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }

	/** [ship] out of [level] (a sphere) into a frame in [outer]. */
	private fun out(level: ServerLevel, outer: ResourceKey<Level>, ship: ServerSubLevel) {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val t = SystemBodies.seconds(level)
		val body = RigidBodyHandle.of(ship) ?: return
		val p = ship.logicalPose().position()
		val linear = body.getLinearVelocity(Vector3d())
		val (r, v) = outward(galaxy, level.dimension(), outer, t, Vec3(p.x(), p.y(), p.z()), Vec3(linear.x, linear.y, linear.z))
		val frame = frameFor(server, galaxy, outer, r, v, t)
		val (at, moving) = local(galaxy, frame, r, v, t)
		val there = server.getLevel(frame.key) ?: return
		Throats.warm(there, at)
		val moved = IPSableBridge.moveThroughPortal(ship, level, there, at, null,
			IPSableBridge.Velocity(Vector3d(moving.x, moving.y, moving.z), body.getAngularVelocity(Vector3d())))
		if (moved == null) return CreateAstronautics.LOGGER.warn("Frames: ship {} couldn't be moved out of {}", ship.uniqueId, level.dimension().location())
		outs++
		CreateAstronautics.LOGGER.info("Frames: ship {} out of {} into frame {} at {} moving {}", ship.uniqueId, level.dimension().location(), frame.id, at, moving)
	}

	/** [entity] out of [level] (a sphere) into a frame in [outer]. */
	private fun out(level: ServerLevel, outer: ResourceKey<Level>, entity: Entity) {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val t = SystemBodies.seconds(level)
		val half = entity.bbHeight / 2.0
		val velocity = SurfaceCrossing.motion(entity).scale(20.0)
		val (r, v) = outward(galaxy, level.dimension(), outer, t, entity.position().add(0.0, half, 0.0), velocity)
		val frame = frameFor(server, galaxy, outer, r, v, t)
		val (at, moving) = local(galaxy, frame, r, v, t)
		val there = server.getLevel(frame.key) ?: return
		send(entity, there, at, half, moving, velocity)
		outs++
		CreateAstronautics.LOGGER.info("Frames: {} out of {} into frame {} at {}", entity.name.string, level.dimension().location(), frame.id, at)
	}

	/** A place and velocity in [frame]'s parent ([r], [v]) in [frame] (true blocks, a second): its own taken off. */
	private fun local(galaxy: Galaxy, frame: LocalFrames.Frame, r: DoubleArray, v: DoubleArray, t: Double): Pair<Vec3, Vec3> {
		val fr = DoubleArray(3)
		val fv = DoubleArray(3)
		frame.at(t, fr, fv)
		val grid = Grid.scale(galaxy, frame.parent)
		return Vec3((r[0] - fr[0]) * grid, (r[1] - fr[1]) * grid, (r[2] - fr[2]) * grid) to
			Vec3((v[0] - fv[0]) * grid, (v[1] - fv[1]) * grid, (v[2] - fv[2]) * grid)
	}

	/**
	 * [entity] to [centre] in [level] moving [moving] (blocks a second, that level's), from moving [was] (a second, its
	 * own level's): a player's told the change (its client moves it), anything else set going.
	 */
	private fun send(entity: Entity, level: ServerLevel, centre: Vec3, half: Double, moving: Vec3, was: Vec3) {
		val moved = Throats.send(entity, level, centre, half, moving.scale(1.0 / 20.0), entity.lookAngle)
		if (moved is ServerPlayer) PlayerOrientation.turn(moved, Quaterniond(), level.dimension(), moving.subtract(was).scale(1.0 / 20.0))
	}

	/**
	 * Each frame's crossings between places by its orbit: out of a body's map past its reach (into what it's in), into
	 * a body's map from what it's in (each a map: the frame's only told where it falls now); into a body's sphere (from
	 * its map, near enough its body; or from what it's in, a body with no map): all in it brought into the sphere, and
	 * the frame gone.
	 */
	private fun comeIn(server: MinecraftServer, galaxy: Galaxy) {
		val t = LocalFrames.now(server)
		val fr = DoubleArray(3)
		val fv = DoubleArray(3)
		val br = DoubleArray(3)
		val bv = DoubleArray(3)
		for (frame in LocalFrames.frames(server).toList()) {
			frame.at(t, fr, fv)
			val grid = Grid.scale(galaxy, frame.parent)
			val d = Math.sqrt(fr.sumOf { it * it }) * grid
			var crossed = false
			SphereFrames.mapOf(frame.parent)?.let { (star, path) ->
				val (system, body) = SphereFrames.body(galaxy, frame.parent) ?: return@let
				if (d < SphereFrames.NEAR - IN_MARGIN) {
					comeIn(server, galaxy, frame, SphereFrames.level(server, star, path), fr.copyOf(), fv.copyOf())
					crossed = true
					return@let
				}
				if (d > SphereFrames.reachTrue(body)) {
					// (Out of its map into what it's in: the body's place and velocity there added.)
					val outer = SphereFrames.origin(galaxy, { null }, frame.parent, t, br, bv) ?: return@let
					val k = 1.0 / Grid.ratio(galaxy, frame.parent, outer)
					LocalFrames.reparent(server, frame, outer, DoubleArray(3) { br[it] + fr[it] * k }, DoubleArray(3) { bv[it] + fv[it] * k })
					crossed = true
				}
			}
			if (crossed) continue
			val (_, bodies) = SphereEdges.inside(galaxy, frame.parent) ?: continue
			val star = (SphereFrames.anchorOf(frame.parent) ?: SphereFrames.mapOf(frame.parent))?.first ?: SystemDimensions.starOf(frame.parent) ?: continue
			for (body in bodies) {
				val key = SphereFrames.outermost(star, body)
				SphereFrames.origin(galaxy, { null }, key, t, br, bv) ?: continue
				val offset = DoubleArray(3) { fr[it] - br[it] }
				val relative = DoubleArray(3) { fv[it] - bv[it] }
				val near = Math.sqrt(offset.sumOf { it * it }) * grid
				if (SphereFrames.mapOf(key) != null) {
					if (near > SphereFrames.reachTrue(body)) continue
					// (Into its map: where it is and how it goes round the body, in the map's grid.)
					val k = Grid.ratio(galaxy, key, frame.parent)
					LocalFrames.reparent(server, frame, key, DoubleArray(3) { offset[it] * k }, DoubleArray(3) { relative[it] * k })
				} else {
					if (near > SphereFrames.reachTrue(body) - IN_MARGIN) continue
					if (Grid.ratio(galaxy, key, frame.parent) == 1.0) continue
					comeIn(server, galaxy, frame, SphereFrames.level(server, star, body.path), offset, relative)
				}
				break
			}
		}
	}

	/** Everything in [frame] into [sphere], the frame at [offset] moving [relative] from its body (the frame's parent's grid). */
	private fun comeIn(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, sphere: ServerLevel, offset: DoubleArray, relative: DoubleArray) {
		val level = server.getLevel(frame.key)
		val k = Grid.ratio(galaxy, sphere.dimension(), frame.parent)
		val origin = Vec3(offset[0] * k, offset[1] * k, offset[2] * k)
		val boost = Vec3(relative[0] * k, relative[1] * k, relative[2] * k)
		if (level != null) {
			for (ship in SubLevelContainer.getContainer(level)?.allSubLevels?.filter { !it.isRemoved }.orEmpty().map { it as ServerSubLevel }) {
				val body = RigidBodyHandle.of(ship) ?: continue
				val p = ship.logicalPose().position()
				val at = origin.add(p.x(), p.y(), p.z())
				val linear = body.getLinearVelocity(Vector3d())
				Throats.warm(sphere, at)
				IPSableBridge.moveThroughPortal(ship, level, sphere, at, null,
					IPSableBridge.Velocity(Vector3d(linear.x + boost.x, linear.y + boost.y, linear.z + boost.z), body.getAngularVelocity(Vector3d())))
			}
			for (entity in level.allEntities.toList()) {
				if (entity.isRemoved || entity.isPassenger || entity is qouteall.imm_ptl.core.portal.Portal) continue
				if (Sable.HELPER.getContaining(level, entity.x, entity.z) != null) continue
				val half = entity.bbHeight / 2.0
				val velocity = SurfaceCrossing.motion(entity).scale(20.0)
				send(entity, sphere, origin.add(entity.position()).add(0.0, half, 0.0), half, velocity.add(boost), velocity)
			}
		}
		LocalFrames.remove(server, frame.id)
		ins++
		CreateAstronautics.LOGGER.info("Frames: frame {} into {} at {} moving {}", frame.id, sphere.dimension().location(), origin, boost)
	}
}
