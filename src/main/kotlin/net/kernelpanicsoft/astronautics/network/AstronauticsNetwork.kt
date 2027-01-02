package net.kernelpanicsoft.astronautics.network

import net.kernelpanicsoft.archie.networking.NetworkChannel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.panel.NavballModule
import net.kernelpanicsoft.astronautics.content.flight.plan.Errands
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.content.flight.trip.Trips
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovSync
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovWarpControl
import net.kernelpanicsoft.astronautics.content.krasnikov.WarpTrainSync
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlocks
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.map.SharedMaps
import net.kernelpanicsoft.astronautics.map.Structures
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.Seated
import net.kernelpanicsoft.astronautics.space.ShipOrbits
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.Weather
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeSync
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.DynamicDimensions

/**
 * The mod's packets (Archie's [NetworkChannel]: serializable data classes, each handling itself on arrival, on the
 * receiving side's main thread): registered in [init], then the channel.
 */
object AstronauticsNetwork : NetworkChannel(CreateAstronautics.id("main")) {
	fun init() {
		clientbound(
			GalaxyWorld.Made::class,
			GalaxyWorld.Died::class,
			GalaxyWorld.Known::class,
			DynamicDimensions.Changed::class,
			LocalFrames.Synced::class,
			LocalFrames.Shifted::class,
			Debris.Told::class,
			FarShips.Places::class,
			FarShips.Blocks::class,
			FarShips.Gone::class,
			ShipOrbits.Told::class,
			Satellites.Told::class,
			Structures.Told::class,
			SharedMaps.Sharing::class,
			SharedMaps.Want::class,
			SharedMaps.Tile::class,
			SatelliteBlocks.Show::class,
			Gps.Told::class,
			Constellations.Told::class,
			TrainLines.Told::class,
			TrainLines.Running::class,
			TrainLines.Calls::class,
			SpaceClock.Told::class,
			TimeWarp.Told::class,
			Weather.Told::class,
			Throats.Records::class,
			PlayerOrientation.Turn::class,
			PlayerOrientation.Other::class,
			Seated.Kept::class,
			Helm.Held::class,
			SpacetimeSync.Payload::class,
			KrasnikovSync.Payload::class,
			WarpTrainSync.Payload::class,
			KrasnikovWarpControl.Show::class,
			GlobeMaps.Map::class,
			LodTiles.Tile::class,
			LodTiles.Surface::class,
		)
		serverbound(PilotInput::class, Helm.LetGo::class, Helm.Set::class, NavballModule.Hold::class, FlightComputers.Edit::class, FlightComputers.Go::class, Errands.Send::class, Trips.Go::class, Trips.Set::class, PlayerOrientation.Frame::class, PlayerOrientation.Motion::class, KrasnikovWarpControl.Ask::class, KrasnikovWarpControl.Set::class, GlobeMaps.Ask::class,
			LodTiles.Ask::class, LodTiles.Sooner::class, LodTiles.Find::class, ShipOrbits.Ask::class, TimeWarp.Ask::class,
			Satellites.Ask::class, Structures.Ask::class, SharedMaps.Have::class, SharedMaps.Give::class, SatelliteBlocks.Set::class,
			Constellations.Ask::class, Constellations.Keep::class, Constellations.Drop::class, TrainLines.Ask::class, TrainLines.Name::class)
		register()
	}
}
