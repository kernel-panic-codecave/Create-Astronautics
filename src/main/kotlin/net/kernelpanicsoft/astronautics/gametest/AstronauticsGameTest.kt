package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.events.gametest.AGametestEvents
import net.kernelpanicsoft.archie.gametest.AGameTestEventObject
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.accretion.Accretion
import net.kernelpanicsoft.astronautics.spacetime.BlackHole
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3

/** A 10×6×10 all-air template, for tests that place blocks. */
internal const val SMALL = "create_astronautics:gametest/small"

/** A 20×10×20 all-air template, for tests that need room around a hole. */
internal const val MEDIUM = "create_astronautics:gametest/medium"

/**
 * Registers the GameTest suite (only under `runGametest`/`runGametestClient`: the gametest dependency isn't on the
 * production classpath, so every reference to it stays behind [net.kernelpanicsoft.archie.gametest.platform.AGameTestPlatform.isGameTest]).
 */
internal object AstronauticsGameTest : AGameTestEventObject(CreateAstronautics.MOD) {
	override fun AGametestEvents.ArchieGameTestBuilder.handler() {
		// (The test rigs are in the overworld, sized for light at 64 blocks/s: GR scales with c, and at the default
		// 16 384 a hole a few blocks across pulls 65 536 times as hard. Space and systems keep the real one.)
		AstronauticsConfig.testSpeedOfLight["minecraft:overworld"] = 64.0
		server {
			register<ProperTimeGameTest>()
			register<HoleDynamicsGameTest>()
			register<CreateTorsionGameTest>()
			register<ShipGameTest>()
			register<KerrGameTest>()
			register<WormholeGameTest>()
			register<GalaxyGameTest>()
			register<FlightGameTest>()
			register<DynamicDimensionGameTest>()
			register<PickGameTest>()
			register<FieldSourceGameTest>()
			register<MaglevGameTest>()
			register<WarpDriveGameTest>()
			register<SpaceCellGameTest>()
			register<SystemShipGameTest>()
			register<SystemBodiesGameTest>()
			register<PlanetSurfaceGameTest>()
			register<NetherSurfaceGameTest>()
		}
		client {
			ClientTestCleanup.protect()
			register<GalaxyMapClientTest>()
			register<FrameClientTest>()
			register<GlobeClientTest>()
			register<GalaxySettingsClientTest>()
			register<ThrusterEffectClientTest>()
			register<LensClientTest>()
			register<LensCostClientTest>()
			register<ThroatClientTest>()
			register<FlightPartsClientTest>()
			register<SpaceCrossingClientTest>()
			register<OrbitClientTest>()
			register<PlanetUpClientTest>()
		}
	}
}

/**
 * Holes pull and dilate far beyond one test's area, so every hole test runs in its own batch (alone), first clearing
 * any hole a failed earlier test left behind and turning growth off so the hole doesn't eat the test's blocks.
 */
internal fun GameTestHelper.placeHole(relative: Vec3, schwarzschildRadius: Double): BlackHole {
	val level = level as ServerLevel
	SpacetimeField.removeBlackHoles(level) { true }
	level.gameRules.getRule(Accretion.GROWTH).set(false, level.server)
	val center = absoluteVec(relative)
	val hole = BlackHole(x = center.x, y = center.y, z = center.z, schwarzschildRadius = schwarzschildRadius)
	SpacetimeField.addBlackHole(level, hole)
	return hole
}

/**
 * Keeps the chunks within [radius] chunks of the test loaded (forced), so a ship it flies or warps out of its own
 * structure isn't dropped by Sable at the edge of what the test loads ("Body has been removed"): how near that edge
 * is depends on where the run's tests land against chunk borders.
 */
internal fun GameTestHelper.keepChunksLoaded(radius: Int = 6) {
	val level = level as ServerLevel
	val centre = ChunkPos(absolutePos(BlockPos(10, 0, 10)))
	for (x in -radius..radius) for (z in -radius..radius) level.setChunkForced(centre.x + x, centre.z + z, true)
}

internal fun GameTestHelper.clearHoles() {
	SpacetimeField.removeBlackHoles(level as ServerLevel) { true }
}

/** Centre of the block at [relative], in world coordinates. */
internal fun GameTestHelper.blockCenter(relative: BlockPos): Vec3 = Vec3.atCenterOf(absolutePos(relative))
