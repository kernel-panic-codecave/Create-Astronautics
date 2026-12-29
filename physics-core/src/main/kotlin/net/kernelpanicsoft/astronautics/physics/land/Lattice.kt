package net.kernelpanicsoft.astronautics.physics.land

/** Square cells over a planet's ground, [cells] each way of its [side], that fold with it (GuyouMap): each and the one it's turned onto are one. */
internal open class Lattice(side: Double, val cells: Int) {
	val cell = side / cells

	/** Cell ([i], [j])'s own on the map (as a number), and whether it's that turned half round (its lowest bit). */
	fun own(i: Int, j: Int): Long {
		val a = i.mod(cells); val b = j.mod(cells)
		val a2 = (cells / 2 - 1 - a).mod(cells); val b2 = (cells / 2 - 1 - b).mod(cells)
		val turned = b2 < b || b2 == b && a2 < a
		return if (turned) (a2.toLong() shl 32) or (b2.toLong() shl 1) or 1L else (a.toLong() shl 32) or (b.toLong() shl 1)
	}
}
