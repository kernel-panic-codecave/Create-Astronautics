package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * A number a component kind takes: its [id] (its name's key), [default], range ([min]..[max]), edited on a [log]
 * scale or not, a [whole] number (a count) or not. Angles are in degrees.
 */
class Param(val id: String, val default: Double, val min: Double, val max: Double, val log: Boolean = false, val whole: Boolean = false) {
	/** [value] held to its range (and rounded, if [whole]). */
	fun clamp(value: Double): Double = value.coerceIn(min, max).let { if (whole) it.roundToInt().toDouble() else it }
}

/**
 * A kind of galaxy component (a disk, a bulge, a bar with arms...): its [id], the numbers it takes ([params]), and
 * how it builds its parts of a galaxy's shape from them. Each kind is its own class, registered in [ComponentKinds].
 */
abstract class ComponentKind(val id: String) {
	abstract val params: List<Param>

	/** How much of the component's stars are bulge (a bulge's all, a bar's its share): the central black hole grows with it. */
	open fun bulgeShare(values: ComponentValues): Double = 0.0

	/** Its parts: each share of the component's weight (summing to 1) and the shape part; [seed] its own. */
	abstract fun build(values: ComponentValues, seed: Long): List<Pair<Double, ShapeComponent>>

	fun param(id: String): Param = params.first { it.id == id }

	/** Its parameters at their defaults, as [overrides] change them. */
	fun values(vararg overrides: Pair<String, Double>): Map<String, Double> {
		val map = params.associate { it.id to it.default }.toMutableMap()
		for ((k, v) in overrides) map[k] = param(k).clamp(v)
		return map
	}
}

/** A component's numbers, read by name (defaults for any missing). */
class ComponentValues(private val kind: ComponentKind, private val values: Map<String, Double>) {
	operator fun get(id: String): Double = values[id] ?: kind.param(id).default

	fun radians(id: String): Double = get(id) * PI / 180.0

	fun count(id: String): Int = get(id).roundToInt()
}

/** One component of a design: its [kind], its [weight] (its share of the stars, against the others') and [values]. */
class DesignComponent(val kind: ComponentKind, val weight: Double, val values: Map<String, Double>) {
	fun withWeight(weight: Double) = DesignComponent(kind, weight.coerceIn(0.0, 1.0), values)

	fun with(id: String, value: Double) = DesignComponent(kind, weight, values + (id to kind.param(id).clamp(value)))
}

/**
 * A galaxy's design: its components. Builds the shape (each component's parts weighted by its share, each seeded from
 * the galaxy's seed and its place in the list), and reads and writes itself as text (worlds save it, packets carry it):
 * `kind w=weight a=1 b=2;kind ...`.
 */
class GalaxyDesign(val components: List<DesignComponent>) {
	/** The share of all its stars that are bulge (ComponentKind.bulgeShare, weighted by the components' weights). */
	val bulgeShare: Double get() {
		val total = components.sumOf { it.weight }
		if (total <= 0.0) return 0.0
		return components.sumOf { c -> c.weight * c.kind.bulgeShare(ComponentValues(c.kind, c.values)) } / total
	}

	fun shape(seed: Long): GalaxyShape {
		val parts = components.withIndex().flatMap { (i, c) ->
			c.kind.build(ComponentValues(c.kind, c.values), Hash.of(seed, i.toLong())).map { (share, part) -> c.weight * share to part }
		}.filter { it.first > 0.0 }
		return GalaxyShape(parts.ifEmpty { listOf(1.0 to Spheroid(0.1, 0.7)) })
	}

	fun encode(): String = components.joinToString(";") { c ->
		(listOf(c.kind.id, "w=${c.weight}") + c.kind.params.map { "${it.id}=${c.values[it.id] ?: it.default}" }).joinToString(" ")
	}

	companion object {
		/** A design from [encode]'s text (unknown kinds and numbers skipped, missing ones at their defaults); null if none. */
		fun decode(text: String): GalaxyDesign? {
			val components = text.split(";").mapNotNull { part ->
				val words = part.trim().split(" ").filter { it.isNotEmpty() }
				val kind = words.firstOrNull()?.let(ComponentKinds::byId) ?: return@mapNotNull null
				var weight = 1.0
				val values = kind.values().toMutableMap()
				for (word in words.drop(1)) {
					val (key, number) = word.split("=", limit = 2).takeIf { it.size == 2 } ?: continue
					val value = number.toDoubleOrNull() ?: continue
					if (key == "w") weight = value.coerceIn(0.0, 1.0)
					else kind.params.firstOrNull { it.id == key }?.let { values[key] = it.clamp(value) }
				}
				DesignComponent(kind, weight, values)
			}
			return if (components.isEmpty()) null else GalaxyDesign(components)
		}
	}
}
