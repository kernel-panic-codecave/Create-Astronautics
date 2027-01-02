package net.kernelpanicsoft.astronautics.config

import dev.ryanhcode.sable.SableServerConfig
import net.kernelpanicsoft.archie.config.CategorySpec
import net.kernelpanicsoft.archie.config.ConfigContainer
import net.kernelpanicsoft.archie.config.ConfigSpec
import net.kernelpanicsoft.archie.gui.util.KColor
import net.kernelpanicsoft.archie.gui.util.KGradient
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.SpacetimeUnits
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.neoforged.fml.ModList
import java.util.concurrent.ConcurrentHashMap

object AstronauticsConfig : ConfigContainer(CreateAstronautics.MOD) {
	/** Per-world physics; synced to clients so rendering agrees with the server. */
	object Server : ConfigSpec.Server(CreateAstronautics.MOD) {
		object Physics : CategorySpec(Component.translatable("config.astronautics.physics"), "physics") {
			val speedOfLight by double(
				title = Component.translatable("config.astronautics.physics.speed_of_light"),
				comment = Component.translatable("config.astronautics.physics.speed_of_light.comment"),
				default = SpacetimeUnits.DEFAULT_C,
			)
			val speedOfSound by double(
				title = Component.translatable("config.astronautics.physics.speed_of_sound"),
				comment = Component.translatable("config.astronautics.physics.speed_of_sound.comment"),
				default = 64.0,
			)
			val speedsFollowPhysics by boolean(
				title = Component.translatable("config.astronautics.physics.speeds_follow_physics"),
				comment = Component.translatable("config.astronautics.physics.speeds_follow_physics.comment"),
				default = true,
			)
			val soundBlocksPerStep by double(
				title = Component.translatable("config.astronautics.physics.sound_blocks_per_step"),
				comment = Component.translatable("config.astronautics.physics.sound_blocks_per_step.comment"),
				default = 1.6,
			)
			val lightPerSound by double(
				title = Component.translatable("config.astronautics.physics.light_per_sound"),
				comment = Component.translatable("config.astronautics.physics.light_per_sound.comment"),
				default = 256.0,
			)
			val speedOfLightOverrides by doubleMap(
				title = Component.translatable("config.astronautics.physics.speed_of_light_overrides"),
				comment = Component.translatable("config.astronautics.physics.speed_of_light_overrides.comment"),
				default = emptyMap(),
			)
			val unitRadiusMass by double(
				title = Component.translatable("config.astronautics.physics.unit_radius_mass"),
				comment = Component.translatable("config.astronautics.physics.unit_radius_mass.comment"),
				default = SpacetimeUnits.DEFAULT_UNIT_RADIUS_MASS,
			)
			val planckLength by double(
				title = Component.translatable("config.astronautics.physics.planck_length"),
				comment = Component.translatable("config.astronautics.physics.planck_length.comment"),
				default = 1.0e-10,
			)
		}

		object FarTerrain : CategorySpec(Component.translatable("config.astronautics.far_terrain"), "far_terrain") {
			val tileThreads by intSlider(
				title = Component.translatable("config.astronautics.far_terrain.tile_threads"),
				comment = Component.translatable("config.astronautics.far_terrain.tile_threads.comment"),
				min = 1, max = Runtime.getRuntime().availableProcessors(), default = maxOf(1, Runtime.getRuntime().availableProcessors() / 4),
			)
		}

		object BlackHoles : CategorySpec(Component.translatable("config.astronautics.black_holes"), "black_holes") {
			val eatBudget by intSlider(
				title = Component.translatable("config.astronautics.black_holes.eat_budget"),
				comment = Component.translatable("config.astronautics.black_holes.eat_budget.comment"),
				min = 0, max = 4096, default = 64,
			)
			val ripBudget by intSlider(
				title = Component.translatable("config.astronautics.black_holes.rip_budget"),
				comment = Component.translatable("config.astronautics.black_holes.rip_budget.comment"),
				min = 0, max = 256, default = 4,
			)
			val ripAcceleration by double(
				title = Component.translatable("config.astronautics.black_holes.rip_acceleration"),
				comment = Component.translatable("config.astronautics.black_holes.rip_acceleration.comment"),
				default = 32.0,
			)
			val eddingtonRatePerBlock by double(
				title = Component.translatable("config.astronautics.black_holes.eddington_rate"),
				comment = Component.translatable("config.astronautics.black_holes.eddington_rate.comment"),
				default = 100.0,
			)
			val maxSchwarzschildRadius by double(
				title = Component.translatable("config.astronautics.black_holes.max_radius"),
				comment = Component.translatable("config.astronautics.black_holes.max_radius.comment"),
				default = 32.0,
			)
			val bodyTolerance by double(
				title = Component.translatable("config.astronautics.black_holes.body_tolerance"),
				comment = Component.translatable("config.astronautics.black_holes.body_tolerance.comment"),
				default = 20.0,
			)
			val shipTidalStrength by double(
				title = Component.translatable("config.astronautics.black_holes.ship_tidal_strength"),
				comment = Component.translatable("config.astronautics.black_holes.ship_tidal_strength.comment"),
				default = 200.0,
			)
			val hawking by boolean(
				title = Component.translatable("config.astronautics.black_holes.hawking"),
				comment = Component.translatable("config.astronautics.black_holes.hawking.comment"),
				default = true,
			)
		}

		object Giants : CategorySpec(Component.translatable("config.astronautics.giants"), "giants") {
			val crushPressure by double(
				title = Component.translatable("config.astronautics.giants.crush_pressure"),
				comment = Component.translatable("config.astronautics.giants.crush_pressure.comment"),
				default = 100.0,
			)
		}

		object End : CategorySpec(Component.translatable("config.astronautics.end"), "end") {
			val portals by enumSelector(
				title = Component.translatable("config.astronautics.end.portals"),
				comment = Component.translatable("config.astronautics.end.portals.comment"),
				kclass = EndPortalMode::class,
				default = EndPortalMode.STAR_SYSTEM,
			)
		}

		object Time : CategorySpec(Component.translatable("config.astronautics.time"), "time") {
			val dilateTicks by boolean(
				title = Component.translatable("config.astronautics.time.dilate_ticks"),
				comment = Component.translatable("config.astronautics.time.dilate_ticks.comment"),
				default = true,
			)
			val shaftTorsion by double(
				title = Component.translatable("config.astronautics.time.shaft_torsion"),
				comment = Component.translatable("config.astronautics.time.shaft_torsion.comment"),
				default = 4.0,
			)
			val maxFrameSpeedup by double(
				title = Component.translatable("config.astronautics.time.max_frame_speedup"),
				comment = Component.translatable("config.astronautics.time.max_frame_speedup.comment"),
				default = 8.0,
			)
		}

		object Trains : CategorySpec(Component.translatable("config.astronautics.trains"), "trains") {
			val maglevTopSpeed by double(
				title = Component.translatable("config.astronautics.trains.maglev_top_speed"),
				comment = Component.translatable("config.astronautics.trains.maglev_top_speed.comment"),
				default = 3.0,
			)
			val maglevTurningSpeed by double(
				title = Component.translatable("config.astronautics.trains.maglev_turning_speed"),
				comment = Component.translatable("config.astronautics.trains.maglev_turning_speed.comment"),
				default = 2.0,
			)
			val krasnikovWarp by double(
				title = Component.translatable("config.astronautics.trains.krasnikov_warp"),
				comment = Component.translatable("config.astronautics.trains.krasnikov_warp.comment"),
				default = 2.5,
			)
			val maxWarp by double(
				title = Component.translatable("config.astronautics.trains.max_warp"),
				comment = Component.translatable("config.astronautics.trains.max_warp.comment"),
				default = 9.0,
			)
			val maglevAcceleration by double(
				title = Component.translatable("config.astronautics.trains.maglev_acceleration"),
				comment = Component.translatable("config.astronautics.trains.maglev_acceleration.comment"),
				default = 2.0,
			)
		}

		/** Ships' flight parts: thrust, torque and the controls' feel. */
		object Flight : CategorySpec(Component.translatable("config.astronautics.flight"), "flight") {
			val smallThrust by double(
				title = Component.translatable("config.astronautics.flight.small_thrust"),
				comment = Component.translatable("config.astronautics.flight.small_thrust.comment"),
				default = 150.0,
			)
			val largeThrust by double(
				title = Component.translatable("config.astronautics.flight.large_thrust"),
				comment = Component.translatable("config.astronautics.flight.large_thrust.comment"),
				default = 1500.0,
			)
			val rcsThrust by double(
				title = Component.translatable("config.astronautics.flight.rcs_thrust"),
				comment = Component.translatable("config.astronautics.flight.rcs_thrust.comment"),
				default = 25.0,
			)
			val gyroTorque by double(
				title = Component.translatable("config.astronautics.flight.gyro_torque"),
				comment = Component.translatable("config.astronautics.flight.gyro_torque.comment"),
				default = 3000.0,
			)
			val antigravityLift by double(
				title = Component.translatable("config.astronautics.flight.antigravity_lift"),
				comment = Component.translatable("config.astronautics.flight.antigravity_lift.comment"),
				default = 12000.0,
			)
			val compactLift by double(
				title = Component.translatable("config.astronautics.flight.compact_lift"),
				comment = Component.translatable("config.astronautics.flight.compact_lift.comment"),
				default = 1200.0,
			)
			val gravityStress by double(
				title = Component.translatable("config.astronautics.flight.gravity_stress"),
				comment = Component.translatable("config.astronautics.flight.gravity_stress.comment"),
				default = 16.0,
			)
			val turnRate by double(
				title = Component.translatable("config.astronautics.flight.turn_rate"),
				comment = Component.translatable("config.astronautics.flight.turn_rate.comment"),
				default = 2.5,
			)
			val dampenerTime by double(
				title = Component.translatable("config.astronautics.flight.dampener_time"),
				comment = Component.translatable("config.astronautics.flight.dampener_time.comment"),
				default = 0.6,
			)
			val impulseFuel by double(
				title = Component.translatable("config.astronautics.flight.impulse_fuel"),
				comment = Component.translatable("config.astronautics.flight.impulse_fuel.comment"),
				default = 1.0,
			)
			val interstellarWarp by double(
				title = Component.translatable("config.astronautics.flight.interstellar_warp"),
				comment = Component.translatable("config.astronautics.flight.interstellar_warp.comment"),
				default = 250.0,
			)
			val warpFuel by double(
				title = Component.translatable("config.astronautics.flight.warp_fuel"),
				comment = Component.translatable("config.astronautics.flight.warp_fuel.comment"),
				default = 1.0,
			)
			val timeWarp by double(
				title = Component.translatable("config.astronautics.flight.time_warp"),
				comment = Component.translatable("config.astronautics.flight.time_warp.comment"),
				default = 1000.0,
			)
		}

		/** The galaxy a new world gets (saved with it once made: changing these later leaves existing worlds' alone). */
		object Galaxy : CategorySpec(Component.translatable("config.astronautics.galaxy"), "galaxy") {
			val preset by string(
				title = Component.translatable("config.astronautics.galaxy.preset"),
				comment = Component.translatable("config.astronautics.galaxy.preset.comment"),
				default = "milky_way",
			)
			val stars by double(
				title = Component.translatable("config.astronautics.galaxy.stars"),
				comment = Component.translatable("config.astronautics.galaxy.stars.comment"),
				default = 1.0e6,
			)
			val yearsPerTick by double(
				title = Component.translatable("config.astronautics.galaxy.years_per_tick"),
				comment = Component.translatable("config.astronautics.galaxy.years_per_tick.comment"),
				default = 1.0 / 24000.0,
			)
			val supernovaHours by double(
				title = Component.translatable("config.astronautics.galaxy.supernova_hours"),
				comment = Component.translatable("config.astronautics.galaxy.supernova_hours.comment"),
				default = 40.0,
			)
		}
	}

	/** Per-player client settings. */
	object Client : ConfigSpec.Client(CreateAstronautics.MOD) {
		object Render : CategorySpec(Component.translatable("config.astronautics.render"), "render") {
			var lensMode by enumSelector(
				title = Component.translatable("config.astronautics.render.lens_mode"),
				comment = Component.translatable("config.astronautics.render.lens_mode.comment"),
				kclass = LensMode::class,
				default = LensMode.STYLIZED,
			)
			val lightDelay by boolean(
				title = Component.translatable("config.astronautics.render.light_delay"),
				comment = Component.translatable("config.astronautics.render.light_delay.comment"),
				default = true,
			)
			var diskScheme by enumSelector(
				title = Component.translatable("config.astronautics.render.disk_scheme"),
				comment = Component.translatable("config.astronautics.render.disk_scheme.comment"),
				kclass = DiskScheme::class,
				default = DiskScheme.REALISTIC,
			)
			var farTerrain by boolean(
				title = Component.translatable("config.astronautics.render.far_terrain"),
				comment = Component.translatable("config.astronautics.render.far_terrain.comment"),
				default = true,
			)
			var cloudStyle by enumSelector(
				title = Component.translatable("config.astronautics.render.cloud_style"),
				comment = Component.translatable("config.astronautics.render.cloud_style.comment"),
				kclass = CloudStyle::class,
				default = CloudStyle.VANILLA,
			)
			val lodThreads by intSlider(
				title = Component.translatable("config.astronautics.render.lod_threads"),
				comment = Component.translatable("config.astronautics.render.lod_threads.comment"),
				min = 1, max = Runtime.getRuntime().availableProcessors(), default = minOf(3, maxOf(1, Runtime.getRuntime().availableProcessors() / 4)),
			)
			val diskGradient by gradient(
				title = Component.translatable("config.astronautics.render.disk_gradient"),
				comment = Component.translatable("config.astronautics.render.disk_gradient.comment"),
				default = KGradient.even(KColor.ofRgb(0xFFFFFF), KColor.ofRgb(0x9FD8FF), KColor.ofRgb(0x7B4DFF), KColor.ofRgb(0x2A0A5E)),
			)
		}

		/** The ground's map and the minimap (client/map). */
		object Map : CategorySpec(Component.translatable("config.astronautics.map"), "map") {
			var minimap by boolean(
				title = Component.translatable("config.astronautics.map.minimap"),
				comment = Component.translatable("config.astronautics.map.minimap.comment"),
				default = OTHER_MAPS.none { ModList.get().isLoaded(it) },
			)
			var minimapShape by enumSelector(
				title = Component.translatable("config.astronautics.map.minimap_shape"),
				comment = Component.translatable("config.astronautics.map.minimap_shape.comment"),
				kclass = MinimapShape::class,
				default = MinimapShape.SQUARE,
			)
			var minimapTurns by boolean(
				title = Component.translatable("config.astronautics.map.minimap_turns"),
				comment = Component.translatable("config.astronautics.map.minimap_turns.comment"),
				default = false,
			)
			var minimapCorner by enumSelector(
				title = Component.translatable("config.astronautics.map.minimap_corner"),
				comment = Component.translatable("config.astronautics.map.minimap_corner.comment"),
				kclass = MinimapCorner::class,
				default = MinimapCorner.TOP_RIGHT,
			)
			var minimapSize by intSlider(
				title = Component.translatable("config.astronautics.map.minimap_size"),
				comment = Component.translatable("config.astronautics.map.minimap_size.comment"),
				min = MINIMAP_LEAST, max = MINIMAP_MOST, default = 112,
			)
			var scale by enumSelector(
				title = Component.translatable("config.astronautics.map.scale"),
				comment = Component.translatable("config.astronautics.map.scale.comment"),
				kclass = MapScale::class,
				default = MapScale.AUTO,
			)
			var minimapText by boolean(
				title = Component.translatable("config.astronautics.map.minimap_text"),
				comment = Component.translatable("config.astronautics.map.minimap_text.comment"),
				default = true,
			)
			var relief by boolean(
				title = Component.translatable("config.astronautics.map.relief"),
				comment = Component.translatable("config.astronautics.map.relief.comment"),
				default = true,
			)
			var closeUp by boolean(
				title = Component.translatable("config.astronautics.map.close_up"),
				comment = Component.translatable("config.astronautics.map.close_up.comment"),
				default = true,
			)
			var players by boolean(
				title = Component.translatable("config.astronautics.map.players"),
				comment = Component.translatable("config.astronautics.map.players.comment"),
				default = true,
			)
			var waypoints by boolean(
				title = Component.translatable("config.astronautics.map.waypoints"),
				comment = Component.translatable("config.astronautics.map.waypoints.comment"),
				default = true,
			)
			var structures by boolean(
				title = Component.translatable("config.astronautics.map.structures"),
				comment = Component.translatable("config.astronautics.map.structures.comment"),
				default = true,
			)
			var trains by boolean(
				title = Component.translatable("config.astronautics.map.trains"),
				comment = Component.translatable("config.astronautics.map.trains.comment"),
				default = true,
			)
			var grid by boolean(
				title = Component.translatable("config.astronautics.map.grid"),
				comment = Component.translatable("config.astronautics.map.grid.comment"),
				default = false,
			)
			var degrees by boolean(
				title = Component.translatable("config.astronautics.map.degrees"),
				comment = Component.translatable("config.astronautics.map.degrees.comment"),
				default = true,
			)
		}
	}

	/** The minimap's shapes, where it can be, and how small and big (pixels at 1080p; by its [MapScale]). */
	enum class MinimapShape { SQUARE, ROUND }
	enum class MinimapCorner { TOP_RIGHT, TOP_LEFT, BOTTOM_RIGHT, BOTTOM_LEFT }

	/**
	 * How many of the screen's pixels one of the minimap's and the map's marks' is: [AUTO] by the window's size, whatever the interface's
	 * scale (as Xaero's Minimap and JourneyMap have theirs), [INTERFACE] the interface's scale, or so many.
	 */
	enum class MapScale(val pixels: Int) { AUTO(0), INTERFACE(0), X1(1), X2(2), X3(3), X4(4), X5(5), X6(6), X7(7), X8(8) }
	const val MINIMAP_LEAST = 72
	const val MINIMAP_MOST = 200

	/** Mods with minimaps of their own: with one of them, ours is off till it's turned on. */
	private val OTHER_MAPS = listOf("xaerominimap", "xaerominimapfair", "journeymap")

	/** Where strongholds' End portals lead (EndPortals): onto a world of some star's, nowhere (they never open), or to the End as the game has it. */
	enum class EndPortalMode { STAR_SYSTEM, OFF, END }

	/** How a planet's clouds look, the same clouds in each: [VANILLA] the game's flat blocks; [STYLIZED] its blocks, taller, round at their edges and
	 * softly lit; [REALISTIC] no blocks, but smooth and soft, domed over. */
	enum class CloudStyle { VANILLA, STYLIZED, REALISTIC }

	/**
	 * How the accretion disk is coloured: [REALISTIC] its blackbody light, Doppler and gravitationally shifted and
	 * beamed; [MOVIE] the film look (Interstellar's): warm orange to white by heat alone, the shift and beaming left
	 * out but a little brightening on the approaching side; [CUSTOM] the gradient set in the config, hot inner edge to
	 * cool outer, with the realistic shifts.
	 */
	enum class DiskScheme { REALISTIC, MOVIE, CUSTOM }

	/**
	 * How spacetime's sources are drawn: [OFF] not at all; [STYLIZED] by their looks (client/lens/look: each kind's, in
	 * closed form, one cheap pass over the frame); [REAL] by light followed through the field (the lens wavefront: for
	 * strong GPUs; until it draws, as [STYLIZED]).
	 */
	/**
	 * How spacetime's sources are drawn (the lens, Lens): not at all, light as it really is ([REAL]), or that
	 * with touches that aren't strictly real ([STYLIZED]: warp walls' glow).
	 */
	enum class LensMode { OFF, REAL, STYLIZED }

	/** Speed of light in [dimension]: its override if one is set ([testSpeedOfLight] first), otherwise the default. */
	fun speedOfLight(dimension: ResourceKey<Level>): Double =
		testSpeedOfLight[dimension.location().toString()] ?: Server.Physics.speedOfLightOverrides[dimension.location().toString()] ?: defaultSpeedOfLight()

	/**
	 * Speeds of light set by the game tests (by dimension id), over the config: their rigs (holes, masses, mouths a few
	 * blocks from what they pull) are sized for a light speed of 64, at which the field's workings show within a test's
	 * reach. Empty outside the tests.
	 */
	val testSpeedOfLight: MutableMap<String, Double> = ConcurrentHashMap()

	/**
	 * The speed of light where no override sets it: with Speeds Follow Physics, [Server.Physics.lightPerSound] times the
	 * speed of sound ([defaultSpeedOfSound]: 16 384 blocks/s at the defaults); else [Server.Physics.speedOfLight].
	 */
	fun defaultSpeedOfLight(): Double {
		if (!Server.Physics.speedsFollowPhysics) return Server.Physics.speedOfLight
		return Server.Physics.lightPerSound * defaultSpeedOfSound()
	}

	/** The speed of sound in [dimension] (blocks/s; its air's, once dimensions have airs of their own). */
	fun speedOfSound(dimension: ResourceKey<Level>): Double = defaultSpeedOfSound()

	/**
	 * The speed of sound where nothing else sets it: with Speeds Follow Physics, as fast as the physics follows smoothly,
	 * [Server.Physics.soundBlocksPerStep] blocks per Sable physics substep at its configured substeps (20 x them a second:
	 * 64 at its default 2 and 1.6), so Mach 1 is always well within the step; else [Server.Physics.speedOfSound]. (Its
	 * configured substeps: a nominal step, not however many a tick may take to follow something fast.)
	 */
	fun defaultSpeedOfSound(): Double {
		if (!Server.Physics.speedsFollowPhysics) return Server.Physics.speedOfSound
		val substeps = try {
			SableServerConfig.SUB_LEVEL_SUBSTEPS_PER_TICK.asInt
		} catch (_: Exception) {
			2 // (its config not loaded yet)
		}
		return Server.Physics.soundBlocksPerStep * 20.0 * substeps.coerceAtLeast(1)
	}

	/** Ṁ_Edd for a hole of Schwarzschild radius [rs] (blocks): the feeding rate (mass/s) where radiation balances gravity. */
	fun eddingtonRate(rs: Double): Double = Server.BlackHoles.eddingtonRatePerBlock * rs

	/** Units for [dimension] from the current server config. */
	fun units(dimension: ResourceKey<Level>): SpacetimeUnits =
		SpacetimeUnits.withUnitRadiusMass(speedOfLight(dimension), Server.Physics.unitRadiusMass)
}
