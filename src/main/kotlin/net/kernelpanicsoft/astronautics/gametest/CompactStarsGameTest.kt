package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.RemnantSort
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.space.CompactStars
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceCommands
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.block.Blocks
import kotlin.math.abs
import kotlin.math.cbrt

/** Frames falling by black holes (CompactStars): their tides, and what falls in. */
@Suppress("unused")
class CompactStarsGameTest {
	/**
	 * Three frames: one where `space orbit` would be round the nearest black hole, its tide there under what tears a
	 * 20-block ship; one deep in its tides, a cow in it dead in a second or two; and one sent straight at the galaxy's
	 * core from just outside its horizon, where a cow's unhurt by the tide, gone when it's crossed.
	 */
	@GameTest(template = SMALL, batch = "astronautics_compact_stars", timeoutTicks = 300)
	fun GameTestHelper.framesFallByHoles() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.position(galaxy.home, 0.0)
		val star = galaxy.near(home[0], home[1], home[2], 60.0).first { it.kind === StellarKind.BLACK_HOLE }
		val hole = SystemDimensions.play(galaxy.system(star)).stars[0]
		val core = SystemDimensions.play(galaxy.system(galaxy.coreStar)).stars[0]
		val horizon = CompactStars.horizon(hole)
		assertTrue(abs(CompactStars.radius(hole) / horizon - 1.0) < 1e-6) { "its horizon's ${CompactStars.radius(hole)} blocks, not $horizon" }
		fun frame(id: Long, r: Double, v: Double): Pair<LocalFrames.Frame, ServerLevel> {
			val made = LocalFrames.make(server, SystemDimensions.key(id), doubleArrayOf(r / SphereFrames.SYSTEM_GRID, 0.0, 0.0), DoubleArray(3))
			LocalFrames.hold(server, made.first, doubleArrayOf(r / SphereFrames.SYSTEM_GRID, 0.0, 0.0), doubleArrayOf(-v / SphereFrames.SYSTEM_GRID, 0.0, 0.0))
			made.second.setChunkForced(0, 0, true)
			return made
		}
		fun cow(there: ServerLevel) = EntityType.COW.create(there)!!.also { it.isNoGravity = true; it.setPos(8.0, 8.0, 8.0); there.addFreshEntity(it) }
		val safe = frame(star.id, SpaceCommands.clear(hole), 0.0)
		// (A cow's 1.4 high: killed at four times 20 blocks a second squared across it.)
		val deep = frame(star.id, cbrt(2.0 * SphereFrames.gm(hole) * 1.4 / 200.0), 0.0)
		val edge = CompactStars.radius(core)
		val falling = frame(galaxy.coreStar.id, 1.4 * edge, 0.1 * edge)
		val cows = listOf(safe, deep, falling).map { cow(it.second) }
		runAfterDelay(40) {
			val tide = CompactStars.tide(safe.second)?.each ?: 0.0
			CreateAstronautics.LOGGER.info("Compact: horizon {} blocks, safe at {}: {} a block; core's horizon {}, its tide at 1.2 {}", horizon, SpaceCommands.clear(hole), tide, edge,
				CompactStars.tide(core, 1.2 * edge))
			assertTrue(tide * 20.0 < 200.0 && tide > 0.0) { "the tide where it's safe is $tide a block" }
			assertTrue(cows[0].isAlive) { "a cow in a safe orbit died" }
			assertTrue(cows[2].isAlive) { "a cow near the core's horizon died" }
		}
		runAfterDelay(140) {
			// (Not sooner: a server that's behind has its chunk going late.)
			assertTrue(!cows[1].isAlive) { "a cow deep in a hole's tides lives (${cows[1].health}, ${cows[1].tickCount} ticks old)" }
			assertTrue(!cows[2].isAlive) { "a cow past the core's horizon lives" }
			assertTrue(LocalFrames.frame(server, falling.first.key) == null) { "its frame's still there" }
			for (f in listOf(safe, deep)) LocalFrames.remove(server, f.first.id)
			succeed()
		}
	}

	/** A magnetar's flare: a cow out in the open near it is burnt, one with a wall between isn't, one far off isn't. */
	@GameTest(template = SMALL, batch = "astronautics_magnetar", timeoutTicks = 1400)
	fun GameTestHelper.magnetarsFlare() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.position(galaxy.home, 0.0)
		val star = galaxy.near(home[0], home[1], home[2], 100.0).first { it.kind === StellarKind.NEUTRON_STAR && CompactBody.of(galaxy, it).sort === RemnantSort.MAGNETAR }
		val nature = CompactBody.of(galaxy, star)
		fun frame(r: Double): Pair<LocalFrames.Frame, ServerLevel> {
			val place = doubleArrayOf(r / SphereFrames.SYSTEM_GRID, 0.0, 0.0)
			val made = LocalFrames.make(server, SystemDimensions.key(star.id), place, DoubleArray(3))
			LocalFrames.hold(server, made.first, place, DoubleArray(3))
			made.second.setChunkForced(0, 0, true)
			return made
		}
		fun cow(there: ServerLevel, z: Double) = EntityType.COW.create(there)!!.also { it.isNoGravity = true; it.isNoAi = true; it.setPos(10.0, 8.0, z); there.addFreshEntity(it) }
		val near = frame(0.2 * CompactStars.BURNS)
		val far = frame(1.5 * CompactStars.BURNS)
		val open = cow(near.second, 3.0)
		val behind = cow(near.second, 12.0)
		val away = cow(far.second, 3.0)
		// (The star's toward -x.)
		for (y in 6..12) for (z in 9..15) near.second.setBlock(BlockPos(6, y, z), Blocks.STONE.defaultBlockState(), 3)
		var strongest = 0.0
		succeedWhen {
			strongest = maxOf(strongest, nature.flare(LocalFrames.now(server)))
			assertTrue(open.health < open.maxHealth) { "not burnt, the strongest flare yet $strongest" }
			assertTrue(strongest > 0.3 && nature.flare(LocalFrames.now(server)) < 0.05) { "the flare's not over" }
			assertTrue(behind.health == behind.maxHealth) { "burnt behind a wall (${behind.health})" }
			assertTrue(away.health == away.maxHealth) { "burnt far off (${away.health})" }
			CreateAstronautics.LOGGER.info("Compact: flare {}, in the open {} of {}", strongest, open.health, open.maxHealth)
			for (f in listOf(near, far)) LocalFrames.remove(server, f.first.id)
		}
	}
}
