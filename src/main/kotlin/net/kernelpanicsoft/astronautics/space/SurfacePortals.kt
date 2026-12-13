package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.portal.SpherePortalShape
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Matrix3d
import org.joml.Quaterniond
import org.joml.Vector3d
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import qouteall.q_misc_util.my_util.DQuaternion

/**
 * The view across a planet's boundary (docs/space.md): from its surface, space and what's in orbit through its
 * **ceiling** (one portal over the whole surface's rectangle at its top plane, facing down), fused (drawn over the day's
 * sky, not instead of it). From orbit there's no view through its shell: a sphere's ground is its globe's (and its
 * LOD's), nothing under the shell loaded or sent while the planet turns under it at hundreds of blocks a second; what's
 * here for a shell's view ([aim]'s, its cap shape) waits for what's near it (ships under the plane).
 *
 * A plane can't be laid rigidly on a sphere, so a view's aimed for its viewer ([aim]): its transform the boundary's map
 * at the place under them (the tangent mapping there: the plane's east, north and up to the shell's; their place to the
 * place over it on the other side): under the ceiling, by the surface's own map there (a chart started at that place,
 * as a thing coming up is). A client aims it for its camera, each frame and tick; the server for each player as it
 * works out what it sends them (ChunkVisibilityMixin). At the true size the plane and the shell agree to a fraction of a
 * block across a render distance.
 *
 * Made as a player comes to a planet with a surface, on it or in its sphere; kept. It doesn't carry anything yet:
 * things cross by SurfaceCrossing, ships by BoundaryPatches.
 */
object SurfacePortals {
	const val TAG = "astronautics:surface_view"

	/** How often (ticks) players are looked for at planets whose boundary's view isn't made yet. */
	private const val LOOK_EVERY = 20

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { if (it.server.tickCount % LOOK_EVERY == 0) approach(it.server) }
	}

	/** Whether [portal]'s a ceiling (over a surface; else a shell, round a globe). */
	fun isCeiling(portal: Portal): Boolean = portal.portalShape !is SpherePortalShape

	/** [level]'s views across its planet's boundary (its ceiling, or its shell). */
	fun views(level: Level): List<Portal> = GlobalPortalStorage.getGlobalPortals(level).filter { it.portalTag == TAG }

	/** The sphere of influence [portal]'s planet's boundary is in. */
	private fun sphereOf(portal: Portal): ResourceKey<Level> = if (isCeiling(portal)) portal.destDim else portal.level().dimension()

	/**
	 * [portal] aimed for a viewer at [at] (in its level): under a ceiling, by the surface's map there; over a shell, by
	 * [chart] (the viewer's own, carried to where it is now: [follow]).
	 */
	fun aim(portal: Portal, at: Vec3, chart: GlobeChart?) {
		val level = portal.level()
		val galaxy = (level as? ServerLevel)?.let { GalaxyWorld.of(it.server) } ?: GalaxyWorld.client ?: return
		val (system, body) = SphereFrames.body(galaxy, sphereOf(portal)) ?: return
		val view = portal as? SurfacePortal ?: return
		val plane = view.plane
		val shape = GlobeMaps.shapeOf(body)
		val shell = SphereFrames.trueRadius(body) + plane - view.sea
		val spin = SphereFrames.spin(system, body, SystemBodies.seconds(level))
		val frame = DoubleArray(9)
		val turn: Matrix3d
		val dest: Vec3
		if (isCeiling(portal)) {
			// (Over the place under it, by the surface's map: the shell's turn to the plane's there, undone.)
			val here = GlobeChart().also { it.startAt((at.x - (shape.centreX - shape.half)) / shape.side, (at.z - (shape.centreZ - shape.halfZ)) / shape.sideZ) }
			here.frame(spin, frame)
			turn = SurfaceCrossing.shellToPlane(frame).transpose()
			val over = Vec3(frame[0] * shell, frame[1] * shell, frame[2] * shell)
			dest = over.subtract(along(turn, Vec3(at.x, plane, at.z).subtract(portal.originPos)))
		} else {
			// (Under it, by its chart: the place on the plane there, the shell's turn to it.)
			val here = chart ?: GlobeChart().also { it.follow(doubleArrayOf(at.x, at.y, at.z), spin) }
			here.frame(spin, frame)
			turn = SurfaceCrossing.shellToPlane(frame)
			val under = Vec3(frame[0] * shell, frame[1] * shell, frame[2] * shell)
			val onPlane = Vec3(shape.centreX - shape.half + here.u * shape.side, plane, shape.centreZ - shape.halfZ + here.v * shape.sideZ)
			dest = onPlane.subtract(along(turn, under.subtract(portal.originPos)))
		}
		portal.setRotationTransformation(DQuaternion.fromMcQuaternion(Quaterniond().setFromNormalized(turn)))
		portal.setDestination(dest)
	}

	/** On the server: [player]'s level's views aimed for it (its eyes; over a shell, by its own chart: SurfaceCrossing). */
	@JvmStatic
	fun aimFor(player: ServerPlayer) {
		val views = views(player.level())
		if (views.isEmpty()) return
		val eye = player.eyePosition
		for (view in views) aim(view, eye, if (isCeiling(view)) null else SurfaceCrossing.chartOf(player)?.copy())
	}

	/** How far round the place across from a player its chunks are loaded through a view (chunks, at most). */
	private const val MOST_LOADED = 8

	/**
	 * On the server: the chunks across [player]'s level's views it's sent (as it's aimed them: [aimFor]), round the
	 * place straight across from it on the boundary, out to its load distance ([MOST_LOADED] at most), when it's within
	 * twice that of the boundary: so what it comes up to is there before it crosses, and sent. (Immersive
	 * Portals' own, round the place across from it at its own distance, reaches a few chunks: these views are for what's
	 * near the boundary.)
	 */
	@JvmStatic
	fun loaders(player: ServerPlayer, each: java.util.function.Consumer<qouteall.imm_ptl.core.chunk_loading.ChunkLoader>) {
		val radius = minOf(qouteall.imm_ptl.core.McHelper.getPlayerLoadDistance(player), MOST_LOADED)
		for (view in views(player.level())) {
			val p = player.position()
			// (Only near the boundary: within twice its load distance. Farther (low orbit, going round at a thousand blocks
			// a second), the ground under it would be made as fast, for nothing: it's the globe's from there.)
			if (view.getDistanceToNearestPointInPortal(p) > 2.0 * 16.0 * qouteall.imm_ptl.core.McHelper.getPlayerLoadDistance(player)) continue
			// (The place on the boundary straight across from it: under the ceiling, over it; over the shell, under it.)
			val onBoundary = if (isCeiling(view)) Vec3(p.x, (view as SurfacePortal).plane, p.z)
				else p.normalize().scale(view.width / 2.0)
			val across = view.transformPoint(onBoundary)
			each.accept(qouteall.imm_ptl.core.chunk_loading.ChunkLoader(view.destDim, net.minecraft.util.Mth.floor(across.x) shr 4, net.minecraft.util.Mth.floor(across.z) shr 4, radius))
		}
	}

	/** A client's chart over a shell: carried with its camera (started afresh in each sphere it's in). */
	private var clientChart: Pair<ResourceKey<Level>, GlobeChart>? = null

	/** On a client: [level]'s views aimed for its camera at [eye]. */
	fun aimForCamera(level: Level, eye: Vec3) {
		val views = views(level)
		if (views.isEmpty()) return
		for (view in views) {
			if (isCeiling(view)) { aim(view, eye, null); continue }
			val galaxy = GalaxyWorld.client ?: continue
			val (system, body) = SphereFrames.body(galaxy, level.dimension()) ?: continue
			val chart = clientChart?.takeIf { it.first == level.dimension() }?.second ?: GlobeChart().also { clientChart = level.dimension() to it }
			chart.follow(doubleArrayOf(eye.x, eye.y, eye.z), SphereFrames.spin(system, body, SystemBodies.seconds(level)))
			aim(view, eye, chart)
		}
	}

	private fun along(m: Matrix3d, v: Vec3): Vec3 = Vector3d(v.x, v.y, v.z).let { m.transform(it); Vec3(it.x, it.y, it.z) }

	/** Each player's planet's boundary's view made, if they're on a surface or in a sphere of influence with one. */
	private fun approach(server: MinecraftServer) {
		for (player in server.playerList.players) {
			val key = player.level().dimension()
			PlanetSurfaces.bodyOf(server, key)?.let { (star, body) -> make(server, star, body) }
			SphereFrames.anchorOf(key)?.let { (star, _) ->
				val body = SphereFrames.body(GalaxyWorld.of(server), key)?.second?.body ?: return@let
				make(server, star, body)
			}
		}
	}

	/**
	 * Star [star]'s [galaxyBody]'s ceiling, made if it has a surface and it isn't yet (or was at other heights); and no
	 * view through its shell (a sphere's ground is its globe's and LOD's: what's under a shell isn't sent; any made by
	 * an older build taken away).
	 */
	private fun make(server: MinecraftServer, star: Long, galaxyBody: Body) {
		if (!galaxyBody.overworld && !galaxyBody.nether && PlanetSurfaces.plan(server, star, galaxyBody) == null) return
		val surface = PlanetSurfaces.surface(server, star, galaxyBody) ?: return
		val plane = SurfaceCrossing.top(surface).toDouble()
		val sea = surface.seaLevel.toDouble()
		val sphere = SphereFrames.level(server, star, galaxyBody.path)
		if (GlobalPortalStorage.get(sphere).data.any { it.portalTag == TAG }) GlobalPortalStorage.get(sphere).removePortals { it.portalTag == TAG }
		// (Made already, at these heights: kept. Made at others (before the plane came down, say): made afresh.)
		val made = GlobalPortalStorage.get(surface).data.filter { it.portalTag == TAG }
		if (made.isNotEmpty() && made.all { it is SurfacePortal && it.plane == plane && it.sea == sea }) return
		if (made.isNotEmpty()) GlobalPortalStorage.get(surface).removePortals { it.portalTag == TAG }
		val (_, body) = SphereFrames.body(GalaxyWorld.of(server), sphere.dimension()) ?: return
		val shape = GlobeMaps.shapeOf(body)
		val ceiling = view(surface, Vec3(shape.centreX.toDouble(), plane, shape.centreZ.toDouble()), plane, sea, sphere.dimension())
		// (Its plane along x and z, facing down (x × z is −y): seen from under it.)
		ceiling.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0), shape.side.toDouble(), shape.sideZ.toDouble())
		aim(ceiling, ceiling.originPos, null)
		GlobalPortalStorage.get(surface).addPortal(ceiling)
		CreateAstronautics.LOGGER.info("Surface view: {}'s ceiling in {} at {} ({} × {})", body.name, surface.dimension().location(), plane, shape.side, shape.sideZ)
	}

	private fun view(level: ServerLevel, at: Vec3, plane: Double, sea: Double, to: ResourceKey<Level>): SurfacePortal {
		val portal = AstronauticsEntities.SURFACE_PORTAL.get().create(level)!!
		portal.originPos = at
		portal.plane = plane
		portal.sea = sea
		portal.setDestinationDimension(to)
		portal.setDestination(Vec3.ZERO)
		portal.portalTag = TAG
		portal.isInteractable = false
		portal.setTeleportable(false)
		portal.setFuseView(true)
		return portal
	}
}
