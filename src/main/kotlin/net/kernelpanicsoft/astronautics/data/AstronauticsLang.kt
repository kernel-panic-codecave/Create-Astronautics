package net.kernelpanicsoft.astronautics.data

import net.kernelpanicsoft.astronautics.physics.galaxy.ComponentKinds
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.archie.data.client.ALanguageProvider
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.content.maglev.Maglev

/**
 * The mod's English text, written into its language file by datagen (AstronauticsDatagen): every entry is added here,
 * none by hand in the file. Grouped by what it's for; the Ponder scenes' own text is added from the scenes.
 */
internal object AstronauticsLang {
	fun ALanguageProvider.english() {
		forceGroups()
		config()
		commands()
		deaths()
		gamerules()
		entities()
		advancements()
		generators()
		biomes()
		createWorld()
		blocks()
		itemGroups()
		create()
		misc()
		debug()
		items()
	}

	/** Planets' own biomes (PlanetStyles). */
	private fun ALanguageProvider.biomes() {
		add("biome.create_astronautics.rust_plains", "Rust Plains")
		add("biome.create_astronautics.rust_seabed", "Ancient Seabed")
		add("biome.create_astronautics.rust_salt_flats", "Salt Flats")
		add("biome.create_astronautics.rust_channel", "Dry Channel")
		add("biome.create_astronautics.rust_dunes", "Rust Dunes")
		add("biome.create_astronautics.rust_highlands", "Rust Highlands")
		add("biome.create_astronautics.rust_polar_cap", "Polar Cap")
		add("biome.create_astronautics.hot_plains", "Hot Plains")
		add("biome.create_astronautics.hot_oasis", "Desert Oasis")
		add("biome.create_astronautics.hot_dunes", "Hot Dunes")
		add("biome.create_astronautics.hot_mesa", "Hot Mesa")
		add("biome.create_astronautics.hot_mountains", "Scorched Highlands")
		add("biome.create_astronautics.hot_ice", "Frozen Peak")
		add("biome.create_astronautics.marginal_steppe", "Steppe")
		add("biome.create_astronautics.marginal_tundra", "Tundra")
		add("biome.create_astronautics.marginal_scrub", "Scrubland")
		add("biome.create_astronautics.marginal_highlands", "Barren Highlands")
		add("biome.create_astronautics.marginal_shore", "Shingle Shore")
		add("biome.create_astronautics.marginal_wetland", "Mudflats")
		add("biome.create_astronautics.marginal_sea", "Grey Sea")
		add("biome.create_astronautics.glacial_ice_sheet", "Ice Sheet")
		add("biome.create_astronautics.glacial_shelf", "Ice Shelf")
		add("biome.create_astronautics.glacial_peaks", "Glacial Peaks")
		add("biome.create_astronautics.glacial_spikes", "Ice Spike Fields")
		add("biome.create_astronautics.glacial_river", "Frozen Channel")
		add("biome.create_astronautics.greenhouse_plains", "Basalt Plains")
		add("biome.create_astronautics.greenhouse_tesserae", "Tesserae")
		add("biome.create_astronautics.greenhouse_lowlands", "Lava Flows")
		add("biome.create_astronautics.greenhouse_dunes", "Ochre Dust")
	}

	private fun ALanguageProvider.forceGroups() {
		add("force_group.create_astronautics.spacetime_curvature", "Spacetime Curvature")
		add("force_group.create_astronautics.spacetime_curvature.description", "Geodesic acceleration from nearby gravitational sources")
		add("force_group.create_astronautics.thrust", "Thrust")
		add("force_group.create_astronautics.thrust.description", "Thrusters, RCS jets and gyroscopes, flown from a cockpit")
		add("block.create_astronautics.ion_thruster", "Ion Thruster")
		add("block.create_astronautics.hydrogen_thruster", "Hydrogen Thruster")
		add("block.create_astronautics.atmospheric_thruster", "Atmospheric Thruster")
		add("block.create_astronautics.large_ion_thruster", "Large Ion Thruster")
		add("block.create_astronautics.large_hydrogen_thruster", "Large Hydrogen Thruster")
		add("block.create_astronautics.large_atmospheric_thruster", "Large Atmospheric Thruster")
		add("block.create_astronautics.bounding", "Multiblock Space")
		add("block.create_astronautics.rcs_jet", "RCS Jet")
		add("block.create_astronautics.gyroscope", "Gyroscope")
		add("block.create_astronautics.control_seat", "Control Seat")
		add("block.create_astronautics.cockpit", "Cockpit")
		add("key.categories.create_astronautics.flight", "Ship Flight")
		add("key.create_astronautics.ship_down", "Ship: Down")
		add("key.create_astronautics.ship_roll_left", "Ship: Roll Left")
		add("key.create_astronautics.ship_roll_right", "Ship: Roll Right")
		add("key.create_astronautics.ship_dampeners", "Ship: Toggle Inertial Dampeners")
		add("key.create_astronautics.ship_free_look", "Ship: Free Look (hold)")
		add("message.create_astronautics.dampeners", "Inertial dampeners: %s")
		add("message.create_astronautics.dampeners.on", "on")
		add("message.create_astronautics.dampeners.off", "off")
	}

	private fun ALanguageProvider.config() {
		add("config.create_astronautics.physics", "Physics")
		add("config.create_astronautics.physics.speed_of_light", "Default Speed of Light (blocks/s)")
		add("config.create_astronautics.physics.speed_of_light.comment", "Used in every dimension without an override, when Speeds Follow Physics is off. Real light is 880 000 times faster than sound; here it's far less, so relativity is reachable by warp and very fast ships.")
		add("config.create_astronautics.physics.unit_radius_mass", "Mass of a 1-Block Black Hole")
		add("config.create_astronautics.physics.unit_radius_mass.comment", "Sable mass whose Schwarzschild radius is one block; sets the gravitational constant. Default block mass is 1.0.")
		add("config.create_astronautics.physics.speed_of_light_overrides", "Speed of Light per Dimension")
		add("config.create_astronautics.physics.speed_of_light_overrides.comment", "Dimension id -> c in blocks/s, for dimensions whose c differs from the default (e.g. a planet, whose gravity at Minecraft-scale c would make it nearly a black hole).")
		add("config.create_astronautics.render", "Rendering")
		add("config.create_astronautics.render.lens_mode", "Spacetime Rendering")
		add("config.create_astronautics.render.lens_mode.comment", "How black holes, wormholes, warp bubbles and tubes are drawn: light bent as it really is, seen from where you are. Real: only that. Stylized: with touches that aren't strictly real, such as warp walls' glow. Off: not drawn; turn off if it clashes with a shader pack.")
		add("config.create_astronautics.physics.planck_length", "Planck Length (blocks)")
		add("config.create_astronautics.physics.planck_length.comment", "Sets ħ, and with it Hawking evaporation: a hole evaporates in 5120π·M³/(l_P²·c) seconds (M = r_s/2) and vanishes in a burst when r_s reaches this.")
		add("config.create_astronautics.black_holes", "Black Holes")
		add("config.create_astronautics.black_holes.eat_budget", "Blocks Eaten per Tick")
		add("config.create_astronautics.black_holes.eat_budget.comment", "Most blocks inside a horizon removed per tick, per hole (their mass is swallowed). Growth needs the relativityBlackHoleGrowth gamerule.")
		add("config.create_astronautics.black_holes.rip_budget", "Blocks Ripped per Tick")
		add("config.create_astronautics.black_holes.rip_budget.comment", "Most blocks per tick, per hole, torn loose by tides into falling debris that spirals in. Scales down as the hole nears its Eddington limit.")
		add("config.create_astronautics.black_holes.rip_acceleration", "Ground Hold Strength (blocks/s²)")
		add("config.create_astronautics.black_holes.rip_acceleration.comment", "A block tears loose when the hole's pull plus the world's gravity exceeds this × (1 + hardness). Dirt goes early, stone later, obsidian barely; unbreakable blocks never.")
		add("config.create_astronautics.black_holes.eddington_rate", "Eddington Rate (mass/s per block of r_s)")
		add("config.create_astronautics.black_holes.eddington_rate.comment", "Feeding faster than this makes the disk's radiation push loose matter away.")
		add("config.create_astronautics.black_holes.max_radius", "Maximum Schwarzschild Radius")
		add("config.create_astronautics.black_holes.max_radius.comment", "Holes stop growing here.")
		add("config.create_astronautics.black_holes.hawking", "Hawking Evaporation")
		add("config.create_astronautics.black_holes.hawking.comment", "Small holes evaporate (lifetime grows with mass cubed) and pop at the Planck length.")
		add("config.create_astronautics.black_holes.body_tolerance", "Body Tidal Tolerance (blocks/s²)")
		add("config.create_astronautics.black_holes.body_tolerance.comment", "Tidal stretch across a body (2GM·height/r³) it can take before it starts to spaghettify. Small holes do it well outside their horizon; big ones swallow you whole.")
		add("config.create_astronautics.black_holes.ship_tidal_strength", "Ship Tidal Strength (blocks/s²)")
		add("config.create_astronautics.black_holes.ship_tidal_strength.comment", "Tidal stretch across a Sable ship (2GM·length/r³) it can take before it tears across its middle. The halves are checked again, so ships break up in a cascade as they fall.")
		add("config.create_astronautics.time", "Time")
		add("config.create_astronautics.time.dilate_ticks", "Dilate Local Ticks")
		add("config.create_astronautics.time.dilate_ticks.comment", "Entities, block entities, random ticks and scheduled ticks run at their local proper-time rate: near a hole or aboard a fast ship, machines, crops and mobs slow down by dτ/dt. Players are exempt (their clock only drifts on the HUD).")
		add("config.create_astronautics.time.max_frame_speedup", "Max Singleplayer Speedup")
		add("config.create_astronautics.time.max_frame_speedup.comment", "In singleplayer the world runs relative to your own clock: when you're dilated by dτ/dt the server ticks 1/(dτ/dt) times faster while you stay at normal speed. This caps that speedup (the server has to keep up).")
		add("config.create_astronautics.render.light_delay", "Light Delay")
		add("config.create_astronautics.render.light_delay.comment", "See distant things as they were when their light left them: block and entity updates are held for distance / c. At the default c, 16 384 blocks/s, something 1 000 blocks away is 0.06 s in the past.")
		add("config.create_astronautics.time.shaft_torsion", "Shaft Torsion (su per rpm)")
		add("config.create_astronautics.time.shaft_torsion.comment", "Create networks spanning different clock rates twist: each block adds this × |its dτ/dt − the source's| stress per rpm. Long shafts down a gravity well overstress. 0 turns it off.")
		add("config.create_astronautics.render.disk_scheme", "Accretion Disk Colours")
		add("config.create_astronautics.render.disk_scheme.comment", "Realistic: blackbody light, shifted and beamed by the gas's motion and gravity (bluer and brighter where it comes toward you). Movie: the film look, warm orange to white by heat alone. Custom: the gradient below.")
		add("config.create_astronautics.render.disk_gradient", "Custom Disk Gradient")
		add("config.create_astronautics.render.disk_gradient.comment", "The Custom scheme's colours, from the hot inner edge (left) to the cool outer edge (right): click the bar to add a colour, drag one to move it, right-click to remove it. The gas's motion still shifts along it and beams it.")
		add("config.create_astronautics.physics.speed_of_sound", "Default Speed of Sound (blocks/s)")
		add("config.create_astronautics.physics.speed_of_sound.comment", "Mach 1, when Speeds Follow Physics is off.")
		add("config.create_astronautics.physics.speeds_follow_physics", "Speeds Follow Physics")
		add("config.create_astronautics.physics.speeds_follow_physics.comment", "Sound set by the physics (Sound Blocks per Step x 20 x Sable's configured substeps per tick: as fast as its steps follow smoothly), light Light per Sound times that. Off: the Speed of Sound and Speed of Light values. Per-dimension light overrides apply either way.")
		add("config.create_astronautics.physics.sound_blocks_per_step", "Sound Blocks per Step")
		add("config.create_astronautics.physics.sound_blocks_per_step.comment", "How far sound goes in one Sable physics substep (blocks), with Speeds Follow Physics. 1.6 at Sable's default 2 substeps is 64 blocks/s.")
		add("config.create_astronautics.physics.light_per_sound", "Light per Sound")
		add("config.create_astronautics.physics.light_per_sound.comment", "How many times faster than sound light is, with Speeds Follow Physics: 256 (16 384 blocks/s at the default sound) puts hypersonic flight at a few percent of c, relativity at warp. Real: about 880 000.")
		add("config.create_astronautics.trains", "Trains")
		add("config.create_astronautics.flight", "Flight")
		add("config.create_astronautics.flight.small_thrust", "Small Thruster Thrust")
		add("config.create_astronautics.flight.small_thrust.comment", "Force a small ion thruster gives at full throttle (Sable's units: a block's mass is 1, Overworld gravity about 11); hydrogen thrusters give 3 times it, atmospheric 2 times.")
		add("config.create_astronautics.flight.large_thrust", "Large Thruster Thrust")
		add("config.create_astronautics.flight.large_thrust.comment", "Force a large (3x3x3) ion thruster gives at full throttle (Space Engineers' 10 times a small one); hydrogen 3 times it, atmospheric 2 times.")
		add("config.create_astronautics.flight.rcs_thrust", "RCS Jet Thrust")
		add("config.create_astronautics.flight.rcs_thrust.comment", "Force an RCS jet gives at full throttle: small, for turning and fine moves.")
		add("config.create_astronautics.flight.gyro_torque", "Gyroscope Torque")
		add("config.create_astronautics.flight.gyro_torque.comment", "The most torque a gyroscope turns its ship with (and holds it against off-centre thrust).")
		add("config.create_astronautics.flight.turn_rate", "Turn Rate")
		add("config.create_astronautics.flight.turn_rate.comment", "How fast (radians a second) a ship turns at full stick, if its gyroscopes and jets can manage it.")
		add("config.create_astronautics.flight.dampener_time", "Dampener Time")
		add("config.create_astronautics.flight.dampener_time.comment", "How quickly (seconds) inertial dampeners take out a ship's drift and hold it against gravity.")
		add("config.create_astronautics.galaxy", "Galaxy")
		add("config.create_astronautics.galaxy.preset", "Galaxy Type")
		add("config.create_astronautics.galaxy.preset.comment", "The kind of galaxy new worlds get: milky_way, grand_design, barred_spiral, flocculent, elliptical, lenticular, ring or irregular. Saved with each world when it's made.")
		add("config.create_astronautics.galaxy.stars", "Stars")
		add("config.create_astronautics.galaxy.stars.comment", "How many stars new worlds' galaxies have, at most 200 billion (the Milky Way). Stars are generated only where they're looked at, so a big galaxy costs no more than a small one. Its size scales to keep the stars' spacing.")
		add("config.create_astronautics.galaxy.years_per_tick", "Galactic Years per Tick")
		add("config.create_astronautics.galaxy.years_per_tick.comment", "How fast the galactic clock (stars' motion through the galaxy) runs against the overworld's game time. 1/24000 is a year a day. Orbits inside a star system have their own clock (System Year).")
		add("config.create_astronautics.trains.maglev_top_speed", "Maglev Top Speed")
		add("config.create_astronautics.trains.maglev_top_speed.comment", "How many times Create's train top speed a train on maglev bogeys reaches (no wheels, no rolling friction).")
		add("config.create_astronautics.trains.maglev_turning_speed", "Maglev Turning Speed")
		add("config.create_astronautics.trains.maglev_turning_speed.comment", "How many times Create's turning top speed a train on maglev bogeys takes curves at (the guideway holds it).")
		add("config.create_astronautics.trains.maglev_acceleration", "Maglev Acceleration")
		add("config.create_astronautics.trains.maglev_acceleration.comment", "How many times Create's train acceleration and braking a train on maglev bogeys has (low friction: less of its drive is lost).")
		add("config.create_astronautics.trains.max_warp", "Maximum Warp")
		add("config.create_astronautics.trains.max_warp.comment", "The highest warp factor a warp drive can be set to (the Next Generation scale: warp 1 is light speed, warp 9 about 1516 c, warp 10 infinitely fast). Below 10.")
		add("config.create_astronautics.trains.krasnikov_warp", "Krasnikov Tube Warp")
		add("config.create_astronautics.trains.krasnikov_warp.comment", "How fast light runs along a Krasnikov tube, as a warp factor (the Next Generation scale: warp 1 is light speed, warp 9 about 1516 c, warp 10 infinite); trains in one go at up to 90% of that. Below warp 10 (at most 9.99): an instant tube would let light reach its own past.")
	}

	private fun ALanguageProvider.commands() {
		add("commands.create_astronautics.bh.created", "Black hole at %s %s %s: r_s=%s, spin=%s, mass=%s")
		add("commands.create_astronautics.bh.list", "%s black hole(s) in this dimension:")
		add("commands.create_astronautics.bh.removed", "Removed black hole at %s %s %s")
		add("commands.create_astronautics.bh.cleared", "Removed %s black hole(s)")
		add("commands.create_astronautics.bh.none", "No black holes in this dimension")
		add("commands.create_astronautics.bh.feed", "Feeding the nearest black hole at %s mass/s (Eddington limit %s mass/s; anything above is blown away)")
		add("commands.create_astronautics.tube.added", "Krasnikov tube from %s %s %s to %s %s %s: light along it at warp %s (%s c), radius %s")
		add("commands.create_astronautics.tube.extended", "Extended the last tube to %s %s %s")
		add("commands.create_astronautics.tube.none", "No tube placed by command in this dimension")
		add("commands.create_astronautics.tube.cleared", "Removed %s tube(s)")
		add("commands.create_astronautics.bubble.added", "Warp bubble round %s to %s: warp %s (%s c), moving along %s")
		add("commands.create_astronautics.bubble.cleared", "Removed %s bubble(s)")
		add("commands.create_astronautics.wormhole.added", "Added a wormhole (throat %s blocks)")
		add("commands.create_astronautics.wormhole.entry", "Wormhole: %s <-> %s, throat %s, redshift %s")
		add("commands.create_astronautics.wormhole.count", "%s wormhole(s)")
		add("commands.create_astronautics.wormhole.cleared", "Removed %s wormhole(s)")
		add("commands.create_astronautics.dimension.created", "Created dimension %s")
		add("commands.create_astronautics.dimension.removed", "Removing dimension %s")
		add("commands.create_astronautics.dimension.unknown", "%s isn't a dynamic dimension")
		add("screen.create_astronautics.galaxy_map", "Galaxy Map")
		add("screen.create_astronautics.galaxy_map.none", "The server hasn't sent its galaxy yet")
		add("screen.create_astronautics.galaxy_map.search", "Search")
		add("screen.create_astronautics.galaxy_map.search_hint", "name, designation, home or x y z")
		add("commands.create_astronautics.galaxy.bad_id", "No star %s (a designation like QX4T-7MKD-2AR, a full name ending in one, home, or a raw id x.y.z-n)")
		add("commands.create_astronautics.galaxy.failed", "The galaxy query failed (see the log)")
		add("commands.create_astronautics.galaxy.no_star", "No star %s")
		add("commands.create_astronautics.galaxy.info", "Galaxy: %s, %s stars, radius %s ly (cells of %s ly); galactic time %s years")
		add("commands.create_astronautics.galaxy.info_home", "Home (Sol) at %s ly, %s ly from the centre")
		add("commands.create_astronautics.galaxy.info_core", "Central black hole: %s suns, Schwarzschild radius %s ly")
		add("commands.create_astronautics.galaxy.star", "%s [%s]: %s, class %s, %s solar masses, %s suns, %s K, %s years old; at %s ly; %s planets")
		add("commands.create_astronautics.galaxy.planet", "  %s. %s: class %s (%s), %s; %s AU, %s Earth masses, a %s-year orbit, %s moons %s")
		add("commands.create_astronautics.galaxy.moon", "      %s. %s: class %s (%s), %s Earth masses")
		add("commands.create_astronautics.galaxy.overworld", "(the overworld)")
		add("commands.create_astronautics.galaxy.companion", "  %s: %s, class %s, %s solar masses, %s K; %s AU out")
		add("commands.create_astronautics.galaxy.belt", "  %s: %s to %s AU")
		add("commands.create_astronautics.galaxy.wormhole", "  A natural wormhole to %s [%s], %s ly away")
		add("commands.create_astronautics.galaxy.near", "%s stars within %s ly of %s:")
		add("commands.create_astronautics.galaxy.near_star", "  %s ly: %s [%s], %s, class %s, %s solar masses")
		add("commands.create_astronautics.galaxy.more", "  ...and %s more")
		add("commands.create_astronautics.galaxy.empty", "No star near %s")
		add("commands.create_astronautics.galaxy.cell", "%s is in %s's cell [%s], %s ly from it")
		add("commands.create_astronautics.dimension.count", "%s dynamic dimension(s)")
	}

	private fun ALanguageProvider.deaths() {
		add("death.attack.create_astronautics.singularity", "%1\$s was crushed into a singularity")
		add("death.attack.create_astronautics.singularity.player", "%1\$s was crushed into a singularity while fleeing %2\$s")
		add("death.attack.create_astronautics.singularity_density", "%1\$s became infinitely dense")
		add("death.attack.create_astronautics.singularity_density.player", "%1\$s became infinitely dense trying to get away from %2\$s")
		add("death.attack.create_astronautics.singularity_divide", "%1\$s divided by zero")
		add("death.attack.create_astronautics.singularity_divide.player", "%1\$s divided by zero to escape %2\$s. It didn't help")
		add("death.attack.create_astronautics.singularity_future", "%1\$s ran out of future")
		add("death.attack.create_astronautics.singularity_future.player", "%1\$s ran out of future, and so did their argument with %2\$s")
		add("death.attack.create_astronautics.singularity_rounding", "%1\$s is now a rounding error in a black hole's mass")
		add("death.attack.create_astronautics.singularity_rounding.player", "%1\$s is now a rounding error in a black hole's mass, thanks to %2\$s")
		add("death.attack.create_astronautics.singularity_information", "%1\$s's information is technically preserved. Probably")
		add("death.attack.create_astronautics.singularity_information.player", "%1\$s's information is technically preserved. %2\$s's grudge definitely is")
		add("death.attack.create_astronautics.singularity_bottom", "%1\$s found out what's at the bottom")
		add("death.attack.create_astronautics.singularity_bottom.player", "%1\$s found out what's at the bottom while running from %2\$s")
		add("death.attack.create_astronautics.singularity_entropy", "%1\$s contributed to the black hole's entropy")
		add("death.attack.create_astronautics.singularity_entropy.player", "%1\$s and %2\$s contributed to the black hole's entropy. Mostly %1\$s")
		add("death.attack.create_astronautics.spaghettification", "%1\$s was spaghettified")
		add("death.attack.create_astronautics.spaghettification.player", "%1\$s was spaghettified while fleeing %2\$s")
		add("death.attack.create_astronautics.spaghettification_noodle", "%1\$s became a very long noodle")
		add("death.attack.create_astronautics.spaghettification_noodle.player", "%1\$s became a very long noodle, chased there by %2\$s")
		add("death.attack.create_astronautics.spaghettification_al_dente", "%1\$s was cooked al dente by tidal forces")
		add("death.attack.create_astronautics.spaghettification_al_dente.player", "%1\$s was cooked al dente by tidal forces; %2\$s will be served next")
		add("death.attack.create_astronautics.spaghettification_disagreement", "%1\$s's head and feet disagreed about gravity")
		add("death.attack.create_astronautics.spaghettification_disagreement.player", "%1\$s's head and feet disagreed about gravity, and about running from %2\$s")
		add("death.attack.create_astronautics.spaghettification_stretch", "%1\$s stretched a bit too far")
		add("death.attack.create_astronautics.spaghettification_stretch.player", "%1\$s stretched a bit too far to get away from %2\$s")
		add("death.attack.create_astronautics.spaghettification_extruded", "%1\$s was extruded through spacetime")
		add("death.attack.create_astronautics.spaghettification_extruded.player", "%1\$s was extruded through spacetime by %2\$s's persistence")
	}

	private fun ALanguageProvider.gamerules() {
		add("gamerule.relativityBlackHoleGrowth", "Black holes eat blocks and grow")
	}

	private fun ALanguageProvider.entities() {
		add(AstronauticsEntities.BLACK_HOLE.get(), "Black Hole")
	}

	private fun ALanguageProvider.advancements() {
		add("advancements.create_astronautics.noodle_incident.title", "The Noodle Incident")
		add("advancements.create_astronautics.noodle_incident.description", "Be stretched to death by a black hole's tides")
	}

	private fun ALanguageProvider.generators() {
		add("generator.create_astronautics.ponderflat", "Ponderflat")
	}

	private fun ALanguageProvider.createWorld() {
		add("createWorld.customize.create_astronautics.ponderflat.title", "Customize Ponderflat")
		add("createWorld.customize.create_astronautics.ponderflat.light", "Light squares")
		add("createWorld.customize.create_astronautics.ponderflat.dark", "Dark squares")
		add("createWorld.customize.create_astronautics.ponderflat.preset.ponder", "Ponder")
		add("createWorld.customize.create_astronautics.ponderflat.preset.contrast", "Contrast")
		add("createWorld.customize.create_astronautics.ponderflat.swap", "Swap Squares")
		add("createWorld.customize.create_astronautics.ponderflat.squares", "Squares")
		add("createWorld.customize.create_astronautics.ponderflat.size", "Square Size: %s")
		add("createWorld.create_astronautics.galaxy", "Galaxy Settings...")
		add("createWorld.create_astronautics.galaxy.title", "Galaxy Settings")
		add("createWorld.create_astronautics.galaxy.preset", "Galaxy Type")
		add("createWorld.create_astronautics.galaxy.stars", "Stars: %s")
		add("createWorld.create_astronautics.galaxy.million", "%s million")
		add("createWorld.create_astronautics.galaxy.billion", "%s billion")
		add("createWorld.create_astronautics.galaxy.size", "Radius: about %s light years")
		add("createWorld.create_astronautics.galaxy.preview", "Preview on the Galaxy Map")
		val names = mapOf("milky_way" to "Milky Way", "grand_design" to "Grand Design Spiral", "barred_spiral" to "Barred Spiral",
			"flocculent" to "Flocculent Spiral", "elliptical" to "Elliptical", "lenticular" to "Lenticular", "ring" to "Ring", "irregular" to "Irregular")
		for (preset in GalaxyPresets.ALL) {
			add("galaxy.create_astronautics.preset.${preset.id}", names[preset.id] ?: preset.id)
			add("galaxy.create_astronautics.preset.${preset.id}.description", preset.description)
		}
		add("galaxy.create_astronautics.preset.custom", "Custom")
		add("galaxy.create_astronautics.preset.custom.description", "A galaxy of your own design")
		add("createWorld.create_astronautics.galaxy.customize", "Customize...")
		add("message.create_astronautics.space.no_blocks", "Nothing to build on in space: build on a ship or station")
		add("commands.create_astronautics.space.entered", "Entered space: home's cell")
		add("commands.create_astronautics.space.not_in_space", "You're not in space")
		add("commands.create_astronautics.space.interstellar", "interstellar space")
		add("commands.create_astronautics.space.core", "the central black hole")
		add("commands.create_astronautics.space.where", "In %s's cell, at (%s, %s, %s) ly; %s faces, the nearest %s ly (%s blocks) away")
		add("commands.create_astronautics.space.at_face", "At the nearest face, looking through it")
		add("commands.create_astronautics.space.framed", "In local frame %s, falling where you were")
		add("subtitles.create_astronautics.thruster.hydrogen.start", "Rocket ignites")
		add("subtitles.create_astronautics.thruster.hydrogen.loop", "Rocket roars")
		add("subtitles.create_astronautics.thruster.hydrogen.stop", "Rocket cuts out")
		add("subtitles.create_astronautics.thruster.ion.start", "Ion drive charges")
		add("subtitles.create_astronautics.thruster.ion.loop", "Ion drive hums")
		add("subtitles.create_astronautics.thruster.ion.stop", "Ion drive winds down")
		add("subtitles.create_astronautics.thruster.atmospheric.start", "Turbine spools up")
		add("subtitles.create_astronautics.thruster.atmospheric.loop", "Turbine whines")
		add("subtitles.create_astronautics.thruster.atmospheric.stop", "Turbine spools down")
		add("subtitles.create_astronautics.warp.spool", "Warp drive spools up")
		add("subtitles.create_astronautics.warp.loop", "Warp drive thrums")
		add("subtitles.create_astronautics.warp.engage", "Warp drive passes light speed")
		add("subtitles.create_astronautics.warp.drop", "Ship drops out of warp")
		add("createWorld.create_astronautics.galaxy.design.title", "Galaxy Design")
		add("createWorld.create_astronautics.galaxy.design.kind", "Add")
		add("createWorld.create_astronautics.galaxy.design.add", "Add")
		add("createWorld.create_astronautics.galaxy.design.remove", "Remove")
		add("createWorld.create_astronautics.galaxy.design.up", "Up")
		add("createWorld.create_astronautics.galaxy.design.down", "Down")
		val kinds = mapOf("disk" to "Disk", "barred_disk" to "Barred Disk", "bulge" to "Bulge", "ring" to "Ring", "clumps" to "Clumps")
		for (kind in ComponentKinds.all) add("galaxy.create_astronautics.component.${kind.id}", kinds.getValue(kind.id))
		val params = mapOf(
			"share" to "Share of the stars", "scale_length" to "Scale length", "thickness" to "Thickness", "arms" to "Arms",
			"phase" to "Arms' angle", "inner" to "Arms begin at", "pitch" to "Pitch (degrees)", "arm_width" to "Arm width",
			"contrast" to "Arm contrast", "patchiness" to "Patchiness", "waviness" to "Waviness (degrees)", "knots" to "Star-forming knots",
			"spurs" to "Spurs", "bar_share" to "Bar's share", "bar_length" to "Bar length", "bar_breadth" to "Bar breadth",
			"bar_angle" to "Bar angle", "hollow" to "Swept clear", "scale" to "Scale", "flattening" to "Flattening", "radius" to "Radius",
			"width" to "Width", "count" to "Count", "spread" to "Spread", "size" to "Size",
		)
		for (id in ComponentKinds.all.flatMap { k -> k.params.map { it.id } }.toSet() + "share") add("galaxy.create_astronautics.param.$id", params.getValue(id))
	}

	private fun ALanguageProvider.blocks() {
		add(AstronauticsBlocks.MAGLEV_TRACK.get(), "Maglev Track")
		add(AstronauticsBlocks.MAGLEV_BOGEY.get(), "Maglev Bogey")
		add(AstronauticsBlocks.WARP_CORE.get(), "Warp Core")
		add(AstronauticsBlocks.WARP_COIL.get(), "Warp Coil")
		add(AstronauticsBlocks.DRY_CLAY.get(), "Dry Clay")
		add(AstronauticsBlocks.KRASNIKOV_TRACK.get(), "Krasnikov Track")
	}

	private fun ALanguageProvider.itemGroups() {
		add("itemGroup.create_astronautics", "Create: Astronautics")
	}

	private fun ALanguageProvider.create() {
		add("create.track.create_astronautics.other_type", "Cannot join a different type of track")
	}

	private fun ALanguageProvider.misc() {
		add("create_astronautics.bogey.style.maglev", "Maglev")
		add("create_astronautics.warp_drive.max_warp", "Maximum Warp")
		add("create_astronautics.krasnikov_track.warp", "Network Warp")
		add("create_astronautics.krasnikov_track.warp_set", "Krasnikov network set to warp %s")
		add("create_astronautics.warp_factor", "Warp")
	}

	private fun ALanguageProvider.debug() {
		add("debug.create_astronautics.spacetime_grid.on", "Spacetime grid: shown")
		add("debug.create_astronautics.spacetime_grid.off", "Spacetime grid: hidden")
		add("debug.create_astronautics.orbit_path.on", "Orbit path: shown")
		add("debug.create_astronautics.orbit_path.off", "Orbit path: hidden")
		add("debug.create_astronautics.orbit_path.help", "F3 + O = Show orbit path (in a star system: your path ahead round the body you orbit)")
		add("debug.create_astronautics.spacetime_grid.help", "F3 + Z = Show spacetime grid (space's flow round every source, coloured by clock rate, and each source's outline)")
	}

	private fun ALanguageProvider.items() {
		add(AstronauticsBlocks.BLACK_HOLE_ITEM.get(), "Black Hole")
	}
}
