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
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import java.util.UUID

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

	/** [ship] in [there] put at [at], going [velocity] (a second). */
	private fun send(there: ServerLevel, ship: ServerSubLevel, at: Vector3d, velocity: Vector3d) {
		for (x in -2..(at.x.toInt() shr 4) + 1) for (z in -1..1) there.setChunkForced(x, z, true)
		for (x in -3..3) for (z in -3..3) there.setChunkForced((at.x.toInt() shr 4) + x, (at.z.toInt() shr 4) + z, true)
		(SubLevelContainer.getContainer(there) as ServerSubLevelContainer).physicsSystem().pipeline.teleport(ship, at, ship.logicalPose().orientation())
		ship.updateLastPose()
		val body = RigidBodyHandle.of(ship)!!
		body.addLinearAndAngularVelocity(velocity.sub(body.getLinearVelocity(Vector3d())), Vector3d())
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
		val (frame, there) = LocalFrames.make(server, SystemDimensions.key(star.id), r, v)
		ship(there)
		val radius = WormholePortal.MOUTH * link.throat
		val other = if (star.id == link.a) link.b else link.a
		var stage = 0
		var tick = 0
		var since = 0
		var stand: UUID? = null
		var seen = 0
		onEachTick {
			tick++
			val ship = LocalFrames.ships(there).firstOrNull()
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
				assertTrue(ship != null) { "the ship's gone from its frame" }
				val p = place(ship!!)
				val u = going(ship)
				assertTrue(tick - since < 400) { "never through: at $p going $u in ${frame.parent.location()}" }
				if (stand == null && p.x < radius + 12.0) stand = stand(there, ship)
				val passage = frame.passage
				if (passage != null) {
					val place = passage.at(LocalFrames.now(server)).moved(p)
					val speed = place.axes.transform(Vector3d(u)).add(place.velocity).length()
					if (seen++ % 10 == 0) CreateAstronautics.LOGGER.info("Natural wormhole test: in the throat at {} of {}, going {}, the ship at {} in its frame", place.l, passage.throat.halfLength, speed, p)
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
	 * The home system's tear to the End: a ship through it is over the End's void at once, just where it was by it and going as it
	 * was, an armour stand on it, its frame let go; turned back, it's by the Sun's end again. One going past the tear isn't taken, nor one on its way out of it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_end_rift", timeoutTicks = 1200)
	fun GameTestHelper.aShipThroughTheRiftAndBack() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val link = galaxy.wormholes.toTheEnd
		val rift = galaxy.wormholes.endRift
		val end = server.getLevel(Level.END)!!
		val centre = galaxy.wormholes.endPlace.let { Vector3d(it[0], it[1], it[2]) }
		fun axis(v: DoubleArray) = Vector3d(v[0], v[1], v[2])
		val normal = axis(rift.normal)
		// (Where it goes in, 3 up its trunk, from either side; and from how far out it's sure to be outside.)
		val front = rift.entered(doubleArrayOf(0.0, 3.0, 2.0 * rift.reach), doubleArrayOf(0.0, 3.0, 0.0))!![2]
		val back = rift.entered(doubleArrayOf(0.0, 3.0, -2.0 * rift.reach), doubleArrayOf(0.0, 3.0, 0.0))!![2]
		val there = NaturalWormholes.by(server, link, StarId.HOME)!!
		ship(there)
		// (A ship keeps its id wherever it goes: an earlier run's may be in the End still.)
		val id = LocalFrames.ships(there).first().uniqueId
		var stage = 0
		var tick = 0
		var since = 0
		var stand: UUID? = null
		var before = Vector3d()
		fun held() = LocalFrames.frames(server).filter { it.mouth?.link == link.id }
			.mapNotNull { f -> server.getLevel(f.key)?.let { l -> LocalFrames.ships(l).firstOrNull { it.uniqueId == id }?.let { Triple(f, l, it) } } }.firstOrNull()
		onEachTick {
			tick++
			assertTrue(tick - since < 400) { "stage $stage: ${held()?.let { (_, _, s) -> "at ${place(s)} going ${going(s)}" }}, in the End ${LocalFrames.ships(end).map(::place)}" }
			if (stage == 0) {
				if (tick < 20 || Wormholes.mouths(there).isEmpty()) return@onEachTick
				// (Past its edge first.)
				send(there, held()!!.third, axis(rift.across).mul(rift.reach + 5.0).fma(20.0, normal), Vector3d(normal).mul(-SPEED))
				stage = 1
				since = tick
			} else if (stage == 1) {
				val (_, l, s) = held() ?: throw GameTestAssertException("taken past the tear's edge")
				if (place(s).dot(normal) > -20.0) return@onEachTick
				send(l, s, Vector3d(normal).mul(front + 40.0).fma(3.0, axis(rift.up)), Vector3d(normal).mul(-SPEED))
				stage = 2
				since = tick
			} else if (stage == 2) {
				held()?.let { (_, l, s) ->
					if (stand == null && place(s).dot(normal) < front + 15.0) stand = stand(l, s)
					before = place(s)
				}
				val ship = LocalFrames.ships(end).firstOrNull { it.uniqueId == id } ?: return@onEachTick
				val rel = place(ship).sub(centre)
				val u = going(ship)
				CreateAstronautics.LOGGER.info("Rift test: in the End after {} ticks, from {} to {} from its middle, going {}", tick - since, before, rel, u)
				assertTrue(rel.dot(normal) < front + 0.5 && rel.dot(normal) > front - 8.0 && rel.distance(before) < 8.0) { "out at $rel, in at $before" }
				assertTrue(u.distance(Vector3d(normal).mul(-SPEED)) < 0.05 * SPEED) { "out going $u" }
				assertTrue(on(end, stand!!, ship)) { "the armour stand's not on it in the End" }
				assertTrue(held() == null) { "it's by the Sun's end too" }
				assertTrue(Wormholes.mouths(end).any { it.rift }) { "no tear in the End" }
				stage = 3
				since = tick
			} else if (stage == 3) {
				// (Well through, and back the way it came.)
				val ship = LocalFrames.ships(end).firstOrNull { it.uniqueId == id } ?: throw GameTestAssertException("gone from the End by itself")
				if (place(ship).sub(centre).dot(normal) > back - 15.0) return@onEachTick
				RigidBodyHandle.of(ship)!!.addLinearAndAngularVelocity(Vector3d(normal).mul(SPEED).sub(going(ship)), Vector3d())
				end.getEntity(stand!!)?.discard()
				stage = 4
				since = tick
			} else {
				val (frame, l, ship) = held() ?: return@onEachTick
				val p = place(ship)
				CreateAstronautics.LOGGER.info("Rift test: back by the Sun after {} ticks, at {} going {}", tick - since, p, going(ship))
				assertTrue(frame.parent == SystemDimensions.key(StarId.HOME) && frame.passage == null) { "out in ${frame.parent.location()}" }
				assertTrue(LocalFrames.ships(end).none { it.uniqueId == id }) { "a ship still in the End" }
				assertTrue(p.dot(normal) > back - 0.5 && p.dot(normal) < back + 8.0 && going(ship).dot(normal) > 0.9 * SPEED) { "out at $p going ${going(ship)}" }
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
