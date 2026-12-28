package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import java.util.UUID

/** Natural wormholes (NaturalWormholes): there when something's near, and flown through. */
@Suppress("unused")
class NaturalWormholeGameTest {
	/**
	 * A ship (3 x 3 x 3 of iron) in a frame 10,000 blocks from the nearest natural wormhole's mouth: the wormhole's made,
	 * the ship's in the mouth's own frame, 10,000 blocks from it still. Set going at the mouth, it goes into the throat, an armour
	 * stand on it with it, along it as fast, and out into the other end's frame, by the other star, on that mouth's far side. Taken away, the wormhole's let go.
	 */
	@GameTest(template = SMALL, batch = "astronautics_natural_wormhole", timeoutTicks = 600)
	fun GameTestHelper.aShipFliesThrough() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.position(galaxy.home, 0.0)
		val (link, star) = galaxy.wormholes.near(home[0], home[1], home[2], 200.0).first()
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		assertTrue(NaturalWormholes.at(galaxy, link, star.id, LocalFrames.now(server), r, v)) { "no orbit" }
		r[0] += FAR / SphereFrames.SYSTEM_GRID
		val (_, there) = LocalFrames.make(server, SystemDimensions.key(star.id), r, v)
		there.setChunkForced(0, 0, true)
		val blocks = ArrayList<BlockPos>()
		for (x in 0..2) for (y in 0..2) for (z in 0..2) BlockPos(x, y, z).also { there.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
		SubLevelAssemblyHelper.assembleBlocks(there, BlockPos(1, 1, 1), blocks, BoundingBox3i(blocks.first(), blocks.last()))
		var stage = 0
		var ends: Pair<ServerLevel, ServerLevel>? = null
		var tick = 0
		var since = 0
		var stand: UUID? = null
		var seen = false
		fun made(server: MinecraftServer) = NaturalWormholes.made(server).first { it.link == link.id }.wormhole
		onEachTick {
			tick++
			if (stage == 0) {
				val made = NaturalWormholes.made(server).firstOrNull { it.link == link.id } ?: return@onEachTick
				val (a, b) = LocalFrames.key(made.frameA) to LocalFrames.key(made.frameB)
				val (near, far) = if (star.id == link.a) a to b else b to a
				ends = server.getLevel(near)!! to server.getLevel(far)!!
				val ship = LocalFrames.ships(ends!!.first).firstOrNull() ?: return@onEachTick
				val p = ship.logicalPose().position()
				CreateAstronautics.LOGGER.info("Natural wormhole test: throat {}, ship by it at {}", link.throat, p)
				assertTrue(p.distance(FAR, 0.0, 0.0) < 100.0) { "the ship's at $p by the mouth, not $FAR off" }
				assertTrue(Wormholes.mouths(ends!!.first).size == 1 && Wormholes.mouths(ends!!.second).size == 1) { "mouths not there" }
				// (Nearer, and off at it, a little to one side.)
				for (x in 0..70) for (z in -1..1) ends!!.first.setChunkForced(x, z, true)
				ends!!.first.let { l ->
					val pipeline = SubLevelContainer.getContainer(l) as ServerSubLevelContainer
					pipeline.physicsSystem().pipeline.teleport(ship, Vector3d(300.0, 5.0, 0.0), ship.logicalPose().orientation())
					ship.updateLastPose()
				}
				val body = RigidBodyHandle.of(ship)!!
				body.addLinearAndAngularVelocity(Vector3d(-SPEED, 0.0, 0.0).sub(body.getLinearVelocity(Vector3d())), Vector3d())
				stage = 1
				since = tick
			} else if (stage == 1) {
				val throat = Throats.record(server, made(server))!!
				val inside = server.getLevel(throat.key)!!
				LocalFrames.ships(ends!!.first).firstOrNull()?.let { coming ->
					val at = coming.logicalPose().position()
					// (Someone on it, just before it goes in.)
					if (stand == null && at.x() < WormholePortal.MOUTH * link.throat + 12.0) stand = ArmorStand(ends!!.first, at.x(), at.y() + 1.6, at.z()).also {
						it.deltaMovement = Vec3(-SPEED / 20.0, 0.0, 0.0)
						ends!!.first.addFreshEntity(it)
					}.uuid
				}
				LocalFrames.ships(inside).firstOrNull()?.let { going ->
					val at = going.logicalPose().position()
					val along = RigidBodyHandle.of(going)!!.getLinearVelocity(Vector3d())
					if (!seen) CreateAstronautics.LOGGER.info("Natural wormhole test: in the throat at {} of {} going {}", at, throat.space().length, along)
					seen = true
					// (Slower as it goes in, by √(1 - (b/R)²) at the mouth's radius: its geodesic's speed inward by the areal radius, as on foot.)
					assertTrue(along.length() > 0.9 * SPEED && along.length() < 1.02 * SPEED) { "in the throat going $along" }
					val on = inside.getEntity(stand!!)
					assertTrue(on != null && on.position().distanceTo(Vec3(at.x(), at.y(), at.z())) < 8.0) { "the armour stand's not on it in the throat: ${on?.position()}, the ship at $at" }
				}
				val ship = LocalFrames.ships(ends!!.second).firstOrNull()
				assertTrue(ship != null || tick - since < 300) { "never through: here ${LocalFrames.ships(ends!!.first).map { it.logicalPose().position() }}" }
				ship ?: return@onEachTick
				val p = Vector3d(ship.logicalPose().position())
				val u = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d())
				CreateAstronautics.LOGGER.info("Natural wormhole test: through after {} ticks, at {} going {}", tick - since, p, u)
				assertTrue(seen) { "it was never in the throat" }
				assertTrue(LocalFrames.ships(ends!!.first).isEmpty() && LocalFrames.ships(inside).isEmpty()) { "it's in more than one place" }
				val on = ends!!.second.getEntity(stand!!)
				assertTrue(on != null && on.position().distanceTo(Vec3(p.x, p.y, p.z)) < 8.0) { "the armour stand's not on it: ${on?.position()}, the ship at $p" }
				on!!.discard()
				// (In a little to one side of the middle, so round it a little and out so.)
				assertTrue(p.x < -0.8 * WormholePortal.MOUTH * link.throat && p.length() < WormholePortal.MOUTH * link.throat + 40.0) { "out at $p, not by the mouth's far side" }
				assertTrue(u.length() > 0.9 * SPEED && u.length() < 1.02 * SPEED && u.x < -0.85 * SPEED * 0.9) { "out going $u" }
				(SubLevelContainer.getContainer(ends!!.second) as ServerSubLevelContainer)
					.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
				stage = 2
				since = tick
			} else {
				val left = NaturalWormholes.made(server).any { it.link == link.id }
				assertTrue(!left || tick - since < 60) { "the wormhole's still there with nothing by it" }
				if (!left) {
					assertTrue(LocalFrames.frames(server).none { it.key == ends!!.first.dimension() || it.key == ends!!.second.dimension() }) { "its frames are still there" }
					succeed()
				}
			}
		}
	}

	private companion object {
		const val FAR = 10_000.0
		const val SPEED = 60.0
	}
}
