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
	/** How much of the way to its cell's nearest face a system's boundary may reach. */
	private const val ROOM_SHARE = 0.8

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

	/**
	 * [system] laid out for play (PlaySystem at the default PlayScale, fitted to its [room]; its planets' moons timed by
	 * their spheres of influence, which are at their true sizes, their pulls a rule: SphereFrames.timeScale), the same on
	 * server and client.
	 */
	fun play(system: StarSystem): PlaySystem {
		val galaxy = system.galaxy
		val ofGalaxy = synchronized(plays) { plays.getOrPut(galaxy) { ConcurrentHashMap() } }
		return ofGalaxy.computeIfAbsent(system.star.id) { PlaySystem(system, PlayScale(room = room(galaxy, it), sphereTime = SphereFrames::timeScale,
			rockyReach = SphereFrames.ROOM / SphereFrames.SYSTEM_GRID, surfaceGravity = SphereFrames.SYSTEM_GRAVITY, helio = SphereFrames.HELIO)) }
	}

	/**
	 * How far from star [id] its system may reach (blocks): [ROOM_SHARE] of the way to its cell's nearest face (the system
	 * and its cell are at one scale: its boundary an unscaled sphere in the cell).
	 */
	fun room(galaxy: Galaxy, id: Long): Double {
		val cell = galaxy.spaceCells.cell(id) ?: return Double.MAX_VALUE
		val c = cell.centre
		val nearest = cell.faces.minOfOrNull { (it.offset - (it.normal[0] * c[0] + it.normal[1] * c[1] + it.normal[2] * c[2])) / sqrt(it.normal[0] * it.normal[0] + it.normal[1] * it.normal[1] + it.normal[2] * it.normal[2]) }
			?: return Double.MAX_VALUE
		return ROOM_SHARE * nearest * SpaceDimensions.blocksPerLy(galaxy)
	}

	/** The boundary's radius (blocks), in the star's cell and in the system's dimension alike: its play layout's. */
	fun boundary(system: StarSystem): Double = maxOf(play(system).boundary, LEAST_BOUNDARY)

	/** Star [id]'s system's level, made if it isn't yet. */
	fun level(server: MinecraftServer, id: Long): ServerLevel =
		DynamicDimensions.getOrCreate(server, key(id)) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }
}
