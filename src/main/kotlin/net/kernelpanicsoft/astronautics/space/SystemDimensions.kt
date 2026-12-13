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
 * Star systems as dimensions (`system/<star id>`): a system laid out for play ([play]: PlaySystem, docs/space.md;
 * disproportionate, as KSP's: far bigger than its true size at its cell's scale, its planets' globes bigger still), round
 * its star at the centre, fitted inside its cell ([room]). In the star's cell the system's [boundary] is a sphere of the same size round the star, an unscaled portal
 * into the system's dimension: fly into it and you're in the system at the same place and speed; fly out of the
 * system's own sphere and you're back in the cell. (Unscaled: through a scaled one Immersive Portals' view of the far
 * side moves as many times faster as it's scaled, and builds a new area of chunk sections every frame.) Both made (and
 * the system's dimension) when a player nears the star ([APPROACH] boundaries away).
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

	/** Makes the system boundary of [level]'s cell's star if [pos] (blocks) is near it: the system's dimension and both spheres. */
	fun approach(level: ServerLevel, pos: Vec3) {
		val id = SpaceDimensions.cellOf(level.dimension()) ?: return
		val galaxy = GalaxyWorld.of(level.server)
		if (id == StarId.CORE || galaxy.spaceCells.isInterstellar(id)) return
		val star = galaxy.star(id) ?: return
		val system = galaxy.system(star)
		val r = boundary(system)
		// (The star's at the cell's seed: its dimension's origin.)
		if (pos.length() > APPROACH * r) return
		val storage = GlobalPortalStorage.get(level)
		if (storage.data.any { it.portalTag == TAG }) return
		val inner = level(level.server, id)
		storage.addPortal(sphere(level, r, key(id), SpherePortalShape.INWARD))
		GlobalPortalStorage.get(inner).addPortal(sphere(inner, r, level.dimension(), SpherePortalShape.OUTWARD))
	}

	/** A sphere of [radius] round [level]'s origin leading to [there]'s origin (unscaled), crossed as [shape] is. */
	private fun sphere(level: ServerLevel, radius: Double, there: ResourceKey<Level>, shape: SpherePortalShape): Portal {
		val portal = AstronauticsEntities.CELL_FACE_PORTAL.get().create(level)!!
		portal.originPos = Vec3.ZERO
		portal.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), 2.0 * radius, 2.0 * radius)
		portal.portalShape = shape
		portal.setDestinationDimension(there)
		portal.setDestination(Vec3.ZERO)
		portal.portalTag = TAG
		portal.isInteractable = false
		return portal
	}
}
