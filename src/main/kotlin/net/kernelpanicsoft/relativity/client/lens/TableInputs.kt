package net.kernelpanicsoft.relativity.client.lens



/**
 * What the light table was last built from, to tell whether it needs building again: each input (the lens block, the
 * fields' buffers) as floats, against the snapshot taken at the last build. Changed only where a value moves by more
 * than [TOLERANCE] of itself (or of 1, near 0): far below anything on screen, but above the float noise of values
 * recomputed each frame (a hole's size off in its seventh digit rebuilt the table nearly every frame, by hashes). A
 * snapshot, not rounding: a value by a rounding boundary would still flip.
 */
object TableInputs {
	const val TOLERANCE = 1e-5f

	private val built = HashMap<String, FloatArray>()
	private val current = HashMap<String, FloatArray>()

	/** This frame's [name]d input. */
	fun put(name: String, floats: FloatArray) {
		current[name] = floats
	}

	/** This frame's [name]d input from [buffer]'s floats 0 until [count]. */
	fun put(name: String, buffer: java.nio.FloatBuffer, count: Int) {
		put(name, FloatArray(count) { buffer.get(it) })
	}

	/** The inputs that differ from the last build's (by more than [TOLERANCE]); empty if none. */
	fun changed(): List<String> = current.entries.filter { (name, now) ->
		val was = built[name] ?: return@filter true
		was.size != now.size || now.indices.any { i -> kotlin.math.abs(now[i] - was[i]) > TOLERANCE * maxOf(1f, kotlin.math.abs(was[i])) || now[i].isNaN() != was[i].isNaN() }
	}.map { it.key }

	/** The first few floats of [name] that differ from the last build's: index, then and now (debug). */
	fun differences(name: String, most: Int = 6): String {
		val was = built[name] ?: return "no build yet"
		val now = current[name] ?: return "not put"
		if (was.size != now.size) return "size ${was.size} -> ${now.size}"
		return now.indices.filter { i -> kotlin.math.abs(now[i] - was[i]) > TOLERANCE * maxOf(1f, kotlin.math.abs(was[i])) }.take(most)
			.joinToString { "[$it] ${was[it]} -> ${now[it]}" }
	}

	/** The table was built from this frame's inputs. */
	fun commit() {
		built.clear()
		built.putAll(current)
	}

	/** Forgets the last build: the next frame builds again. */
	fun invalidate() {
		built.clear()
	}
}
