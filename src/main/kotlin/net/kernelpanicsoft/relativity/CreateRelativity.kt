package net.kernelpanicsoft.relativity

import dev.architectury.platform.Mod as ArchitecturyMod
import dev.architectury.platform.Platform
import net.kernelpanicsoft.archie.data.platform.ADataGeneratorPlatform
import net.kernelpanicsoft.archie.events.datagen.ADatagenEvents
import net.kernelpanicsoft.archie.events.gametest.AGametestEvents
import net.kernelpanicsoft.archie.gametest.platform.AGameTestPlatform
import net.kernelpanicsoft.archie.util.onClient
import net.kernelpanicsoft.relativity.accretion.Accretion
import net.kernelpanicsoft.relativity.client.RelativityClient
import net.kernelpanicsoft.relativity.command.RelativityCommands
import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.content.krasnikov.KrasnikovSync
import net.kernelpanicsoft.relativity.content.krasnikov.KrasnikovWarpControl
import net.kernelpanicsoft.relativity.content.RelativityBlocks
import net.kernelpanicsoft.relativity.content.krasnikov.WarpTrainSync
import net.kernelpanicsoft.relativity.create.ShaftTorsion
import net.kernelpanicsoft.relativity.data.RelativityDatagen
import net.kernelpanicsoft.relativity.entity.EntitySpacetime
import net.kernelpanicsoft.relativity.entity.PlayerOrientation
import net.kernelpanicsoft.relativity.entity.RelativityEntities
import net.kernelpanicsoft.relativity.galaxy.GalaxyWorld
import net.kernelpanicsoft.relativity.space.BoundaryPatches
import net.kernelpanicsoft.relativity.space.SpaceDimensions
import net.kernelpanicsoft.relativity.gametest.RelativityGameTest
import net.kernelpanicsoft.relativity.spacetime.RelativityFieldTypes
import net.kernelpanicsoft.relativity.spacetime.RelativityRegistries
import net.kernelpanicsoft.relativity.spacetime.RelativitySourceKinds
import net.kernelpanicsoft.relativity.portal.SpherePortalShape
import net.kernelpanicsoft.relativity.sable.RelativityForceGroups
import net.kernelpanicsoft.relativity.content.flight.PilotInput
import net.kernelpanicsoft.relativity.sable.FlightPhysics
import net.kernelpanicsoft.relativity.sable.SableSpacetimeForces
import net.kernelpanicsoft.relativity.sable.ShipWarp
import net.kernelpanicsoft.relativity.sable.SpaceWeightlessness
import net.kernelpanicsoft.relativity.spacetime.SpacetimeAttachments
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import net.kernelpanicsoft.relativity.spacetime.SpacetimeSync
import net.kernelpanicsoft.relativity.time.LocalClocks
import net.kernelpanicsoft.relativity.time.ReferenceFrame
import net.kernelpanicsoft.relativity.world.DynamicDimensions
import net.kernelpanicsoft.relativity.world.PonderflatGenerator
import net.minecraft.resources.ResourceLocation
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import net.kernelpanicsoft.relativity.spacetime.Wormholes
import net.kernelpanicsoft.relativity.throat.Throats

@Mod(CreateRelativity.MOD_ID)
object CreateRelativity {
	const val MOD_ID = "create_relativity"

	val LOGGER: Logger = LoggerFactory.getLogger(MOD_ID)

	/** Architectury handle Archie keys configs and channels on. */
	val MOD: ArchitecturyMod by lazy { Platform.getMod(MOD_ID) }

	fun id(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(MOD_ID, path)

	init {
		RelativityConfig.init()
		RelativityRegistries.init()
		RelativityFieldTypes.init()
		RelativitySourceKinds.init()
		SpacetimeAttachments.init()
		SpacetimeSync.init()
		KrasnikovSync.init()
		DynamicDimensions.init()
		SpherePortalShape.register()
		NeoForge.EVENT_BUS.addListener(KrasnikovSync::onLevelTick)
		WarpTrainSync.init()
		KrasnikovWarpControl.init()
		NeoForge.EVENT_BUS.addListener(KrasnikovWarpControl::onRightClick)
		NeoForge.EVENT_BUS.addListener(WarpTrainSync::onServerTick)
		NeoForge.EVENT_BUS.addListener(SpacetimeSync::onStartTracking)
		RelativityEntities.register()
		RelativityBlocks.register()
		PonderflatGenerator.register()
		NeoForge.EVENT_BUS.addListener(SpacetimeField::onEntityJoin)
		NeoForge.EVENT_BUS.addListener(SpacetimeField::onEntityLeave)
		RelativityForceGroups.register()
		NeoForge.EVENT_BUS.addListener(SableSpacetimeForces::onPrePhysicsTick)
		NeoForge.EVENT_BUS.addListener(FlightPhysics::onPrePhysicsTick)
		PilotInput.init()
		ShipWarp.init()
		NeoForge.EVENT_BUS.addListener(ShipWarp::onPrePhysicsTick)
		NeoForge.EVENT_BUS.addListener(SpaceWeightlessness::onPrePhysicsTick)
		NeoForge.EVENT_BUS.addListener(SableSpacetimeForces::onLevelTick)
		NeoForge.EVENT_BUS.addListener(EntitySpacetime::onEntityTick)
		NeoForge.EVENT_BUS.addListener(LocalClocks::onLevelLoad)
		NeoForge.EVENT_BUS.addListener(ReferenceFrame::onServerTick)
		NeoForge.EVENT_BUS.addListener(ShaftTorsion::onLevelTick)
		Accretion.init()
		NeoForge.EVENT_BUS.addListener(Accretion::onLevelTick)
		NeoForge.EVENT_BUS.addListener(RelativityCommands::register)
		GalaxyWorld.init()
		SpaceDimensions.init()
		BoundaryPatches.init()
		Wormholes.init()
		net.kernelpanicsoft.relativity.space.SystemBodies.init()
		Throats.init()
		PlayerOrientation.init()
		onClient { RelativityClient.init() }
		// Only under runGametest(Client): the gametest library isn't on the production classpath.
		if (AGameTestPlatform.isGameTest) {
			AGametestEvents += MOD
			RelativityGameTest.init()
		}
		// Only under runDatagen: Archie's datagen library isn't on the production classpath either.
		if (ADataGeneratorPlatform.isDataGen) {
			ADatagenEvents += MOD
			RelativityDatagen.init()
		}
		LOGGER.info("Create: Relativity initialized")
	}
}
