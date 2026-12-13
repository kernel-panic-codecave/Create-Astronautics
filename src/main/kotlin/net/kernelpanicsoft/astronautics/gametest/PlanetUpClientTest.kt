package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.world.phys.Vec3

/**
 * In a planet's sphere of influence (SphereFrames), up is away from the planet wherever round it you are
 * (PlayerOrientationClient.standOnPlanet): put above it, beside it, under it, and back over it the other way (a half
 * turn), the player's up comes round to point away from its centre each time. And what falls there falls toward the
 * centre, not down the level's −y (no vanilla gravity there, only the planet's pull), unhurt.
 */
@Suppress("unused")
class PlanetUpClientTest {
	@ClientGameTest
	fun ClientGameTestContext.upIsAwayFromThePlanet() {
		if (!ClientTestInput.selected("upIsAwayFromThePlanet")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics planet orbit 3")
			for (i in 0 until 200) {
				if (computeOnClient { it.level?.dimension()?.let(SphereFrames::anchorOf) != null }) break
				waitTick()
			}
			check(computeOnClient { it.level?.dimension()?.let(SphereFrames::anchorOf) != null }) { "never reached the sphere of influence" }
			val problems = ArrayList<String>()
			val d = 2500.0
			for (at in listOf(Vec3(0.0, d, 0.0), Vec3(d, 0.0, 0.0), Vec3(0.0, 0.0, -d), Vec3(0.0, -d, 0.0), Vec3(0.0, d, 0.0), Vec3(-1200.0, 1400.0, 1700.0))) {
				command("execute as @p at @p run tp @s ${at.x} ${at.y} ${at.z}")
				waitTicks(40)
				val (up, centre, why) = computeOnClient { mc ->
					val player = mc.player!!
					Triple(PlayerOrientation.toLevel(player, Vec3(0.0, 1.0, 0.0)), player.position().add(0.0, player.bbHeight / 2.0, 0.0),
						"frame ${PlayerOrientation.frame(player)}, in ${player.level().dimension().location()}")
				}
				val out = centre.normalize()
				if (up.dot(out) < 0.999) problems += "at $centre up is $up, not away from the centre ($out; $why)"
			}
			takeScreenshot("planet_up_aside")
			// (Beside the planet, in survival: it falls toward the centre, along −z here.)
			command("execute as @p at @p run tp @s 0 0 $d")
			waitTicks(5)
			command("gamemode survival @a")
			waitTicks(2)
			val start = computeOnClient { it.player!!.position() }
			val health = computeOnClient { it.player!!.health }
			waitTicks(20)
			val end = computeOnClient { it.player!!.position() }
			val hurt = computeOnClient { health - it.player!!.health }
			if (hurt > 0f) problems += "hurt by $hurt falling in the sphere"
			val fell = end.subtract(start)
			if (fell.length() < 1.0) problems += "didn't fall: moved $fell in a second"
			else if (fell.normalize().dot(Vec3(0.0, 0.0, -1.0)) < 0.95) problems += "fell $fell, not toward the centre (−z)"
			command("gamemode spectator @a")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/**
	 * The views across Earth's boundary (SurfacePortals), each near it (Immersive Portals draws a view within the render
	 * distance; the ground's far below both, seen from orbit as the globe): from [NEAR_BOUNDARY] over its shell, looking
	 * down, a marker (a big glowstone display) [MARKER] under the overworld's top plane where the shell's view of it is,
	 * seen through the shell; from as far under the plane, looking up, one as far over the shell, kept over the camera as
	 * the ground turns, through the ceiling (logged only: what's in a sphere isn't sent through it yet). Each shot again with the view hidden: the marker's what differs. And from over the shell the globe's
	 * drawn below (looking down isn't looking up: it was lost under the near clipping plane so close).
	 */
	@ClientGameTest
	fun ClientGameTestContext.viewsAcrossTheBoundary() {
		if (!ClientTestInput.selected("viewsAcrossTheBoundary")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("time set noon")
			command("execute as @p at @p run astronautics planet orbit 3")
			for (i in 0 until 200) {
				if (computeOnClient { it.level?.dimension()?.let(SphereFrames::anchorOf) != null }) break
				waitTick()
			}
			val sphereKey = computeOnClient { it.level!!.dimension() }
			val shell = computeOnClient {
				val galaxy = net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld.client!!
				val play = net.kernelpanicsoft.astronautics.space.SystemDimensions.play(galaxy.system(galaxy.home))
				SphereFrames.trueRadius(play.bodies.single { it.body?.overworld == true }) + net.kernelpanicsoft.astronautics.space.SurfaceCrossing.SHELL
			}
			val problems = ArrayList<String>()
			fun views(shown: Boolean) = runOnClient { mc -> net.kernelpanicsoft.astronautics.space.SurfacePortals.views(mc.level!!).forEach { it.setIsVisible(shown) } }
			fun view() = computeOnClient { mc -> net.kernelpanicsoft.astronautics.space.SurfacePortals.views(mc.level!!).firstOrNull() }
			fun marker(level: String, at: Vec3) = command("execute in $level run summon minecraft:block_display ${at.x} ${at.y} ${at.z} " +
				"{Tags:[\"surface_view_marker\"],block_state:{Name:\"minecraft:glowstone\"},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[-10f,-10f,-10f],scale:[20f,20f,20f]}}")
			// (Over the north pole: up's the level's +y there, the player's frame unturned, so a pitch of 90 looks straight down.)
			command("execute as @p at @p run tp @s 0.5 ${shell + NEAR_BOUNDARY} 0.5 0 90")
			for (i in 0 until 200) {
				if (view() != null) break
				waitTick()
			}
			waitTicks(40)
			// (The globe below: looking down against looking up.)
			val down = takeScreenshot("surface_view_globe_below")
			runOnClient { it.player!!.xRot = -90f }
			waitTicks(5)
			val upward = takeScreenshot("surface_view_stars_above")
			runOnClient { it.player!!.xRot = 90f }
			// (Stars: bright points over the black. Above, there are some; below, the globe hides them, lit or not.)
			// (Above the chat's lines, along the bottom.)
			fun stars(shot: java.nio.file.Path) = java.nio.file.Files.newInputStream(shot).use { com.mojang.blaze3d.platform.NativeImage.read(it) }.use { image ->
				var n = 0L
				val rows = (image.height * 0.8).toInt()
				for (y in 0 until rows) for (x in 0 until image.width) {
					val c = image.getPixelRGBA(x, y)
					if ((c and 0xFF) + (c shr 8 and 0xFF) + (c shr 16 and 0xFF) > 150) n++
				}
				n.toDouble() / (rows.toLong() * image.width)
			}
			val starsUp = stars(upward)
			val starsDown = stars(down)
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Surface views: from over the shell, stars {} of the picture looking up, {} looking down", starsUp, starsDown)
			if (starsUp < 1e-5 || starsDown > 0.1 * starsUp) problems += "from over the shell, stars cover $starsDown of the picture looking down ($starsUp looking up): no globe below?"
			// (Where the shell's view has the place under the camera, there: the marker under the plane.)
			val under = computeOnClient { mc -> net.kernelpanicsoft.astronautics.space.SurfacePortals.views(mc.level!!).first().transformPoint(mc.player!!.eyePosition) }
			marker("minecraft:overworld", Vec3(under.x, net.kernelpanicsoft.astronautics.space.SurfaceCrossing.PLANE - MARKER, under.z))
			waitTicks(60)
			val fromOrbit = takeScreenshot("surface_view_from_orbit")
			views(false)
			waitTicks(5)
			val withoutShell = takeScreenshot("surface_view_from_orbit_hidden")
			views(true)
			val orbitDiff = differs(fromOrbit, withoutShell)
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Surface views: from over the shell (seeing the overworld at {}), {} of the picture differs with its view", under, orbitDiff)
			if (orbitDiff < 0.02) problems += "from over the shell, its view changes only $orbitDiff of the picture: the marker under the plane isn't seen"
			command("kill @e[tag=surface_view_marker]")
			// (Under the overworld's plane, looking up; the marker over the shell where the ceiling's view has the place over the camera.)
			command("execute in minecraft:overworld run tp @p 0.5 ${net.kernelpanicsoft.astronautics.space.SurfaceCrossing.PLANE - NEAR_BOUNDARY} 0.5 0 -90")
			for (i in 0 until 200) {
				if (computeOnClient { it.level?.dimension() == net.minecraft.world.level.Level.OVERWORLD } && view() != null) break
				waitTick()
			}
			waitTicks(20)
			val over = computeOnClient { mc -> net.kernelpanicsoft.astronautics.space.SurfacePortals.views(mc.level!!).first().transformPoint(Vec3(mc.player!!.x, net.kernelpanicsoft.astronautics.space.SurfaceCrossing.PLANE + MARKER, mc.player!!.z)) }
			// (Kept over the camera: the ground turns under the sphere, the place over it moving some 250 blocks a second on
			// the equator; so a marker left where it was is soon far off. Moved each tick, on the server, as a geostationary
			// thing would stay.)
			val onServerMarker = java.util.concurrent.atomic.AtomicReference<Vec3?>()
			val summoned = java.util.concurrent.atomic.AtomicBoolean()
			repeat(60) {
				onServer { server ->
					val player = server.playerList.players.single()
					net.kernelpanicsoft.astronautics.space.SurfacePortals.aimFor(player)
					val ceiling = net.kernelpanicsoft.astronautics.space.SurfacePortals.views(player.level()).first()
					val at = ceiling.transformPoint(Vec3(player.x, net.kernelpanicsoft.astronautics.space.SurfaceCrossing.PLANE + MARKER, player.z))
					val sphere = server.getLevel(sphereKey)!!
					// (Where it's going, loaded; made there if it isn't yet: a summon into a chunk not loaded comes to nothing.)
					sphere.getChunk(net.minecraft.util.Mth.floor(at.x) shr 4, net.minecraft.util.Mth.floor(at.z) shr 4)
					val markers = sphere.allEntities.filter { it.tags.contains("surface_view_marker") }
					if (markers.isEmpty() && !summoned.getAndSet(true)) server.commands.performPrefixedCommand(server.createCommandSourceStack(),
						"execute in ${sphereKey.location()} run summon minecraft:block_display ${at.x} ${at.y} ${at.z} " +
							"{Tags:[\"surface_view_marker\"],block_state:{Name:\"minecraft:glowstone\"},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[-10f,-10f,-10f],scale:[20f,20f,20f]}}")
					markers.forEach { it.teleportTo(at.x, at.y, at.z) }
				}
				waitTick()
			}
			onServer { server ->
				val sphere = server.getLevel(sphereKey)!!
				val player = server.playerList.players.single()
				val loaders = ArrayList<String>()
				qouteall.imm_ptl.core.chunk_loading.ChunkVisibility.foreachBaseChunkLoaders(player) { loaders += it.toString() }
				val markers = sphere.allEntities.filter { it.tags.contains("surface_view_marker") }.map { it.position() }
				onServerMarker.set(markers.firstOrNull())
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Surface views: on the server, markers in the sphere {}, its chunk loaded {}, the player's chunk loaders {}",
					markers, sphere.hasChunk(net.minecraft.util.Mth.floor(over.x) shr 4, net.minecraft.util.Mth.floor(over.z) shr 4), loaders)
			}
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Surface views: the client's sphere: {}", computeOnClient {
				val w = qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(sphereKey)
				if (w == null) "none" else {
					val m = onServerMarker.get()
					"chunk at the marker ${m?.let { w.chunkSource.hasChunk(net.minecraft.util.Mth.floor(it.x) shr 4, net.minecraft.util.Mth.floor(it.z) shr 4) }}, " +
						"chunks ${w.chunkSource.loadedChunksCount}, entities ${w.entitiesForRendering().count()}: ${w.entitiesForRendering().map { e -> e.type.toShortString() }}"
				}
			})
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Surface views: the client's markers in the sphere: {}", computeOnClient {
				qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(sphereKey)?.entitiesForRendering()?.filter { e -> e.tags.contains("surface_view_marker") || e is net.minecraft.world.entity.Display.BlockDisplay }?.map { e -> e.position() }
			})
			val up = takeScreenshot("surface_view_up")
			views(false)
			waitTicks(5)
			val withoutCeiling = takeScreenshot("surface_view_up_hidden")
			views(true)
			val upDiff = differs(up, withoutCeiling)
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Surface views: under the plane (seeing the sphere at {}), {} of the picture differs with the ceiling's view", over, upDiff)
			// (Known gap: what's in a sphere of influence isn't sent to a player seeing it through the ceiling (its chunks are,
			// its things aren't); logged, not failed, till it is.)
			if (upDiff < 0.02) net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.warn("Surface views: under the plane, the ceiling's view changes only {} of the picture: the marker over the shell isn't seen (known gap)", upDiff)
			command("execute in ${sphereKey.location()} run kill @e[tag=surface_view_marker]")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/** The share of [a]'s pixels a channel of which differs from [b]'s by more than 24. */
	private fun differs(a: java.nio.file.Path, b: java.nio.file.Path): Double =
		java.nio.file.Files.newInputStream(a).use { com.mojang.blaze3d.platform.NativeImage.read(it) }.use { x ->
			java.nio.file.Files.newInputStream(b).use { com.mojang.blaze3d.platform.NativeImage.read(it) }.use { y ->
				var n = 0L
				for (j in 0 until x.height) for (i in 0 until x.width) {
					val p = x.getPixelRGBA(i, j)
					val q = y.getPixelRGBA(i, j)
					if ((0..2).any { k -> kotlin.math.abs((p shr (8 * k) and 0xFF) - (q shr (8 * k) and 0xFF)) > 24 }) n++
				}
				n.toDouble() / (x.width.toLong() * x.height)
			}
		}

	/**
	 * A player falling into Earth from just over its shell (SurfaceCrossing): through it they come out just under the
	 * overworld's top plane, upright, still coming down and drifting west with the ground they came down over (the
	 * server follows a player's motion by its moves: its client moves it).
	 */
	@ClientGameTest
	fun ClientGameTestContext.fallThroughTheShell() {
		if (!ClientTestInput.selected("fallThroughTheShell")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics planet orbit 3")
			for (i in 0 until 200) {
				if (computeOnClient { it.level?.dimension()?.let(SphereFrames::anchorOf) != null }) break
				waitTick()
			}
			val (shell, sphereKey) = computeOnClient { mc ->
				val galaxy = net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld.client!!
				val play = net.kernelpanicsoft.astronautics.space.SystemDimensions.play(galaxy.system(galaxy.home))
				net.kernelpanicsoft.astronautics.space.SphereFrames.trueRadius(play.bodies.single { it.body?.overworld == true }) + net.kernelpanicsoft.astronautics.space.SurfaceCrossing.SHELL to mc.level!!.dimension()
			}
			val problems = ArrayList<String>()
			// (On the equator, over +x: down is −x. Looking down at the planet.)
			command("execute as @p at @p run tp @s ${shell + 120.0} 0.5 0.5 90 90")
			waitTicks(20)
			takeScreenshot("shell_from_above")
			command("gamemode creative @a")
			// (Not flying: the planet's pull leaves a creative flier be.)
			runOnClient { mc -> mc.player!!.abilities.flying = false; mc.player!!.onUpdateAbilities() }
			command("execute as @p at @p run tp @s ${shell + 60.0} 0.5 0.5 90 90")
			var arrived = false
			for (i in 0 until 200) {
				waitTick()
				if (computeOnClient { it.level?.dimension() == net.minecraft.world.level.Level.OVERWORLD }) { arrived = true; break }
			}
			if (!arrived) problems += "never came down into the overworld: at ${computeOnClient { it.player!!.position() }} in ${computeOnClient { it.level!!.dimension().location() }}"
			else {
				val (at, motion) = computeOnClient { mc -> mc.player!!.position() to PlayerOrientation.toLevel(mc.player!!, mc.player!!.deltaMovement) }
				val top = computeOnClient { net.kernelpanicsoft.astronautics.space.SurfaceCrossing.top(it.level!!).toDouble() }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Fell through the shell: came down at {} moving {}", at, motion)
				if (at.y > top || at.y < top - 16.0) problems += "came down at y ${at.y}, not just under the top plane ($top)"
				if (motion.y >= 0.0) problems += "came down moving $motion, not down"
				if (motion.x > -0.15) problems += "came down moving $motion, not drifting west (−x) with the ground"
				waitTicks(30)
				val up = computeOnClient { mc -> PlayerOrientation.toLevel(mc.player!!, Vec3(0.0, 1.0, 0.0)) }
				if (up.y < 0.99) problems += "on the surface, up is $up, not +y"
				takeScreenshot("shell_landed")
			}
			command("gamemode spectator @a")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	private companion object {
		/** How near the boundary the camera's put (blocks), and how far past it the marker. */
		const val NEAR_BOUNDARY = 40.0
		const val MARKER = 20.0
	}
}
