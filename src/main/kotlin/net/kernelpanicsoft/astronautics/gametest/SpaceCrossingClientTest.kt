package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.world.phys.Vec3
import org.lwjgl.opengl.GL15
import qouteall.imm_ptl.core.ClientWorldLoader
import qouteall.imm_ptl.core.ducks.IEWorldRenderer
import qouteall.imm_ptl.core.render.ImmPtlViewArea
import kotlin.math.atan2

/**
 * Crossing between space cells: entered (home's cell), put just inside its nearest face, flown out through it (its
 * portal, made on approach): the player is then in the neighbour's dimension, as far past the face as it flew.
 */
@Suppress("unused")
class SpaceCrossingClientTest {
	@ClientGameTest
	fun ClientGameTestContext.spaceCrossing() {
		if (!ClientTestInput.selected("spaceCrossing")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics space enter")
			for (i in 0 until 100) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTick()
			}
			// (The sky from home's cell: toward the galaxy's middle (its band and bulge), then straight up out of its plane.)
			for (i in 0 until 600) {
				if (computeOnClient { SpaceSky.ready }) break
				waitTick()
			}
			waitTicks(5)
			val home = computeOnClient { GalaxyWorld.client!!.let { g -> g.position(g.home, 0.0) } }
			val yaw = Math.toDegrees(atan2(home[0], -home[2])).toFloat()
			runOnClient { it.player!!.yRot = yaw; it.player!!.xRot = 0f }
			waitTicks(20)
			CreateAstronautics.LOGGER.info("Space crossing: screen {}, at {} in {}", computeOnClient { it.screen?.javaClass?.name },
				computeOnClient { it.player!!.position() }, computeOnClient { it.level!!.dimension().location() })
			takeScreenshot("space_sky_centre")
			runOnClient { it.player!!.xRot = -90f }
			waitTicks(10)
			takeScreenshot("space_sky_up")
			command("execute as @p at @p run astronautics space face")
			waitTicks(40)
			val before = computeOnClient { it.level!!.dimension() }
			val look = computeOnClient { it.player!!.lookAngle }
			takeScreenshot("space_face")
			// (Out through the face at 4 blocks a tick: 100 blocks in 25 ticks.)
			for (i in 0 until 60) {
				runOnClient { it.player!!.deltaMovement = look.scale(4.0) }
				waitTick()
				if (computeOnClient { it.level!!.dimension() } != before) break
			}
			waitTicks(20)
			val after = computeOnClient { it.level!!.dimension() }
			takeScreenshot("space_crossed")
			CreateAstronautics.LOGGER.info("Space crossing: from {} to {}", before.location(), after.location())
			check(after != before && SpaceDimensions.cellOf(after) != null) { "still in ${after.location()} after flying through the face" }

			// (The map: you where you've flown to, in the cell you've crossed into; a star near you selected, ringed.)
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			runOnClient { it.setScreen(GalaxyMapScreen(galaxy)) }
			waitTicks(5)
			val you = computeOnClient { (it.screen as GalaxyMapScreen).you() } ?: error("the map doesn't know where you are")
			val cell = galaxy.spaceCells.cellAt(you[0], you[1], you[2])
			check(SpaceDimensions.key(galaxy, cell) == after) { "the map puts you in another cell than ${after.location()}" }
			runOnClient { (it.screen as GalaxyMapScreen).look(you[0], you[1], you[2], 3.0 * galaxy.sectors.size, 0.6) }
			var waited = 0
			while (waited < 1200 && computeOnClient { (it.screen as GalaxyMapScreen).shownIds.isEmpty() }) {
				waitTick()
				waited++
			}
			CreateAstronautics.LOGGER.info("Space crossing: the map's stars after {} ticks (screen {})", waited, computeOnClient { it.screen?.javaClass?.simpleName })
			val near = computeOnClient { (it.screen as GalaxyMapScreen).shownIds.firstOrNull() } ?: error("the map shows no stars after $waited ticks")
			check(computeOnClient { (it.screen as GalaxyMapScreen).select(near) }) { "couldn't select a shown star" }
			waitTicks(10)
			takeScreenshot("space_map_you")
			runOnClient { it.setScreen(null) }
		}
	}

	/**
	 * Into a star system and out: entered (home's cell, just outside its boundary, facing the star), flown in: in the
	 * system's dimension, about the boundary's radius from the star (unscaled: where it crossed); turned round and flown
	 * out: back in the cell.
	 */
	@ClientGameTest
	fun ClientGameTestContext.systemDropIn() {
		if (!ClientTestInput.selected("systemDropIn")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics space enter")
			for (i in 0 until 100) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTick()
			}
			waitTicks(40)
			val cell = computeOnClient { it.level!!.dimension() }
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val r = SystemDimensions.boundary(galaxy.system(galaxy.home))
			val inward = Vec3(-1.0, 0.0, 0.0)
			// (In at a few blocks a tick: faster, and Immersive Portals' view area builds a new area of chunk sections
			// every frame.)
			val speed = 2.0
			for (i in 0 until 300) {
				runOnClient { it.player!!.deltaMovement = inward.scale(speed) }
				waitTick()
				if (computeOnClient { it.level!!.dimension() } != cell) break
			}
			waitTicks(10)
			val inSystem = computeOnClient { it.level!!.dimension() }
			val at = computeOnClient { it.player!!.position() }
			takeScreenshot("system_dropped_in")
			CreateAstronautics.LOGGER.info("System drop-in: from {} to {} at {} ({} from the star; boundary {})", cell.location(), inSystem.location(),
				at, at.length(), r)
			check(SystemDimensions.starOf(inSystem) == galaxy.home.id) { "not in home's system: ${inSystem.location()}" }
			check(at.length() in r - 20.0..r) { "dropped in ${at.length()} from the star" }
			// (Out again, from 50 blocks inside the boundary.)
			command("execute as @p at @p run tp @s ${r - 50.0} 0 0")
			waitTicks(20)
			val out = 4.0
			for (i in 0 until 200) {
				runOnClient { it.player!!.deltaMovement = inward.scale(-out) }
				waitTick()
				if (computeOnClient { it.level!!.dimension() } != inSystem) break
			}
			waitTicks(10)
			val back = computeOnClient { it.level!!.dimension() }
			CreateAstronautics.LOGGER.info("System drop-in: back out to {}", back.location())
			check(back == cell) { "not back in the cell: ${back.location()}" }
		}
	}

	/**
	 * Out of Earth's sphere of influence and back (SphereEdges): put [EDGE_INSIDE] blocks inside its edge and flown out
	 * at [EDGE_OUT] blocks a tick: in home's system, just outside Earth's sphere there (its reach, the grids' ratio
	 * less), moving with Earth and its own speed over the ratio. Then flown back in at [EDGE_IN] system blocks a tick over
	 * Earth: in the sphere again, just inside its edge. Space's view areas hold no chunk sections throughout
	 * (SpaceViewAreaMixin).
	 */
	@ClientGameTest
	fun ClientGameTestContext.sphereEdgeCrossing() {
		if (!ClientTestInput.selected("sphereEdgeCrossing")) return
		withTestWorld {
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val play = SystemDimensions.play(galaxy.system(galaxy.home))
			val earth = play.bodies.single { it.body?.overworld == true }
			val ratio = SphereFrames.ratio(play, earth)
			val edge = earth.reach * ratio
			val sphereKey = SphereFrames.key(galaxy.home.id, earth.path)
			command("gamemode spectator @a")
			command("astronautics planet orbit ${earth.path}")
			for (i in 0 until 100) {
				if (computeOnClient { it.level?.dimension() } == sphereKey) break
				waitTick()
			}
			command("execute in ${sphereKey.location()} run tp @p ${edge - EDGE_INSIDE} 0 0")
			waitTicks(40)
			fun sections(): Int = computeOnClient {
				ClientWorldLoader.getClientWorlds().filter { SpaceDimensions.isSpace(it) }.sumOf { level ->
					((ClientWorldLoader.getWorldRenderer(level.dimension()) as? IEWorldRenderer)?.ip_getBuiltChunkStorage() as? ImmPtlViewArea)?.managedSectionNum ?: 0
				}
			}
			var most = sections()
			for (i in 0 until 200) {
				runOnClient { PlayerOrientation.setVelocity(it.player!!, Vec3(EDGE_OUT, 0.0, 0.0)) }
				waitTick()
				most = maxOf(most, sections())
				if (computeOnClient { it.level!!.dimension() } != sphereKey) break
			}
			val outKey = computeOnClient { it.level!!.dimension() }
			val (at, moving) = computeOnClient { it.player!!.position() to PlayerOrientation.velocity(it.player!!) }
			fun earthNow(): Pair<Vec3, Vec3> = computeOnClient { mc ->
				val r = DoubleArray(3)
				val v = DoubleArray(3)
				SphereFrames.origin(galaxy, LocalFrames::clientFrame, sphereKey, SystemBodies.seconds(mc.level!!), r, v)
				Vec3(r[0], r[1], r[2]) to Vec3(v[0], v[1], v[2]).scale(1.0 / 20.0)
			}
			val (earthAt, earthV) = earthNow()
			CreateAstronautics.LOGGER.info("Sphere edge crossing: out to {} at {} ({} from Earth, its reach {}) moving {} (Earth {})", outKey.location(), at,
				at.distanceTo(earthAt), earth.reach, moving, earthV)
			check(SystemDimensions.starOf(outKey) == galaxy.home.id) { "not in home's system: ${outKey.location()}" }
			check(at.distanceTo(earthAt) in earth.reach..earth.reach + 2.0) { "came out ${at.distanceTo(earthAt)} from Earth, its reach ${earth.reach}" }
			// (Back in: Earth's motion and a little more toward it, each tick.)
			for (i in 0 until 200) {
				val (_, v) = earthNow()
				runOnClient { PlayerOrientation.setVelocity(it.player!!, v.add(-EDGE_IN, 0.0, 0.0)) }
				waitTick()
				most = maxOf(most, sections())
				if (computeOnClient { it.level!!.dimension() } == sphereKey) break
			}
			waitTicks(5)
			val backKey = computeOnClient { it.level!!.dimension() }
			val back = computeOnClient { it.player!!.position() }
			CreateAstronautics.LOGGER.info("Sphere edge crossing: back in {} at {} ({} from Earth, its edge {}); space's chunk sections at most {}", backKey.location(), back,
				back.length(), edge, most)
			check(backKey == sphereKey) { "not back in Earth's sphere: ${backKey.location()}" }
			check(back.length() in edge - 400.0..edge) { "back in ${back.length()} from Earth, its edge $edge" }
			check(most == 0) { "$most chunk sections in space's view areas" }
		}
	}

	/**
	 * Fast flight (a fast ship's, a warp's: [FAST] blocks a tick, a new chunk every tick) through space for [FAST_TICKS]:
	 * Immersive Portals' view areas (every level's, ImmPtlViewArea) hold at most [MOST_SECTIONS] chunk sections between
	 * them (ViewAreaChurnMixin: its limit, and a grid's more made before they're purged), not a new view distance's grid
	 * each tick kept 20 s; and the GL buffer names in use stay under half [MESA_SPLIT] (Mesa 26 keeps its ids straight
	 * below it: past it, a crash as the window closes; half, as names are handed out with gaps), by a buffer made each 20
	 * ticks: Mesa gives the lowest free name.
	 */
	@ClientGameTest
	fun ClientGameTestContext.fastFlightBoundsSections() {
		if (!ClientTestInput.selected("fastFlightBoundsSections")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics space enter")
			for (i in 0 until 100) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTick()
			}
			waitTicks(40)
			/** The sections every level's view area holds. */
			fun sections(): Int = computeOnClient {
				ClientWorldLoader.getClientWorlds().sumOf { level ->
					((ClientWorldLoader.getWorldRenderer(level.dimension()) as? IEWorldRenderer)?.ip_getBuiltChunkStorage() as? ImmPtlViewArea)?.managedSectionNum ?: 0
				}
			}
			/** The lowest free GL buffer name (a buffer made and deleted): about how many are in use. */
			fun freeName(): Long = computeOnClient { val id = GL15.glGenBuffers(); GL15.glDeleteBuffers(id); Integer.toUnsignedLong(id) }
			var highestName = freeName()
			val before = sections()
			var most = before
			// (Away from the star: out along +x, never near its boundary.)
			val started = System.nanoTime()
			for (i in 0 until FAST_TICKS) {
				runOnClient { it.player!!.deltaMovement = Vec3(FAST, 0.0, 0.0) }
				waitTick()
				val now = sections()
				most = maxOf(most, now)
				if (i % 20 == 0) {
					val name = freeName()
					highestName = maxOf(highestName, name)
					CreateAstronautics.LOGGER.info("Fast flight: tick {}, {} s, at x {}, {} chunk sections, lowest free buffer name {}", i, (System.nanoTime() - started) / 1e9,
						computeOnClient { it.player!!.x }, now, name)
				}
			}
			runOnClient { it.player!!.deltaMovement = Vec3.ZERO }
			CreateAstronautics.LOGGER.info("Fast flight: {} chunk sections before, {} at most in {} ticks at {} blocks a tick; lowest free buffer name at most {}", before, most, FAST_TICKS, FAST, highestName)
			check(most <= MOST_SECTIONS) { "$most chunk sections managed at once (most allowed $MOST_SECTIONS)" }
			check(highestName < MESA_SPLIT / 2) { "GL buffer names reached $highestName (Mesa splits its ids at $MESA_SPLIT)" }
		}
	}

	private companion object {
		const val EDGE_INSIDE = 20.0
		const val EDGE_OUT = 4.0
		const val EDGE_IN = 0.02
		const val FAST = 64.0
		const val FAST_TICKS = 200
		const val MOST_SECTIONS = 130_000
		const val MESA_SPLIT = 0x400000L
	}
}
