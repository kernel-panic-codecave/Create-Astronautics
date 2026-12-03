package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The component kinds, by id. */
object ComponentKinds {
	private val kinds = LinkedHashMap<String, ComponentKind>()

	fun register(kind: ComponentKind): ComponentKind = kind.also { kinds[it.id] = it }

	fun byId(id: String): ComponentKind? = kinds[id]

	val all: Collection<ComponentKind> get() = kinds.values

	val DISK = register(DiskKind)
	val BARRED_DISK = register(BarredDiskKind)
	val BULGE = register(BulgeKind)
	val RING = register(RingKind)
	val CLUMPS = register(ClumpsKind)
}

/** The arms' untidiness, from a kind's patchiness, waviness, knots and spurs (0: none of each). */
private fun roughness(v: ComponentValues, seed: Long) = ArmRoughness(
	seed, patchiness = v["patchiness"], waviness = v["waviness"] * PI / 180.0,
	knotChance = v["knots"], spurChance = v["spurs"],
)

/** The arm parameters disks share: pitch, width, contrast, untidiness. */
private fun armParams() = listOf(
	Param("pitch", 16.0, 4.0, 45.0),
	Param("arm_width", 0.24, 0.05, 0.6),
	Param("contrast", 0.8, 0.0, 1.0),
	Param("patchiness", 0.6, 0.0, 1.0),
	Param("waviness", 10.0, 0.0, 30.0),
	Param("knots", 0.7, 0.0, 1.0),
	Param("spurs", 0.6, 0.0, 1.0),
)

/** An exponential disk (its scale length, thickness), with spiral arms if it has any. */
object DiskKind : ComponentKind("disk") {
	override val params = listOf(
		Param("scale_length", 0.22, 0.05, 0.5),
		Param("thickness", 0.012, 0.002, 0.1, log = true),
		Param("arms", 2.0, 0.0, 12.0, whole = true),
		Param("phase", 0.0, 0.0, 360.0),
		Param("inner", 0.08, 0.01, 0.5),
	) + armParams()

	override fun build(values: ComponentValues, seed: Long): List<Pair<Double, ShapeComponent>> {
		val arms = values.count("arms").takeIf { it > 0 }?.let {
			SpiralArms(it, values.radians("pitch"), values["arm_width"], values["contrast"], phase = values.radians("phase"),
				inner = values["inner"], roughness = roughness(values, seed))
		}
		return listOf(1.0 to ExponentialDisk(values["scale_length"], values["thickness"], arms))
	}
}

/** A bar (Ferrers: its length, breadth, angle) and a disk whose two arms leave its ends, the region it sweeps thinned. */
object BarredDiskKind : ComponentKind("barred_disk") {
	override val params = listOf(
		Param("bar_share", 0.17, 0.02, 0.6),
		Param("bar_length", 0.3, 0.05, 0.6),
		Param("bar_breadth", 0.07, 0.01, 0.2),
		Param("bar_angle", 0.0, 0.0, 180.0),
		Param("scale_length", 0.21, 0.05, 0.5),
		Param("thickness", 0.012, 0.002, 0.1, log = true),
		Param("hollow", 0.5, 0.0, 1.0),
	) + armParams()

	override fun build(values: ComponentValues, seed: Long): List<Pair<Double, ShapeComponent>> {
		// (As thick as twice the disk, or a third of its breadth if that's more.)
		val height = maxOf(2.0 * values["thickness"], 0.3 * values["bar_breadth"])
		val bar = Bar(values["bar_length"], values["bar_breadth"], height, values.radians("bar_angle"))
		val arms = GalaxyPresets.armsFrom(bar, values.radians("pitch"), values["arm_width"], values["contrast"], roughness(values, seed), values["hollow"])
		val share = values["bar_share"]
		return listOf(1.0 - share to ExponentialDisk(values["scale_length"], values["thickness"], arms), share to bar)
	}

	override fun bulgeShare(values: ComponentValues): Double = values["bar_share"]
}

/** A flattened spheroid of old stars: a bulge, or (big) a whole elliptical. */
object BulgeKind : ComponentKind("bulge") {
	override val params = listOf(
		Param("scale", 0.03, 0.005, 0.3, log = true),
		Param("flattening", 0.7, 0.1, 1.0),
	)

	override fun build(values: ComponentValues, seed: Long) = listOf(1.0 to Spheroid(values["scale"], values["flattening"]) as ShapeComponent)

	override fun bulgeShare(values: ComponentValues): Double = 1.0
}

/** A ring of young stars round the middle. */
object RingKind : ComponentKind("ring") {
	override val params = listOf(
		Param("radius", 0.6, 0.05, 1.0),
		Param("width", 0.06, 0.01, 0.3),
		Param("thickness", 0.02, 0.002, 0.1, log = true),
	)

	override fun build(values: ComponentValues, seed: Long) = listOf(1.0 to Ring(values["radius"], values["width"], values["thickness"]) as ShapeComponent)
}

/** Clumps of young stars scattered through a disk of [spread] (placed by the seed): an irregular's knots. */
object ClumpsKind : ComponentKind("clumps") {
	override val params = listOf(
		Param("count", 14.0, 1.0, 60.0, whole = true),
		Param("spread", 0.7, 0.1, 1.0),
		Param("size", 0.08, 0.01, 0.3, log = true),
		Param("flattening", 0.5, 0.1, 1.0),
	)

	override fun build(values: ComponentValues, seed: Long): List<Pair<Double, ShapeComponent>> {
		val random = SeededRandom(seed)
		val count = values.count("count")
		val size = values["size"]
		val parts = (0 until count).map {
			val r = values["spread"] * sqrt(random.nextDouble())
			val a = 2.0 * PI * random.nextDouble()
			random.range(0.4, 1.6) to Clump(r * cos(a), random.gaussian() * 0.03, r * sin(a), size * random.range(0.5, 1.5), values["flattening"])
		}
		val total = parts.sumOf { it.first }
		return parts.map { (w, c) -> w / total to c as ShapeComponent }
	}
}
