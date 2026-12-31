package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.space.Seated
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import java.util.UUID
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.physics.impl.rapier.Rapier3D
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.core.SectionPos
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.sable.PlanetOrbitForces
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sqrt

/** A planet's surface's gravity and its orbit's lift (PlanetGravity, PlanetOrbitForces; docs/space.md: the planet ↔ space boundary). */
@Suppress("unused")
class PlanetGravityGameTest {
	/**
	 * The overworld (Earth): Sable's gravity at sea level is Earth's real 9.81 blocks a second squared, less with height
	 * as GM / r²; its top plane's its lowest stable orbit (2.5 % of its radius over its sea, some 32 000); and there, over
	 * the equator, going east at orbital speed round the centre (the ground's turning taken off), the lift is the pull
	 * (to 0.1 %), while at rest over the ground it's the ground's turning's own, under 1 % of it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet_gravity", timeoutTicks = 20)
	fun GameTestHelper.orbitHoldsYouUpOnTheSurface() {
		val overworld = level.server.overworld()
		val planet = PlanetGravity.of(overworld)!!
		val sea = overworld.seaLevel.toDouble()
		val atSea = DimensionPhysicsData.getGravity(overworld, Vector3d(0.0, sea, 0.0), Vector3d())
		val top = SurfaceCrossing.top(overworld).toDouble()
		val high = DimensionPhysicsData.getGravity(overworld, Vector3d(0.0, top, 0.0), Vector3d())
		val r = planet.radius + (top - sea)
		// (The equator: the map's middle row.)
		val z = 0.0
		val ground = 2.0 * PI / planet.day * r
		val orbital = sqrt(planet.gm / r)
		val lift = PlanetOrbitForces.lift(planet, Vector3d(0.0, top, z), Vector3d(orbital - ground, 0.0, 0.0))
		val atRest = PlanetOrbitForces.lift(planet, Vector3d(0.0, top, z), Vector3d())
		CreateAstronautics.LOGGER.info("Planet gravity: {} at sea, {} at its top plane {} ({} over its sea); orbit there {} blocks a second (ground {}), its lift {}, at rest {}",
			atSea.y, high.y, top, top - sea, orbital, ground, lift, atRest)
		val problems = ArrayList<String>()
		// (Its air: Earth's at its sea, e⁻¹⁹ of it at the boundary.)
		val seaAir = DimensionPhysicsData.getAirPressure(overworld, Vector3d(0.0, sea, 0.0))
		val topAir = DimensionPhysicsData.getAirPressure(overworld, Vector3d(0.0, top, 0.0))
		CreateAstronautics.LOGGER.info("Planet gravity: air {} at sea, {} at the top plane", seaAir, topAir)
		if (abs(seaAir - 1.0) > 1e-9) problems += "air at sea $seaAir"
		if (abs(topAir - exp(-PlanetGravity.SCALE_HEIGHTS)) > 1e-3 * exp(-PlanetGravity.SCALE_HEIGHTS)) problems += "air at the top plane $topAir"
		if (abs(-atSea.y - SphereFrames.EARTH_GRAVITY) > 0.01 * SphereFrames.EARTH_GRAVITY) problems += "gravity at sea ${atSea.y}, not −${SphereFrames.EARTH_GRAVITY}"
		if (abs(-high.y - planet.gm / (r * r)) > 1e-9) problems += "gravity at the top plane ${high.y}, not −${planet.gm / (r * r)}"
		if (abs((top - sea) - PlanetGravity.BOUNDARY_SHARE * planet.radius) > 1.0) problems += "its top plane ${top - sea} over its sea"
		if (abs(lift - (-high.y)) > 1e-3 * -high.y) problems += "orbit's lift $lift against the pull ${-high.y}"
		if (atRest > 0.01 * -high.y) problems += "at rest, a lift of $atRest"
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}

	/**
	 * A ship (a 3 × 3 × 3 block of iron) high over the overworld's ground (PlanetGravity.HIGH over its build height),
	 * far out over ground nothing's loaded ([FAR]), set going east at [SPEED]: some [TICKS] ticks on it's there still,
	 * moved on as it went (Sable keeps it whatever's under it: HighShipChunksMixin), and nothing's been loaded under it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet_high_ship", timeoutTicks = 200)
	fun GameTestHelper.shipHighIsKept() {
		val overworld = level.server.overworld()
		val high = overworld.maxBuildHeight + PlanetGravity.HIGH + 400.0
		val base = absolutePos(BlockPos(1, 2, 1))
		val blocks = ArrayList<BlockPos>()
		for (dx in 0..2) for (dy in 0..2) for (dz in 0..2) base.offset(dx, dy, dz).also { overworld.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
		SubLevelAssemblyHelper.assembleBlocks(overworld, base.offset(1, 1, 1), blocks, BoundingBox3i(blocks.first(), blocks.last()))
		var ship: ServerSubLevel? = null
		var since = 0
		var tick = 0
		onEachTick {
			tick++
			val container = SubLevelContainer.getContainer(overworld)!!
			if (ship == null) {
				if (tick < 3) return@onEachTick
				val made = container.allSubLevels.firstOrNull { !it.isRemoved && it.logicalPose().position().distance(base.x + 1.5, base.y + 1.5, base.z + 1.5) < 4.0 } as? ServerSubLevel
					?: return@onEachTick
				val handle = RigidBodyHandle.of(made)!!
				handle.teleport(Vector3d(FAR, high, 0.5), Quaterniond())
				// (Its last pose with it: a jump, not a sweep for what it passed.)
				made.updateLastPose()
				handle.addLinearAndAngularVelocity(Vector3d(SPEED, 0.0, 0.0), Vector3d())
				ship = made
				since = tick
				return@onEachTick
			}
			if (tick - since < TICKS) return@onEachTick
			val s = ship!!
			val at = s.logicalPose().position()
			CreateAstronautics.LOGGER.info("Planet gravity: high ship after {} ticks: removed {}, at {}", TICKS, s.isRemoved, at)
			val problems = ArrayList<String>()
			if (s.isRemoved || container.allSubLevels.none { it === s }) problems += "the ship was put away"
			else {
				if (at.x() < FAR + 0.5 * SPEED * TICKS / 20.0) problems += "it didn't go on: at $at"
				if (at.y() < overworld.maxBuildHeight + PlanetGravity.HIGH) problems += "it fell to ${at.y()}"
			}
			if (overworld.chunkSource.hasChunk(ChunkPosX(at.x()), 0)) problems += "the ground under it's loaded"
			container.allSubLevels.filter { it === s }.forEach { container.removeSubLevel(it as ServerSubLevel, SubLevelRemovalReason.REMOVED) }
			assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
			succeed()
		}
	}

	/** A block of iron let go high over the Moon's ground: it falls by the Moon's own pull. */
	@GameTest(template = SMALL, batch = "astronautics_planet_moon_falls", timeoutTicks = 100)
	fun GameTestHelper.shipsFallByTheMoonsPull() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val moon = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.name == "Moon" }
		val surface = PlanetSurfaces.surface(server, galaxy.home.id, moon.body!!)!!
		val base = BlockPos(400, 200, 400)
		surface.setChunkForced(base.x shr 4, base.z shr 4, true)
		surface.setBlock(base, Blocks.IRON_BLOCK.defaultBlockState(), 3)
		val ship = SubLevelAssemblyHelper.assembleBlocks(surface, base, listOf(base), BoundingBox3i(base, base))
		RigidBodyHandle.of(ship)!!.teleport(Vector3d(400.5, 3000.0, 400.5), Quaterniond())
		ship.updateLastPose()
		var tick = 0
		var began = 0.0
		onEachTick {
			tick++
			fun rising() = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d()).y
			if (tick == 20) began = rising()
			if (tick != 60) return@onEachTick
			val fell = (began - rising()) / 2.0
			val pull = PlanetGravity.of(surface)!!.gravity(3000.0)
			CreateAstronautics.LOGGER.info("Planet gravity: on the Moon, {} blocks a second faster each second, by a pull of {}", fell, pull)
			SubLevelContainer.getContainer(surface)!!.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
			surface.setChunkForced(base.x shr 4, base.z shr 4, false)
			assertTrue(abs(fell / pull - 1.0) < 0.05) { "it falls $fell faster each second, by a pull of $pull" }
			succeed()
		}
	}

	/** A ship put together on the Moon, one that came there from another level, and ones that did far out over its ground: let fall, each comes to rest on it. */
	@GameTest(template = SMALL, batch = "astronautics_ships_stand", timeoutTicks = 1200)
	fun GameTestHelper.shipsStandOnTheMoon() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val moon = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.name == "Moon" }
		val surface = PlanetSurfaces.surface(server, galaxy.home.id, moon.body!!)!!
		class Drop(val name: String, val x: Int, val z: Int, val crosses: Boolean) { var id: UUID? = null; var ground = 0 }
		val drops = listOf(Drop("made there", 400, 800, false), Drop("come there", 480, 800, true), Drop("made far out", 668_800, -95_470, false), Drop("come far out", 668_880, -95_470, true))
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) for (drop in drops) for (x in -2..2) for (z in -2..2) surface.setChunkForced((drop.x shr 4) + x, (drop.z shr 4) + z, true)
			if (tick == 40) for (drop in drops) {
				drop.ground = surface.getHeight(Heightmap.Types.MOTION_BLOCKING, drop.x, drop.z)
				val from = if (drop.crosses) level else surface
				val base = if (drop.crosses) absolutePos(BlockPos(1, 2, 1)) else BlockPos(drop.x, 300, drop.z)
				from.setBlock(base, Blocks.IRON_BLOCK.defaultBlockState(), 3)
				val ship = SubLevelAssemblyHelper.assembleBlocks(from, base, listOf(base), BoundingBox3i(base, base))
				drop.id = ship.uniqueId
				val at = Vec3(drop.x + 0.5, drop.ground + 20.0, drop.z + 0.5)
				if (drop.crosses) Seated.move(ship, from, surface, at, Quaterniond(), IPSableBridge.Velocity(Vector3d(), Vector3d())) ?: fail("${drop.name}: not moved")
				else RigidBodyHandle.of(ship)!!.teleport(Vector3d(at.x, at.y, at.z), Quaterniond())
			}
			val container = SubLevelContainer.getContainer(surface)!!
			if (tick > 40 && tick % 40 == 0) for (drop in drops) {
				val ship = container.getSubLevel(drop.id!!) as? ServerSubLevel ?: continue
				val system = SubLevelPhysicsSystem.get(surface)!!
				val tickets = system.ticketManager.let { m -> m.javaClass.getDeclaredField("physicsChunks").also { it.isAccessible = true }.get(m) as Map<*, *> }
				val chunk = surface.getChunk(drop.x shr 4, drop.z shr 4)
				val top = BlockPos(drop.x, drop.ground - 1, drop.z)
				val section = chunk.getSection(chunk.getSectionIndex(top.y))
				CreateAstronautics.LOGGER.info("Stands: {} at {}, ground {} of {}, section only air {}, tracked {}; ids {}", drop.name, ship.logicalPose().position(), drop.ground, surface.getBlockState(top), section.hasOnlyAir(), SectionPos.of(top) in tickets, Rapier3D.getID(ship))
				if (tick == 400 && ship.logicalPose().position().y() < drop.ground - 3) {
					// Its ground put in again, and it dropped on it again.
					for (dy in -1..1) SectionPos.of(top).let { at -> if (chunk.getSectionIndexFromSectionY(at.y + dy) in chunk.sections.indices) system.pipeline.handleChunkSectionAddition(chunk.getSection(chunk.getSectionIndexFromSectionY(at.y + dy)), at.x, at.y + dy, at.z, false) }
					RigidBodyHandle.of(ship)!!.let { it.teleport(Vector3d(drop.x + 0.5, drop.ground + 5.0, drop.z + 0.5), Quaterniond()); it.addLinearAndAngularVelocity(it.getLinearVelocity(Vector3d()).negate(), Vector3d()) }
				}
			}
			if (tick < 600) return@onEachTick
			val over = drops.map { drop -> drop.name to ((container.getSubLevel(drop.id!!) as? ServerSubLevel)?.let { it.logicalPose().position().y() - drop.ground } ?: Double.NaN) }
			CreateAstronautics.LOGGER.info("Planet gravity: let fall on the Moon, {}", over.joinToString { (name, high) -> "$name: $high over its ground" })
			for (drop in drops) {
				(container.getSubLevel(drop.id!!) as? ServerSubLevel)?.let { container.removeSubLevel(it, SubLevelRemovalReason.REMOVED) }
				for (x in -2..2) for (z in -2..2) surface.setChunkForced((drop.x shr 4) + x, (drop.z shr 4) + z, false)
			}
			assertTrue(over.all { it.second in -3.0..3.0 }) { "over the ground they were let fall on: $over" }
			succeed()
		}
	}

	private fun ChunkPosX(x: Double): Int = floor(x).toInt() shr 4

	companion object {
		/** How far out over unloaded ground the high ship's put (blocks), how fast it goes, and for how long (ticks). */
		const val FAR = 100_000.0
		const val SPEED = 200.0
		const val TICKS = 40
	}
}
