package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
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
import java.lang.Long.toHexString

/**
 * Star systems as dimensions (`system/<star id>`): a system at a playable scale, [BLOCKS_PER_AU] (disproportionate, as
 * KSP's: far bigger than its true size at its cell's scale, its planets' globes bigger still), round its star at the
 * centre. In the star's cell the system's [boundary] is a sphere of the same size round the star, an unscaled portal
 * into the system's dimension: fly into it and you're in the system at the same place and speed; fly out of the
 * system's own sphere and you're back in the cell. (Unscaled: through a scaled one Immersive Portals' view of the far
 * side moves as many times faster as it's scaled, and builds a new area of chunk sections every frame.) Both made (and
 * the system's dimension) when a player nears the star ([APPROACH] boundaries away).
 */
object SystemDimensions {
	/** A system's scale: blocks per astronomical unit (its biggest boundary, [MOST_AU], 500 000 blocks: well inside a cell). */
	const val BLOCKS_PER_AU = 2_000.0

	/** Astronomical units in a light year. */
	const val AU_PER_LY = 63_241.077

	/** A system's boundary: its farthest orbit or belt this many times over, within [LEAST_AU]..[MOST_AU]. */
	private const val MARGIN = 1.5
	private const val LEAST_AU = 5.0
	private const val MOST_AU = 250.0

	/** How near the star (in boundaries) a player comes before its system's made. */
	private const val APPROACH = 3.0

	/** The boundary spheres' tag. */
	const val TAG = "create_astronautics:system_boundary"

	/** Star [id]'s system's dimension key. */
	fun key(id: Long): ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("system/${toHexString(id)}"))

	/** The star whose system [key] is the dimension of, or null if it's no system's. */
	fun starOf(key: ResourceKey<Level>): Long? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith("system/")) return null
		return parseUnsignedLong(id.path.substringAfter('/'), 16)
	}

	/** How far [system]'s boundary is from its star (AU). */
	fun extent(system: StarSystem): Double {
		val orbits = system.planets.maxOfOrNull { it.orbit.a * (1.0 + it.orbit.e) } ?: 0.0
		val belts = system.belts.maxOfOrNull { it.outer } ?: 0.0
		return (MARGIN * maxOf(orbits, belts)).coerceIn(LEAST_AU, MOST_AU)
	}

	/** The boundary's radius (blocks), in the star's cell and in the system's dimension alike. */
	fun boundary(system: StarSystem): Double = extent(system) * BLOCKS_PER_AU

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
