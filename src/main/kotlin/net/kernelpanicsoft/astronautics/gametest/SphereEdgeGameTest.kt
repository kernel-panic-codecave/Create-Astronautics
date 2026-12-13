package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.SphereEdges
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage

/** Through a sphere of influence's edge (SphereEdges): its grids' ratio, its body's motion, in true units. */
@Suppress("unused")
class SphereEdgeGameTest {
	/**
	 * A ship (a 3 × 3 × 3 block of iron) put in home's system just outside Earth's sphere of influence, moving with Earth,
	 * then sent in at [IN] system blocks a second: it comes out in the sphere just inside its edge, its velocity there
	 * the ratio times its own over Earth's. Sent back out the way it came, it comes out in the system again, Earth's
	 * velocity and its own over the ratio.
	 */
	@GameTest(template = SMALL, batch = "relativity_sphere_edge", timeoutTicks = 400)
	fun GameTestHelper.shipThroughSphereEdge() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val star = galaxy.home.id
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val earth = play.bodies.single { it.body?.overworld == true }
		val ratio = SphereFrames.ratio(play, earth)
		val sphereKey = SphereFrames.key(star, earth.path)
		val forced = ArrayList<Pair<ServerLevel, ChunkPos>>()
		lateinit var system: ServerLevel
		lateinit var sphere: ServerLevel
		var tick = 0
		var stage = 0
		var since = 0
		val problems = ArrayList<String>()

		fun force(level: ServerLevel, at: Vec3, before: Int, after: Int) {
			val cx = BlockPos.containing(at).x shr 4
			val cz = BlockPos.containing(at).z shr 4
			for (x in cx - before..cx + after) for (z in cz - 1..cz + 1) { level.setChunkForced(x, z, true); forced += level to ChunkPos(x, z) }
		}

		fun ships(level: ServerLevel): List<ServerSubLevel> = SubLevelContainer.getContainer(level)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()

		fun earthNow(): Pair<Vec3, Vec3> {
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			SphereFrames.origin(galaxy, { null }, sphereKey, SystemBodies.seconds(system), r, v)
			return Vec3(r[0], r[1], r[2]) to Vec3(v[0], v[1], v[2])
		}

		fun velocity(ship: ServerSubLevel): Vec3 = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d()).let { Vec3(it.x, it.y, it.z) }

		fun setVelocity(ship: ServerSubLevel, v: Vec3) {
			val body = RigidBodyHandle.of(ship)!!
			val now = body.getLinearVelocity(Vector3d())
			body.addLinearAndAngularVelocity(Vector3d(v.x - now.x, v.y - now.y, v.z - now.z), Vector3d())
		}

		fun finish() {
			for ((l, c) in forced) l.setChunkForced(c.x, c.z, false)
			GlobalPortalStorage.get(sphere).removePortals { it.portalTag == SphereEdges.TAG }
			for (ship in ships(sphere)) SubLevelContainer.getContainer(sphere)!!.removeSubLevel(ship, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED)
			clearHomeSystem(server)
		}

		onEachTick {
			tick++
			if (tick == 1) {
				clearHomeSystem(server)
				sphere = SphereFrames.level(server, star, earth.path)
				GlobalPortalStorage.get(sphere).removePortals { it.portalTag == SphereEdges.TAG }
			}
			if (tick == 3) {
				system = SystemDimensions.level(server, star)
				val (at, _) = earthNow()
				// (Just outside its sphere, along +x from Earth.)
				val x0 = at.add(earth.reach + OUTSIDE, 0.0, 0.0)
				force(system, x0, 1, 1)
				// (Where it'll come out in the sphere: just inside its edge, where its centre's offset from Earth points.)
				force(sphere, x0.add(1.5, 1.5, 1.5).subtract(at).normalize().scale(earth.reach * ratio), 8, 1)
				val base = BlockPos.containing(x0)
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in 0..2) base.offset(dx, dy, dz).also { system.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(system, base.offset(1, 1, 1), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			// (Moving with Earth, till the edge's made.)
			if (tick in 6..60 && stage == 0) {
				val ship = ships(system).singleOrNull() ?: return@onEachTick
				setVelocity(ship, earthNow().second)
				if (SphereEdges.edges(system).isNotEmpty()) {
					setVelocity(ship, earthNow().second.add(-IN, 0.0, 0.0))
					CreateAstronautics.LOGGER.info("Sphere edge test: tick {}, edges {}, sent in", tick, SphereEdges.edges(system).map { it.originPos })
					stage = 1
				}
			}
			if (stage == 0 && tick > 60) { problems += "no sphere edge was made"; finish(); fail(problems.joinToString("; ")) }
			if (stage == 1) {
				if (tick % 20 == 0) ships(system).singleOrNull()?.let { ship ->
					val p = ship.logicalPose().position()
					val (at, ev) = earthNow()
					CreateAstronautics.LOGGER.info("Sphere edge test: tick {}, {} past the edge, moving {} over Earth; edges {}", tick,
						Vec3(p.x(), p.y(), p.z()).distanceTo(at) - earth.reach, velocity(ship).subtract(ev), SphereEdges.edges(system).map { it.originPos.subtract(at) })
				}
				val inside = ships(sphere).singleOrNull() ?: run {
					if (tick > 200) { problems += "the ship never went in: ${ships(system).map { it.logicalPose().position() }}"; finish(); fail(problems.joinToString("; ")) }
					return@onEachTick
				}
				val p = inside.logicalPose().position()
				val v = velocity(inside)
				val r = Vec3(p.x(), p.y(), p.z()).length()
				CreateAstronautics.LOGGER.info("Sphere edge test: in at {} ({} from Earth, its edge {}) moving {}", p, r, earth.reach * ratio, v)
				// (Its half size and 2 past the edge, and a tick or two of its motion.)
				if (r > earth.reach * ratio || r < earth.reach * ratio - 8.0 - 3.0 * IN * ratio / 20.0) problems += "came in $r from Earth, its edge ${earth.reach * ratio}"
				if (v.subtract(Vec3(-IN * ratio, 0.0, 0.0)).length() > 0.02 * IN * ratio) problems += "came in moving $v, not ${-IN * ratio} along x"
				// (Back out the way it came.)
				setVelocity(inside, Vec3(IN * ratio, 0.0, 0.0))
				stage = 2
				since = tick
			}
			if (stage == 2) {
				val out = ships(system).singleOrNull() ?: run {
					if (tick - since > 100) { problems += "the ship never came out: ${ships(sphere).map { it.logicalPose().position() }}"; finish(); fail(problems.joinToString("; ")) }
					return@onEachTick
				}
				val (at, earthV) = earthNow()
				val p = out.logicalPose().position()
				val v = velocity(out)
				val r = Vec3(p.x(), p.y(), p.z()).subtract(at).length()
				CreateAstronautics.LOGGER.info("Sphere edge test: out at {} ({} from Earth, its edge {}) moving {} (Earth {})", p, r, earth.reach, v, earthV)
				if (r < earth.reach || r > earth.reach + 8.0) problems += "came out $r from Earth, its edge ${earth.reach}"
				if (v.subtract(earthV.add(IN, 0.0, 0.0)).length() > 0.02 * IN) problems += "came out moving $v, not Earth's $earthV and $IN along x"
				finish()
				if (problems.isEmpty()) succeed() else fail(problems.joinToString("; "))
			}
		}
	}

	companion object {
		/** How far outside Earth's sphere the ship starts (system blocks), and how fast it's sent in over Earth's motion. */
		const val OUTSIDE = 0.0
		const val IN = 1.0
	}
}
