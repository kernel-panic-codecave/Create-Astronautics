package net.kernelpanicsoft.astronautics.client.lens.look

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.physics.accretion.ThinDisk
import net.kernelpanicsoft.astronautics.physics.orbit.KerrOrbits
import net.kernelpanicsoft.astronautics.physics.shadow.KerrShadow
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.spacetime.BlackHole
import net.kernelpanicsoft.astronautics.spacetime.BlackHoleKind
import net.kernelpanicsoft.astronautics.spacetime.Mass
import net.kernelpanicsoft.astronautics.spacetime.MassKind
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
internal const val SEEN_RS = 4000.0

/** How far off (its r_s) a hole's light's still worked out exactly. */
private const val TABLED_RS = 5000.0

/**
 * A black hole (lens_modules/hole.glsl): its shadow (Kerr's, KerrShadow, as seen from the camera), light bent round
 * it, its photon ring, and its accretion disk if it's feeding (from its ISCO out to [DISK_SPAN] times that, and at
 * least [DISK_REACH] M: a fast-turning hole's ISCO is near its horizon; brightness its Eddington ratio, temperatures a
 * thin disk's). What's round it is captured (light bent off the screen near it is read from there).
 *
 * Its record: centre (from the camera), M; α (across the spin axis as seen, −: the side turning toward the camera), β
 * (along it); its disk (brightness, inner and outer radius, sense: 0 brightness for none); its shadow's edge
 * ([SHADOW_BINS] radii, M, in equal angles from α toward β); its disk's temperatures ([DISK_SAMPLES], of its hottest,
 * log-spaced inner to outer); its spin (a/M, signed), its table's slot ([table]; −1: none), its gas's clock
 * (seconds × c) its jets (brightness, 0 for none, and length)
 * and its glare from afar (brightness, 0 for none, and width, radians). Its globals: the disk scheme, the scheme's 8 colours.
 */
object HoleModule : LensModule<BlackHole>(BlackHoleKind) {
	const val SHADOW_BINS = 32
	const val DISK_SAMPLES = 16

	/** A disk's outer edge, in its inner edge's (the ISCO's), and at least (in the hole's M). */
	private const val DISK_SPAN = 4.0
	private const val DISK_REACH = 15.0

	override val solver = CreateAstronautics.id("hole")
	override val common = CreateAstronautics.id("beam")
	override val globals = 1 + 8 * 3
	override val most = 8

	override val prelude: String = "#define SHADOW_BINS $SHADOW_BINS\n#define DISK_SAMPLES $DISK_SAMPLES\n"

	/** Shadows by (spin, inclination) to 0.001 and a quarter degree. */
	private val shadows = ConcurrentHashMap<Long, FloatArray>()

	/** Disk temperatures by spin to 0.001. */
	private val profiles = ConcurrentHashMap<Int, FloatArray>()

	/** The least spin its table's worked out with (a/M). */
	private const val MIN_SPIN = 0.01

	/** Where a record's table slot is (after its spin). */
	private const val SLOT_AT = 14 + SHADOW_BINS + DISK_SAMPLES + 1

	/**
	 * A hole's light, Kerr's, worked out once a frame round it (lens_tables/hole.glsl): 384 out from it by 192 round,
	 * for the nearest 4 (the rest are Schwarzschild's, from its own tables, Kerr's edge a shift).
	 */
	override val table = LensTable(CreateAstronautics.id("hole"), 384, 192, 4, SLOT_AT)

	override fun packGlobals(context: LensContext, out: LensPacker) {
		out.put(AstronauticsConfig.Client.Render.diskScheme.ordinal)
		for (colour in diskGradient()) out.put(colour)
	}

	override fun pack(data: BlackHole, context: LensContext, out: LensPacker): Shown? {
		val at = context.relative(Vector3d(data.x, data.y, data.z))
		val distance = at.length()
		// (A star's, out in space, however far: SkyLenses has seen to it.)
		val sky = context.sky[data.id]
		if (sky == null && distance > context.reach + SEEN_RS * data.schwarzschildRadius) return null
		// (Seen from its very centre, no way's toward the camera: nothing to show.)
		if (distance < 1e-6) return null
		// (Toward the camera from the hole; the spin axis game up.)
		val toCamera = Vector3d(-at.x, -at.y, -at.z).normalize()
		val up = Vector3d(0.0, 1.0, 0.0)
		// (Across the axis, +α: up × toward the camera; the approaching side is −α. Down the axis: any.)
		val alpha = Vector3d(up).cross(toCamera).let { if (it.lengthSquared() < 1e-12) Vector3d(1.0, 0.0, 0.0) else it.normalize() }
		val beta = Vector3d(toCamera).cross(alpha).normalize()
		val inclination = acos(toCamera.y.coerceIn(-1.0, 1.0))
		out.put(at).put(data.mass).put(alpha).put(beta)
		val rate = max(data.accretionRate, data.feedRate)
		val chi = abs(data.spin)
		if (rate <= 0.0) {
			out.put(0f).put(0f).put(0f).put(0f)
		} else {
			val inner = KerrOrbits.isco(data.mass, chi)
			val ratio = (rate / AstronauticsConfig.eddingtonRate(data.schwarzschildRadius)).coerceIn(0.05, 2.0)
			val outer = max(DISK_SPAN * inner, DISK_REACH * data.mass)
			out.put(ratio).put(inner).put(outer).put(if (data.spin < 0.0) -1f else 1f)
		}
		out.put(shadow(data.spin, inclination))
		out.put(if (rate > 0.0) profile(chi, max(DISK_SPAN, DISK_REACH * data.mass / KerrOrbits.isco(data.mass, chi))) else FloatArray(DISK_SAMPLES))
		// (Its spin, a/M, signed: + turning the way the disk does, counter-clockwise seen from above; its table's slot, set
		// once it's placed, the nearest spinning ones first.)
		// (A hole turning slower than that, its table's as if it turned that fast: Kerr's sums are Schwarzschild's in the
		// limit but divide by a, and 0.01 shifts its shadow by about 0.02 M, nothing seen.)
		out.put(if (abs(data.spin) < MIN_SPIN) (if (data.spin < 0.0) -MIN_SPIN else MIN_SPIN) else data.spin)
		out.put(-1f)
		val seconds = (context.level.gameTime % 72000L + Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false)) / 20.0
		out.put(seconds * (sky?.clock ?: AstronauticsConfig.speedOfLight(context.level.dimension())))
		out.put(sky?.jets ?: 0.0).put(sky?.reach ?: 0.0).put(sky?.glare ?: 0.0).put(sky?.wide ?: 1.0)
		// (What's round it, for light bent off the screen near it: from its centre; LensCaptures lifts it out of the ground.)
		// (From very far its light's only turned a little: no table's needed, nor would its sums hold.)
		return Shown(distance, if (sky == null && distance < context.reach) at else null, tabled = distance < TABLED_RS * data.schwarzschildRadius)
	}

	private fun shadow(spin: Double, inclination: Double): FloatArray {
		val s = (spin * 1000.0).roundToInt()
		val i = (toDegrees(inclination) * 4.0).roundToInt()
		return shadows.computeIfAbsent(s.toLong() shl 32 or (i.toLong() and 0xFFFFFFFFL)) {
			val radii = KerrShadow.radii(s / 1000.0, toRadians(i / 4.0), SHADOW_BINS)
			FloatArray(radii.size) { k -> radii[k].toFloat() }
		}
	}

	/** A thin disk's temperatures (of its hottest) from its ISCO out to [span] times it: T ∝ flux^¼. */
	private fun profile(chi: Double, span: Double): FloatArray = profiles.computeIfAbsent((chi * 1000.0).roundToInt()) { key ->
		val disk = ThinDisk((key / 1000.0).coerceIn(0.0, 0.998))
		val inner = disk.innerRadius
		val temperatures = DoubleArray(DISK_SAMPLES) { k ->
			val r = inner * exp(ln(span) * (k + 0.5) / DISK_SAMPLES)
			disk.flux(r, steps = 400).coerceAtLeast(0.0).pow(0.25)
		}
		val hottest = temperatures.max().takeIf { it > 0.0 } ?: 1.0
		FloatArray(DISK_SAMPLES) { k -> (temperatures[k] / hottest).toFloat() }
	}

	/** The disk scheme's colours, hottest first (RGB 0-1, 8 of them): the custom gradient sampled evenly, else the film look's. */
	private fun diskGradient(): List<FloatArray> = when (AstronauticsConfig.Client.Render.diskScheme) {
		AstronauticsConfig.DiskScheme.CUSTOM -> AstronauticsConfig.Client.Render.diskGradient.let { g ->
			List(8) { k -> g.sample(k / 7f).let { c -> floatArrayOf(c.red / 255f, c.green / 255f, c.blue / 255f) } }
		}
		else -> MOVIE_GRADIENT
	}

	/** The film look's colours, hottest first: white-hot, gold, orange, ember (each twice, eight in all). */
	private val MOVIE_GRADIENT = listOf(0xFFF3DC, 0xFFE0A8, 0xFFC56A, 0xFFA040, 0xFF7A1C, 0xC0500C, 0x6A1E04, 0x3A1002).map { c ->
		floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
	}
}

/**
 * A weak-field mass (lens_modules/mass.glsl): light bent round it, out if it's negative. Its record: centre, mass
 * (geometric, blocks, either sign), softening (inside the body).
 */
object MassModule : LensModule<Mass>(MassKind) {
	override val solver = CreateAstronautics.id("mass")

	override fun pack(data: Mass, context: LensContext, out: LensPacker): Shown? {
		val at = context.relative(data.center)
		if (at.length() > context.reach + SEEN_RS * 2.0 * abs(data.mass)) return null
		out.put(at).put(data.mass).put(data.softening)
		return Shown(at.length())
	}
}

/**
 * A neutron star out in space (lens_modules/compact.glsl): its surface, hotter at its magnetic poles, seen part way round its
 * far side; its glare; light bent round it. Its record: centre, M, radius, colour, the pole's way, its glare's brightness and width,
 * its beams' (brightness, length, spread) and its field's loops' (brightness, reach).
 */
object CompactModule : LensModule<CompactStar>(CompactStarKind) {
	override val solver = CreateAstronautics.id("compact")
	override val common = CreateAstronautics.id("beam")
	override val most = 4

	override fun pack(data: CompactStar, context: LensContext, out: LensPacker): Shown {
		val at = context.relative(data.center)
		out.put(at).put(data.mass).put(data.radius)
		for (shift in intArrayOf(16, 8, 0)) out.put(((data.rgb shr shift) and 0xFF) / 255f)
		out.put(data.pole).put(data.glare).put(data.wide)
		out.put(data.beams).put(data.beamReach).put(data.beamSpread).put(data.loops).put(data.loopReach)
		return Shown(at.length())
	}
}
