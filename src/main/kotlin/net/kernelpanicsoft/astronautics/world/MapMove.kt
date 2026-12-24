package net.kernelpanicsoft.astronautics.world

/**
 * A planet's flat ground laid over itself, as its edges join (PlanetSurfaces.edges): moved by ([x], [z]) blocks, or,
 * [turned] half round, each place p to ([x], [z]) − p. Those that take its ground onto itself, repeated for ever every
 * way, are all a planet's edges do: [PlanetNoise.Shape.onto] and [PlanetNoise.Shape.near] find them.
 */
data class MapMove(val turned: Boolean, val x: Long, val z: Long) {
	fun x(at: Double): Double = if (turned) x - at else at + x
	fun z(at: Double): Double = if (turned) z - at else at + z

	/** Where the block at [at] goes (turned, its far corner's where its near one was). */
	fun blockX(at: Long): Long = if (turned) x - 1 - at else at + x
	fun blockZ(at: Long): Long = if (turned) z - 1 - at else at + z

	/** Where the first of [size] blocks from [at] goes, of the same blocks moved. */
	fun startX(at: Long, size: Long): Long = if (turned) x - at - size else at + x
	fun startZ(at: Long, size: Long): Long = if (turned) z - at - size else at + z

	/** This, and then [next]. */
	fun then(next: MapMove): MapMove =
		if (next.turned) MapMove(!turned, next.x - x, next.z - z) else MapMove(turned, x + next.x, z + next.z)

	/** What undoes it. */
	val back: MapMove get() = if (turned) this else MapMove(false, -x, -z)

	companion object {
		val NONE = MapMove(false, 0L, 0L)
	}
}
