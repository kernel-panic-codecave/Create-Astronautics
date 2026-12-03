package net.kernelpanicsoft.relativity.data

import net.kernelpanicsoft.relativity.physics.galaxy.ComponentKinds
import net.kernelpanicsoft.relativity.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.archie.data.client.ALanguageProvider
import net.kernelpanicsoft.relativity.content.RelativityBlocks
import net.kernelpanicsoft.relativity.entity.RelativityEntities
import net.kernelpanicsoft.relativity.content.maglev.Maglev

/**
 * The mod's English text, written into its language file by datagen (RelativityDatagen): every entry is added here,
 * none by hand in the file. Grouped by what it's for; the Ponder scenes' own text is added from the scenes.
 */
internal object RelativityLang {
	fun ALanguageProvider.english() {
		forceGroups()
		config()
		commands()
		deaths()
		gamerules()
		entities()
		advancements()
		generators()
		createWorld()
		blocks()
		itemGroups()
		create()
		misc()
		debug()
		items()
	}

	private fun ALanguageProvider.forceGroups() {
		add("force_group.create_relativity.spacetime_curvature", "Spacetime Curvature")
		add("force_group.create_relativity.spacetime_curvature.description", "Geodesic acceleration from nearby gravitational sources")
		add("force_group.create_relativity.thrust", "Thrust")
		add("force_group.create_relativity.thrust.description", "Thrusters, RCS jets and gyroscopes, flown from a cockpit")
		add("block.create_relativity.ion_thruster", "Ion Thruster")
		add("block.create_relativity.hydrogen_thruster", "Hydrogen Thruster")
		add("block.create_relativity.atmospheric_thruster", "Atmospheric Thruster")
		add("block.create_relativity.large_ion_thruster", "Large Ion Thruster")
		add("block.create_relativity.large_hydrogen_thruster", "Large Hydrogen Thruster")
		add("block.create_relativity.large_atmospheric_thruster", "Large Atmospheric Thruster")
		add("block.create_relativity.bounding", "Multiblock Space")
		add("block.create_relativity.rcs_jet", "RCS Jet")
		add("block.create_relativity.gyroscope", "Gyroscope")
		add("block.create_relativity.control_seat", "Control Seat")
		add("block.create_relativity.cockpit", "Cockpit")
		add("key.categories.create_relativity.flight", "Ship Flight")
		add("key.create_relativity.ship_down", "Ship: Down")
		add("key.create_relativity.ship_roll_left", "Ship: Roll Left")
		add("key.create_relativity.ship_roll_right", "Ship: Roll Right")
		add("key.create_relativity.ship_dampeners", "Ship: Toggle Inertial Dampeners")
		add("key.create_relativity.ship_free_look", "Ship: Free Look (hold)")
		add("message.create_relativity.dampeners", "Inertial dampeners: %s")
		add("message.create_relativity.dampeners.on", "on")
		add("message.create_relativity.dampeners.off", "off")
	}

	private fun ALanguageProvider.config() {
		add("config.create_relativity.physics", "Physics")
		add("config.create_relativity.physics.speed_of_light", "Default Speed of Light (blocks/s)")
		add("config.create_relativity.physics.speed_of_light.comment", "Used in every dimension without an override, when Light Follows Physics is off. Low values make special relativity reachable; real c would make every effect invisible.")
		add("config.create_relativity.physics.unit_radius_mass", "Mass of a 1-Block Black Hole")
		add("config.create_relativity.physics.unit_radius_mass.comment", "Sable mass whose Schwarzschild radius is one block; sets the gravitational constant. Default block mass is 1.0.")
		add("config.create_relativity.physics.speed_of_light_overrides", "Speed of Light per Dimension")
		add("config.create_relativity.physics.speed_of_light_overrides.comment", "Dimension id -> c in blocks/s, for dimensions whose c differs from the default (e.g. a planet, whose gravity at Minecraft-scale c would make it nearly a black hole).")
		add("config.create_relativity.render", "Rendering")
		add("config.create_relativity.render.lens_mode", "Spacetime Rendering")
		add("config.create_relativity.render.lens_mode.comment", "How black holes, wormholes, warp bubbles and tubes are drawn: light bent as it really is, seen from where you are. Real: only that. Stylized: with touches that aren't strictly real, such as warp walls' glow. Off: not drawn; turn off if it clashes with a shader pack.")
		add("config.create_relativity.physics.planck_length", "Planck Length (blocks)")
		add("config.create_relativity.physics.planck_length.comment", "Sets ħ, and with it Hawking evaporation: a hole evaporates in 5120π·M³/(l_P²·c) seconds (M = r_s/2) and vanishes in a burst when r_s reaches this.")
		add("config.create_relativity.black_holes", "Black Holes")
		add("config.create_relativity.black_holes.eat_budget", "Blocks Eaten per Tick")
		add("config.create_relativity.black_holes.eat_budget.comment", "Most blocks inside a horizon removed per tick, per hole (their mass is swallowed). Growth needs the relativityBlackHoleGrowth gamerule.")
		add("config.create_relativity.black_holes.rip_budget", "Blocks Ripped per Tick")
		add("config.create_relativity.black_holes.rip_budget.comment", "Most blocks per tick, per hole, torn loose by tides into falling debris that spirals in. Scales down as the hole nears its Eddington limit.")
		add("config.create_relativity.black_holes.rip_acceleration", "Ground Hold Strength (blocks/s²)")
		add("config.create_relativity.black_holes.rip_acceleration.comment", "A block tears loose when the hole's pull plus the world's gravity exceeds this × (1 + hardness). Dirt goes early, stone later, obsidian barely; unbreakable blocks never.")
		add("config.create_relativity.black_holes.eddington_rate", "Eddington Rate (mass/s per block of r_s)")
		add("config.create_relativity.black_holes.eddington_rate.comment", "Feeding faster than this makes the disk's radiation push loose matter away.")
		add("config.create_relativity.black_holes.max_radius", "Maximum Schwarzschild Radius")
		add("config.create_relativity.black_holes.max_radius.comment", "Holes stop growing here.")
		add("config.create_relativity.black_holes.hawking", "Hawking Evaporation")
		add("config.create_relativity.black_holes.hawking.comment", "Small holes evaporate (lifetime grows with mass cubed) and pop at the Planck length.")
		add("config.create_relativity.black_holes.body_tolerance", "Body Tidal Tolerance (blocks/s²)")
		add("config.create_relativity.black_holes.body_tolerance.comment", "Tidal stretch across a body (2GM·height/r³) it can take before it starts to spaghettify. Small holes do it well outside their horizon; big ones swallow you whole.")
		add("config.create_relativity.black_holes.ship_tidal_strength", "Ship Tidal Strength (blocks/s²)")
		add("config.create_relativity.black_holes.ship_tidal_strength.comment", "Tidal stretch across a Sable ship (2GM·length/r³) it can take before it tears across its middle. The halves are checked again, so ships break up in a cascade as they fall.")
		add("config.create_relativity.time", "Time")
		add("config.create_relativity.time.dilate_ticks", "Dilate Local Ticks")
		add("config.create_relativity.time.dilate_ticks.comment", "Entities, block entities, random ticks and scheduled ticks run at their local proper-time rate: near a hole or aboard a fast ship, machines, crops and mobs slow down by dτ/dt. Players are exempt (their clock only drifts on the HUD).")
		add("config.create_relativity.time.max_frame_speedup", "Max Singleplayer Speedup")
		add("config.create_relativity.time.max_frame_speedup.comment", "In singleplayer the world runs relative to your own clock: when you're dilated by dτ/dt the server ticks 1/(dτ/dt) times faster while you stay at normal speed. This caps that speedup (the server has to keep up).")
		add("config.create_relativity.render.light_delay", "Light Delay")
		add("config.create_relativity.render.light_delay.comment", "See distant things as they were when their light left them: block and entity updates are held for distance / c. At c = 64 b/s, something 64 blocks away is a second in the past.")
		add("config.create_relativity.time.shaft_torsion", "Shaft Torsion (su per rpm)")
		add("config.create_relativity.time.shaft_torsion.comment", "Create networks spanning different clock rates twist: each block adds this × |its dτ/dt − the source's| stress per rpm. Long shafts down a gravity well overstress. 0 turns it off.")
		add("config.create_relativity.render.disk_scheme", "Accretion Disk Colours")
		add("config.create_relativity.render.disk_scheme.comment", "Realistic: blackbody light, shifted and beamed by the gas's motion and gravity (bluer and brighter where it comes toward you). Movie: the film look, warm orange to white by heat alone. Custom: the gradient below.")
		add("config.create_relativity.render.disk_gradient", "Custom Disk Gradient")
		add("config.create_relativity.render.disk_gradient.comment", "The Custom scheme's colours, from the hot inner edge (left) to the cool outer edge (right): click the bar to add a colour, drag one to move it, right-click to remove it. The gas's motion still shifts along it and beams it.")
		add("config.create_relativity.physics.light_follows_physics", "Light Follows Physics")
		add("config.create_relativity.physics.light_follows_physics.comment", "The speed of light set by the physics: as fast as Sable's physics steps can follow smoothly (Light Blocks per Step x 20 x its substeps per tick). Off: the Speed of Light value. Per-dimension overrides apply either way.")
		add("config.create_relativity.physics.light_blocks_per_step", "Light Blocks per Step")
		add("config.create_relativity.physics.light_blocks_per_step.comment", "How far light goes in one Sable physics substep (blocks), with Light Follows Physics. Higher is faster light but jumpier motion near it. 1.6 at Sable's default 2 substeps is 64 blocks/s.")
		add("config.create_relativity.trains", "Trains")
		add("config.create_relativity.flight", "Flight")
		add("config.create_relativity.flight.small_thrust", "Small Thruster Thrust")
		add("config.create_relativity.flight.small_thrust.comment", "Force a small ion thruster gives at full throttle (Sable's units: a block's mass is 1, Overworld gravity about 11); hydrogen thrusters give 3 times it, atmospheric 2 times.")
		add("config.create_relativity.flight.large_thrust", "Large Thruster Thrust")
		add("config.create_relativity.flight.large_thrust.comment", "Force a large (3x3x3) ion thruster gives at full throttle (Space Engineers' 10 times a small one); hydrogen 3 times it, atmospheric 2 times.")
		add("config.create_relativity.flight.rcs_thrust", "RCS Jet Thrust")
		add("config.create_relativity.flight.rcs_thrust.comment", "Force an RCS jet gives at full throttle: small, for turning and fine moves.")
		add("config.create_relativity.flight.gyro_torque", "Gyroscope Torque")
		add("config.create_relativity.flight.gyro_torque.comment", "The most torque a gyroscope turns its ship with (and holds it against off-centre thrust).")
		add("config.create_relativity.flight.turn_rate", "Turn Rate")
		add("config.create_relativity.flight.turn_rate.comment", "How fast (radians a second) a ship turns at full stick, if its gyroscopes and jets can manage it.")
		add("config.create_relativity.flight.dampener_time", "Dampener Time")
		add("config.create_relativity.flight.dampener_time.comment", "How quickly (seconds) inertial dampeners take out a ship's drift and hold it against gravity.")
		add("config.create_relativity.galaxy", "Galaxy")
		add("config.create_relativity.galaxy.preset", "Galaxy Type")
		add("config.create_relativity.galaxy.preset.comment", "The kind of galaxy new worlds get: milky_way, grand_design, barred_spiral, flocculent, elliptical, lenticular, ring or irregular. Saved with each world when it's made.")
		add("config.create_relativity.galaxy.stars", "Stars")
		add("config.create_relativity.galaxy.stars.comment", "How many stars new worlds' galaxies have, at most 200 billion (the Milky Way). Stars are generated only where they're looked at, so a big galaxy costs no more than a small one. Its size scales to keep the stars' spacing.")
		add("config.create_relativity.galaxy.years_per_tick", "Galactic Years per Tick")
		add("config.create_relativity.galaxy.years_per_tick.comment", "How fast the galactic clock (stars' motion through the galaxy) runs against the overworld's game time. 1/24000 is a year a day. Orbits inside a star system have their own clock (System Year).")
		add("config.create_relativity.galaxy.system_year_minutes", "System Year (Minutes)")
		add("config.create_relativity.galaxy.system_year_minutes.comment", "How long (minutes of play) a year at 1 AU round a sun takes inside a star system: its planets' and moons' orbits, and so how hard its bodies pull (a shorter year, faster orbits and stronger pulls). An hour puts Earth's orbit at about 3.5 blocks a second, a low orbit round it about 2. Separate from the galactic clock.")
		add("config.create_relativity.trains.maglev_top_speed", "Maglev Top Speed")
		add("config.create_relativity.trains.maglev_top_speed.comment", "How many times Create's train top speed a train on maglev bogeys reaches (no wheels, no rolling friction).")
		add("config.create_relativity.trains.maglev_turning_speed", "Maglev Turning Speed")
		add("config.create_relativity.trains.maglev_turning_speed.comment", "How many times Create's turning top speed a train on maglev bogeys takes curves at (the guideway holds it).")
		add("config.create_relativity.trains.maglev_acceleration", "Maglev Acceleration")
		add("config.create_relativity.trains.maglev_acceleration.comment", "How many times Create's train acceleration and braking a train on maglev bogeys has (low friction: less of its drive is lost).")
		add("config.create_relativity.trains.max_warp", "Maximum Warp")
		add("config.create_relativity.trains.max_warp.comment", "The highest warp factor a warp drive can be set to (the Next Generation scale: warp 1 is light speed, warp 9 about 1516 c, warp 10 infinitely fast). Below 10.")
		add("config.create_relativity.trains.krasnikov_warp", "Krasnikov Tube Warp")
		add("config.create_relativity.trains.krasnikov_warp.comment", "How fast light runs along a Krasnikov tube, as a warp factor (the Next Generation scale: warp 1 is light speed, warp 9 about 1516 c, warp 10 infinite); trains in one go at up to 90% of that. Below warp 10 (at most 9.99): an instant tube would let light reach its own past.")
	}

	private fun ALanguageProvider.commands() {
		add("commands.create_relativity.bh.created", "Black hole at %s %s %s: r_s=%s, spin=%s, mass=%s")
		add("commands.create_relativity.bh.list", "%s black hole(s) in this dimension:")
		add("commands.create_relativity.bh.removed", "Removed black hole at %s %s %s")
		add("commands.create_relativity.bh.cleared", "Removed %s black hole(s)")
		add("commands.create_relativity.bh.none", "No black holes in this dimension")
		add("commands.create_relativity.bh.feed", "Feeding the nearest black hole at %s mass/s (Eddington limit %s mass/s; anything above is blown away)")
		add("commands.create_relativity.tube.added", "Krasnikov tube from %s %s %s to %s %s %s: light along it at warp %s (%s c), radius %s")
		add("commands.create_relativity.tube.extended", "Extended the last tube to %s %s %s")
		add("commands.create_relativity.tube.none", "No tube placed by command in this dimension")
		add("commands.create_relativity.tube.cleared", "Removed %s tube(s)")
		add("commands.create_relativity.bubble.added", "Warp bubble round %s to %s: warp %s (%s c), moving along %s")
		add("commands.create_relativity.bubble.cleared", "Removed %s bubble(s)")
		add("commands.create_relativity.wormhole.added", "Added a wormhole (throat %s blocks)")
		add("commands.create_relativity.wormhole.entry", "Wormhole: %s <-> %s, throat %s, redshift %s")
		add("commands.create_relativity.wormhole.count", "%s wormhole(s)")
		add("commands.create_relativity.wormhole.cleared", "Removed %s wormhole(s)")
		add("commands.create_relativity.dimension.created", "Created dimension %s")
		add("commands.create_relativity.dimension.removed", "Removing dimension %s")
		add("commands.create_relativity.dimension.unknown", "%s isn't a dynamic dimension")
		add("screen.create_relativity.galaxy_map", "Galaxy Map")
		add("screen.create_relativity.galaxy_map.none", "The server hasn't sent its galaxy yet")
		add("screen.create_relativity.galaxy_map.search", "Search")
		add("screen.create_relativity.galaxy_map.search_hint", "name, designation, home or x y z")
		add("commands.create_relativity.galaxy.bad_id", "No star %s (a designation like QX4T-7MKD-2AR, a full name ending in one, home, or a raw id x.y.z-n)")
		add("commands.create_relativity.galaxy.failed", "The galaxy query failed (see the log)")
		add("commands.create_relativity.galaxy.no_star", "No star %s")
		add("commands.create_relativity.galaxy.info", "Galaxy: %s, %s stars, radius %s ly (cells of %s ly); galactic time %s years")
		add("commands.create_relativity.galaxy.info_home", "Home (Sol) at %s ly, %s ly from the centre")
		add("commands.create_relativity.galaxy.info_core", "Central black hole: %s suns, Schwarzschild radius %s ly")
		add("commands.create_relativity.galaxy.star", "%s [%s]: %s, class %s, %s solar masses, %s suns, %s K, %s years old; at %s ly; %s planets")
		add("commands.create_relativity.galaxy.planet", "  %s. %s: class %s (%s), %s; %s AU, %s Earth masses, a %s-year orbit, %s moons %s")
		add("commands.create_relativity.galaxy.moon", "      %s. %s: class %s (%s), %s Earth masses")
		add("commands.create_relativity.galaxy.overworld", "(the overworld)")
		add("commands.create_relativity.galaxy.companion", "  %s: %s, class %s, %s solar masses, %s K; %s AU out")
		add("commands.create_relativity.galaxy.belt", "  %s: %s to %s AU")
		add("commands.create_relativity.galaxy.wormhole", "  A natural wormhole to %s [%s], %s ly away")
		add("commands.create_relativity.galaxy.near", "%s stars within %s ly of %s:")
		add("commands.create_relativity.galaxy.near_star", "  %s ly: %s [%s], %s, class %s, %s solar masses")
		add("commands.create_relativity.galaxy.more", "  ...and %s more")
		add("commands.create_relativity.galaxy.empty", "No star near %s")
		add("commands.create_relativity.galaxy.cell", "%s is in %s's cell [%s], %s ly from it")
		add("commands.create_relativity.dimension.count", "%s dynamic dimension(s)")
	}

	private fun ALanguageProvider.deaths() {
		add("death.attack.create_relativity.singularity", "%1\$s was crushed into a singularity")
		add("death.attack.create_relativity.singularity.player", "%1\$s was crushed into a singularity while fleeing %2\$s")
		add("death.attack.create_relativity.singularity_density", "%1\$s became infinitely dense")
		add("death.attack.create_relativity.singularity_density.player", "%1\$s became infinitely dense trying to get away from %2\$s")
		add("death.attack.create_relativity.singularity_divide", "%1\$s divided by zero")
		add("death.attack.create_relativity.singularity_divide.player", "%1\$s divided by zero to escape %2\$s. It didn't help")
		add("death.attack.create_relativity.singularity_future", "%1\$s ran out of future")
		add("death.attack.create_relativity.singularity_future.player", "%1\$s ran out of future, and so did their argument with %2\$s")
		add("death.attack.create_relativity.singularity_rounding", "%1\$s is now a rounding error in a black hole's mass")
		add("death.attack.create_relativity.singularity_rounding.player", "%1\$s is now a rounding error in a black hole's mass, thanks to %2\$s")
		add("death.attack.create_relativity.singularity_information", "%1\$s's information is technically preserved. Probably")
		add("death.attack.create_relativity.singularity_information.player", "%1\$s's information is technically preserved. %2\$s's grudge definitely is")
		add("death.attack.create_relativity.singularity_bottom", "%1\$s found out what's at the bottom")
		add("death.attack.create_relativity.singularity_bottom.player", "%1\$s found out what's at the bottom while running from %2\$s")
		add("death.attack.create_relativity.singularity_entropy", "%1\$s contributed to the black hole's entropy")
		add("death.attack.create_relativity.singularity_entropy.player", "%1\$s and %2\$s contributed to the black hole's entropy. Mostly %1\$s")
		add("death.attack.create_relativity.spaghettification", "%1\$s was spaghettified")
		add("death.attack.create_relativity.spaghettification.player", "%1\$s was spaghettified while fleeing %2\$s")
		add("death.attack.create_relativity.spaghettification_noodle", "%1\$s became a very long noodle")
		add("death.attack.create_relativity.spaghettification_noodle.player", "%1\$s became a very long noodle, chased there by %2\$s")
		add("death.attack.create_relativity.spaghettification_al_dente", "%1\$s was cooked al dente by tidal forces")
		add("death.attack.create_relativity.spaghettification_al_dente.player", "%1\$s was cooked al dente by tidal forces; %2\$s will be served next")
		add("death.attack.create_relativity.spaghettification_disagreement", "%1\$s's head and feet disagreed about gravity")
		add("death.attack.create_relativity.spaghettification_disagreement.player", "%1\$s's head and feet disagreed about gravity, and about running from %2\$s")
		add("death.attack.create_relativity.spaghettification_stretch", "%1\$s stretched a bit too far")
		add("death.attack.create_relativity.spaghettification_stretch.player", "%1\$s stretched a bit too far to get away from %2\$s")
		add("death.attack.create_relativity.spaghettification_extruded", "%1\$s was extruded through spacetime")
		add("death.attack.create_relativity.spaghettification_extruded.player", "%1\$s was extruded through spacetime by %2\$s's persistence")
	}

	private fun ALanguageProvider.gamerules() {
		add("gamerule.relativityBlackHoleGrowth", "Black holes eat blocks and grow")
	}

	private fun ALanguageProvider.entities() {
		add(RelativityEntities.BLACK_HOLE.get(), "Black Hole")
	}

	private fun ALanguageProvider.advancements() {
		add("advancements.create_relativity.noodle_incident.title", "The Noodle Incident")
		add("advancements.create_relativity.noodle_incident.description", "Be stretched to death by a black hole's tides")
	}

	private fun ALanguageProvider.generators() {
		add("generator.create_relativity.ponderflat", "Ponderflat")
	}

	private fun ALanguageProvider.createWorld() {
		add("createWorld.customize.create_relativity.ponderflat.title", "Customize Ponderflat")
		add("createWorld.customize.create_relativity.ponderflat.light", "Light squares")
		add("createWorld.customize.create_relativity.ponderflat.dark", "Dark squares")
		add("createWorld.customize.create_relativity.ponderflat.preset.ponder", "Ponder")
		add("createWorld.customize.create_relativity.ponderflat.preset.contrast", "Contrast")
		add("createWorld.customize.create_relativity.ponderflat.swap", "Swap Squares")
		add("createWorld.customize.create_relativity.ponderflat.squares", "Squares")
		add("createWorld.customize.create_relativity.ponderflat.size", "Square Size: %s")
		add("createWorld.create_relativity.galaxy", "Galaxy Settings...")
		add("createWorld.create_relativity.galaxy.title", "Galaxy Settings")
		add("createWorld.create_relativity.galaxy.preset", "Galaxy Type")
		add("createWorld.create_relativity.galaxy.stars", "Stars: %s")
		add("createWorld.create_relativity.galaxy.million", "%s million")
		add("createWorld.create_relativity.galaxy.billion", "%s billion")
		add("createWorld.create_relativity.galaxy.size", "Radius: about %s light years")
		add("createWorld.create_relativity.galaxy.preview", "Preview on the Galaxy Map")
		val names = mapOf("milky_way" to "Milky Way", "grand_design" to "Grand Design Spiral", "barred_spiral" to "Barred Spiral",
			"flocculent" to "Flocculent Spiral", "elliptical" to "Elliptical", "lenticular" to "Lenticular", "ring" to "Ring", "irregular" to "Irregular")
		for (preset in GalaxyPresets.ALL) {
			add("galaxy.create_relativity.preset.${preset.id}", names[preset.id] ?: preset.id)
			add("galaxy.create_relativity.preset.${preset.id}.description", preset.description)
		}
		add("galaxy.create_relativity.preset.custom", "Custom")
		add("galaxy.create_relativity.preset.custom.description", "A galaxy of your own design")
		add("createWorld.create_relativity.galaxy.customize", "Customize...")
		add("message.create_relativity.space.no_blocks", "Nothing to build on in space: build on a ship or station")
		add("commands.create_relativity.space.entered", "Entered space: home's cell")
		add("commands.create_relativity.space.not_in_space", "You're not in space")
		add("commands.create_relativity.space.interstellar", "interstellar space")
		add("commands.create_relativity.space.core", "the central black hole")
		add("commands.create_relativity.space.where", "In %s's cell, at (%s, %s, %s) ly; %s faces, the nearest %s ly (%s blocks) away")
		add("commands.create_relativity.space.at_face", "At the nearest face, looking through it")
		add("createWorld.create_relativity.galaxy.design.title", "Galaxy Design")
		add("createWorld.create_relativity.galaxy.design.kind", "Add")
		add("createWorld.create_relativity.galaxy.design.add", "Add")
		add("createWorld.create_relativity.galaxy.design.remove", "Remove")
		add("createWorld.create_relativity.galaxy.design.up", "Up")
		add("createWorld.create_relativity.galaxy.design.down", "Down")
		val kinds = mapOf("disk" to "Disk", "barred_disk" to "Barred Disk", "bulge" to "Bulge", "ring" to "Ring", "clumps" to "Clumps")
		for (kind in ComponentKinds.all) add("galaxy.create_relativity.component.${kind.id}", kinds.getValue(kind.id))
		val params = mapOf(
			"share" to "Share of the stars", "scale_length" to "Scale length", "thickness" to "Thickness", "arms" to "Arms",
			"phase" to "Arms' angle", "inner" to "Arms begin at", "pitch" to "Pitch (degrees)", "arm_width" to "Arm width",
			"contrast" to "Arm contrast", "patchiness" to "Patchiness", "waviness" to "Waviness (degrees)", "knots" to "Star-forming knots",
			"spurs" to "Spurs", "bar_share" to "Bar's share", "bar_length" to "Bar length", "bar_breadth" to "Bar breadth",
			"bar_angle" to "Bar angle", "hollow" to "Swept clear", "scale" to "Scale", "flattening" to "Flattening", "radius" to "Radius",
			"width" to "Width", "count" to "Count", "spread" to "Spread", "size" to "Size",
		)
		for (id in ComponentKinds.all.flatMap { k -> k.params.map { it.id } }.toSet() + "share") add("galaxy.create_relativity.param.$id", params.getValue(id))
	}

	private fun ALanguageProvider.blocks() {
		add(RelativityBlocks.MAGLEV_TRACK.get(), "Maglev Track")
		add(RelativityBlocks.MAGLEV_BOGEY.get(), "Maglev Bogey")
		add(RelativityBlocks.WARP_CORE.get(), "Warp Core")
		add(RelativityBlocks.WARP_COIL.get(), "Warp Coil")
		add(RelativityBlocks.KRASNIKOV_TRACK.get(), "Krasnikov Track")
	}

	private fun ALanguageProvider.itemGroups() {
		add("itemGroup.create_relativity", "Create: Relativity")
	}

	private fun ALanguageProvider.create() {
		add("create.track.create_relativity.other_type", "Cannot join a different type of track")
	}

	private fun ALanguageProvider.misc() {
		add("create_relativity.bogey.style.maglev", "Maglev")
		add("create_relativity.warp_drive.max_warp", "Maximum Warp")
		add("create_relativity.krasnikov_track.warp", "Network Warp")
		add("create_relativity.krasnikov_track.warp_set", "Krasnikov network set to warp %s")
		add("create_relativity.warp_factor", "Warp")
	}

	private fun ALanguageProvider.debug() {
		add("debug.create_relativity.spacetime_grid.on", "Spacetime grid: shown")
		add("debug.create_relativity.spacetime_grid.off", "Spacetime grid: hidden")
		add("debug.create_relativity.orbit_path.on", "Orbit path: shown")
		add("debug.create_relativity.orbit_path.off", "Orbit path: hidden")
		add("debug.create_relativity.orbit_path.help", "F3 + O = Show orbit path (in a star system: your path ahead round the body you orbit)")
		add("debug.create_relativity.spacetime_grid.help", "F3 + Z = Show spacetime grid (space's flow round every source, coloured by clock rate, and each source's outline)")
	}

	private fun ALanguageProvider.items() {
		add(RelativityBlocks.BLACK_HOLE_ITEM.get(), "Black Hole")
	}
}
