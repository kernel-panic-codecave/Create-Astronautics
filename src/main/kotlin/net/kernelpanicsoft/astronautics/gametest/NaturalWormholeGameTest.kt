package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.RoundPassage
import net.kernelpanicsoft.astronautics.space.RiftPassage
import net.kernelpanicsoft.astronautics.space.Passage
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.hypot

/** Wormholes flown through by ships: natural ones (NaturalWormholes), and ones placed (throat.Throats). */
@Suppress("unused")
class NaturalWormholeGameTest {
	/** A ship (3 x 3 x 3 of iron) at the origin of [there]. */
	private fun ship(there: ServerLevel) {
		there.setChunkForced(0, 0, true)
		val blocks = ArrayList<BlockPos>()
		for (x in 0..2) for (y in 0..2) for (z in 0..2) BlockPos(x, y, z).also { there.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
		SubLevelAssemblyHelper.assembleBlocks(there, BlockPos(1, 1, 1), blocks, BoundingBox3i(blocks.first(), blocks.last()))
	}

	/** [ship] in [there] put at [at], upright (out of a throat it's turned any way: what's stood on it then would be half in it), going [velocity] (a second). */
	private fun send(there: ServerLevel, ship: ServerSubLevel, at: Vector3d, velocity: Vector3d) {
		for (x in -2..(at.x.toInt() shr 4) + 1) for (z in -1..1) there.setChunkForced(x, z, true)
		for (x in -3..3) for (z in -3..3) there.setChunkForced((at.x.toInt() shr 4) + x, (at.z.toInt() shr 4) + z, true)
		(SubLevelContainer.getContainer(there) as ServerSubLevelContainer).physicsSystem().pipeline.teleport(ship, at, Quaterniond())
		ship.updateLastPose()
		val body = RigidBodyHandle.of(ship)!!
		body.addLinearAndAngularVelocity(Vector3d(velocity).sub(body.getLinearVelocity(Vector3d())), Vector3d())
	}

	private fun remove(there: ServerLevel, ship: ServerSubLevel) =
		(SubLevelContainer.getContainer(there) as ServerSubLevelContainer).removeSubLevel(ship, SubLevelRemovalReason.REMOVED)

	private fun place(ship: ServerSubLevel) = Vector3d(ship.logicalPose().position())

	private fun going(ship: ServerSubLevel): Vector3d = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d())

	/** A small armour stand on [ship] (its middle within a block of it, or it's not aboard), going with it. */
	private fun stand(there: ServerLevel, ship: ServerSubLevel): UUID = place(ship).let { at ->
		val velocity = going(ship).let { Vec3(it.x, it.y, it.z) }
		ArmorStand(there, at.x, at.y + 1.6, at.z).also {
			it.entityData.set(ArmorStand.DATA_CLIENT_FLAGS, ArmorStand.CLIENT_FLAG_SMALL.toByte())
			it.refreshDimensions()
			it.deltaMovement = velocity.scale(1.0 / 20.0)
			there.addFreshEntity(it)
		}.uuid
	}

	private fun where(there: ServerLevel, stand: UUID): Vec3? = there.allEntities.firstOrNull { it.uuid == stand }?.position()

	private fun on(there: ServerLevel, stand: UUID, ship: ServerSubLevel): Boolean =
		// (All its entities, not those of loaded sections only: what's just arrived may be in one still loading.)
		there.allEntities.firstOrNull { it.uuid == stand }?.position()?.distanceTo(place(ship).let { Vec3(it.x, it.y, it.z) })?.let { it < 8.0 } == true

	/**
	 * Rocks round a mouth: with a ship going by one, it's a ship itself, kept to its rail; one a block's dug out of is off it for good, a
	 * ship like any other; and with nobody by, the rest are let go.
	 */
	@GameTest(template = SMALL, batch = "astronautics_debris", timeoutTicks = 700)
	fun GameTestHelper.rocksByAMouthAreShips() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.position(galaxy.home, 0.0)
		val (link, star) = galaxy.wormholes.near(home[0], home[1], home[2], 200.0).first()
		val mouth = LocalFrames.Mouth(link.id, star.id)
		val field = Debris.of(galaxy, mouth)!!
		val there = NaturalWormholes.by(server, link, star.id)!!
		val rock = field.rocks.filter { it.radius < 6.0 }.maxBy { it.radius }
		val at = Debris.turned(field, there.gameTime.toDouble()).transform(Vector3d(rock.at[0], rock.at[1], rock.at[2]))
		for (x in -4..4) for (z in -4..4) there.setChunkForced((at.x.toInt() shr 4) + x, (at.z.toInt() shr 4) + z, true)
		ship(there)
		val visitor = LocalFrames.ships(there).first().uniqueId
		var stage = 0
		var since = 0
		var tick = 0
		var worst = 0.0
		var dug: UUID? = null
		onEachTick {
			tick++
			val kept = Debris.kept(server, mouth)
			val ship = LocalFrames.ships(there).firstOrNull { it.uniqueId == visitor }
			assertTrue(ship != null) { "the visitor's gone, at stage $stage" }
			if (stage == 0) {
				if (tick < 20) return@onEachTick
				// (Above it, off the ring's plane, and slowly on.)
				send(there, ship!!, Vector3d(at.x, at.y + rock.radius + 25.0, at.z), Vector3d(0.0, 1.2, 0.0))
				stage = 1
				since = tick
			} else if (stage == 1) {
				val live = kept?.live?.get(rock.index)
				assertTrue(tick - since < 200) { "never a ship: ${kept?.live?.keys}" }
				if (live == null) { since = maxOf(since, tick - 199); return@onEachTick }
				stage = 2
				since = tick
			} else if (stage == 2) {
				val strayed = Debris.strayed(server, mouth, rock.index)
				assertTrue(strayed != null && kept!!.live[rock.index]?.loose == false) { "off its rail by itself: $strayed" }
				worst = maxOf(worst, strayed!!)
				if (tick - since < 80) return@onEachTick
				CreateAstronautics.LOGGER.info("Debris test: {} rocks, {} of them ships, at most {} off its rail in 80 ticks", field.rocks.size, kept!!.live.size, worst)
				assertTrue(worst < 0.1) { "$worst off its rail" }
				dug = kept.live[rock.index]!!.ship
				val body = LocalFrames.ships(there).first { it.uniqueId == dug }
				there.setBlock(body.plot.centerBlock, Blocks.AIR.defaultBlockState(), 3)
				stage = 3
				since = tick
			} else if (stage == 3) {
				if (tick - since < 5) return@onEachTick
				assertTrue(rock.index in kept!!.away && rock.index !in kept.live) { "still the ring's, dug into" }
				assertTrue(LocalFrames.ships(there).any { it.uniqueId == dug }) { "gone, dug into" }
				remove(there, LocalFrames.ships(there).first { it.uniqueId == dug })
				send(there, ship!!, Vector3d(0.0, 900.0, 0.0), Vector3d())
				stage = 4
				since = tick
			} else {
				assertTrue(tick - since < 100) { "never let go: ${kept!!.live.keys}" }
				if (kept!!.live.isNotEmpty()) return@onEachTick
				assertTrue(LocalFrames.ships(there).all { it.uniqueId == visitor }) { "rocks left" }
				remove(there, ship!!)
				LocalFrames.idOf(there.dimension())?.let { LocalFrames.remove(server, it) }
				succeed()
			}
		}
	}

	/**
	 * A ship in a frame 10,000 blocks from the nearest natural wormhole's mouth: the frame's by the mouth, the mouth at its
	 * origin, the ship where it was. Set going at the mouth, the frame goes into the throat with it, an armour stand on it,
	 * and out by the other star, the ship on that mouth's far side as fast as it came: all in the one frame. Taken away, the
	 * wormhole's let go.
	 */
	@GameTest(template = SMALL, batch = "astronautics_natural_wormhole", timeoutTicks = 700)
	fun GameTestHelper.aShipFliesThrough() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.position(galaxy.home, 0.0)
		val (link, star) = galaxy.wormholes.near(home[0], home[1], home[2], 200.0).first()
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		assertTrue(NaturalWormholes.at(galaxy, link, star.id, LocalFrames.now(server), r, v)) { "no orbit" }
		r[0] += FAR / SphereFrames.SYSTEM_GRID
		var (frame, there) = LocalFrames.make(server, SystemDimensions.key(star.id), r, v)
		ship(there)
		val own = LocalFrames.ships(there).first().uniqueId
		val radius = WormholePortal.MOUTH * link.throat
		val other = if (star.id == link.a) link.b else link.a
		var stage = 0
		var tick = 0
		var since = 0
		var stand: UUID? = null
		var gone = 0
		var seen = 0
		var over = false
		onEachTick {
			if (over) return@onEachTick
			tick++
			// (One of the rocks round the mouth in the same frame, heavier than it: it goes in in a frame of its own.)
			if (LocalFrames.ships(there).none { it.uniqueId == own }) LocalFrames.frames(server).firstNotNullOfOrNull { of ->
				server.getLevel(of.key)?.takeIf { LocalFrames.ships(it).any { ship -> ship.uniqueId == own } }?.let { of to it }
			}?.let { (of, level) ->
				CreateAstronautics.LOGGER.info("Natural wormhole test: the ship's from frame {} into {}", frame.id, of.id)
				frame = of
				there = level
			}
			val ship = LocalFrames.ships(there).firstOrNull { it.uniqueId == own }
			if (stage == 0) {
				assertTrue(tick < 200) { "never by the mouth: ${frame.mouth}, ${Wormholes.there(there)}" }
				if (ship == null || frame.mouth == null || Wormholes.mouths(there).isEmpty()) return@onEachTick
				val p = place(ship)
				CreateAstronautics.LOGGER.info("Natural wormhole test: throat {} by {}, ship by it at {}", link.throat, link.tunnel, p)
				assertTrue(p.distance(FAR, 0.0, 0.0) < 100.0) { "the ship's at $p by the mouth, not $FAR off" }
				// (Nearer, and off at it, a hair to one side: in the throat, so narrow, that's a good way round it.)
				send(there, ship, Vector3d(300.0, 0.5, 0.0), Vector3d(-SPEED, 0.0, 0.0))
				stage = 1
				since = tick
			} else if (stage == 1) {
				// (Between two frames, it's a moment in neither.)
				if (ship == null) { assertTrue(gone++ < 20) { "the ship's gone from its frame" }; return@onEachTick }
				gone = 0
				val p = place(ship)
				val u = going(ship)
				assertTrue(tick - since < 400) { "never through: at $p going $u in ${frame.parent.location()}" }
				if (stand == null && p.x < radius + 12.0) stand = stand(there, ship)
				val passage = frame.passage as RoundPassage?
				if (passage != null) {
					val place = passage.at(LocalFrames.now(server)).moved(p)
					val speed = place.with(u).speed
					if (seen++ % 10 == 0) CreateAstronautics.LOGGER.info("Natural wormhole test: in the throat at {} of {}, going {}, the ship at {} in its frame", place.along, passage.throat.halfLength, speed, p)
					assertTrue(speed > 0.95 * SPEED && speed < 1.05 * SPEED) { "in the throat going $speed" }
					assertTrue(Wormholes.mouths(there).isEmpty()) { "a mouth in the throat" }
					assertTrue(on(there, stand!!, ship)) { "the armour stand's not on it in the throat: ${there.allEntities.firstOrNull { it.uuid == stand }?.position()}, the ship at $p" }
				} else if (seen > 0) {
					CreateAstronautics.LOGGER.info("Natural wormhole test: through after {} ticks, {} of them in it, at {} going {}", tick - since, seen, p, u)
					assertTrue(frame.parent == SystemDimensions.key(other) && frame.mouth == LocalFrames.Mouth(link.id, other)) { "out in ${frame.parent.location()} by ${frame.mouth}" }
					assertTrue(on(there, stand!!, ship)) { "the armour stand's not on it: ${there.allEntities.firstOrNull { it.uuid == stand }?.position()}, the ship at $p" }
					// (In a little to one side of the middle, so round it a little and out so.)
					assertTrue(p.x < -0.8 * radius && p.length() < radius + 40.0) { "out at $p, not by the mouth's far side" }
					assertTrue(u.length() > 0.88 * SPEED && u.length() < 1.02 * SPEED && u.x < -0.75 * SPEED) { "out going $u" }
					stage = 2
				}
			} else if (stage == 2) {
				// (Its mouth awake at the other end, and it on its way.)
				if (Wormholes.mouths(there).isEmpty()) return@onEachTick
				assertTrue(place(ship!!).x < 0.0 && going(ship).x < 0.0) { "going back: at ${place(ship)}" }
				there.getEntity(stand!!)?.discard()
				remove(there, ship)
				stage = 3
				since = tick
			} else {
				val left = NaturalWormholes.made(server).any { it.link == link.id }
				// (A rock from round the mouth may have gone in after it: it's for that then, and stays.)
				if (left && tick - since >= 60 && LocalFrames.frames(server).any { of -> (of.passage?.link ?: of.mouth?.link) == link.id && server.getLevel(of.key)?.let { LocalFrames.ships(it).isNotEmpty() } == true }) {
					CreateAstronautics.LOGGER.info("Natural wormhole test: still there, for a rock gone in after the ship")
					over = true
					return@onEachTick succeed()
				}
				assertTrue(!left || tick - since < 60) { "the wormhole's still there with nothing by it" }
				if (!left) succeed()
			}
		}
	}

	/** A ship through a wormhole placed in a frame, from one mouth to the other, 160 blocks apart: into its throat's level and out, an armour stand on it. */
	@GameTest(template = SMALL, batch = "astronautics_placed_wormhole", timeoutTicks = 500)
	fun GameTestHelper.aShipThroughAPlacedOne() {
		val server = level.server
		val star = GalaxyWorld.of(server).home
		val (_, there) = LocalFrames.make(server, SystemDimensions.key(star.id), doubleArrayOf(3.0e5, 2.0e5, 0.0), DoubleArray(3))
		ship(there)
		val throat = 8.0
		val radius = WormholePortal.MOUTH * throat
		var tick = 0
		var stand: UUID? = null
		var inside: ServerLevel? = null
		var seen = false
		onEachTick {
			tick++
			val b = Vector3d(0.0, 0.0, 160.0)
			if (tick == 5) {
				for (x in -4..6) for (z in -2..12) there.setChunkForced(x, z, true)
				Wormholes.add(there, Wormholes.Wormhole(Vector3d(), b, throat, 0.0, length = 24.0))
				send(there, LocalFrames.ships(there).first(), Vector3d(70.0, 3.0, 0.0), Vector3d(-20.0, 0.0, 0.0))
			}
			if (tick < 6) return@onEachTick
			if (inside == null) inside = Wormholes.mouths(there).firstOrNull()?.let { server.getLevel(Throats.key(it.wormhole)) }
			assertTrue(tick < 480) { "never through: in the throat ${inside?.let { LocalFrames.ships(it).map(::place) }}, outside ${LocalFrames.ships(there).map(::place)}" }
			inside?.let { LocalFrames.ships(it).firstOrNull() }?.let { ship ->
				if (!seen) CreateAstronautics.LOGGER.info("Placed wormhole test: in the throat at {} going {}", place(ship), going(ship))
				seen = true
				assertTrue(on(inside!!, stand!!, ship)) { "the armour stand's at ${where(inside!!, stand!!) ?: where(there, stand!!)?.let { "$it still outside" }}, not on it in the throat, the ship at ${place(ship)}" }
			}
			val ship = LocalFrames.ships(there).firstOrNull() ?: return@onEachTick
			if (stand == null && place(ship).x < radius + 8.0) stand = stand(there, ship)
			if (!seen) return@onEachTick
			val rel = place(ship).sub(b)
			CreateAstronautics.LOGGER.info("Placed wormhole test: out at {} from the other mouth, going {}", rel, going(ship))
			assertTrue(rel.x < 0.0 && rel.length() < radius + 20.0) { "out at $rel from the other mouth, not by its far side" }
			assertTrue(going(ship).let { it.x < 0.0 && it.length() > 15.0 && it.length() < 21.0 }) { "out going ${going(ship)}" }
			assertTrue(on(there, stand!!, ship)) { "the armour stand's not on it" }
			there.getEntity(stand!!)?.discard()
			remove(there, ship)
			Wormholes.clear(there)
			LocalFrames.remove(server, LocalFrames.idOf(there.dimension())!!)
			succeed()
		}
	}

	/**
	 * The home system's tear to the End: a ship past its edge isn't taken; one gone in at a face and turned back in its throat is out by where it went in; one through it is
	 * over an island of the End's, where its throat leads from there, its frame let go; and back through from the End, by the Sun's end. As fast all the way, an armour stand on it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_end_rift", timeoutTicks = 2400)
	fun GameTestHelper.aShipThroughTheRiftAndBack() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val link = galaxy.wormholes.toTheEnd
		val throat = galaxy.wormholes.endThroat
		val rift = throat.rift
		val end = server.getLevel(Level.END)!!
		val centre = galaxy.wormholes.endPlace.let { Vector3d(it[0], it[1], it[2]) }
		// (Clear over an outer island, to come down on.)
		val ground = BlockPos.containing(centre.x, 0.0, centre.z).let { end.getChunk(it); end.getHeight(Heightmap.Types.MOTION_BLOCKING, it.x, it.z) }
		assertTrue(ground > end.minBuildHeight && centre.y - rift.reach - ground > 40.0 && hypot(centre.x, centre.z) > 1000.0) { "the End's end is at $centre, the ground under it at $ground" }
		fun axis(v: DoubleArray) = Vector3d(v[0], v[1], v[2])
		val normal = axis(rift.normal)
		fun level(p: DoubleArray) = Vector3d().fma(p[0], axis(rift.across)).fma(p[1], axis(rift.up)).fma(p[2], normal)
		/** A way straight in along its normal, near its middle, at A or B ([atB]), that leads out of the other end: where it goes in, which way, and where out. */
		fun way(atB: Boolean): Triple<Vector3d, Vector3d, Passage.Out> {
			fun out(x: Double, y: Double, side: Double, sunk: Double = 0.0): Triple<Vector3d, Vector3d, Passage.Out>? {
				val hit = rift.entered(doubleArrayOf(x, y, side * 2.0 * rift.reach), doubleArrayOf(x, y, 0.0)) ?: return null
				val v = Vector3d(normal).mul(-side * SPEED).sub(0.0, sunk, 0.0)
				return RiftPassage.into(link.id, throat, hit, atB, Vec3(v.x, v.y, v.z), Level.END, Level.END, 0.0).ahead(6.0)?.let { Triple(level(hit), v, it) }
			}
			// (One that those beside it lead the same way as, all round, sinking a little too, as the End's pull has it: it's not gone in at to a hair.)
			for (side in listOf(1.0, -1.0)) for (y in -6..6) for (x in -6..6) {
				fun through(dx: Double, dy: Double, sunk: Double) = out(2.0 * x + dx, 2.0 * y + dy, side, sunk)?.takeIf { it.third.atB != atB }
				val it = through(0.0, 0.0, 0.0) ?: continue
				if (listOf(0.0 to 0.0, 1.0 to 0.0, -1.0 to 0.0, 0.0 to 1.0, 0.0 to -1.0).all { (dx, dy) -> listOf(0.0, 2.0, 4.0).all { sunk -> through(dx, dy, sunk) != null } }) return it
			}
			throw GameTestAssertException("no way through it from ${if (atB) "the End" else "the Sun"}")
		}
		val out = way(false)
		val back = way(true)
		val there = NaturalWormholes.by(server, link, StarId.HOME)!!
		ship(there)
		// (A ship keeps its id wherever it goes: an earlier run's may be in the End still.)
		val id = LocalFrames.ships(there).first().uniqueId
		var stage = 0
		var tick = 0
		var since = 0
		var stand: UUID? = null
		var inside = 0
		var turned = false
		var fast = SPEED
		var due: Passage.Out? = null
		fun held() = LocalFrames.frames(server).mapNotNull { f -> server.getLevel(f.key)?.let { l -> LocalFrames.ships(l).firstOrNull { it.uniqueId == id }?.let { Triple(f, l, it) } } }.firstOrNull()
		/** In its throat: as fast, what's on it on it still. */
		fun within(frame: LocalFrames.Frame, l: ServerLevel, ship: ServerSubLevel) {
			val place = (frame.passage as RiftPassage).at(LocalFrames.now(server)).moved(place(ship)).with(going(ship))
			if (inside++ % 10 == 0) CreateAstronautics.LOGGER.info("Rift test: {} along its throat, going {}, the ship at {} in its frame", place.along, place.speed, place(ship))
			assertTrue(place.speed > 0.95 * fast && place.speed < 1.05 * fast) { "in the throat going ${place.speed}" }
			assertTrue(Wormholes.mouths(l).isEmpty()) { "a mouth in the throat" }
			stand?.let { assertTrue(on(l, it, ship)) { "the armour stand's not on it in the throat: ${where(l, it)}, the ship at ${place(ship)}, elsewhere ${LocalFrames.frames(server).mapNotNull { f -> server.getLevel(f.key)?.let { o -> where(o, it) } }}" } }
		}
		onEachTick {
			tick++
			assertTrue(tick - since < 500) { "stage $stage: ${held()?.let { (f, _, s) -> "at ${place(s)} going ${going(s)} in ${f.parent.location()}" }}, in the End ${LocalFrames.ships(end).map(::place)}" }
			val now = held()
			if (stage == 0) {
				if (tick < 20 || Wormholes.mouths(there).isEmpty()) return@onEachTick
				// (Past its edge first.)
				send(there, now!!.third, axis(rift.across).mul(rift.reach + 5.0).fma(20.0, normal), Vector3d(normal).mul(-SPEED))
				stage = 1
				since = tick
			} else if (stage == 1) {
				val (frame, l, s) = now ?: throw GameTestAssertException("taken past the tear's edge")
				assertTrue(frame.passage == null) { "taken past the tear's edge" }
				if (place(s).dot(normal) > -20.0) return@onEachTick
				send(l, s, Vector3d(out.first).fma(-40.0 / SPEED, out.second), out.second)
				stage = 2
				since = tick
			} else if (stage == 2) {
				// (In, and turned back a third of a second on; out by where it went in.)
				val (frame, l, s) = now ?: throw GameTestAssertException("gone, turning back")
				if (stand == null && !turned && place(s).distance(out.first) < 15.0) stand = stand(l, s)
				if (frame.passage != null) {
					within(frame, l, s)
					if (!turned && inside > 6) {
						// (In its frame it's at rest: twice as fast as that falls, the other way.)
						val v = (frame.passage as RiftPassage).at(LocalFrames.now(server)).velocity
						RigidBodyHandle.of(s)!!.addLinearAndAngularVelocity(Vector3d(v).mul(-2.0).sub(going(s)), Vector3d())
						turned = true
						// (Turned from under it: what's only standing on it isn't.)
						l.getEntity(stand!!)?.discard()
						stand = null
					}
				} else if (turned) {
					CreateAstronautics.LOGGER.info("Rift test: turned back, out at {}, in at {}, going {}", place(s), out.first, going(s))
					assertTrue(frame.parent == SystemDimensions.key(StarId.HOME) && place(s).distance(out.first) < 20.0) { "out at ${place(s)}, in at ${out.first}" }
					assertTrue(going(s).dot(out.second) < 0.0) { "out going ${going(s)}" }
					send(l, s, Vector3d(out.first).fma(-40.0 / SPEED, out.second), out.second)
					inside = 0
					stage = 3
					since = tick
				}
			} else if (stage == 3) {
				now?.let { (frame, l, s) ->
					if (stand == null && place(s).distance(out.first) < 15.0) stand = stand(l, s)
					if (frame.passage != null) within(frame, l, s)
				}
				val ship = LocalFrames.ships(end).firstOrNull { it.uniqueId == id } ?: return@onEachTick
				val rel = place(ship).sub(centre)
				val u = going(ship)
				CreateAstronautics.LOGGER.info("Rift test: in the End after {} ticks, {} of them in its throat, at {} from its middle, going {}; looked for at {}, going {}", tick - since, inside, rel, u, out.third.rel, out.third.moving)
				assertTrue(inside > 20) { "only $inside ticks in its throat" }
				assertTrue(rel.distance(out.third.rel) < 12.0) { "out at $rel, looked for at ${out.third.rel}" }
				assertTrue(u.length() > 0.95 * SPEED && u.length() < 1.05 * SPEED && u.dot(out.third.moving) > 0.8 * SPEED * SPEED) { "out going $u, looked for ${out.third.moving}" }
				assertTrue(on(end, stand!!, ship)) { "the armour stand's not on it in the End" }
				assertTrue(now == null) { "it's by the Sun's end too" }
				assertTrue(Wormholes.mouths(end).any { it.rift }) { "no tear in the End" }
				stage = 4
				since = tick
			} else if (stage == 4) {
				// (Well out, and back through.)
				val ship = LocalFrames.ships(end).firstOrNull { it.uniqueId == id } ?: throw GameTestAssertException("gone from the End by itself")
				if (tick - since < 20) return@onEachTick
				end.getEntity(stand!!)?.discard()
				stand = null
				inside = 0
				send(end, ship, Vector3d(back.first).add(centre).fma(-12.0 / SPEED, back.second), back.second)
				stage = 5
				since = tick
			} else {
				val (frame, l, ship) = now ?: return@onEachTick
				if (frame.passage != null) {
					// (The End's pull and air have bent its way a little: as it went in, and where that leads.)
					if (inside == 0) {
						fast = (frame.passage as RiftPassage).at(LocalFrames.now(server)).velocity.length()
						due = (frame.passage as RiftPassage).ahead(6.0)
						assertTrue(fast > 0.85 * SPEED && due?.atB == false) { "in from the End going $fast at ${(frame.passage as RiftPassage).at(LocalFrames.now(server)).at.x.toList()}, meant to go in at ${back.first} going ${back.second}, to be out ${due?.rel}, by the End ${due?.atB}" }
					}
					return@onEachTick within(frame, l, ship)
				}
				val p = place(ship)
				CreateAstronautics.LOGGER.info("Rift test: back by the Sun after {} ticks, at {} going {}; looked for at {}", tick - since, p, going(ship), due!!.rel)
				assertTrue(frame.parent == SystemDimensions.key(StarId.HOME)) { "out in ${frame.parent.location()}" }
				assertTrue(LocalFrames.ships(end).none { it.uniqueId == id }) { "a ship still in the End" }
				assertTrue(p.distance(due!!.rel) < 12.0 && going(ship).dot(due!!.moving) > 0.8 * fast * fast) { "out at $p going ${going(ship)}" }
				remove(l, ship)
				LocalFrames.remove(server, frame.id)
				succeed()
			}
		}
	}

	private companion object {
		const val FAR = 10_000.0
		const val SPEED = 60.0
	}
}
