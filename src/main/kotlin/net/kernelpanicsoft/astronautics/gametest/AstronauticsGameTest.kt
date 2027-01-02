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
internal const val SMALL = "astronautics:gametest/small"

/** A 20×10×20 all-air template, for tests that need room around a hole. */
internal const val MEDIUM = "astronautics:gametest/medium"

/**
 * Registers the GameTest suite (only under `runGametest`/`runGametestClient`: the gametest dependency isn't on the
 * production classpath, so every reference to it stays behind [net.kernelpanicsoft.archie.gametest.platform.AGameTestPlatform.isGameTest]).
 */
internal object AstronauticsGameTest : AGameTestEventObject(CreateAstronautics.MOD) {
	override fun AGametestEvents.ArchieGameTestBuilder.handler() {
		// (The test rigs are in the overworld, sized for light at 64 blocks/s: GR scales with c, and at the default
		// 16 384 a hole a few blocks across pulls 65 536 times as hard. Space and systems keep the real one.)
		AstronauticsConfig.testSpeedOfLight["minecraft:overworld"] = 64.0
		// (Only some test classes, by name: `./gradlew runGametest -Dastronautics.gametestOnly=SphereEdgeGameTest,…`.)
		val only = System.getProperty("astronautics.gametestOnly")?.split(',')?.map { it.trim() }?.toSet()
		server {
			if (wants<ProperTimeGameTest>(only)) register<ProperTimeGameTest>()
			if (wants<HoleDynamicsGameTest>(only)) register<HoleDynamicsGameTest>()
			if (wants<CreateTorsionGameTest>(only)) register<CreateTorsionGameTest>()
			if (wants<ShipGameTest>(only)) register<ShipGameTest>()
			if (wants<KerrGameTest>(only)) register<KerrGameTest>()
			if (wants<LocalTimeGameTest>(only)) register<LocalTimeGameTest>()
			if (wants<WeatherGameTest>(only)) register<WeatherGameTest>()
			if (wants<WormholeGameTest>(only)) register<WormholeGameTest>()
			if (wants<GalaxyGameTest>(only)) register<GalaxyGameTest>()
			if (wants<FlightGameTest>(only)) register<FlightGameTest>()
			if (wants<TripsGameTest>(only)) register<TripsGameTest>()
			if (wants<TrainLinesGameTest>(only)) register<TrainLinesGameTest>()
			if (wants<DynamicDimensionGameTest>(only)) register<DynamicDimensionGameTest>()
			if (wants<PickGameTest>(only)) register<PickGameTest>()
			if (wants<FieldSourceGameTest>(only)) register<FieldSourceGameTest>()
			if (wants<MaglevGameTest>(only)) register<MaglevGameTest>()
			if (wants<WarpDriveGameTest>(only)) register<WarpDriveGameTest>()
			if (wants<SynchrotronGameTest>(only)) register<SynchrotronGameTest>()
			if (wants<SpaceCellGameTest>(only)) register<SpaceCellGameTest>()
			if (wants<SystemShipGameTest>(only)) register<SystemShipGameTest>()
			if (wants<SphereEdgeGameTest>(only)) register<SphereEdgeGameTest>()
			if (wants<SystemBodiesGameTest>(only)) register<SystemBodiesGameTest>()
			if (wants<PlanetSurfaceGameTest>(only)) register<PlanetSurfaceGameTest>()
			if (wants<NetherSurfaceGameTest>(only)) register<NetherSurfaceGameTest>()
			if (wants<ProceduralPlacesGameTest>(only)) register<ProceduralPlacesGameTest>()
			if (wants<FrameGroupsGameTest>(only)) register<FrameGroupsGameTest>()
			if (wants<EndPortalGameTest>(only)) register<EndPortalGameTest>()
			if (wants<PlanetGravityGameTest>(only)) register<PlanetGravityGameTest>()
			if (wants<GiantAirGameTest>(only)) register<GiantAirGameTest>()
			if (wants<NaturalWormholeGameTest>(only)) register<NaturalWormholeGameTest>()
			if (wants<CompactStarsGameTest>(only)) register<CompactStarsGameTest>()
			if (wants<LodStoreGameTest>(only)) register<LodStoreGameTest>()
			if (wants<FarShipGameTest>(only)) register<FarShipGameTest>()
			if (wants<FarFeaturesGameTest>(only)) register<FarFeaturesGameTest>()
			if (wants<FarGroundGameTest>(only)) register<FarGroundGameTest>()
			if (wants<RealisticLandGameTest>(only)) register<RealisticLandGameTest>()
			if (wants<FarCavesGameTest>(only)) register<FarCavesGameTest>()
			if (wants<MetalsGameTest>(only)) register<MetalsGameTest>()
			if (wants<FlightRecipesGameTest>(only)) register<FlightRecipesGameTest>()
			if (wants<GravityGameTest>(only)) register<GravityGameTest>()
		}
		client {
			ClientTestCleanup.protect()
			if (wants<GalaxyMapClientTest>(only)) register<GalaxyMapClientTest>()
			if (wants<MapClientTest>(only)) register<MapClientTest>()
			if (wants<DrivesClientTest>(only)) register<DrivesClientTest>()
			if (wants<AntigravityClientTest>(only)) register<AntigravityClientTest>()
			if (wants<GravityClientTest>(only)) register<GravityClientTest>()
			if (wants<JoinedStyleClientTest>(only)) register<JoinedStyleClientTest>()
			if (wants<SynchrotronClientTest>(only)) register<SynchrotronClientTest>()
			if (wants<SwiftSkyClientTest>(only)) register<SwiftSkyClientTest>()
			if (wants<WarpSkyClientTest>(only)) register<WarpSkyClientTest>()
			if (wants<FrameClientTest>(only)) register<FrameClientTest>()
			if (wants<GlobeClientTest>(only)) register<GlobeClientTest>()
			if (wants<GiantClientTest>(only)) register<GiantClientTest>()
			if (wants<CompactClientTest>(only)) register<CompactClientTest>()
			if (wants<StarsClientTest>(only)) register<StarsClientTest>()
			if (wants<FarShipClientTest>(only)) register<FarShipClientTest>()
			if (wants<BeltClientTest>(only)) register<BeltClientTest>()
			if (wants<RingClientTest>(only)) register<RingClientTest>()
			if (wants<GalaxySettingsClientTest>(only)) register<GalaxySettingsClientTest>()
			if (wants<ThrusterEffectClientTest>(only)) register<ThrusterEffectClientTest>()
			if (wants<LensClientTest>(only)) register<LensClientTest>()
			if (wants<LensCostClientTest>(only)) register<LensCostClientTest>()
			if (wants<ThroatClientTest>(only)) register<ThroatClientTest>()
			if (wants<FlightPartsClientTest>(only)) register<FlightPartsClientTest>()
			if (wants<ReactionWheelClientTest>(only)) register<ReactionWheelClientTest>()
			if (wants<MaglevClientTest>(only)) register<MaglevClientTest>()
			if (wants<SpaceCrossingClientTest>(only)) register<SpaceCrossingClientTest>()
			if (wants<OrbitClientTest>(only)) register<OrbitClientTest>()
			if (wants<PlanetUpClientTest>(only)) register<PlanetUpClientTest>()
			if (wants<SeatCrossingClientTest>(only)) register<SeatCrossingClientTest>()
			if (wants<LeftWorldClientTest>(only)) register<LeftWorldClientTest>()
			if (wants<GasClientTest>(only)) register<GasClientTest>()
			if (wants<LodTerrainClientTest>(only)) register<LodTerrainClientTest>()
			if (wants<RealisticLandClientTest>(only)) register<RealisticLandClientTest>()
			if (wants<MetalsClientTest>(only)) register<MetalsClientTest>()
			if (wants<NetherClientTest>(only)) register<NetherClientTest>()
		}
	}
}

/** Whether test class [T] is among [only] (every one, if it's null). */
internal inline fun <reified T> wants(only: Set<String>?): Boolean = only == null || T::class.simpleName in only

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
