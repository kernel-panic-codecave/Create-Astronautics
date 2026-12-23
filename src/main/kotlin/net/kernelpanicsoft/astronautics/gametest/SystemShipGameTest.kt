package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import kotlin.math.floor
import kotlin.math.sqrt

/** Sable ships in space: weightless (SpaceGravityMixin), carried by their frames across a star system's boundary, and across a planet's shell whole. */
@Suppress("unused")
class SystemShipGameTest {
	/**
	 * A ship (a 3 × 3 × 3 block of iron) in a local frame (LocalFrames, at true size) in home's system's map, [START] of
	 * its blocks inside its boundary going out at [SPEED] of them a second: the frame passes into the star's cell (its
	 * place and velocity by the two maps' grids), the ship still in it at its origin. Then flown back in, half as fast
	 * again relative to the frame (its true speed in it: the system's times its grid's scale), till the frame's recentred
	 * on it (its velocity taken into the frame's orbit): it comes back into the system, the ship again near its origin.
	 */
	@GameTest(template = SMALL, batch = "relativity_space_ships", timeoutTicks = 800)
	fun GameTestHelper.frameCarriesShipAcrossSystemBoundary() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		lateinit var cellKey: ResourceKey<Level>
		lateinit var systemKey: ResourceKey<Level>
		var tick = 0
		var stage = 0
		var crossedAt = 0
		var failure: String? = null
		val before = LocalFrames.recentreDistance

		fun ships() = SubLevelContainer.getContainer(inside)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()

		fun finish() {
			LocalFrames.recentreDistance = before
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			LocalFrames.remove(server, frame.id)
			removeAll(server, made)
		}

		fun check(what: String) {
			val ship = ships().singleOrNull()
			val at = ship?.let { IPSableBridge.worldAabb(it).center }
			CreateAstronautics.LOGGER.info("Frame crossing ({}): frame in {}, ship at {}", what, frame.parent.location(), at)
			if (at == null) failure = "$what: ${ships().size} ships in the frame, not one"
			else if (at.length() > 24.0) failure = "$what: the ship's $at from the frame's origin"
		}

		onEachTick {
			tick++
			if (stage == 3) return@onEachTick
			if (tick > 760) {
				failure = "the frame didn't cross (stage $stage): in ${frame.parent.location()}"
				finish()
				stage = 3
			}
			if (stage == 3) {
				assertTrue(false, failure ?: "")
				return@onEachTick
			}
			if (tick == 1) {
				clearHomeSystem(server)
				for (f in LocalFrames.frames(server).toList()) LocalFrames.remove(server, f.id)
			}
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				val id = galaxy.home.id
				cellKey = SpaceDimensions.key(galaxy, id)
				systemKey = SystemDimensions.key(id)
				made += cellKey
				made += systemKey
				val r = SystemDimensions.boundary(galaxy.system(galaxy.home))
				// (Just inside its boundary, in the system's map, going out.)
				val (f, l) = LocalFrames.make(server, systemKey, doubleArrayOf(r - START, 0.0, 0.0), doubleArrayOf(SPEED, 0.0, 0.0))
				frame = f
				inside = l
				LocalFrames.recentreDistance = 16.0
				for (x in -8..8) for (z in -8..8) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val blocks = ArrayList<BlockPos>()
				for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) BlockPos(dx, dy, dz).also { inside.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(inside, BlockPos.ZERO, blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			if (tick <= 3) return@onEachTick
			when (stage) {
				0 -> if (frame.parent == cellKey) {
					check("in the cell")
					crossedAt = tick
					stage = 1
				}
				1 -> {
					// (Flown back in till the frame's recentred on it: its way then in. In it at true size: the system's speed
					// times its grid's scale, half as fast again as the frame went out.)
					val v = DoubleArray(3)
					frame.at(LocalFrames.now(server), null, v)
					if (v[0] < 0.0) stage = 2
					else ships().forEach { fly(it, -1.5 * SPEED * net.kernelpanicsoft.astronautics.space.Grid.scale(GalaxyWorld.of(server), systemKey)) }
				}
				2 -> if (frame.parent == systemKey) {
					check("back in the system")
					CreateAstronautics.LOGGER.info("Frame crossing: in {} ticks, out {} later", crossedAt, tick - crossedAt)
					finish()
					stage = 3
					assertTrue(failure == null, failure ?: "")
					succeed()
				}
			}
		}
	}

	/**
	 * Ships through a planet's boundary (SurfaceCrossing: moved whole), with Earth: a 3 × 3 × 3 block of iron in a frame
	 * over its shell, flown straight in at [SHELL_SPEED] blocks a second, at the equator over its map's middle (so it
	 * comes down near the overworld's origin, where Sable moves ships), comes out just under the overworld's top plane at
	 * the map's place it was over, still coming down as fast and 3 blocks across; and one flown straight up from under
	 * the top plane comes out in a frame just over the shell over that place's own latitude and longitude, going out.
	 * (Places and motions over the shell from Earth's centre: a frame's origin's and its own in it.)
	 */
	@GameTest(template = SMALL, batch = "relativity_space_shell_ship", timeoutTicks = 600)
	fun GameTestHelper.shipThroughTheShell() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val earth = play.bodies.single { it.body?.overworld == true }
		val sf = net.kernelpanicsoft.astronautics.space.SphereFrames
		val frames = net.kernelpanicsoft.astronautics.space.LocalFrames
		val map = sf.mapKey(galaxy.home.id, earth.path)
		val grid = net.kernelpanicsoft.astronautics.space.Grid.scale(galaxy, map)
		val overworld = server.overworld()
		val shape = net.kernelpanicsoft.astronautics.space.GlobeMaps.shapeOf(earth)
		val shell = net.kernelpanicsoft.astronautics.space.SphereFrames.trueRadius(earth) + net.kernelpanicsoft.astronautics.space.SurfaceCrossing.shellHeight(overworld)
		val top = net.kernelpanicsoft.astronautics.space.SurfaceCrossing.top(overworld).toDouble()
		val forced = ArrayList<Pair<ServerLevel, ChunkPos>>()
		fun force(level: ServerLevel, at: Vec3) {
			val c = ChunkPos(BlockPos.containing(at))
			if (forced.none { it.first === level && it.second == c }) { level.setChunkForced(c.x, c.z, true); forced += level to c }
		}
		fun ships(level: ServerLevel) = SubLevelContainer.getContainer(level)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
		fun build(level: ServerLevel, at: BlockPos): BoundingBox3i {
			val blocks = ArrayList<BlockPos>()
			for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) at.offset(dx, dy, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
			SubLevelAssemblyHelper.assembleBlocks(level, at, blocks, BoundingBox3i(blocks.first(), blocks.last()))
			return BoundingBox3i(blocks.first(), blocks.last())
		}
		/** [c] (moving [v], a second) in [level] (a frame in Earth's map) from Earth's centre, and how it moves. */
		fun fromCentre(level: ServerLevel, c: Vec3, v: Vector3d): Pair<Vec3, Vec3> {
			val f = frames.frame(server, level.dimension())!!
			val r = DoubleArray(3)
			val w = DoubleArray(3)
			f.at(SystemBodies.seconds(level), r, w)
			return Vec3(r[0] * grid + c.x, r[1] * grid + c.y, r[2] * grid + c.z) to Vec3(w[0] * grid + v.x, w[1] * grid + v.y, w[2] * grid + v.z)
		}
		fun earthFrames() = frames.frames(server).filter { it.parent == map }.mapNotNull { server.getLevel(it.key) }
		/** The map's place under [at] (from Earth's centre: its own latitude and longitude), the planet turned as at play time [t]. */
		fun under(at: Vec3, t: Double): Pair<Double, Double> {
			val own = net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart.toPlanet(doubleArrayOf(at.x, at.y, at.z), net.kernelpanicsoft.astronautics.space.SphereFrames.spin(play, earth, t))
			val l = sqrt(own[0] * own[0] + own[1] * own[1] + own[2] * own[2])
			val u = -kotlin.math.atan2(own[2], own[0]) / (2 * Math.PI)
			return (u - floor(u)) to (0.5 - kotlin.math.asin(own[1] / l) / Math.PI)
		}
		val way = DoubleArray(3).also { net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart.wayAt(0.5, 0.5, sf.spin(play, earth, SystemBodies.seconds(overworld)), it) }
			.let { Vec3(it[0], it[1], it[2]) }
		// (A frame 20 over the shell there, at rest in Earth's map for now (its pull barely moves it in the test's seconds).)
		val start = way.scale(shell + 20.0)
		val (_, inFrame) = frames.make(server, map, doubleArrayOf(start.x / grid, start.y / grid, start.z / grid), DoubleArray(3))
		for (k in -4..40) force(inFrame, way.scale(-k.toDouble()))
		// (Built in the build height, then moved up under the top plane (over the build height: nothing's built there).)
		val builtAt = BlockPos(64, 200, 64)
		val upFrom = BlockPos(64, (top - 8.0).toInt(), 64)
		var raised = false
		// (When it was first found through, and how it was moving then: its motion over the ground read some ticks on,
		// once it's settled from its crossing.)
		var arrivedAt = -1
		var arrivedMoving = Vector3d()
		for (dx in -1..1) for (dz in -1..1) force(overworld, Vec3(64.0 + 16 * dx, 0.0, 64.0 + 16 * dz))
		var tick = 0
		var stage = 0
		var lastUnder: Pair<Double, Double>? = null
		var lastUnderAtArrival: Pair<Double, Double>? = null
		var boxAtArrival: net.minecraft.world.phys.AABB? = null
		var leftAt = Double.NaN
		val problems = ArrayList<String>()
		fun finish() {
			for (level in earthFrames() + overworld) for (ship in ships(level)) {
				val c = IPSableBridge.worldAabb(ship).center
				if (level !== overworld || (kotlin.math.abs(c.y - top) < 64.0 && kotlin.math.abs(c.x) < shape.half)) SubLevelContainer.getContainer(level)?.removeSubLevel(ship, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED)
			}
			for ((level, c) in forced) if (server.getLevel(level.dimension()) === level) level.setChunkForced(c.x, c.z, false)
			for (f in frames.frames(server).filter { it.parent == map }.toList()) frames.remove(server, f.id)
			assertTrue(problems.isEmpty(), problems.joinToString("; "))
			succeed()
		}
		onEachTick {
			tick++
			when (stage) {
				0 -> if (tick == 3) {
					build(inFrame, BlockPos.ZERO)
					stage = 1
				}
				1 -> {
					val ship = ships(inFrame).singleOrNull()
					if (ship != null) {
						val (c, _) = fromCentre(inFrame, IPSableBridge.worldAabb(ship).center, Vector3d())
						lastUnder = under(c, SystemBodies.seconds(inFrame))
						// (Where it'll come down loaded: under where it'll cross, the globe turned on till then (a ship handed
						// into an unloaded chunk is put away).)
						val ahead = ((c.length() - shell) / (SHELL_SPEED / 20.0)).coerceAtLeast(0.0)
						for (extra in 0..20 step 4) {
							val (fu, fw) = under(c.normalize().scale(shell), SystemBodies.seconds(inFrame) + (ahead + extra) / 20.0)
							force(overworld, Vec3(shape.centreX - shape.half + fu * shape.side, 0.0, shape.centreZ - shape.halfZ + fw * shape.sideZ))
						}
						fly(ship, way.scale(-SHELL_SPEED))
						if (tick > 300) { problems += "the ship never went down: at ${c.length()} from the centre"; finish(); stage = 9 }
						return@onEachTick
					}
					val down = ships(overworld).firstOrNull { IPSableBridge.worldAabb(it).center.let { c -> c.y > top - 64.0 && c.y < top + 8.0 } } ?: return@onEachTick
					if (arrivedAt < 0) {
						arrivedAt = tick
						arrivedMoving = RigidBodyHandle.of(down as ServerSubLevel)?.getLinearVelocity(Vector3d()) ?: Vector3d()
						lastUnderAtArrival = lastUnder
						boxAtArrival = IPSableBridge.worldAabb(down)
					}
					if (tick < arrivedAt + 12) return@onEachTick
					val box = boxAtArrival!!
					val v = RigidBodyHandle.of(down as ServerSubLevel)?.getLinearVelocity(Vector3d()) ?: Vector3d()
					val (u, w) = lastUnderAtArrival ?: (0.5 to 0.5)
					val x = shape.centreX - shape.half + u * shape.side
					val z = shape.centreZ - shape.halfZ + w * shape.sideZ
					CreateAstronautics.LOGGER.info("Ship down through the shell: under ({}, {}), to ({}, {}); came out at {} ({} × {} × {}) moving {}, then {} at {}", u, w, x, z, box.center, box.xsize, box.ysize, box.zsize, arrivedMoving, v, IPSableBridge.worldAabb(down).center)
					// (Off by the tick it was read before crossing: the ground turns some 12 blocks a tick at Earth's equator.)
					if (kotlin.math.abs(box.center.x - x) > 300.0 || kotlin.math.abs(box.center.z - z) > 300.0) problems += "came down at ${box.center}, not by ($x, $z)"
					// (Found once its landing's loaded, a second or so after crossing, falling since.)
					if (box.center.y > top || box.center.y < top - 64.0) problems += "came down at y ${box.center.y}, not just under the top plane ($top)"
					// (Down as fast as it came in, and over the ground, which turned under it, drifting west (−x) at its speed.)
					val groundSpeed = 20.0 * net.kernelpanicsoft.astronautics.space.SurfaceCrossing.ground(way.scale(shell), net.kernelpanicsoft.astronautics.space.SphereFrames.day(earth)).length()
					if (arrivedMoving.y > -0.5 * SHELL_SPEED) problems += "came down moving $arrivedMoving, not down"
					if (kotlin.math.abs(v.x + groundSpeed) > 0.4 * groundSpeed) problems += "came down moving $v, not drifting west at $groundSpeed with the ground"
					// (Whole, and turned as the ground there is to space: built square to space's axes, it's as far round from the
					// ground's as the place is round the planet's axis, whatever the hour.)
					val turned = 3.0 * (kotlin.math.abs(way.x) + kotlin.math.abs(way.z))
					if (kotlin.math.abs(box.xsize - turned) > 0.3 || kotlin.math.abs(box.ysize - turned) > 0.3 || kotlin.math.abs(box.zsize - 3.0) > 0.3)
						problems += "came down ${box.xsize} × ${box.ysize} × ${box.zsize} across, not $turned × $turned × 3 (its three, turned with the ground)"
					SubLevelContainer.getContainer(overworld)?.removeSubLevel(down, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED)
					build(overworld, builtAt)
					arrivedAt = -1
					stage = 2
				}
				2 -> {
					if (!raised) {
						val built = ships(overworld).firstOrNull { IPSableBridge.worldAabb(it).center.distanceTo(Vec3.atCenterOf(builtAt)) < 8.0 } ?: return@onEachTick
						RigidBodyHandle.of(built as ServerSubLevel)?.teleport(Vector3d(upFrom.x + 0.5, upFrom.y + 0.5, upFrom.z + 0.5), org.joml.Quaterniond())
							?: return@onEachTick
						raised = true
						return@onEachTick
					}
					val rising = ships(overworld).firstOrNull { IPSableBridge.worldAabb(it).center.let { c -> c.distanceTo(Vec3.atCenterOf(upFrom)) < 64.0 } }
					if (rising != null) {
						fly(rising, Vec3(0.0, SHELL_SPEED, 0.0))
						leftAt = SystemBodies.seconds(overworld)
						if (tick > 560) { problems += "the ship never went up: at ${IPSableBridge.worldAabb(rising).center}"; finish(); stage = 9 }
						return@onEachTick
					}
					val there = earthFrames().firstOrNull { ships(it).isNotEmpty() } ?: return@onEachTick
					val out = ships(there).first()
					if (arrivedAt < 0) arrivedAt = tick
					if (tick < arrivedAt + 12) return@onEachTick
					val (c, moving) = fromCentre(there, IPSableBridge.worldAabb(out).center,
						RigidBodyHandle.of(out as ServerSubLevel)?.getLinearVelocity(Vector3d()) ?: Vector3d())
					val u = (upFrom.x + 0.5 - (shape.centreX - shape.half)) / shape.side
					val w = (upFrom.z + 0.5 - (shape.centreZ - shape.halfZ)) / shape.sideZ
					// (Over the ground it left: read now, the planet as turned now (it's gone round with the ground since).)
					val now = SystemBodies.seconds(there)
					val (au, aw) = under(c, now)
					CreateAstronautics.LOGGER.info("Ship up through the plane: map ({}, {}); came out at {} over ({}, {}), {} from the centre, moving {}", u, w, c, au, aw, c.length(), moving)
					// (Where it should be, on the shell, the planet as turned now.)
					val should = DoubleArray(3).also { net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart.wayAt(u, w, sf.spin(play, earth, now), it) }
					val off = Vec3(should[0], should[1], should[2]).scale(c.length()).distanceTo(c)
					// (Off by its own drift over the ground since, a few blocks a tick.)
					if (off > 150.0) problems += "came out over ($au, $aw), $off blocks from over ($u, $w)"
					if (c.length() < shell || c.length() > shell + 16.0) problems += "came out ${c.length()} from the centre, not just over the shell ($shell)"
					// (Carried east with the ground it left: across the way out, it moves as the ground there does. (Along it, the
					// planet's pull has been slowing it since.))
					val out3 = c.normalize()
					val across = moving.subtract(out3.scale(moving.dot(out3)))
					val groundThere = net.kernelpanicsoft.astronautics.space.SurfaceCrossing.ground(c, net.kernelpanicsoft.astronautics.space.SphereFrames.day(earth)).scale(20.0)
					if (across.distanceTo(groundThere) > 0.3 * groundThere.length()) problems += "came out moving $moving, across the way out $across, not the ground's $groundThere"
					finish()
					stage = 9
				}
			}
		}
	}

	/** [ship]'s velocity held at [v] blocks a second (an impulse, along its own axes: its mass times the change). */
	private fun fly(ship: SubLevel, v: Vec3) {
		val handle = RigidBodyHandle.of(ship as ServerSubLevel) ?: return
		val mass = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: return
		val now = handle.getLinearVelocity(Vector3d())
		handle.applyLinearAndAngularImpulse(ship.logicalPose().transformNormalInverse(Vector3d(v.x - now.x, v.y - now.y, v.z - now.z).mul(mass)), Vector3d(), true)
	}

	/** [ship]'s velocity held at [vx] blocks a second along x (an impulse, along its own axes: its mass times the change). */
	private fun fly(ship: SubLevel, vx: Double) {
		val handle = RigidBodyHandle.of(ship as ServerSubLevel) ?: return
		val mass = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: return
		val v = handle.getLinearVelocity(Vector3d())
		handle.applyLinearAndAngularImpulse(ship.logicalPose().transformNormalInverse(Vector3d(vx - v.x, -v.y, -v.z).mul(mass)), Vector3d(), true)
	}

	/**
	 * A ship (a 3 × 3 × 3 block of iron) put in home's cell, far from its system's boundary, and let be: after [FLOAT_TICKS]
	 * it hasn't fallen or drifted (space has no gravity), its speed under [STILL] blocks a second.
	 */
	@GameTest(template = SMALL, batch = "relativity_space_weightless", timeoutTicks = 200)
	fun GameTestHelper.shipFloatsInSpace() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var cell: ServerLevel
		lateinit var start: Vec3
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				cell = SpaceDimensions.level(server, galaxy, galaxy.home.id)
				made += cell.dimension()
				// (Twice the boundary out: no system made, no patch.)
				val x0 = floor(2.0 * SystemDimensions.boundary(galaxy.system(galaxy.home))).toInt()
				for (x in (x0 shr 4) - 1..(x0 shr 4) + 1) for (z in -1..1) { cell.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in -1..1) BlockPos(x0 + dx, dy, dz).also { cell.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(cell, BlockPos(x0 + 1, 1, 0), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			// (Where it is once Sable's placed it: a few ticks on.)
			if (tick == 8) start = SubLevelContainer.getContainer(cell)!!.allSubLevels.single().let { IPSableBridge.worldAabb(it).center }
			if (tick == 8 + FLOAT_TICKS) {
				val ships = SubLevelContainer.getContainer(cell)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
				val ship = ships.singleOrNull()
				val at = ship?.let { IPSableBridge.worldAabb(it).center }
				val v = ship?.let { RigidBodyHandle.of(it)?.getLinearVelocity(Vector3d()) }
				CreateAstronautics.LOGGER.info("Ship in space: from {} to {} in {} ticks, velocity {}", start, at, FLOAT_TICKS, v)
				for (c in forced) cell.setChunkForced(c.x, c.z, false)
				removeAll(server, made)
				assertTrue(ship != null && at != null && v != null, "${ships.size} ships in the cell, not one with a body")
				assertTrue(v!!.length() < STILL, "the ship moves at $v")
				assertTrue(at!!.distanceTo(start) < 0.5, "the ship went from $start to $at")
				succeed()
			}
		}
	}

	/**
	 * A ship put in home's cell and moved 20 000 blocks down: still there after a second (Sable removes ships past its
	 * heights, −10 000 by default; in space, y is just a way, and none does: SpaceShipHeightMixin).
	 */
	@GameTest(template = SMALL, batch = "relativity_space_deep", timeoutTicks = 200)
	fun GameTestHelper.shipFarDownInSpaceStays() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var cell: ServerLevel
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				cell = SpaceDimensions.level(server, galaxy, galaxy.home.id)
				made += cell.dimension()
				val x0 = floor(2.0 * SystemDimensions.boundary(galaxy.system(galaxy.home))).toInt()
				for (x in (x0 shr 4) - 1..(x0 shr 4) + 1) for (z in -1..1) { cell.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in -1..1) BlockPos(x0 + dx, dy, dz).also { cell.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(cell, BlockPos(x0 + 1, 1, 0), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			if (tick == 8) {
				val ship = SubLevelContainer.getContainer(cell)!!.allSubLevels.single() as ServerSubLevel
				val at = ship.logicalPose().position()
				RigidBodyHandle.of(ship)!!.teleport(Vector3d(at.x(), DEEP, at.z()), org.joml.Quaterniond(ship.logicalPose().orientation()))
			}
			if (tick == 28) {
				val ships = SubLevelContainer.getContainer(cell)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
				val y = ships.singleOrNull()?.let { IPSableBridge.worldAabb(it).center.y }
				for (c in forced) cell.setChunkForced(c.x, c.z, false)
				removeAll(server, made)
				assertTrue(y != null && y < DEEP + 10.0, "${ships.size} ships left in the cell, at y $y, not one $DEEP down")
				succeed()
			}
		}
	}

	/**
	 * A ship put in home's cell 3 000 000 blocks out and set moving at [FAR_SPEED]: two seconds on, it's gone its 8
	 * blocks. Out there an f32 is a quarter of a block from the next, and a physics step's tenth of a block rounds away:
	 * the stock physics leaves it where it was (Sable's ships froze past ±500 000: logged, not failed); an f64 build moves
	 * it (-Dastronautics.physicsLibrary, PhysicsLibraryMixin; tools/ipa-rapier-f64), and is held to it.
	 */
	@GameTest(template = SMALL, batch = "relativity_space_far", timeoutTicks = 200)
	fun GameTestHelper.shipMovesFarOut() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var cell: ServerLevel
		lateinit var start: Vec3
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				cell = SpaceDimensions.level(server, galaxy, galaxy.home.id)
				made += cell.dimension()
				val x0 = FAR
				for (x in (x0 shr 4) - 1..(x0 shr 4) + 2) for (z in -1..1) { cell.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in -1..1) BlockPos(x0 + dx, dy, dz).also { cell.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(cell, BlockPos(x0 + 1, 1, 0), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			if (tick == 8) fly(SubLevelContainer.getContainer(cell)!!.allSubLevels.single(), Vec3(FAR_SPEED, 0.0, 0.0))
			if (tick == 10) start = IPSableBridge.worldAabb(SubLevelContainer.getContainer(cell)!!.allSubLevels.single()).center
			if (tick == 50) {
				val ship = SubLevelContainer.getContainer(cell)?.allSubLevels?.singleOrNull { !it.isRemoved }
				val at = ship?.let { IPSableBridge.worldAabb(it).center }
				val v = ship?.let { RigidBodyHandle.of(it)?.getLinearVelocity(Vector3d()) }
				CreateAstronautics.LOGGER.info("Ship far out: from {} to {} in 2 s, velocity {} (physics library {})", start, at, v, System.getProperty("astronautics.physicsLibrary.loaded") ?: "Immersive Portals' own")
				for (c in forced) cell.setChunkForced(c.x, c.z, false)
				removeAll(server, made)
				assertTrue(at != null, "the ship's gone")
				val moved = at!!.x - start.x
				// (Held to only with an f64 library: the stock one's f32 leaves it frozen out there, which is why ships
				// are kept near their level's origin (the planet's surface 1 000 000 across, frames in space).)
				if (System.getProperty("astronautics.physicsLibrary.loaded") != null)
					assertTrue(moved > 0.75 * FAR_SPEED * 2.0, "the ship went $moved blocks in 2 s at $FAR_SPEED blocks a second (velocity $v), $FAR out")
				succeed()
			}
		}
	}

	private companion object {
		/** How far out a ship's put (x), and how fast it's set moving (blocks a second): a step's move under half an f32's spacing there. */
		const val FAR = 3_000_000
		const val FAR_SPEED = 4.0

		/** How far down a ship's put in space (y), past Sable's −10 000. */
		const val DEEP = -20_000.0

		/** How fast a ship's flown through a planet's shell (blocks a second). */
		const val SHELL_SPEED = 10.0

		/** How far inside the boundary the ship starts (the system's blocks), and how fast its frame goes out (a second). */
		const val START = 1.0
		const val SPEED = 0.5

		/** How long a ship's let be, and the speed it's still under (blocks a second). */
		const val FLOAT_TICKS = 60
		const val STILL = 0.05
	}
}
