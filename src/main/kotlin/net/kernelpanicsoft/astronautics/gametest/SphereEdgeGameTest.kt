package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.FrameCrossing
import net.kernelpanicsoft.astronautics.space.LocalFrames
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

/** Out of a sphere of influence into a frame, and back (FrameCrossing): true size either side, true units throughout. */
@Suppress("unused")
class SphereEdgeGameTest {
	/**
	 * A ship (a 3 × 3 × 3 block of iron) put just inside Earth's sphere's edge (SphereFrames.NEAR: its sphere of
	 * influence outgrows the room, so its sphere's inside its map) and sent out at [OUT] true blocks a second: it comes
	 * out in a frame in Earth's map (at true size: near its origin, still in it), the frame going [OUT] over the map's
	 * grid. Sent back at twice that, the frame's recentred onto it, its orbit comes in, and the ship's back in the sphere
	 * going in at [OUT].
	 */
	@GameTest(template = SMALL, batch = "relativity_sphere_edge", timeoutTicks = 600)
	fun GameTestHelper.shipOutOfASphereAndBack() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val star = galaxy.home.id
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val earth = play.bodies.single { it.body?.overworld == true }
		val sphereKey = SphereFrames.key(star, earth.path)
		val mapKey = SphereFrames.mapKey(star, earth.path)
		val edge = SphereFrames.sphereReach(play, earth)
		val forced = ArrayList<Pair<ServerLevel, ChunkPos>>()
		val before = LocalFrames.recentreDistance
		lateinit var sphere: ServerLevel
		var tick = 0
		var stage = 0
		var since = 0
		var outsBefore = 0
		var insBefore = 0
		val problems = ArrayList<String>()

		fun force(level: ServerLevel, at: Vec3, radius: Int) {
			val c = ChunkPos(BlockPos.containing(at))
			for (x in c.x - radius..c.x + radius) for (z in c.z - radius..c.z + radius) { level.setChunkForced(x, z, true); forced += level to ChunkPos(x, z) }
		}

		fun ships(level: ServerLevel): List<ServerSubLevel> = SubLevelContainer.getContainer(level)?.allSubLevels?.filter { !it.isRemoved }?.map { it as ServerSubLevel }.orEmpty()

		fun velocity(ship: ServerSubLevel): Vec3 = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d()).let { Vec3(it.x, it.y, it.z) }

		fun setVelocity(ship: ServerSubLevel, v: Vec3) {
			val body = RigidBodyHandle.of(ship)!!
			val now = body.getLinearVelocity(Vector3d())
			body.addLinearAndAngularVelocity(Vector3d(v.x - now.x, v.y - now.y, v.z - now.z), Vector3d())
		}

		fun ourFrames() = LocalFrames.frames(server).filter { it.parent == mapKey }

		fun finish() {
			LocalFrames.recentreDistance = before
			for ((l, c) in forced) l.setChunkForced(c.x, c.z, false)
			for (frame in ourFrames()) LocalFrames.remove(server, frame.id)
			for (ship in ships(sphere)) SubLevelContainer.getContainer(sphere)!!.removeSubLevel(ship, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED)
			clearHomeSystem(server)
		}

		fun done() {
			finish()
			if (problems.isEmpty()) succeed() else fail(problems.joinToString("; "))
		}

		onEachTick {
			tick++
			if (tick == 1) {
				clearHomeSystem(server)
				for (frame in ourFrames()) LocalFrames.remove(server, frame.id)
				sphere = SphereFrames.level(server, star, earth.path)
				GlobalPortalStorage.get(sphere).removePortals { it.portalTag == SphereEdges.TAG }
				for (ship in ships(sphere)) SubLevelContainer.getContainer(sphere)!!.removeSubLevel(ship, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED)
				LocalFrames.recentreDistance = RECENTRE
			}
			if (tick == 3) {
				SystemDimensions.level(server, star)
				val x0 = Vec3(edge - INSIDE, 0.0, 0.0)
				force(sphere, x0, 3)
				val base = BlockPos.containing(x0)
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in 0..2) base.offset(dx, dy, dz).also { sphere.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(sphere, base.offset(1, 1, 1), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			if (tick == 8 && stage == 0) {
				val ship = ships(sphere).singleOrNull() ?: run { problems += "no ship made"; return@onEachTick done() }
				outsBefore = FrameCrossing.outs
				setVelocity(ship, Vec3(OUT, 0.0, 0.0))
				stage = 1
				since = tick
			}
			if (stage == 1) {
				if (FrameCrossing.outs == outsBefore) {
					if (tick - since > 100) { problems += "the ship never went out: ${ships(sphere).map { it.logicalPose().position() }}"; done() }
					return@onEachTick
				}
				val frame = ourFrames().singleOrNull() ?: run { problems += "${ourFrames().size} frames in Earth's map (${LocalFrames.frames(server).map { it.parent.location() }})"; return@onEachTick done() }
				val inFrame = server.getLevel(frame.key)!!
				val ship = ships(inFrame).singleOrNull() ?: run { problems += "the ship's not in its frame"; return@onEachTick done() }
				val t = SystemBodies.seconds(inFrame)
				val fv = DoubleArray(3).also { frame.at(t, null, it) }
				val ev = DoubleArray(3).also { SphereFrames.origin(galaxy, { null }, sphereKey, t, null, it) }
				val over = Vec3(fv[0] - ev[0], fv[1] - ev[1], fv[2] - ev[2]).scale(SphereFrames.reachScale(earth))
				val p = ship.logicalPose().position()
				val local = velocity(ship)
				CreateAstronautics.LOGGER.info("Frames test: out in frame {} at {} moving {} in it; the frame over Earth {} true blocks a second", frame.id, p, local, over)
				if (Vec3(p.x(), p.y(), p.z()).length() > 16.0) problems += "came out ${Vec3(p.x(), p.y(), p.z()).length()} from its frame's origin"
				if (local.length() > 1.0) problems += "came out moving $local in its frame"
				if (over.subtract(OUT, 0.0, 0.0).length() > 0.02 * OUT) problems += "its frame goes $over over Earth, not $OUT along x"
				force(inFrame, Vec3.ZERO, 3)
				insBefore = FrameCrossing.ins
				// (Back in: twice as fast the other way, its frame recentred onto it, so its orbit comes in.)
				setVelocity(ship, Vec3(-2.0 * OUT, 0.0, 0.0))
				stage = 2
				since = tick
			}
			if (stage == 2) {
				if (FrameCrossing.ins == insBefore) {
					if (tick - since > 300) { problems += "the frame never came in: ${ourFrames().map { it.id }}"; done() }
					return@onEachTick
				}
				val ship = ships(sphere).singleOrNull() ?: run { problems += "${ships(sphere).size} ships back in the sphere"; return@onEachTick done() }
				val p = ship.logicalPose().position()
				val v = velocity(ship)
				val r = Vec3(p.x(), p.y(), p.z()).length()
				CreateAstronautics.LOGGER.info("Frames test: back in at {} ({} from Earth, its edge {}) moving {}", p, r, edge, v)
				if (r > edge || r < edge - 4.0 * RECENTRE) problems += "came back in $r from Earth, its edge $edge"
				if (v.subtract(-OUT, 0.0, 0.0).length() > 0.05 * OUT) problems += "came back in moving $v, not ${-OUT} along x"
				if (ourFrames().isNotEmpty()) problems += "its frame's still there"
				if (!SphereFrames.hasMap(earth)) problems += "Earth has no map"
				done()
			}
		}
	}

	companion object {
		/** How far inside Earth's sphere's edge the ship starts (blocks), and how fast it goes out (true blocks a second). */
		const val INSIDE = 8.0
		const val OUT = 200.0

		/** How far a ship may wander from its frame's origin before it's recentred, in this test (blocks). */
		const val RECENTRE = 64.0
	}
}
