package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.wormhole.RiftFall
import net.kernelpanicsoft.astronautics.physics.wormhole.RiftThroat
import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.physics.wormhole.ThroatFall
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.DoubleTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3d
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * A frame's way through a natural wormhole's throat (NaturalWormholes): the throat's a map like any other, but no flat one, and the
 * frame falls along its geodesic. In the frame, a throat's as flat as anywhere: it's small beside the throat, or near enough. A round
 * one's ([RoundPassage]) or a tear's ([RiftPassage]). [viewA] and [viewB]: the frames its two ends are seen from.
 */
abstract class Passage(val link: Long, val viewA: ResourceKey<Level>, val viewB: ResourceKey<Level>) {
	/** Since when (play time) it's fallen as it does. */
	abstract val epoch: Double

	/** How far apart (blocks) things may be and go through as one. */
	abstract val wide: Double

	/** Somewhere in the throat, the frame's axes with it, moving. */
	interface Place {
		/** How far along: 0 at A, 1 at B. */
		val along: Double

		/** How fast it's moving (a second). */
		val speed: Double

		/** [step] (along the frame's axes) from here, straight on. */
		fun moved(step: Vector3d): Place

		/** Here, moving [moving] (along the frame's axes) more. */
		fun with(moving: Vector3d): Place

		/** Where it's out, if it's past an end and going on out of it. */
		fun out(): Out?
	}

	/** Out of an end (B's: [atB]): [rel] from its middle, moving [moving], turned [turn] from the frame's axes; all by the axes out there. */
	class Out(val atB: Boolean, val rel: Vector3d, val moving: Vector3d, val turn: Quaterniond)

	/** Where the frame's origin is at play time [t]. */
	abstract fun at(t: Double): Place

	/** The same way through, going on from [place] (one of its own) as it moves there, at [t]. */
	abstract fun from(place: Place, t: Double): Passage

	/** It as it was begun, to save and to send: [state], its own numbers. */
	@Serializable
	data class Sent(val link: Long, val torn: Boolean, val state: List<Double>, val epoch: Double, val viewA: SResourceLocation, val viewB: SResourceLocation) {
		/** It again, in [galaxy] (asked for once it's needed). */
		fun passage(galaxy: () -> Galaxy?): Passage {
			val a = ResourceKey.create(Registries.DIMENSION, viewA)
			val b = ResourceKey.create(Registries.DIMENSION, viewB)
			return if (torn) RiftPassage.of(link, state, epoch, a, b, galaxy) else RoundPassage.of(link, state, epoch, a, b)
		}

		fun save(): CompoundTag = CompoundTag().apply {
			putLong("Link", link)
			putBoolean("Torn", torn)
			put("State", ListTag().apply { for (v in state) add(DoubleTag.valueOf(v)) })
			putDouble("Epoch", epoch)
			putString("ViewA", viewA.toString()); putString("ViewB", viewB.toString())
		}

		companion object {
			fun load(tag: CompoundTag) = Sent(tag.getLong("Link"), tag.getBoolean("Torn"), tag.getList("State", Tag.TAG_DOUBLE.toInt()).let { l -> List(l.size) { l.getDouble(it) } },
				tag.getDouble("Epoch"), ResourceLocation.parse(tag.getString("ViewA")), ResourceLocation.parse(tag.getString("ViewB")))
		}
	}

	abstract fun sent(): Sent

	companion object {
		/** The way through [level] is on, on the client: null if it's no frame in a throat. */
		@JvmStatic
		fun client(level: Level): Passage? = LocalFrames.clientFrame(level.dimension())?.passage

		fun of(v: Vec3) = Vector3d(v.x, v.y, v.z)
	}
}

/**
 * Through a round throat (physics-core Throat): a place in it's how far along it is and which way round, and the frame falls along
 * [fall]. Which way round's by mouth B's system's axes (as a throat's own dimension has it: ThroatSpace); A's are those
 * half turned about the direction round (PlayerOrientation.halfTurn). [axes]: the turn from the frame's own axes to them
 * as the fall began, carried round the throat with it.
 */
class RoundPassage(link: Long, val fall: ThroatFall, val axes: Quaterniond, viewA: ResourceKey<Level>, viewB: ResourceKey<Level>) : Passage(link, viewA, viewB) {
	val throat: Throat get() = fall.throat
	override val epoch: Double get() = fall.epoch
	override val wide: Double get() = 4.0 * throat.mouth

	/** Somewhere in the throat: how far along ([l]), which way round ([n]), the frame's axes there ([axes], to B's), how it moves ([velocity], by B's axes). */
	class Spot(private val throat: Throat, val l: Double, val n: Vector3d, val axes: Quaterniond, val velocity: Vector3d) : Place {
		override val along: Double get() = 0.5 + 0.5 * l / throat.halfLength
		override val speed: Double get() = velocity.length()

		/** Straight along the throat by the step's part along it, round a great circle by its part across. */
		override fun moved(step: Vector3d): Spot {
			val by = axes.transform(Vector3d(step))
			val along = by.dot(n)
			val across = Vector3d(by).fma(-along, n)
			val axis = Vector3d(n).cross(across)
			val size = axis.length()
			val to = l + along
			if (size < 1e-9) return Spot(throat, to, Vector3d(n), Quaterniond(axes), Vector3d(velocity))
			// (Round the throat at its size midway there.)
			val turn = Quaterniond().fromAxisAngleRad(axis.x / size, axis.y / size, axis.z / size, across.length() / throat.r(l + 0.5 * along))
			return Spot(throat, to, turn.transform(Vector3d(n)).normalize(), Quaterniond(turn).mul(axes).normalize(), turn.transform(Vector3d(velocity)))
		}

		override fun with(moving: Vector3d) = Spot(throat, l, n, axes, axes.transform(Vector3d(moving)).add(velocity))

		override fun out(): Out? {
			val along = velocity.dot(n)
			if (abs(l) < throat.halfLength || along * sign(l) <= 0.0) return null
			val rel = Vector3d(n).mul(throat.r(l))
			val out = Vector3d(velocity).fma(along * (1.0 / SLOPE - 1.0), n)
			val turn = Quaterniond(axes)
			if (l < 0.0) {
				val half = PlayerOrientation.halfTurn(Vec3(n.x, n.y, n.z))
				rel.negate()
				// (A's directions round it are B's turned end for end.)
				half.transform(out)
				turn.premul(half)
			}
			return Out(l > 0.0, rel, out, turn)
		}
	}

	override fun at(t: Double): Spot {
		val now = fall.at(t)
		val turn = Quaterniond().fromAxisAngleRad(now.axis[0], now.axis[1], now.axis[2], now.angle)
		return Spot(throat, now.l, Vector3d(now.n[0], now.n[1], now.n[2]), turn.mul(axes).normalize(), Vector3d(now.v[0], now.v[1], now.v[2]))
	}

	override fun from(place: Place, t: Double): RoundPassage = (place as Spot).let {
		RoundPassage(link, ThroatFall(throat, it.l, doubleArrayOf(it.n.x, it.n.y, it.n.z), doubleArrayOf(it.velocity.x, it.velocity.y, it.velocity.z), t), Quaterniond(it.axes), viewA, viewB)
	}

	override fun sent(): Sent {
		val start = fall.at(fall.epoch)
		return Sent(link, false, listOf(throat.radius, throat.length, start.l) + start.n.toList() + start.v.toList() + listOf(axes.x, axes.y, axes.z, axes.w), epoch, viewA.location(), viewB.location())
	}

	companion object {
		/** How fast proper distance along a throat grows by its radius at its mouths: a thing's speed inward out there, by the mouth's radius, is as much more in it. */
		private val SLOPE = WormholePortal.MOUTH / sqrt(WormholePortal.MOUTH * WormholePortal.MOUTH - 1.0)

		fun throat(radius: Double, length: Double) = Throat(radius, length, WormholePortal.MOUTH * radius)

		fun of(link: Long, state: List<Double>, epoch: Double, viewA: ResourceKey<Level>, viewB: ResourceKey<Level>) = RoundPassage(link,
			ThroatFall(throat(state[0], state[1]), state[2], state.subList(3, 6).toDoubleArray(), state.subList(6, 9).toDoubleArray(), epoch),
			Quaterniond(state[9], state[10], state[11], state[12]), viewA, viewB)

		/** In at [near] (from the mouth's middle) at [v], from A's end [toB], or B's. */
		fun into(link: Long, throat: Throat, near: Vec3, v: Vec3, toB: Boolean, viewA: ResourceKey<Level>, viewB: ResourceKey<Level>, t: Double): RoundPassage {
			val out = of(near).normalize()
			val n = if (toB) Vector3d(out).negate() else out
			// (Round it by B's system's axes: A's half turned.)
			val axes = if (toB) PlayerOrientation.halfTurn(Vec3(n.x, n.y, n.z)) else Quaterniond()
			val moving = axes.transform(of(v))
			moving.fma(moving.dot(n) * (SLOPE - 1.0), n)
			return RoundPassage(link, ThroatFall(throat, throat.lAt(near.length().coerceAtLeast(throat.radius), if (toB) -1 else 1),
				doubleArrayOf(n.x, n.y, n.z), doubleArrayOf(moving.x, moving.y, moving.z), t), axes, viewA, viewB)
		}
	}
}

/** Through a tear's jagged throat (physics-core RiftThroat): its ends' axes are the levels' there, both. [find]: the throat, once it's needed. */
class RiftPassage private constructor(link: Long, private val start: RiftThroat.Spot, private val velocity: DoubleArray, override val epoch: Double,
		viewA: ResourceKey<Level>, viewB: ResourceKey<Level>, private val find: () -> RiftThroat) : Passage(link, viewA, viewB) {
	val throat: RiftThroat by lazy(find)
	private val fall by lazy { RiftFall(throat, start, velocity, epoch) }
	override val wide: Double get() = 64.0

	/** Somewhere in the throat ([at], its ways the frame's axes), moving [velocity] by the frame's axes. */
	class Spot(val throat: RiftThroat, val at: RiftThroat.Spot, val velocity: Vector3d) : Place {
		override val along: Double get() = at.x[3] / throat.length
		override val speed: Double get() = velocity.length()
		override fun moved(step: Vector3d) = Spot(throat, RiftFall.moved(throat, at, doubleArrayOf(step.x, step.y, step.z)), velocity)
		override fun with(moving: Vector3d) = Spot(throat, at, Vector3d(velocity).add(moving))

		override fun out(): Out? {
			val w = at.x[3]
			if (w > 0.0 && w < throat.length) return null
			val going = velocity.x * at.ways[0][3] + velocity.y * at.ways[1][3] + velocity.z * at.ways[2][3]
			if (going * (w - 0.5 * throat.length) <= 0.0) return null
			val out = throat.leave(at)
			val turn = Quaterniond().setFromNormalized(Matrix3d(level(out.ways[0]), level(out.ways[1]), level(out.ways[2]))).normalize()
			return Out(out.atB, level(out.y), turn.transform(Vector3d(velocity)), turn)
		}

		/** [v], by the tear's axes, by the level's. */
		private fun level(v: DoubleArray) = throat.rift.let { Vector3d().fma(v[0], Vector3d(it.across)).fma(v[1], Vector3d(it.up)).fma(v[2], Vector3d(it.normal)) }
	}

	override fun at(t: Double) = Spot(throat, fall.at(t), Vector3d(velocity[0], velocity[1], velocity[2]))

	override fun from(place: Place, t: Double): RiftPassage = (place as Spot).let {
		RiftPassage(link, it.at, doubleArrayOf(it.velocity.x, it.velocity.y, it.velocity.z), t, viewA, viewB, find)
	}

	override fun sent() = Sent(link, true, start.x.toList() + start.n.toList() + start.ways.flatMap { it.toList() } + velocity.toList(), epoch, viewA.location(), viewB.location())

	/** Where it comes out if it's left to fall: its end, and from that's middle; null if it's not for [seconds]. */
	fun ahead(seconds: Double): Out? {
		var t = epoch
		while (t < epoch + seconds) {
			t += 0.05
			at(t).out()?.let { return it }
		}
		return null
	}

	companion object {
		fun of(link: Long, state: List<Double>, epoch: Double, viewA: ResourceKey<Level>, viewB: ResourceKey<Level>, galaxy: () -> Galaxy?): RiftPassage {
			fun four(at: Int) = state.subList(at, at + 4).toDoubleArray()
			return RiftPassage(link, RiftThroat.Spot(four(0), four(4), arrayOf(four(8), four(12), four(16))), state.subList(20, 23).toDoubleArray(), epoch, viewA, viewB) {
				checkNotNull(galaxy()) { "in a tear with no galaxy" }.wormholes.endThroat
			}
		}

		/** Where [hit] (by the tear's axes) at A's end, or B's ([atB]), is in [throat], by the level's axes there, moving [v]. */
		fun spot(throat: RiftThroat, hit: DoubleArray, atB: Boolean, v: Vec3): Spot {
			val rift = throat.rift
			val spot = throat.enter(hit, atB, listOf(rift.place(1.0, 0.0, 0.0), rift.place(0.0, 1.0, 0.0), rift.place(0.0, 0.0, 1.0)))
			return Spot(throat, spot, of(v))
		}

		/** In at [hit] (by the tear's axes) at [v], by A's end, or B's ([atB]). */
		fun into(link: Long, throat: RiftThroat, hit: DoubleArray, atB: Boolean, v: Vec3, viewA: ResourceKey<Level>, viewB: ResourceKey<Level>, t: Double) =
			RiftPassage(link, spot(throat, hit, atB, v).at, doubleArrayOf(v.x, v.y, v.z), t, viewA, viewB) { throat }
	}
}
