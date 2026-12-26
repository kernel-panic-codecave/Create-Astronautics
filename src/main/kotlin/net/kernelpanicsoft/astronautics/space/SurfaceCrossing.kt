package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.EntityTickEvent
import org.joml.Matrix3d
import org.joml.Quaterniond
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * The planet ↔ space boundary (docs/space.md): over a planet's globe, its shell ([shellHeight] over it: its surface's
 * top plane over its sea, so a height's the same either side) is its surface's top plane ([top]: its lowest stable
 * orbit, far over its build height: launch, flight and entry are the surface's, only orbit's in a frame). Over the
 * shell everything's in a frame (LocalFrames) falling through the body's map; under the plane, on the surface. Going down, a thing or a ship in a frame whose place from the body's centre (the frame's
 * origin's, in true blocks, and its own in it) has gone in through the shell comes out under the plane at the map's
 * place under it; going up through the plane, it comes out in a frame over the shell there (one near, or a new one:
 * FrameCrossing.frameFor). Each thing over a planet carries its own chart of the planet's map ([GlobeChart], started at
 * the true place under it as it arrives, as its client's globe is): where it comes down is the map's place under it,
 * what the globe showed. Its motion and look go through the shell's east, north and up there, which are the plane's
 * +x, −z and +y (a player's frame turned so, PlayerOrientation, so it keeps its look and motion as its own), its motion
 * over the ground kept ([ground]: the globe turns, the surface level doesn't; a player's told the change, its client
 * keeping its motion). It arrives [PAST] blocks beyond the other side, so nothing flickers back; the far side's loaded
 * ahead as it nears ([WARM]). A ship's moved whole, its riders with it, when its middle's crossed (the boundary's in
 * the empty sky: nothing there to meet as it jumps).
 */
object SurfaceCrossing {
	/** A top plane's height where the level's no planet's (whose own is its orbit boundary: [top]), over its build height. */
	const val PLANE = 384

	/** How far over [surface]'s globe its shell is (blocks): its top plane over its sea, so a height's the same either side. */
	fun shellHeight(surface: Level): Double = (top(surface) - surface.seaLevel).toDouble()

	/** Each body's shell's height over its globe (by its map), once its surface's known ([shellHeight]). */
	private val shellHeights = java.util.concurrent.ConcurrentHashMap<ResourceKey<Level>, Double>()

	/** [map]'s body's shell's height over its globe, its surface [surface] (looked for once). */
	fun shellHeight(map: ResourceKey<Level>, surface: () -> Level?): Double? =
		shellHeights[map] ?: surface()?.let { shellHeight(it) }?.also { shellHeights[map] = it }

	/** How far over its build height a surface's top plane is at least (a level taller than most). */
	private const val PLANE_OVER_BUILD = 64

	/** How far under the shell a thing's taken to have gone, at most (blocks): a tick's fall, and more. */
	private const val MOST_DEPTH = 64.0

	/** How far past the other side a thing arrives (blocks). */
	private const val PAST = 2.0

	/** How far ahead of the boundary the other side's loaded (blocks). */
	private const val WARM = 48.0

	/** Each thing's chart, over the body whose map it's in (by the map). */
	private class Tracked(val map: ResourceKey<Level>, val chart: GlobeChart)

	private val charts = WeakHashMap<Entity, Tracked>()

	/** Each ship's chart, likewise. */
	private val shipCharts = HashMap<java.util.UUID, Tracked>()

	/** [entity]'s chart, if it's over a planet and has one (for tests). */
	fun chartOf(entity: Entity): GlobeChart? {
		val level = entity.level()
		val frame = (if (level is ServerLevel) LocalFrames.frame(level.server, level.dimension()) else LocalFrames.clientFrame(level.dimension())) ?: return null
		return charts[entity]?.takeIf { it.map == frame.parent }?.chart
	}

	/** Things through the shell waiting for where they'll come out to load, since when (their level's game time). */
	private val waiting = WeakHashMap<Entity, Long>()

	/** How long a thing waits for where it'll come out to load (ticks) before it's sent on regardless. */
	private const val MOST_WAIT_TICKS = 100L

	/** How soon before a thing crosses down (ticks) where it'll come out is warmed, and how often while it nears it. */
	private const val WARM_LEAD_TICKS = 100.0
	private const val WARM_EVERY = 5L

	/**
	 * A surface's top plane's height: a planet's, its lowest stable orbit over its sea (PlanetGravity.boundary: under it,
	 * flight's on the surface, over it in a frame); any other's, [PLANE] (or [PLANE_OVER_BUILD] over a taller level's
	 * build height).
	 */
	fun top(level: Level): Int = PlanetGravity.of(level)?.let { it.sea + it.boundary.roundToInt() }
		?: maxOf(PLANE, level.maxBuildHeight + PLANE_OVER_BUILD)

	/**
	 * A frame over a body with ground: the frame, its body and its system, its map's grid, the shell's radius (true
	 * blocks), and the body's star.
	 */
	private class Over(val frame: LocalFrames.Frame, val system: PlaySystem, val body: PlayBody, val star: Long, val grid: Double, val shell: Double)

	private fun over(level: ServerLevel): Over? {
		val frame = LocalFrames.frame(level.server, level.dimension()) ?: return null
		val (star, _) = SphereFrames.mapOf(frame.parent) ?: return null
		val galaxy = GalaxyWorld.of(level.server)
		val (system, body) = SphereFrames.body(galaxy, frame.parent) ?: return null
		val shell = SphereFrames.shell(level.server, star, body) ?: return null
		return Over(frame, system, body, star, Grid.scale(galaxy, frame.parent), shell)
	}

	/** Where [local] (moving [motion], a tick) in [over]'s frame is from its body's centre at [t] (true blocks), and how it moves (a tick). */
	private fun fromCentre(over: Over, t: Double, local: Vec3, motion: Vec3): Pair<Vec3, Vec3> {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		over.frame.at(t, r, v)
		return Vec3(r[0] * over.grid + local.x, r[1] * over.grid + local.y, r[2] * over.grid + local.z) to
			Vec3(v[0] * over.grid / 20.0 + motion.x, v[1] * over.grid / 20.0 + motion.y, v[2] * over.grid / 20.0 + motion.z)
	}

	fun cross(event: EntityTickEvent.Pre) {
		val entity = event.entity
		val level = entity.level() as? ServerLevel ?: return
		if (entity is qouteall.imm_ptl.core.portal.Portal || entity.isPassenger || entity.isRemoved) return
		// (Aboard a ship, the ship carries it.)
		if (dev.ryanhcode.sable.Sable.HELPER.getContaining(level, entity.x, entity.z) != null) return
		// (A player's place this tick kept, after this tick's crossing's worked out from last tick's.)
		if (entity is ServerPlayer) {
			try {
				crossOne(entity, level)
			} finally {
				lastPlace[entity] = entity.level().dimension() to entity.position()
			}
			return
		}
		crossOne(entity, level)
	}

	private fun crossOne(entity: Entity, level: ServerLevel) {
		over(level)?.let { return down(entity, level, it) }
		up(entity, level)
	}

	/**
	 * Where a thing over [over]'s body at [centre] (from its centre, true blocks) comes out on its surface: the surface,
	 * the place (its height as far under the plane as it's gone under the shell), and the turn there (the shell's
	 * axes to the plane's) as its [chart] has it, the planet turned [spin].
	 */
	private fun downTo(server: net.minecraft.server.MinecraftServer, over: Over, centre: Vec3, chart: GlobeChart, spin: Double): Triple<ServerLevel, Vec3, Matrix3d>? {
		val surface = PlanetSurfaces.surface(server, over.star, over.body.body ?: return null) ?: return null
		val shape = GlobeMaps.shapeOf(over.body)
		val x = shape.centreX - shape.half + chart.u * shape.side
		val z = shape.centreZ - shape.halfZ + chart.v * shape.sideZ
		// (As far under the plane as it's gone under the shell; one found deeper than a crossing makes (put there), just
		// under the plane, not out of the world.)
		val depth = (over.shell - centre.length()).coerceAtMost(MOST_DEPTH)
		val frame = DoubleArray(9).also { chart.frame(spin, it) }
		return Triple(surface, Vec3(x, top(surface) - depth - PAST, z), shellToPlane(frame))
	}

	/** In a frame over a planet: its chart carried along, and through the shell if it's gone in. */
	private fun down(entity: Entity, level: ServerLevel, over: Over) {
		val t = SystemBodies.seconds(level)
		val spin = SphereFrames.spin(over.system, over.body, t)
		val halfHeight = entity.bbHeight / 2.0
		val (centre, velocity) = fromCentre(over, t, entity.position().add(0.0, halfHeight, 0.0), motion(entity))
		val r = centre.length()
		// (Its chart kept as long as it's over the planet, however far: started again nearer, it'd come down elsewhere than
		// its globe, carried all the way, shows under it.)
		val chart = follow(charts, entity, over, centre, spin)
		if (r > over.shell + WARM_LEAD_TICKS * maxOf(velocity.length(), 1.0) + WARM) return
		if (velocity.dot(centre) >= 0.0) return
		// (How soon it reaches the shell, straight in at its speed inward.)
		val inward = -velocity.dot(centre) / r
		if (r > over.shell && (inward <= 0.0 || (r - over.shell) / inward > WARM_LEAD_TICKS)) return
		if (r > over.shell) {
			// (Where it'll come out, warmed ahead: the place it'll be over as the planet's turned when it gets there (its
			// chart carried on along its path), so it barely moves as it nears: one chunk asked for, not a new one each
			// tick as the ground turns under it.)
			val ahead = (r - over.shell) / inward
			val at = centre.add(velocity.scale(ahead))
			val then = chart.copy().also { it.follow(doubleArrayOf(at.x, at.y, at.z), SphereFrames.spin(over.system, over.body, t + ahead / 20.0)) }
			if (level.gameTime % WARM_EVERY == 0L) downTo(level.server, over, at, then, spin)?.let { (surface, there, _) -> Throats.warm(surface, there, wait = false) }
			return
		}
		val (surface, there, toSurface) = downTo(level.server, over, centre, chart, spin) ?: return
		// (Not a player (its client moves it): through only once where it'll come out's loaded, or it's waited long; it
		// carries on falling meanwhile.)
		if (entity !is ServerPlayer && !surface.chunkSource.hasChunk(Mth.floor(there.x) shr 4, Mth.floor(there.z) shr 4)) {
			val since = waiting.getOrPut(entity) { level.gameTime }
			if (level.gameTime - since < MOST_WAIT_TICKS) {
				Throats.warm(surface, there, wait = false)
				return
			}
		}
		waiting.remove(entity)
		// (Its motion over the ground under it: the ground's turning with the planet taken off.)
		val spinning = ground(centre, SphereFrames.day(over.body))
		val overGround = velocity.subtract(spinning)
		val moved = Throats.send(entity, surface, there, halfHeight, along(toSurface, overGround), along(toSurface, entity.lookAngle))
		// (A player keeps its own motion (its client's): the change is told it, along the surface's axes.)
		if (entity is ServerPlayer) PlayerOrientation.turn(entity, Quaterniond().setFromNormalized(toSurface), surface.dimension(),
			along(toSurface, overGround).subtract(along(toSurface, motion(entity))))
		charts.remove(moved)
	}

	/**
	 * Where a thing on [level] (a planet's surface) at [centre] comes out over the shell if it's gone up through the
	 * plane: its body's map, its place from the body's centre (true blocks), the turn (the plane's axes to the shell's
	 * there), and its chart started there; null if [level]'s no surface.
	 */
	private fun upTo(level: ServerLevel, centre: Vec3): UpTo? {
		val (star, galaxyBody) = PlanetSurfaces.bodyOf(level.server, level.dimension()) ?: return null
		val map = SphereFrames.mapKey(star, galaxyBody.path)
		val (system, body) = SphereFrames.body(GalaxyWorld.of(level.server), map) ?: return null
		val shape = GlobeMaps.shapeOf(body)
		val chart = GlobeChart(shape.globe).also { it.startAt((centre.x - (shape.centreX - shape.half)) / shape.side, (centre.z - (shape.centreZ - shape.halfZ)) / shape.sideZ) }
		val spin = SphereFrames.spin(system, body, SystemBodies.seconds(level))
		val frame = DoubleArray(9).also { chart.frame(spin, it) }
		val r = SphereFrames.trueRadius(body) + shellHeight(level) + (centre.y - top(level)) + PAST
		return UpTo(map, body, Vec3(frame[0] * r, frame[1] * r, frame[2] * r), shellToPlane(frame).transpose(), chart)
	}

	private class UpTo(val map: ResourceKey<Level>, val body: PlayBody, val at: Vec3, val toShell: Matrix3d, val chart: GlobeChart)

	/** [at] (from [map]'s body's centre, true blocks) moving [moving] (a second) in a frame there: the frame, its level, and the place and motion in it. */
	private fun intoFrame(server: net.minecraft.server.MinecraftServer, map: ResourceKey<Level>, at: Vec3, moving: Vec3): FrameAt {
		val galaxy = GalaxyWorld.of(server)
		val grid = Grid.scale(galaxy, map)
		val r = doubleArrayOf(at.x / grid, at.y / grid, at.z / grid)
		val v = doubleArrayOf(moving.x / grid, moving.y / grid, moving.z / grid)
		val (frame, level) = FrameCrossing.frameFor(server, map, r, v)
		val (local, relative) = FrameCrossing.local(galaxy, frame, r, v, LocalFrames.now(server))
		return FrameAt(frame, level, local, relative)
	}

	private class FrameAt(val frame: LocalFrames.Frame, val level: ServerLevel, val at: Vec3, val moving: Vec3)

	/** On a planet's surface: out through its top plane into a frame over the shell, if it's gone up through it. */
	private fun up(entity: Entity, level: ServerLevel) {
		val halfHeight = entity.bbHeight / 2.0
		val centre = entity.position().add(0.0, halfHeight, 0.0)
		val top = top(level)
		if (centre.y < top) return
		val velocity = motion(entity)
		if (velocity.y <= 0.0) return
		val up = upTo(level, centre) ?: return
		// (Its motion over the ground, and the ground's turning with the planet put back: a second's.)
		val spinning = ground(up.at, SphereFrames.day(up.body))
		val moving = along(up.toShell, velocity).add(spinning).scale(20.0)
		val into = intoFrame(level.server, up.map, up.at, moving)
		val moved = Throats.send(entity, into.level, into.at, halfHeight, into.moving.scale(1.0 / 20.0), along(up.toShell, entity.lookAngle))
		if (entity is ServerPlayer) PlayerOrientation.turn(entity, Quaterniond().setFromNormalized(up.toShell), into.level.dimension(),
			into.moving.scale(1.0 / 20.0).subtract(along(up.toShell, velocity)))
		charts[moved] = Tracked(up.map, up.chart)
	}

	/** A thing's chart over [over]'s body, carried to [centre] (from its centre), started there if it's just come. */
	private fun <K> follow(map: MutableMap<K, Tracked>, key: K, over: Over, centre: Vec3, spin: Double): GlobeChart {
		val tracked = map[key]?.takeIf { it.map == over.frame.parent } ?: Tracked(over.frame.parent, GlobeChart(GlobeMaps.shapeOf(over.body).globe)).also { map[key] = it }
		tracked.chart.follow(doubleArrayOf(centre.x, centre.y, centre.z), spin)
		return tracked.chart
	}

	/**
	 * Ships across the shell, whole (their riders and what's aboard with them: Aeronautics' move): one in a frame over
	 * a planet whose middle's gone in through the shell, down onto the surface; one on a surface whose middle's gone up
	 * through the plane, up into a frame over the shell. Its velocity's carried as a thing's is, the ground's motion
	 * taken off or put back; a player standing aboard (not seated: a seat's camera is the ship's) has its frame turned
	 * as the ship is.
	 */
	private fun ships(server: net.minecraft.server.MinecraftServer) {
		val seen = HashSet<java.util.UUID>()
		for (level in server.allLevels.toList()) {
			val ships = LocalFrames.ships(level)
			if (ships.isEmpty()) continue
			val over = over(level)
			val surface = over == null && PlanetSurfaces.bodyOf(server, level.dimension()) != null
			if (over == null && !surface) continue
			val t = SystemBodies.seconds(level)
			for (ship in ships) {
				seen += ship.uniqueId
				val handle = RigidBodyHandle.of(ship) ?: continue
				val pose = ship.logicalPose().position()
				val p = Vec3(pose.x(), pose.y(), pose.z())
				val lv = handle.getLinearVelocity(org.joml.Vector3d())
				val v = Vec3(lv.x, lv.y, lv.z)
				if (over != null) shipDown(level, over, ship, handle, p, v, t) else shipUp(level, ship, handle, p, v)
			}
		}
		shipCharts.keys.retainAll(seen)
		if (server.tickCount % SYNC_EVERY == 0) sync(server)
	}

	/**
	 * A player's chart as the server has it (its ship's, aboard one: what it'll cross by), over planet [path] of star
	 * [star], in [level]: its globe's to be drawn by (client/space/Globes), so where it comes down is what it saw there.
	 */
	@kotlinx.serialization.Serializable
	data class Chart(val star: Long, val path: String, val level: String, val u: Double, val v: Double, val s: List<Double>, val e: List<Double>) :
		net.kernelpanicsoft.archie.networking.ClientboundPacket {
		override fun handleOnClient(context: net.kernelpanicsoft.archie.networking.IPacketContext) { told = this }

		/** It as a chart. */
		fun chart(): GlobeChart = GlobeChart().also { it.take(u, v, s.toDoubleArray(), e.toDoubleArray()) }
	}

	/** On the client: the last [Chart] it was told. */
	@Volatile
	var told: Chart? = null

	/** How often players are told their charts (ticks). */
	private const val SYNC_EVERY = 10

	private fun sync(server: net.minecraft.server.MinecraftServer) {
		for (player in server.playerList.players) {
			val level = player.serverLevel()
			val parent = LocalFrames.frame(server, level.dimension())?.parent ?: continue
			val (star, path) = SphereFrames.mapOf(parent) ?: continue
			val vehicle = player.vehicle
			val ship = if (vehicle != null) dev.ryanhcode.sable.Sable.HELPER.getContaining(level, vehicle.x, vehicle.z)?.uniqueId
				else LocalFrames.ships(level).firstOrNull { qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge.worldAabb(it).inflate(4.0).contains(player.position()) }?.uniqueId
			val tracked = (ship?.let { shipCharts[it] } ?: charts[player])?.takeIf { it.map == parent && it.chart.started } ?: continue
			val c = tracked.chart
			// (A ground that folds: its client's is the same whatever way it came.)
			if (c.globe != null) continue
			net.kernelpanicsoft.astronautics.network.AstronauticsNetwork.toPlayer(player, Chart(star, path, level.dimension().location().toString(), c.u, c.v, c.s.toList(), c.e.toList()))
		}
	}

	private fun shipDown(level: ServerLevel, over: Over, ship: dev.ryanhcode.sable.sublevel.ServerSubLevel, handle: RigidBodyHandle, p: Vec3, v: Vec3, t: Double) {
		val spin = SphereFrames.spin(over.system, over.body, t)
		val (centre, velocity) = fromCentre(over, t, p, v.scale(1.0 / 20.0))
		val r = centre.length()
		val chart = follow(shipCharts, ship.uniqueId, over, centre, spin)
		if (r > over.shell + WARM_LEAD_TICKS * maxOf(velocity.length(), 1.0) + WARM) return
		if (r > over.shell) {
			if (velocity.dot(centre) < 0.0 && level.gameTime % WARM_EVERY == 0L) {
				val ahead = (r - over.shell) / (-velocity.dot(centre) / r)
				val at = centre.add(velocity.scale(ahead))
				val then = chart.copy().also { it.follow(doubleArrayOf(at.x, at.y, at.z), SphereFrames.spin(over.system, over.body, t + ahead / 20.0)) }
				if (ahead < WARM_LEAD_TICKS) downTo(level.server, over, at, then, spin)?.let { (surface, there, _) -> Throats.warm(surface, there, wait = false) }
			}
			return
		}
		val (surface, there, toSurface) = downTo(level.server, over, centre, chart, spin) ?: return
		val overGround = velocity.subtract(ground(centre, SphereFrames.day(over.body)))
		moveShip(ship, handle, level, surface, there, toSurface, along(toSurface, overGround).scale(20.0))
		shipCharts.remove(ship.uniqueId)
	}

	private fun shipUp(level: ServerLevel, ship: dev.ryanhcode.sable.sublevel.ServerSubLevel, handle: RigidBodyHandle, p: Vec3, v: Vec3) {
		if (p.y < top(level) || v.y <= 0.0) return
		val up = upTo(level, p) ?: return
		val moving = along(up.toShell, v.scale(1.0 / 20.0)).add(ground(up.at, SphereFrames.day(up.body))).scale(20.0)
		val into = intoFrame(level.server, up.map, up.at, moving)
		moveShip(ship, handle, level, into.level, into.at, up.toShell, into.moving)
		shipCharts[ship.uniqueId] = Tracked(up.map, up.chart)
	}

	/** [ship] whole from [from] into [to] at [at], turned [turn] (its axes there), moving [velocity] (a second); its standing players' frames turned with it. */
	private fun moveShip(ship: dev.ryanhcode.sable.sublevel.ServerSubLevel, handle: RigidBodyHandle, from: ServerLevel, to: ServerLevel, at: Vec3, turn: Matrix3d, velocity: Vec3) {
		val q = Quaterniond().setFromNormalized(turn)
		val box = qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge.worldAabb(ship).inflate(4.0)
		val aboard = from.players().filter { !it.isPassenger && box.contains(it.position()) }
		Throats.warm(to, at)
		val spin = handle.getAngularVelocity(org.joml.Vector3d()).also { turn.transform(it) }
		val moved = qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge.moveThroughPortal(ship, from, to, at, q,
			qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge.Velocity(org.joml.Vector3d(velocity.x, velocity.y, velocity.z), spin))
		if (moved == null) return net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.warn("Crossing: ship {} couldn't be moved from {}", ship.uniqueId, from.dimension().location())
		for (player in aboard) if (player.level() === to) PlayerOrientation.turn(player, q, to.dimension())
		crossings++
		net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Crossing: ship {} from {} into {} at {} moving {}", ship.uniqueId, from.dimension().location(), to.dimension().location(), at, velocity)
	}

	/** How many ships have crossed (since the game started): for tests. */
	@Volatile
	var crossings = 0
		private set

	/** Where each player was last tick (their level and place), for their motion. */
	private val lastPlace = WeakHashMap<ServerPlayer, Pair<ResourceKey<Level>, Vec3>>()

	/**
	 * [entity]'s motion along its level's axes, blocks a tick: a player's from where it was last tick (its client moves
	 * it: the server's own velocity and old place for it don't follow).
	 */
	fun motion(entity: Entity): Vec3 {
		if (entity !is ServerPlayer) return PlayerOrientation.velocity(entity)
		val (level, then) = lastPlace[entity] ?: return Vec3.ZERO
		return if (level == entity.level().dimension()) entity.position().subtract(then) else Vec3.ZERO
	}

	fun shellToPlane(frame: DoubleArray): Matrix3d = Matrix3d().apply {
		setRow(0, frame[3], frame[4], frame[5])
		setRow(1, frame[0], frame[1], frame[2])
		setRow(2, -frame[6], -frame[7], -frame[8])
	}

	/**
	 * How fast the ground turning with its planet moves at [at] (from the planet's centre, the sphere's axes), blocks a
	 * tick: ω × r, ω north (the planet turns east) at a turn a [day] (seconds).
	 */
	fun ground(at: Vec3, day: Double): Vec3 {
		val omega = 2.0 * Math.PI / day / 20.0
		return Vec3(omega * at.z, 0.0, -omega * at.x)
	}

	private fun along(m: Matrix3d, v: Vec3): Vec3 = org.joml.Vector3d(v.x, v.y, v.z).let { m.transform(it); Vec3(it.x, it.y, it.z) }

	fun init() {
		NeoForge.EVENT_BUS.addListener(::cross)
		NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.tick.ServerTickEvent.Post> { ships(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { charts.clear(); shipCharts.clear(); lastPlace.clear(); shellHeights.clear() }
	}
}
