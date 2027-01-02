package net.kernelpanicsoft.astronautics

import dev.architectury.platform.Mod as ArchitecturyMod
import dev.architectury.platform.Platform
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.archie.data.platform.ADataGeneratorPlatform
import net.kernelpanicsoft.archie.events.datagen.ADatagenEvents
import net.kernelpanicsoft.archie.events.gametest.AGametestEvents
import net.kernelpanicsoft.archie.gametest.platform.AGameTestPlatform
import net.kernelpanicsoft.archie.util.onClient
import net.kernelpanicsoft.astronautics.accretion.Accretion
import net.kernelpanicsoft.astronautics.client.AstronauticsClient
import net.kernelpanicsoft.astronautics.command.AstronauticsCommands
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovSync
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovWarpControl
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.krasnikov.WarpTrainSync
import net.kernelpanicsoft.astronautics.create.ShaftTorsion
import net.kernelpanicsoft.astronautics.data.AstronauticsDatagen
import net.kernelpanicsoft.astronautics.entity.EntitySpacetime
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.sable.PlanetOrbitForces
import net.kernelpanicsoft.astronautics.sound.AstronauticsSounds
import net.kernelpanicsoft.astronautics.space.Supernovae
import net.kernelpanicsoft.astronautics.space.Belts
import net.kernelpanicsoft.astronautics.space.CompactStars
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.map.ShipOwners
import net.kernelpanicsoft.astronautics.map.SharedMaps
import net.kernelpanicsoft.astronautics.map.Structures
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SleepWarp
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.gametest.AstronauticsGameTest
import net.kernelpanicsoft.astronautics.space.Weather
import net.kernelpanicsoft.astronautics.spacetime.AstronauticsFieldTypes
import net.kernelpanicsoft.astronautics.spacetime.AstronauticsRegistries
import net.kernelpanicsoft.astronautics.spacetime.AstronauticsSourceKinds
import net.kernelpanicsoft.astronautics.portal.SpherePortalShape
import net.kernelpanicsoft.astronautics.sable.AstronauticsForceGroups
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.sable.FlightPhysics
import net.kernelpanicsoft.astronautics.sable.SableSpacetimeForces
import net.kernelpanicsoft.astronautics.sable.ShipWarp
import net.kernelpanicsoft.astronautics.space.FrameCrossing
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeAttachments
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeSync
import net.kernelpanicsoft.astronautics.time.LocalClocks
import net.kernelpanicsoft.astronautics.time.ReferenceFrame
import net.kernelpanicsoft.astronautics.world.Craters
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.LeftWorlds
import net.kernelpanicsoft.astronautics.world.EndPortals
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.PlanetWrapTickets
import net.kernelpanicsoft.astronautics.world.PlanetBiomeSource
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.Strata
import net.kernelpanicsoft.astronautics.world.Wear
import net.kernelpanicsoft.astronautics.world.GiantStyleFiles
import net.kernelpanicsoft.astronautics.world.Ores
import net.kernelpanicsoft.astronautics.world.PlanetClassFiles
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PonderflatGenerator
import net.minecraft.resources.ResourceLocation
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.Throats

@Mod(CreateAstronautics.MOD_ID)
object CreateAstronautics {
	const val MOD_ID = "astronautics"

	val LOGGER: Logger = LoggerFactory.getLogger(MOD_ID)

	/** Architectury handle Archie keys configs and channels on. */
	val MOD: ArchitecturyMod by lazy { Platform.getMod(MOD_ID) }

	fun id(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(MOD_ID, path)

	init {
		AstronauticsConfig.init()
		PlanetClassFiles.init()
		GiantStyleFiles.init()
		Ores.init()
		PlanetStyles.init()
		AstronauticsRegistries.init()
		AstronauticsFieldTypes.init()
		AstronauticsSourceKinds.init()
		AstronauticsSounds.init()
		SpacetimeAttachments.init()
		DynamicDimensions.init()
		LeftWorlds.init()
		PlanetSurfaces.init()
		PlanetWrapTickets.init()
		SpherePortalShape.register()
		NeoForge.EVENT_BUS.addListener(KrasnikovSync::onLevelTick)
		NeoForge.EVENT_BUS.addListener(KrasnikovWarpControl::onRightClick)
		NeoForge.EVENT_BUS.addListener(WarpTrainSync::onServerTick)
		NeoForge.EVENT_BUS.addListener(SpacetimeSync::onStartTracking)
		AstronauticsEntities.register()
		ControlChannels.init()
		ControlModules.init()
		AstronauticsBlocks.register()
		Helm.init()
		FlightComputers.init()
		PonderflatGenerator.register()
		PlanetBiomeSource.register()
		Craters.register()
		PlanetLand.register()
		Wear.register()
		Strata.register()
		NeoForge.EVENT_BUS.addListener(SpacetimeField::onEntityJoin)
		NeoForge.EVENT_BUS.addListener(SpacetimeField::onEntityLeave)
		AstronauticsForceGroups.register()
		NeoForge.EVENT_BUS.addListener(SableSpacetimeForces::onPrePhysicsTick)
		NeoForge.EVENT_BUS.addListener(PlanetOrbitForces::onPrePhysicsTick)
		NeoForge.EVENT_BUS.addListener(FlightPhysics::onPrePhysicsTick)
		ShipWarp.init()
		NeoForge.EVENT_BUS.addListener(ShipWarp::onPrePhysicsTick)
		NeoForge.EVENT_BUS.addListener(SableSpacetimeForces::onLevelTick)
		NeoForge.EVENT_BUS.addListener(EntitySpacetime::onEntityTick)
		NeoForge.EVENT_BUS.addListener(LocalClocks::onLevelLoad)
		NeoForge.EVENT_BUS.addListener(ReferenceFrame::onServerTick)
		NeoForge.EVENT_BUS.addListener(ShaftTorsion::onLevelTick)
		Accretion.init()
		NeoForge.EVENT_BUS.addListener(Accretion::onLevelTick)
		NeoForge.EVENT_BUS.addListener(AstronauticsCommands::register)
		GalaxyWorld.init()
		Supernovae.init()
		SpaceDimensions.init()
		SpaceClock.init()
		Weather.init()
		SleepWarp.init()
		TimeWarp.init()
		ImpulseDrive.init()
		WarpFlight.init()
		LocalFrames.init()
		AstronauticsNetwork.init()
		Wormholes.init()
		SystemBodies.init()
		SurfaceCrossing.init()
		FrameCrossing.init()
		CompactStars.init()
		NaturalWormholes.init()
		Belts.init()
		Debris.init()
		FarShips.init()
		Satellites.init()
		ShipOwners.init()
		Gps.init()
		Constellations.init()
		SharedMaps.init()
		Structures.init()
		TrainLines.init()
		EndPortals.init()
		GlobeMaps.init()
		LodTiles.init()
		Throats.init()
		PlayerOrientation.init()
		ShipGravity.init()
		onClient { AstronauticsClient.init() }
		// Only under runGametest(Client): the gametest library isn't on the production classpath.
		if (AGameTestPlatform.isGameTest) {
			AGametestEvents += MOD
			AstronauticsGameTest.init()
		}
		// Only under runDatagen: Archie's datagen library isn't on the production classpath either.
		if (ADataGeneratorPlatform.isDataGen) {
			ADatagenEvents += MOD
			AstronauticsDatagen.init()
		}
		LOGGER.info("Create: Astronautics initialized")
	}
}
