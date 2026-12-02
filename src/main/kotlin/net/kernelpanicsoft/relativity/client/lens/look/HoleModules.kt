package net.kernelpanicsoft.relativity.client.lens.look

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.physics.SchwarzschildView
import net.kernelpanicsoft.relativity.physics.accretion.ThinDisk
import net.kernelpanicsoft.relativity.physics.orbit.KerrOrbits
import net.kernelpanicsoft.relativity.physics.shadow.KerrShadow
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.kernelpanicsoft.relativity.spacetime.BlackHoleKind
import net.kernelpanicsoft.relativity.spacetime.Mass
import net.kernelpanicsoft.relativity.spacetime.MassKind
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

/**
 * A black hole (lens_modules/hole.glsl): its shadow (Kerr's, KerrShadow, as seen from the camera), light bent round
 * it, its photon ring, and its accretion disk if it's feeding (from its ISCO out to [DISK_SPAN] times that, and at
 * least [DISK_REACH] M: a fast-turning hole's ISCO is near its horizon; brightness its Eddington ratio, temperatures a
 * thin disk's). What's round it is captured (light bent off the screen near it is read from there).
 *
 * Its record: centre (from the camera), M; α (across the spin axis as seen, −: the side turning toward the camera), β
 * (along it); its disk (brightness, inner and outer radius, sense: 0 brightness for none); its shadow's edge
 * ([SHADOW_BINS] radii, M, in equal angles from α toward β); its disk's temperatures ([DISK_SAMPLES], of its hottest,
 * log-spaced inner to outer). Its globals: the disk scheme, the gas's clock (seconds × c), the scheme's 8 colours.
 */
object HoleModule : LensModule<BlackHole>(BlackHoleKind) {
	const val SHADOW_BINS = 32
	const val DISK_SAMPLES = 16

	/** A disk's outer edge, in its inner edge's (the ISCO's), and at least (in the hole's M). */
	private const val DISK_SPAN = 4.0
	private const val DISK_REACH = 15.0

	override val solver = CreateRelativity.id("hole")
	override val globals = 2 + 8 * 3
	override val most = 8

	/**
	 * Light's way round the hole from the camera, exactly (physics-core SchwarzschildView): its bend far off to far off
	 * (HOLE_BEND) and where it turns (HOLE_TURN), by x = b_c / b on SchwarzschildView.columnOf's spacing; the camera's
	 * part of its sweep, a texture (HoleCamera: by x and y = u / uₜ).
	 */
	override val prelude: String by lazy {
		fun list(values: FloatArray) = values.joinToString(", ") { "%.7e".format(it) }
		"#define SHADOW_BINS $SHADOW_BINS\n#define DISK_SAMPLES $DISK_SAMPLES\n" +
			"#define HOLE_TABLE ${SchwarzschildView.BEND_SAMPLES}\n" +
			"const float HOLE_BEND[${SchwarzschildView.BEND_SAMPLES}] = float[${SchwarzschildView.BEND_SAMPLES}](${list(SchwarzschildView.bendTable)});\n" +
			"const float HOLE_TURN[${SchwarzschildView.TURN_SAMPLES}] = float[${SchwarzschildView.TURN_SAMPLES}](${list(SchwarzschildView.turnTable)});\n" +
			"uniform sampler2D HoleCamera;\n"
	}

	override val textures: Map<String, () -> Int> = mapOf("HoleCamera" to { camera })

	/** The camera's part of light's sweep (SchwarzschildView.cameraTable), R32F, made once. */
	private val camera: Int by lazy {
		val data = org.lwjgl.BufferUtils.createFloatBuffer(SchwarzschildView.cameraTable.size)
		data.put(SchwarzschildView.cameraTable).flip()
		org.lwjgl.opengl.GL11.glGenTextures().also { id ->
			org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, id)
			org.lwjgl.opengl.GL11.glTexImage2D(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL30.GL_R32F,
				SchwarzschildView.CAMERA_X, SchwarzschildView.CAMERA_Y, 0, org.lwjgl.opengl.GL11.GL_RED, org.lwjgl.opengl.GL11.GL_FLOAT, data)
			for ((parameter, value) in listOf(
				org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER to org.lwjgl.opengl.GL11.GL_LINEAR, org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER to org.lwjgl.opengl.GL11.GL_LINEAR,
				org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S to org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T to org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE,
			)) org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, parameter, value)
			org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0)
		}
	}

	/** Shadows by (spin, inclination) to 0.001 and a quarter degree. */
	private val shadows = ConcurrentHashMap<Long, FloatArray>()

	/** Disk temperatures by spin to 0.001. */
	private val profiles = ConcurrentHashMap<Int, FloatArray>()

	override fun packGlobals(context: LensContext, out: LensPacker) {
		out.put(RelativityConfig.Client.Render.diskScheme.ordinal)
		val c = RelativityConfig.speedOfLight(context.level.dimension())
		val minecraft = net.minecraft.client.Minecraft.getInstance()
		val seconds = (context.level.gameTime % 72000L + minecraft.timer.getGameTimeDeltaPartialTick(false)) / 20.0
		out.put(seconds * c)
		for (colour in diskGradient()) out.put(colour)
	}

	override fun pack(data: BlackHole, context: LensContext, out: LensPacker): Shown? {
		val at = context.relative(Vector3d(data.x, data.y, data.z))
		val distance = at.length()
		if (distance > context.reach + SEEN_RS * data.schwarzschildRadius) return null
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
			val ratio = (rate / RelativityConfig.eddingtonRate(data.schwarzschildRadius)).coerceIn(0.05, 2.0)
			val outer = max(DISK_SPAN * inner, DISK_REACH * data.mass)
			out.put(ratio).put(inner).put(outer).put(if (data.spin < 0.0) -1f else 1f)
		}
		out.put(shadow(data.spin, inclination))
		out.put(if (rate > 0.0) profile(chi, max(DISK_SPAN, DISK_REACH * data.mass / KerrOrbits.isco(data.mass, chi))) else FloatArray(DISK_SAMPLES))
		// (What's round it, for light bent off the screen near it: from its centre; LensCaptures lifts it out of the ground.)
		return Shown(distance, if (distance < context.reach) at else null)
	}

	private fun shadow(spin: Double, inclination: Double): FloatArray {
		val s = (spin * 1000.0).roundToInt()
		val i = (Math.toDegrees(inclination) * 4.0).roundToInt()
		return shadows.computeIfAbsent(s.toLong() shl 32 or (i.toLong() and 0xFFFFFFFFL)) {
			val radii = KerrShadow.radii(s / 1000.0, Math.toRadians(i / 4.0), SHADOW_BINS)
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
	private fun diskGradient(): List<FloatArray> = when (RelativityConfig.Client.Render.diskScheme) {
		RelativityConfig.DiskScheme.CUSTOM -> RelativityConfig.Client.Render.diskGradient.let { g ->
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
	override val solver = CreateRelativity.id("mass")

	override fun pack(data: Mass, context: LensContext, out: LensPacker): Shown? {
		val at = context.relative(data.center)
		if (at.length() > context.reach + SEEN_RS * 2.0 * abs(data.mass)) return null
		out.put(at).put(data.mass).put(data.softening)
		return Shown(at.length())
	}
}
