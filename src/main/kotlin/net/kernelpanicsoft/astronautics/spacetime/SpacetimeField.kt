package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.entity.BlackHoleEntity
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.spacetime.CompiledFieldTypes
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.integrate.FieldPhysics
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import org.joml.Matrix3d
import org.joml.Vector3d
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent
import org.joml.Vector3dc
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.sqrt

/**
 * The one place the rest of the mod asks what spacetime is doing at a point. Black holes are entities
 * ([BlackHoleEntity]); this keeps an index of them per level, on both sides, and hands out snapshots.
 */
object SpacetimeField {
	/** Live black-hole entities per level (both sides), kept by entity join/leave events. Weakly, as each holds its level, and none leaves as a server stops. */
	// Both maps are shared by the client and server threads in singleplayer (each level's entry by only one of them).
	private val index: MutableMap<Level, MutableSet<BlackHoleEntity>> = Collections.synchronizedMap(WeakHashMap())

	/** Snapshots for the current tick, rebuilt when a tick passes or a hole is added, removed or changed. */
	private val cache: MutableMap<Level, Pair<Long, List<BlackHole>>> = Collections.synchronizedMap(WeakHashMap())
	@Volatile private var generation = 0L

	/** Pulls weaker than this (blocks/s², ~1/3000 of vanilla gravity) are ignored, so distant holes cost nothing. */
	private const val MIN_ACCELERATION = 0.01

	/**
	 * The compiled field round [position] (physics axes, [position] the origin): every source whose pull there reaches
	 * [minPull] and that isn't excluded there (a hole's singularity); null if none.
	 */
	private fun fieldAt(level: Level, position: Vector3dc, minPull: Double): FieldPhysics? {
		val all = sources(level)
		if (all.isEmpty()) return null
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val near = all.filter { source ->
			if (source.excludes(position)) return@filter false
			if (source.kind.alwaysFelt) return@filter true
			val strength = source.strengthAt(position)
			strength != 0.0 && c * c * strength >= minPull
		}
		if (near.isEmpty()) return null
		val types = CompiledFieldTypes.all().map { it.second.type }
		val instances = FieldSet.ordered(FieldSourceInstances.inPhysics(near, position), types)
		return FieldPhysics(
			FieldSet(instances, CompiledFieldTypes::of)
		)
	}

	/** Things this deep inside the horizon (fraction of r_s, spheroidal radius) have reached the singularity. */
	const val SINGULARITY_RADIUS = 0.15

	fun onEntityJoin(event: EntityJoinLevelEvent) {
		val hole = event.entity as? BlackHoleEntity ?: return
		index.getOrPut(event.level) { Collections.newSetFromMap(WeakHashMap()) }.add(hole)
		generation++
	}

	fun onEntityLeave(event: EntityLeaveLevelEvent) {
		val hole = event.entity as? BlackHoleEntity ?: return
		index[event.level]?.remove(hole)
		generation++
	}

	fun blackHoles(level: Level): List<BlackHole> {
		val stamp = level.gameTime * 1_000_003L + generation
		cache[level]?.let { (at, holes) -> if (at == stamp) return holes }
		val holes = index[level].orEmpty().filter { !it.isRemoved }.map { it.snapshot() }
		cache[level] = stamp to holes
		return holes
	}

	private fun entity(level: Level, id: String): BlackHoleEntity? =
		index[level].orEmpty().firstOrNull { it.stringUUID == id && !it.isRemoved }

	fun addBlackHole(level: ServerLevel, hole: BlackHole) {
		val entity = AstronauticsEntities.BLACK_HOLE.get().create(level) ?: return
		entity.setPos(hole.x, hole.y, hole.z)
		entity.apply(hole)
		level.addFreshEntity(entity)
	}

	/** Applies [change] to the hole with [id], if it still exists. */
	fun updateBlackHole(level: ServerLevel, id: String, change: (BlackHole) -> BlackHole) {
		val entity = entity(level, id) ?: return
		entity.apply(change(entity.snapshot()))
		generation++
	}

	fun removeBlackHoles(level: ServerLevel, predicate: (BlackHole) -> Boolean): Int {
		val doomed = index[level].orEmpty().filter { !it.isRemoved && predicate(it.snapshot()) }
		doomed.forEach { it.discard() }
		return doomed.size
	}

	// (The holes, from their entities, one provider among the rest: every system sees every source alike.)
	private val providers: MutableList<FieldSource.Provider> = CopyOnWriteArrayList(listOf(FieldSource.Provider { level -> blackHoles(level).map { it.source() } }))

	/** Adds a supplier of non-hole sources (gravity generators, warp drives, tests); [removeProvider] takes it away. */
	fun addProvider(provider: FieldSource.Provider) {
		providers += provider
	}

	fun removeProvider(provider: FieldSource.Provider) {
		providers -= provider
	}

	/** Whether nothing curves spacetime in [level]. */
	fun isFlat(level: Level): Boolean = sources(level).isEmpty()

	/** Every source in [level], holes among them: what every system that asks about spacetime there sees. */
	fun sources(level: Level): List<FieldSource<*>> = providers.flatMap { it.sources(level) }

	/** The same as [sources]. */
	fun fieldSources(level: Level): List<FieldSource<*>> = sources(level)

	/**
	 * Coordinate acceleration (blocks/s²) of a free body at [position] (blocks) moving at [velocity] (blocks/s): its
	 * geodesic acceleration in the registered field types' compiled field of every source near enough to pull
	 * ([FieldPhysics]: the same H light and the lens follow, overlaps exact, moving sources included). Writes into
	 * [dest] and returns it.
	 */
	fun acceleration(level: Level, position: Vector3dc, velocity: Vector3dc, dest: Vector3d): Vector3d {
		dest.zero()
		val field = fieldAt(level, position, MIN_ACCELERATION) ?: return dest
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val v = DoubleArray(3)
		val a = DoubleArray(3)
		GameFrame.toPhysics(Vector3d(velocity).div(c), v)
		field.acceleration(DoubleArray(3), v, a)
		return GameFrame.toGame(a, 0, dest).mul(c * c)
	}

	/**
	 * The tidal tensor at [position] for a body moving at [velocity] (blocks/s): E_ij = ∂a_i/∂x_j (1/s², game axes),
	 * by central differences of [acceleration] over [step] blocks. What stretches and turns an extended body, every
	 * field type alike (Newtonian round a hole: GM/r³ (3 r̂r̂ − 1)).
	 */
	fun tidalTensor(level: Level, position: Vector3dc, velocity: Vector3dc, dest: Matrix3d, step: Double = 0.25): Matrix3d {
		val plus = Vector3d()
		val minus = Vector3d()
		val at = Vector3d()
		for (j in 0..2) {
			at.set(position).setComponent(j, position.get(j) + step)
			acceleration(level, at, velocity, plus)
			at.set(position).setComponent(j, position.get(j) - step)
			acceleration(level, at, velocity, minus)
			plus.sub(minus).div(2.0 * step)
			dest.setColumn(j, plus)
		}
		return dest
	}

	/**
	 * The flow of space at [position] (the river picture): how fast the field's own observers (Eulerian: those it
	 * carries, as a warp bubble its riders) move there, in units of c, game axes. Inward round a hole (twisted round a
	 * spinning one: frame dragging), along the push in a warp bubble or tube, along a Krasnikov tube; none round a mass.
	 */
	fun flow(level: Level, position: Vector3dc, dest: Vector3d): Vector3d {
		dest.zero()
		val field = fieldAt(level, position, 0.0) ?: return dest
		if (!(field.inverseTimeTime(DoubleArray(3)) < 0.0)) return dest
		// dx/dt of the observers along g^{μt}: g^{ti} / g^{tt}.
		return GameFrame.toGame(field.flow(DoubleArray(3), DoubleArray(3)), 0, dest)
	}

	/**
	 * How fast a clock at [position] moving at [velocity] (blocks/s) runs against world time: 1 far from any hole,
	 * less near one or at speed, 0 at a horizon. In the spacetime of every hole together; with none, it's just
	 * special-relativistic time dilation.
	 */
	fun properTimeRate(level: Level, position: Vector3dc, velocity: Vector3dc): Double {
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val v = DoubleArray(3)
		GameFrame.toPhysics(Vector3d(velocity).div(c), v)
		// At a singularity (left out of the sources) no clock runs, as anywhere inside a horizon.
		if (sources(level).any { it.excludes(position) }) return 0.0
		val field = fieldAt(level, position, 0.0)
		if (field == null) {
			val beta2 = minOf(v[0] * v[0] + v[1] * v[1] + v[2] * v[2], 1.0)
			return sqrt(1.0 - beta2)
		}
		val origin = DoubleArray(3)
		val rate = field.properTimeRate(origin, v)
		if (rate > 0.0 || sources(level).none { it.kind.pushes }) return rate
		// Not timelike: at rest (or too slow) against a warp push faster than light, which nothing can be (a bubble
		// standing still, as `astronautics bubble add` places, flows past what's in it). It rides the push instead, as a
		// ship's riders do, on the clock of the push's own observer: the lapse, 1 / sqrt(−g^tt) (1 for a warp push).
		// (Not behind a horizon: there no clock runs.)
		if (field.field.captured(origin)) return 0.0
		val gtt = field.inverseTimeTime(origin)
		return if (gtt < 0.0) 1.0 / sqrt(-gtt) else 0.0
	}

	/**
	 * Outward radiation-pressure acceleration (blocks/s²) at [position] from every feeding hole: the hole's pull
	 * scaled by its Eddington ratio λ = Ṁ/Ṁ_Edd and the matter's [coupling]. At λ·coupling = 1 it cancels gravity.
	 */
	fun radiationAcceleration(level: Level, position: Vector3dc, coupling: Double, dest: Vector3d): Vector3d {
		dest.zero()
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val rel = Vector3d()
		for (hole in blackHoles(level)) {
			if (hole.accretionRate <= 0.0) continue
			val ratio = hole.accretionRate / AstronauticsConfig.eddingtonRate(hole.schwarzschildRadius)
			position.sub(hole.x, hole.y, hole.z, rel)
			val r2 = rel.lengthSquared()
			if (r2 < 1e-6) continue
			val push = ratio * coupling * c * c * hole.mass / r2
			if (push < MIN_ACCELERATION) continue
			dest.add(rel.normalize(push))
		}
		return dest
	}

	/** The hole whose horizon [position] is inside, if any. */
	fun insideHorizon(level: Level, position: Vector3dc): BlackHole? =
		blackHoles(level).firstOrNull { spheroidalRadius(it, position) < it.horizonRadius }

	/**
	 * The hole whose horizon the straight path [from] → [to] entered, if any: a swept test, so something moving
	 * several blocks a tick can't skip over a small horizon between ticks. Treats the horizon as a sphere of its
	 * polar (smallest) Kerr–Schild extent, r₊.
	 */
	fun crossedHorizon(level: Level, from: Vector3dc, to: Vector3dc): BlackHole? =
		blackHoles(level).firstOrNull { closestApproach(it, from, to) < it.horizonRadius }

	private fun closestApproach(hole: BlackHole, from: Vector3dc, to: Vector3dc): Double {
		val seg = Vector3d(to).sub(from)
		val rel = Vector3d(hole.x, hole.y, hole.z).sub(from)
		val len2 = seg.lengthSquared()
		val t = if (len2 > 0.0) (rel.dot(seg) / len2).coerceIn(0.0, 1.0) else 0.0
		return Vector3d(from).fma(t, seg).distance(hole.x, hole.y, hole.z)
	}

	/**
	 * The hole whose end [position] has reached, if any: a spinning hole's inner horizon (BlackHole.innerHorizonRadius,
	 * the wall that destroys what falls in), or a hole's singularity ([SINGULARITY_RADIUS] r_s), whichever is farther out.
	 */
	fun atSingularity(level: Level, position: Vector3dc): BlackHole? =
		blackHoles(level).firstOrNull { spheroidalRadius(it, position) < maxOf(it.innerHorizonRadius, SINGULARITY_RADIUS * it.schwarzschildRadius) }

	private fun spheroidalRadius(hole: BlackHole, position: Vector3dc): Double {
		val p = DoubleArray(3)
		GameFrame.toPhysics(Vector3d(position).sub(hole.x, hole.y, hole.z), p)
		return hole.spheroidalRadius(p[0], p[1], p[2])
	}
}
