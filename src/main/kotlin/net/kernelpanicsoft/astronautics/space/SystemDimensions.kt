package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StarSystem
import net.kernelpanicsoft.astronautics.portal.SpherePortalShape
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import java.lang.Long.parseUnsignedLong
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt
import java.lang.Long.toHexString

/**
 * Star systems (`system/<star id>`), laid out for play ([play]: PlaySystem, docs/space.md) round their stars: maps, not
 * places (docs/space.md: frames): what's in a system's space is in a frame (LocalFrames) falling through it, and a frame
 * crosses its [boundary] between its star's cell and it by their grids (Grid), its star at both's origin. A system's key
 * names its map; its level's made only where something still asks for one ([level]: tests, for now).
 */
object SystemDimensions {

	/** A system's boundary at least (blocks): room round a star with no planets. */
	private const val LEAST_BOUNDARY = 20_000.0

	/** Each galaxy's systems as laid out for play, by star. */
	private val plays: MutableMap<Galaxy, MutableMap<Long, PlaySystem>> = Collections.synchronizedMap(WeakHashMap())

	/** How near the star (in boundaries) a player comes before its system's made. */
	private const val APPROACH = 3.0

	/** The boundary spheres' tag. */
	const val TAG = "astronautics:system_boundary"

	/** Star [id]'s system's dimension key. */
	fun key(id: Long): ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("system/${toHexString(id)}"))

	/** The star whose system [key] is the dimension of, or null if it's no system's. */
	fun starOf(key: ResourceKey<Level>): Long? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith("system/")) return null
		return parseUnsignedLong(id.path.substringAfter('/'), 16)
	}

	/** Light's speed in space (true blocks a second): real. */
	const val LIGHT = 3.0e8

	/**
	 * [system] laid out for play, true (PlaySystem: PlayScale.trueLayout; docs/space.md, real proportions) in its map's
	 * grid (SphereFrames.SYSTEM_GRID), the same on server and client.
	 */
	fun play(system: StarSystem): PlaySystem {
		val galaxy = system.galaxy
		val ofGalaxy = synchronized(plays) { plays.getOrPut(galaxy) { ConcurrentHashMap() } }
		return ofGalaxy.compute(system.star.id) { _, was ->
			// (Another once its star's died, and as each of its planets is struck.)
			was?.takeIf { it.system.star.kind === system.star.kind && it.system.stage == system.stage && it.system.loosed.equals(system.loosed) } ?: lay(system)
		}!!
	}

	/** [play]'s, made anew and not kept: for a system as it's no longer. */
	fun lay(system: StarSystem): PlaySystem = PlaySystem(system, PlayScale(blocksPerAu = Grid.AU / SphereFrames.SYSTEM_GRID, earthGlobe = Grid.EARTH_RADIUS / SphereFrames.SYSTEM_GRID,
		surfaceGravity = SphereFrames.SYSTEM_GRAVITY, c = LIGHT / SphereFrames.SYSTEM_GRID, helio = SphereFrames.HELIO,
		trueLayout = true, grid = SphereFrames.SYSTEM_GRID))

	/** The boundary's radius (its map's blocks): its play layout's (its farthest orbit, with a margin). */
	fun boundary(system: StarSystem): Double = maxOf(play(system).boundary, LEAST_BOUNDARY)

	/** Star [id]'s system's level, made if it isn't yet. */
	fun level(server: MinecraftServer, id: Long): ServerLevel =
		DynamicDimensions.getOrCreate(server, key(id)) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }
}
