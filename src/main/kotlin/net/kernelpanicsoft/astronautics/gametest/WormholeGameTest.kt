package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.ThroatSpace
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.StitchedSquare
import net.minecraft.world.phys.AABB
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
	 * Debris thrown at one mouth (throat 1.5, a 4-block tunnel, no redshift) goes into the throat's dimension, onto A's
	 * plane at the place of +x (ThroatSpace's octahedral map: an edge's middle) heading up the throat, crosses it, and comes out
	 * of the other mouth's far side just outside its sphere, moving away from it (the same way) as fast as it last went in
	 * the throat (falling sand slows by its drag, 2% a tick, wherever it is).
	 * Found near each place by looking (it's a new entity each time it changes level).
	 */
	@GameTest(template = MEDIUM, batch = "relativity_wormhole_pass", timeoutTicks = 120)
	fun GameTestHelper.throughTheThroat() {
		val a = Vec3(5.5, 4.5, 5.5)
		// (It comes out of B's far side going the same way, +x: room for that.)
		val b = Vec3(8.5, 4.5, 15.5)
		val throat = 1.5
		val mouth = WormholePortal.MOUTH * throat
		var tick = 0
		var inThroat: Vec3? = null
		var throatVelocity = Vec3.ZERO
		var lastThroatSpeed = 0.0
		val trace = StringBuilder()
		onEachTick {
			tick++
			val level = level as ServerLevel
			val at = absoluteVec(a)
			val bt = absoluteVec(b)
			if (tick == 2) {
				Wormholes.clear(level)
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(at.x, at.y, at.z), Vector3d(bt.x, bt.y, bt.z), throat, 0.0, length = 4.0))
				debris(Vec3(a.x - 5.0, a.y, a.z), Vec3(0.8, 0.0, 0.0))
			}
			if (tick < 3) return@onEachTick
			val wormhole = Wormholes.mouths(level).firstOrNull()?.wormhole ?: return@onEachTick
			val throatLevel = level.server.getLevel(Throats.key(wormhole))
			// (All its entities, not those of loaded sections only: what's just arrived may be in one still loading.)
			throatLevel?.allEntities?.filterIsInstance<FallingBlockEntity>()?.firstOrNull()?.let { d ->
				val centre = Vec3(d.x, d.y + d.bbHeight / 2.0, d.z)
				if (inThroat == null) { inThroat = centre; throatVelocity = d.deltaMovement }
				lastThroatSpeed = d.deltaMovement.length()
				trace.append("[throat %.1f %.1f %.1f] ".format(centre.x, centre.y, centre.z))
			}
			val out = level.getEntitiesOfClass(FallingBlockEntity::class.java, AABB.ofSize(bt, 24.0, 8.0, 8.0)).firstOrNull()
			if (out != null && inThroat != null) {
				val fromB = Vec3(out.x, out.y + out.bbHeight / 2.0, out.z).subtract(bt)
				val v = out.deltaMovement
				val entered = inThroat!!
				out.discard()
				Wormholes.clear(level)
				val problems = ArrayList<String>()
				val half = ThroatSpace(Throat(throat, 4.0, mouth)).side / 2.0
				if (kotlin.math.abs(entered.x) > 0.5 || entered.y > 2.0 || kotlin.math.abs(entered.z - half) > 0.5)
					problems += "went into the throat at $entered, not on A's plane at +x's place (0, 0, $half)"
				if (throatVelocity.y < 0.3) problems += "in the throat heading $throatVelocity, not up it (+y)"
				if (fromB.x < mouth - 0.5 || fromB.length() > mouth + 1.5) problems += "came out at $fromB from B, not just outside its far side (+x, R $mouth)"
				if (v.dot(fromB) <= 0.0) problems += "came out heading into the other mouth: $v"
				// (No faster than it was, to rounding: the last digit may go either way.)
				if (v.length() < 0.9 * lastThroatSpeed || v.length() > lastThroatSpeed * (1.0 + 1e-9)) problems += "came out at ${v.length()} blocks a tick, last in the throat at $lastThroatSpeed"
				assertTrue(problems.isEmpty()) { problems.joinToString("; ") + "; path: $trace" }
				succeed()
			}
			if (tick == 110) {
				Wormholes.clear(level)
				fail("never came out of the other mouth; path: $trace")
			}
		}
	}

	/**
	 * A wormhole into the nether: debris thrown at its mouth here goes through its throat and comes out of the nether mouth's
	 * far side, going on the same way.
	 */
	@GameTest(template = MEDIUM, batch = "relativity_wormhole_levels", timeoutTicks = 200)
	fun GameTestHelper.throughToTheNether() {
		val a = Vec3(5.5, 4.5, 5.5)
		val b = Vec3(200.5, 80.5, 200.5)
		val nether = net.minecraft.world.level.Level.NETHER
		var tick = 0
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
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(at.x, at.y, at.z), Vector3d(b.x, b.y, b.z), 1.5, 0.0, levelB = nether, length = 4.0))
				debris(Vec3(a.x - 5.0, a.y, a.z), Vec3(0.8, 0.0, 0.0))
			}
			if (tick > start) {
				val out = far.getEntitiesOfClass(FallingBlockEntity::class.java, AABB.ofSize(b, 14.0, 6.0, 6.0))
				val found = out.firstOrNull { it.x > b.x + 1.5 }
				if (found != null) {
					val v = found.deltaMovement
					found.discard()
					Wormholes.clear(level)
					far.setChunkForced(chunk.x, chunk.z, false)
					assertTrue(v.x > 0.1) { "came out of the nether mouth at $v, not going on east" }
					succeed()
				}
				if (tick == start + 150) {
					Wormholes.clear(level)
					far.setChunkForced(chunk.x, chunk.z, false)
					fail("nothing came out of the nether mouth; near it: ${out.map { it.position() }}")
				}
			}
		}
	}

	/**
	 * A throat's layout (ThroatSpace): going in at either mouth and straight on comes out of the other's opposite side
	 * (in at A at ω, out at B − R ω; in at B at u, out at A − R u), at the speed it went in; handedness kept going in at
	 * either mouth (nothing comes out mirrored); a step across the planes stretched by R / r(l) (the tunnel's R / b₀), a
	 * step along the throat left as it is. The planes' edges fold (StitchedSquare FOLD: back through the same edge,
	 * mirrored about its middle, turned half round); a WRAP square's go through the opposite edge. Its dimension's made
	 * with the wormhole and removed with it.
	 */
	@GameTest(template = SMALL, batch = "relativity_wormhole_layout", timeoutTicks = 40)
	fun GameTestHelper.throatLayout() {
		val level = level as ServerLevel
		var tick = 0
		var key: net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>? = null
		onEachTick {
			tick++
			if (tick == 1) {
				val space = ThroatSpace(Throat(1.0, 10.0, WormholePortal.MOUTH))
				val problems = ArrayList<String>()
				fun walk(side: ThroatSpace.Side, at: Vec3, v: Vec3): ThroatSpace.Exit {
					var state = space.enter(side, at, v)
					repeat(10000) {
						space.leave(state.position, state.velocity)?.let { return it }
						state = ThroatSpace.State(state.position.add(state.velocity), state.velocity)
					}
					error("never left")
				}
				for (omega in listOf(Vec3(-1.0, 0.0, 0.0), Vec3(0.0, 0.6, 0.8), Vec3(0.3, -0.9, 0.3).normalize())) {
					val r = space.mouth - 0.01
					val fromA = walk(ThroatSpace.Side.A, omega.scale(r), omega.scale(-0.3))
					if (fromA.side != ThroatSpace.Side.B || fromA.state.position.normalize().distanceTo(omega.scale(-1.0)) > 1e-6)
						problems += "in at A $omega, out at ${fromA.side} ${fromA.state.position}"
					if (kotlin.math.abs(fromA.state.velocity.length() - 0.3) > 1e-9) problems += "through A→B at ${fromA.state.velocity.length()}, not 0.3"
					val fromB = walk(ThroatSpace.Side.B, omega.scale(r), omega.scale(-0.3))
					if (fromB.side != ThroatSpace.Side.A || fromB.state.position.normalize().distanceTo(omega.scale(-1.0)) > 1e-6)
						problems += "in at B $omega, out at ${fromB.side} ${fromB.state.position}"
				}
				// (Handedness: a right-handed triad near the mouth, carried in, stays right-handed.)
				for (side in ThroatSpace.Side.entries) {
					val at = Vec3(0.3, 0.5, -0.4).normalize().scale(space.mouth - 0.5)
					val d = 1e-4
					val p0 = space.enter(side, at, Vec3.ZERO).position
					val e = listOf(Vec3(d, 0.0, 0.0), Vec3(0.0, d, 0.0), Vec3(0.0, 0.0, d)).map { space.enter(side, at.add(it), Vec3.ZERO).position.subtract(p0) }
					val det = e[0].dot(e[1].cross(e[2]))
					if (det <= 0.0) problems += "going in at $side mirrors (determinant $det)"
				}
				val mid = Vec3(0.3, space.throat.halfLength, -0.2)
				val across = space.warp(mid, Vec3(0.1, 0.0, 0.0))
				val stretch = space.mouth / space.throat.radius
				if (kotlin.math.abs(across.x - 0.1 * stretch) > 1e-9) problems += "a step across the middle warped to $across, not ${0.1 * stretch}"
				if (space.warp(mid, Vec3(0.0, 0.1, 0.0)) != Vec3(0.0, 0.1, 0.0)) problems += "a step along the throat warped"
				val folded = StitchedSquare(0.0, 0.0, 5.0, StitchedSquare.Stitch.FOLD).bringBack(Vec3(5.1, 2.0, 0.3), Vec3(0.2, 0.0, 0.1))
				if (folded == null || folded.position.distanceTo(Vec3(4.9, 2.0, -0.3)) > 1e-9 || folded.velocity != Vec3(-0.2, 0.0, -0.1) || folded.turn != 180f)
					problems += "over a folded edge, brought back to $folded"
				val wrapped = StitchedSquare(0.0, 0.0, 5.0, StitchedSquare.Stitch.WRAP).bringBack(Vec3(5.1, 2.0, 0.3), Vec3(0.2, 0.0, 0.1))
				if (wrapped == null || wrapped.position.distanceTo(Vec3(-4.9, 2.0, 0.3)) > 1e-9 || wrapped.velocity != Vec3(0.2, 0.0, 0.1) || wrapped.turn != 0f)
					problems += "over a wrapped edge, brought back to $wrapped"
				assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
				Wormholes.clear(level)
				val at = absoluteVec(Vec3(2.5, 3.5, 2.5))
				Wormholes.add(level, Wormholes.Wormhole(Vector3d(at.x, at.y, at.z), Vector3d(at.x, at.y, at.z + 30.0), 1.0, 0.0))
				key = Throats.key(Wormholes.mouths(level).first().wormhole)
			}
			if (tick == 3) {
				assertTrue(level.server.getLevel(key!!) != null) { "no throat dimension made" }
				Wormholes.clear(level)
			}
			if (tick == 6) {
				assertTrue(level.server.getLevel(key!!) == null) { "the throat dimension outlived its wormhole" }
				succeed()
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
					val copy = net.kernelpanicsoft.astronautics.entity.AstronauticsEntities.WORMHOLE_PORTAL.get().create(level)!!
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

	/**
	 * Through a wormhole, a thing's turned half round about the way it went in (ThroatSpace, PlayerOrientation.halfTurn):
	 * in at mouth A at direction ω, out of B at −ω (straight on), its motion's part along ω kept and the rest reversed,
	 * as its frame's half turn has it. Not a mirror: handedness is kept. And it can't be undone everywhere by turning
	 * one mouth: the two spheres must be joined reversing the sphere's own handedness (ω to −Rω, R a turn) for space's to
	 * be kept, which reverses what's across ω (−R on it), never nothing for every ω. Turning mouth B half round about a
	 * line undoes it for crossings along that line, and for those across it leaves a half turn about the third way.
	 */
	@GameTest(template = SMALL, batch = "relativity_wormhole_turn", timeoutTicks = 20)
	fun GameTestHelper.crossingTurnsHalfRound() {
		val space = ThroatSpace(Throat(1.0, 10.0, WormholePortal.MOUTH))
		val problems = ArrayList<String>()
		fun turned(q: org.joml.Quaterniondc, v: Vec3) = net.kernelpanicsoft.astronautics.entity.PlayerOrientation.turn(q, v)
		fun near(a: Vec3, b: Vec3) = a.distanceTo(b) < 1e-9 * (1.0 + b.length())
		// (Off the map's cone points (where its folds meet: the axes' directions), where motion across isn't carried.)
		for (omega in listOf(Vec3(1.0, 0.05, 0.02).normalize(), Vec3(0.0, 0.6, 0.8), Vec3(0.3, -0.9, 0.3).normalize())) {
			for (sideways in listOf(Vec3(0.0, 1.0, 0.0), Vec3(0.0, 0.0, 1.0), Vec3(1.0, 1.0, 0.0))) {
				val t = sideways.subtract(omega.scale(sideways.dot(omega)))
				val v = omega.scale(-2.0).add(t)
				val inside = space.enter(ThroatSpace.Side.A, omega.scale(WormholePortal.MOUTH * 0.999), v)
				val out = space.leave(Vec3(inside.position.x, space.length + 1e-3, inside.position.z), inside.velocity)
					?: run { problems += "never came out at $omega"; continue }
				val expected = turned(net.kernelpanicsoft.astronautics.entity.PlayerOrientation.halfTurn(omega), v)
				if (out.side != ThroatSpace.Side.B) problems += "in at A ($omega), out at ${out.side}"
				if (!near(out.state.velocity, expected)) problems += "in at A ($omega) moving $v, out moving ${out.state.velocity}; a half turn about ω is $expected"
				if (out.state.position.normalize().dot(omega) > -0.999) problems += "in at A ($omega), out at ${out.state.position.normalize()}, not −ω"
			}
		}
		// (Mouth B turned half round about a: undone along a, a half turn about the third way across it.)
		val a = Vec3(0.0, 1.0, 0.0)
		val twist = net.kernelpanicsoft.astronautics.entity.PlayerOrientation.halfTurn(a)
		val along = org.joml.Quaterniond(twist).mul(net.kernelpanicsoft.astronautics.entity.PlayerOrientation.halfTurn(a))
		val across = org.joml.Quaterniond(twist).mul(net.kernelpanicsoft.astronautics.entity.PlayerOrientation.halfTurn(Vec3(1.0, 0.0, 0.0)))
		if (!net.kernelpanicsoft.astronautics.entity.PlayerOrientation.isUpright(along)) problems += "twisted along its crossing, still turned: $along"
		val third = Vec3(0.0, 0.0, 1.0)
		if (!near(turned(across, third), third) || !near(turned(across, a), a.scale(-1.0))) problems += "twisted across its crossing: $across, not a half turn about a × ω"
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}
}
