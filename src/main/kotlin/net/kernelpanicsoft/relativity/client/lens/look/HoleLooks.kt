package net.kernelpanicsoft.relativity.client.lens.look

import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.physics.accretion.ThinDisk
import net.kernelpanicsoft.relativity.physics.orbit.KerrOrbits
import net.kernelpanicsoft.relativity.physics.shadow.KerrShadow
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.kernelpanicsoft.relativity.spacetime.Mass
import net.minecraft.client.Minecraft
import org.joml.Vector3d
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** How far (blocks, besides the render distance) a source's bending can show: its strength's this many r_s. */
private const val SEEN_RS = 4000.0

/** The render distance (blocks). */
private fun renderBlocks(): Double = Minecraft.getInstance().options.renderDistance().get() * 16.0

/**
 * A black hole's look: its shadow (Kerr's, KerrShadow, as seen from the camera), light bent round it, its photon ring,
 * and its accretion disk if it's feeding (from its ISCO out to [DISK_SPAN] times that, and at least [DISK_REACH] M: a
 * fast-turning hole's ISCO is near its horizon; brightness its Eddington ratio, temperatures a thin disk's).
 */
object HoleLook : SourceLook<BlackHole> {
	/** A disk's outer edge, in its inner edge's (the ISCO's), and at least (in the hole's M). */
	private const val DISK_SPAN = 4.0
	private const val DISK_REACH = 15.0

	/** Shadows by (spin, inclination) to 0.001 and a quarter degree. */
	private val shadows = ConcurrentHashMap<Long, FloatArray>()

	/** Disk temperatures by spin to 0.001. */
	private val profiles = ConcurrentHashMap<Int, FloatArray>()

	override fun show(data: BlackHole, scene: LensScene) {
		val at = scene.relative(Vector3d(data.x, data.y, data.z))
		val distance = at.length()
		if (distance > renderBlocks() + SEEN_RS * data.schwarzschildRadius) return
		// (Seen from its very centre, no way's toward the camera: nothing to show.)
		if (distance < 1e-6) return
		val m = data.mass
		// (Toward the camera from the hole; the spin axis game up.)
		val toCamera = Vector3d(at).negate().normalize()
		val up = Vector3d(0.0, 1.0, 0.0)
		// (Across the axis, +α: up × toward the camera; the approaching side is −α. Down the axis: any.)
		val alpha = Vector3d(up).cross(toCamera).let { if (it.lengthSquared() < 1e-12) Vector3d(1.0, 0.0, 0.0) else it.normalize() }
		val beta = Vector3d(toCamera).cross(alpha).normalize()
		val inclination = acos(toCamera.y.coerceIn(-1.0, 1.0))
		val shadow = shadow(data.spin, inclination)
		scene.holes += LensScene.Hole(at, m, alpha, beta, shadow, disk(data))
	}

	private fun shadow(spin: Double, inclination: Double): FloatArray {
		val s = (spin * 1000.0).roundToInt()
		val i = (Math.toDegrees(inclination) * 4.0).roundToInt()
		return shadows.computeIfAbsent(s.toLong() shl 32 or (i.toLong() and 0xFFFFFFFFL)) {
			val radii = KerrShadow.radii(s / 1000.0, Math.toRadians(i / 4.0), LensScene.SHADOW_BINS)
			FloatArray(radii.size) { k -> radii[k].toFloat() }
		}
	}

	private fun disk(hole: BlackHole): LensScene.Disk? {
		val rate = max(hole.accretionRate, hole.feedRate)
		if (rate <= 0.0) return null
		val chi = abs(hole.spin)
		val inner = KerrOrbits.isco(hole.mass, chi)
		val ratio = (rate / RelativityConfig.eddingtonRate(hole.schwarzschildRadius)).coerceIn(0.05, 2.0)
		val outer = max(DISK_SPAN * inner, DISK_REACH * hole.mass)
		return LensScene.Disk(inner, outer, if (hole.spin < 0.0) -1f else 1f, ratio.toFloat(), profile(chi, outer / inner))
	}

	/** A thin disk's temperatures (of its hottest) from its ISCO out to [span] times it: T ∝ flux^¼. */
	private fun profile(chi: Double, span: Double): FloatArray = profiles.computeIfAbsent((chi * 1000.0).roundToInt()) { key ->
		val disk = ThinDisk((key / 1000.0).coerceIn(0.0, 0.998))
		val inner = disk.innerRadius
		val n = LensScene.DISK_SAMPLES
		val temperatures = DoubleArray(n) { k ->
			val r = inner * exp(ln(span) * (k + 0.5) / n)
			disk.flux(r, steps = 400).coerceAtLeast(0.0).pow(0.25)
		}
		val hottest = temperatures.max().takeIf { it > 0.0 } ?: 1.0
		FloatArray(n) { k -> (temperatures[k] / hottest).toFloat() }
	}
}

/** A weak-field mass's look: light bent round it (out, if it's negative). */
object MassLook : SourceLook<Mass> {
	override fun show(data: Mass, scene: LensScene) {
		val at = scene.relative(data.center)
		if (at.length() > renderBlocks() + SEEN_RS * 2.0 * abs(data.mass)) return
		scene.masses += LensScene.Mass(at, data.mass, data.softening)
	}
}
