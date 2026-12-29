package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.network.QuaterniondSerializer
import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.physics.wormhole.ThroatFall
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Vector3d

/**
 * A frame's way through a natural wormhole's throat (NaturalWormholes): the throat's a map like any other, but no flat one:
 * a place in it's how far along it is and which way round (physics-core Throat), and the frame falls along its geodesic
 * ([fall]). Which way round's by mouth B's system's axes (as a throat's own dimension has it: ThroatSpace); A's are those
 * half turned about the direction round (PlayerOrientation.halfTurn). [axes]: the turn from the frame's own axes to them
 * as the fall began, carried round the throat with it. In the frame, a throat's as flat as anywhere: it's small beside
 * the throat, or near enough. [viewA] and [viewB]: the frames its two ends are seen from.
 */
class Passage(val link: Long, val fall: ThroatFall, val axes: Quaterniond, val viewA: ResourceKey<Level>, val viewB: ResourceKey<Level>) {
	val throat: Throat get() = fall.throat

	/** Somewhere in the throat: how far along ([l]), which way round ([n]), the frame's axes there ([axes], to B's), how the frame moves ([velocity], by B's axes). */
	class Place(private val throat: Throat, val l: Double, val n: Vector3d, val axes: Quaterniond, val velocity: Vector3d) {
		/** [step] (along the frame's axes) from here: straight along the throat by its part along it, round a great circle by its part across. */
		fun moved(step: Vector3d): Place {
			val by = axes.transform(Vector3d(step))
			val along = by.dot(n)
			val across = Vector3d(by).fma(-along, n)
			val axis = Vector3d(n).cross(across)
			val size = axis.length()
			val to = l + along
			if (size < 1e-9) return Place(throat, to, Vector3d(n), Quaterniond(axes), Vector3d(velocity))
			// (Round the throat at its size midway there.)
			val turn = Quaterniond().fromAxisAngleRad(axis.x / size, axis.y / size, axis.z / size, across.length() / throat.r(l + 0.5 * along))
			return Place(throat, to, turn.transform(Vector3d(n)).normalize(), Quaterniond(turn).mul(axes).normalize(), turn.transform(Vector3d(velocity)))
		}
	}

	/** Where the frame's origin is at play time [t]. */
	fun at(t: Double): Place {
		val now = fall.at(t)
		val turn = Quaterniond().fromAxisAngleRad(now.axis[0], now.axis[1], now.axis[2], now.angle)
		return Place(throat, now.l, Vector3d(now.n[0], now.n[1], now.n[2]), turn.mul(axes).normalize(), Vector3d(now.v[0], now.v[1], now.v[2]))
	}

	/** The same way through, going on from [place] at [t], its origin moving [velocity] (by B's axes). */
	fun from(place: Place, velocity: Vector3d, t: Double, viewA: ResourceKey<Level> = this.viewA, viewB: ResourceKey<Level> = this.viewB) =
		Passage(link, ThroatFall(throat, place.l, doubleArrayOf(place.n.x, place.n.y, place.n.z), doubleArrayOf(velocity.x, velocity.y, velocity.z), t),
			Quaterniond(place.axes), viewA, viewB)

	/** It as it was begun, to save and to send. */
	@Serializable
	data class Sent(val link: Long, val radius: Double, val length: Double, val l: Double, val n: List<Double>, val v: List<Double>, val epoch: Double,
			@Serializable(with = QuaterniondSerializer::class) val axes: Quaterniond, val viewA: SResourceLocation, val viewB: SResourceLocation) {
		fun passage() = Passage(link, ThroatFall(throat(radius, length), l, n.toDoubleArray(), v.toDoubleArray(), epoch), Quaterniond(axes),
			ResourceKey.create(Registries.DIMENSION, viewA), ResourceKey.create(Registries.DIMENSION, viewB))

		fun save(): CompoundTag = CompoundTag().apply {
			putLong("Link", link)
			putDouble("Radius", radius); putDouble("Length", length); putDouble("L", l); putDouble("Epoch", epoch)
			for (k in 0..2) { putDouble("N$k", n[k]); putDouble("V$k", v[k]) }
			putDouble("Ax", axes.x); putDouble("Ay", axes.y); putDouble("Az", axes.z); putDouble("Aw", axes.w)
			putString("ViewA", viewA.toString()); putString("ViewB", viewB.toString())
		}

		companion object {
			fun load(tag: CompoundTag) = Sent(tag.getLong("Link"), tag.getDouble("Radius"), tag.getDouble("Length"), tag.getDouble("L"),
				List(3) { tag.getDouble("N$it") }, List(3) { tag.getDouble("V$it") }, tag.getDouble("Epoch"),
				Quaterniond(tag.getDouble("Ax"), tag.getDouble("Ay"), tag.getDouble("Az"), tag.getDouble("Aw")),
				ResourceLocation.parse(tag.getString("ViewA")), ResourceLocation.parse(tag.getString("ViewB")))
		}
	}

	fun sent(): Sent {
		val start = fall.at(fall.epoch)
		return Sent(link, throat.radius, throat.length, start.l, start.n.toList(), start.v.toList(), fall.epoch, Quaterniond(axes), viewA.location(), viewB.location())
	}

	companion object {
		fun throat(radius: Double, length: Double) = Throat(radius, length, WormholePortal.MOUTH * radius)

		/** The way through [level] is on, on the client: null if it's no frame in a throat. */
		@JvmStatic
		fun client(level: Level): Passage? = LocalFrames.clientFrame(level.dimension())?.passage

		fun of(v: Vec3) = Vector3d(v.x, v.y, v.z)
	}
}
