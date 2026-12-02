package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import net.kernelpanicsoft.relativity.spacetime.Wormholes
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.FallingBlockEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d

/** Morris–Thorne wormholes (Wormholes): through a throat and out of the other mouth; their pull and their clocks. */
@Suppress("unused")
class WormholeGameTest {
	/** Debris without gravity, at [start] (test-relative), moving at [velocity] (blocks a tick). */
	private fun GameTestHelper.debris(start: Vec3, velocity: Vec3): FallingBlockEntity {
		val level = level as ServerLevel
		val at = absoluteVec(start)
		return FallingBlockEntity.fall(level, BlockPos.containing(at), Blocks.SAND.defaultBlockState()).also {
			it.isNoGravity = true
			it.setPos(at.x, at.y - 0.49, at.z)
			it.deltaMovement = velocity
		}
	}

	/**
	 * Debris thrown at one mouth (throat 1.5, no redshift) comes out of the other's far side, outside its throat, and moves
	 * away from it (going the same way), as fast as it went in once clear of it (by the throat its coordinate speed is low: the radial stretch).
	 */
	@GameTest(template = MEDIUM, batch = "relativity_wormhole_pass", timeoutTicks = 90)
	fun GameTestHelper.throughTheThroat() {
		val a = Vec3(5.5, 4.5, 5.5)
		// (It comes out of B's far side going the same way, +x: room for that.)
		val b = Vec3(8.5, 4.5, 15.5)
		var tick = 0
		var debris: FallingBlockEntity? = null
		var out = false
		val trace = StringBuilder()
		onEachTick {
			tick++
			val level = level as ServerLevel
			if (tick == 2) {
				Wormholes.clear(level)
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(absoluteVec(a).x, absoluteVec(a).y, absoluteVec(a).z), Vector3d(absoluteVec(b).x, absoluteVec(b).y, absoluteVec(b).z), 1.5, 0.0))
				debris = debris(Vec3(a.x - 5.0, a.y, a.z), Vec3(0.4, 0.0, 0.0))
			}
			val d = debris ?: return@onEachTick
			val centre = Vec3(d.x, d.y + d.bbHeight / 2.0, d.z)
			trace.append("[%.1f %.1f %.1f] ".format(centre.x - absoluteVec(a).x, centre.y - absoluteVec(a).y, centre.z - absoluteVec(a).z))
			val fromB = centre.subtract(absoluteVec(b))
			if (tick > 2 && !out && fromB.length() < 4.0) {
				out = true
				if (fromB.length() <= 1.5) {
					d.discard()
					Wormholes.clear(level)
					fail("came out inside the other throat: ${fromB.length()} from it; path from A: $trace")
				}
			}
			if (out && fromB.length() > 5.0) {
				d.discard()
				Wormholes.clear(level)
				assertTrue(d.deltaMovement.dot(fromB) > 0.0) { "came out heading into the other mouth: ${d.deltaMovement}; path from A: $trace" }
				assertTrue(kotlin.math.abs(d.deltaMovement.length() - 0.4) < 0.1) { "clear of the other mouth at ${d.deltaMovement.length()} blocks a tick, went in at 0.4; path from A: $trace" }
				succeed()
			}
			if (tick == 75) {
				d.discard()
				Wormholes.clear(level)
				fail("never came out of the other mouth; path from A: $trace")
			}
		}
	}

	/**
	 * A wormhole into the nether: debris thrown at its mouth here comes out of the nether mouth's far side, going on the same
	 * way (in by Immersive Portals' crossing).
	 */
	@GameTest(template = MEDIUM, batch = "relativity_wormhole_levels", timeoutTicks = 200)
	fun GameTestHelper.throughToTheNether() {
		val a = Vec3(5.5, 4.5, 5.5)
		val b = Vec3(200.5, 80.5, 200.5)
		val nether = net.minecraft.world.level.Level.NETHER
		var tick = 0
		var thrown: FallingBlockEntity? = null
		val trace = StringBuilder()
		var start = 0
		onEachTick {
			tick++
			val level = level as ServerLevel
			val far = level.server.getLevel(nether)!!
			val chunk = net.minecraft.world.level.ChunkPos(net.minecraft.core.BlockPos.containing(b))
			// (The nether mouth's chunk kept loaded, its entities too, before anything's thrown: what arrives in a chunk
			// whose entities are still loading isn't among the level's.)
			if (tick == 1) far.setChunkForced(chunk.x, chunk.z, true)
			if (start == 0) {
				if (tick > 1 && far.areEntitiesLoaded(chunk.toLong())) start = tick
				else return@onEachTick
			}
			if (tick == start) {
				Wormholes.clear(level)
				for (x in 196..212) for (y in 76..85) for (z in 196..205) far.setBlock(net.minecraft.core.BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2)
				val at = absoluteVec(a)
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(at.x, at.y, at.z), Vector3d(b.x, b.y, b.z), 1.5, 0.0, levelB = nether))
				thrown = debris(Vec3(a.x - 5.0, a.y, a.z), Vec3(0.4, 0.0, 0.0))
			}
			if (tick > start) {
				thrown?.let { trace.append("[%.1f %.1f %.1f %s] ".format(it.x - absoluteVec(a).x, it.y - absoluteVec(a).y, it.z - absoluteVec(a).z, if (it.isRemoved) "gone:${it.removalReason}" else "")) }
				val out = far.getEntitiesOfClass(FallingBlockEntity::class.java, net.minecraft.world.phys.AABB.ofSize(b, 14.0, 6.0, 6.0))
				val found = out.firstOrNull { it.x > b.x + 1.5 }
				if (found != null) {
					val v = found.deltaMovement
					found.discard()
					Wormholes.clear(level)
					far.setChunkForced(chunk.x, chunk.z, false)
					assertTrue(v.x > 0.1) { "came out of the nether mouth at $v, not going on east" }
					succeed()
				}
				if (tick == start + 68) {
					Wormholes.clear(level)
					far.setChunkForced(chunk.x, chunk.z, false)
					fail("nothing came out of the nether mouth; near it: ${out.map { it.position() }}; in the nether: ${far.allEntities.filterIsInstance<FallingBlockEntity>().map { it.position() }}; here: $trace")
				}
			}
		}
	}

	/** A mouth with redshift pulls what's at rest beside it toward it (and in: then out of the other mouth). */
	@GameTest(template = MEDIUM, batch = "relativity_wormhole_pull", timeoutTicks = 60)
	fun GameTestHelper.mouthPulls() {
		val a = Vec3(8.5, 4.5, 8.5)
		val b = Vec3(30.5, 4.5, 30.5)
		var tick = 0
		var pulled: FallingBlockEntity? = null
		var start = 0.0
		onEachTick {
			tick++
			val level = level as ServerLevel
			if (tick == 2) {
				Wormholes.clear(level)
				// (A gentle pull: 0.05 blocks of redshift, about 13 blocks/s² at 4 blocks out (c 64 blocks/s).)
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(absoluteVec(a).x, absoluteVec(a).y, absoluteVec(a).z), Vector3d(absoluteVec(b).x, absoluteVec(b).y, absoluteVec(b).z), 1.0, 0.05))
				pulled = debris(Vec3(a.x + 4.0, a.y, a.z), Vec3.ZERO)
				start = 4.0
			}
			val d = pulled ?: return@onEachTick
			// (Ten ticks on: well before it could reach the throat and go through.)
			if (tick == 12) {
				val now = Vec3(d.x, d.y + d.bbHeight / 2.0, d.z).distanceTo(absoluteVec(a))
				d.discard()
				Wormholes.clear(level)
				assertTrue(now < start - 0.02) { "not pulled toward the mouth: $start -> $now blocks from it" }
				succeed()
			}
		}
	}

	/** Clocks near a mouth with redshift run slow (e^Φ, Φ = −μ / r); far off, at world time; with none, at world time. */
	@GameTest(template = MEDIUM, batch = "relativity_wormhole_clock", timeoutTicks = 20)
	fun GameTestHelper.clocksNearAMouth() {
		var tick = 0
		onEachTick {
			tick++
			if (tick != 2) return@onEachTick
			val level = level as ServerLevel
			val a = absoluteVec(Vec3(8.5, 4.5, 8.5))
			val b = absoluteVec(Vec3(60.5, 4.5, 8.5))
			Wormholes.clear(level)
			Wormholes.add(level, Wormholes.Wormhole(Vector3d(a.x, a.y, a.z), Vector3d(b.x, b.y, b.z), 1.0, 1.0))
			val near = SpacetimeField.properTimeRate(level, Vector3d(a.x + 2.0, a.y, a.z), Vector3d())
			val far = SpacetimeField.properTimeRate(level, Vector3d(a.x + 25.0, a.y, a.z), Vector3d())
			Wormholes.clear(level)
			// (e^Phi, both mouths' redshift added: Phi = -1/r_a - 1/r_b; e^{-1/2 - 1/50} = 0.59 at 2 blocks out.)
			val expectNear = kotlin.math.exp(-1.0 / 2.0 - 1.0 / 50.0)
			val expectFar = kotlin.math.exp(-1.0 / 25.0 - 1.0 / 27.0)
			assertTrue(kotlin.math.abs(near - expectNear) < 0.03) { "a clock 2 blocks from the mouth runs at $near (expected $expectNear)" }
			assertTrue(kotlin.math.abs(far - expectFar) < 0.02) { "a clock 25 blocks off runs at $far (expected $expectFar)" }
			succeed()
		}
	}

	/**
	 * A wormhole is its mouths' portals: added, both are in the level with its throat, tunnel and pull, one wormhole
	 * between them; a mouth's saved data (what's sent to clients too) reads back the same.
	 */
	@GameTest(template = SMALL, batch = "relativity_wormhole_entities", timeoutTicks = 40)
	fun GameTestHelper.wormholeIsItsPortals() {
		val level = level as ServerLevel
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) {
				Wormholes.clear(level)
				val a = absoluteVec(Vec3(2.5, 3.5, 2.5))
				val b = absoluteVec(Vec3(2.5, 3.5, 40.5))
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(a.x, a.y, a.z), Vector3d(b.x, b.y, b.z), 1.25, 0.1, length = 17.0))
			}
			if (tick == 3) {
				val mouths = Wormholes.mouths(level)
				val problems = ArrayList<String>()
				if (mouths.size != 2) problems += "${mouths.size} mouths, not 2"
				if (mouths.map { it.wormhole }.toSet().size != 1) problems += "the mouths aren't one wormhole's"
				for (m in mouths) if (m.throat != 1.25 || m.tunnel != 17.0 || m.redshift != 0.1) problems += "a mouth's throat ${m.throat}, tunnel ${m.tunnel}, pull ${m.redshift}"
				if (Wormholes.list(level).size != 1) problems += "listed ${Wormholes.list(level).size} wormholes, not 1"
				mouths.firstOrNull()?.let { mouth ->
					val tag = net.minecraft.nbt.CompoundTag()
					mouth.saveWithoutId(tag)
					val copy = net.kernelpanicsoft.relativity.entity.RelativityEntities.WORMHOLE_PORTAL.get().create(level)!!
					copy.load(tag)
					if (copy.wormhole != mouth.wormhole || copy.throat != mouth.throat || copy.tunnel != mouth.tunnel || copy.redshift != mouth.redshift)
						problems += "saved and read back: ${copy.wormhole}/${copy.throat}/${copy.tunnel}/${copy.redshift}"
					if (copy.throatModel().halfLength != mouth.throatModel().halfLength) problems += "its throat read back differs"
				}
				Wormholes.clear(level)
				assertTrue(problems.isEmpty(), problems.joinToString("; "))
			}
			if (tick == 5) {
				assertTrue(Wormholes.mouths(level).isEmpty(), "cleared, ${Wormholes.mouths(level).size} mouths left")
				succeed()
			}
		}
	}
}
