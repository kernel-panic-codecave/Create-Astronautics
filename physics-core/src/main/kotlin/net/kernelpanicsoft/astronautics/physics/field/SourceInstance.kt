package net.kernelpanicsoft.astronautics.physics.field

/**
 * One field source: its [type], where it is ([centre]: the anchor its type's expressions are relative to), its
 * [parameters] (its type's parameters' components in order) and, for a union type, the [group] it joins (a tube's
 * segments share one).
 *
 * Every type is written with vectors (a hole's spin, a tube's span, a bubble's axes), so a source works in any frame
 * whose axes are turned from the physics': [turned] gives it in another.
 */
class SourceInstance(val type: FieldType, val centre: DoubleArray, val parameters: DoubleArray, val group: Int = 0,
	/**
	 * How fast the source moves (units of c, the frame's axes), or null: its field then is H(x − V t) (a warp bubble
	 * carried along), and matter moving through it feels the change (FieldSet.timeRate). Light's lens takes it frozen.
	 */
	val velocity: DoubleArray? = null,
) {
	init {
		require(centre.size == 3) { "a centre is 3 numbers" }
		require(parameters.size == type.parameters.sumOf { it.components }) { "${type.id} takes ${type.parameters.sumOf { it.components }} numbers, given ${parameters.size}" }
	}

	/**
	 * This source in a frame where a point x is at [place](x) and a direction d along [turn](d): its centre placed, its
	 * vector parameters turned, its scalars as they are.
	 */
	fun turned(place: (DoubleArray) -> DoubleArray, turn: (DoubleArray) -> DoubleArray): SourceInstance {
		val out = DoubleArray(parameters.size)
		var i = 0
		for (parameter in type.parameters) {
			if (parameter.components == 1) {
				out[i] = parameters[i]
			} else {
				val v = turn(doubleArrayOf(parameters[i], parameters[i + 1], parameters[i + 2]))
				out[i] = v[0]; out[i + 1] = v[1]; out[i + 2] = v[2]
			}
			i += parameter.components
		}
		return SourceInstance(type, place(centre), out, group, velocity?.let(turn))
	}
}
