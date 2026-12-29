package net.kernelpanicsoft.astronautics.client.lens.look

import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.RemnantSort
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.Stellar
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.physics.orbit.KerrOrbits
import net.kernelpanicsoft.astronautics.space.CompactStars
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.BlackHole
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.SourceFrame
import net.kernelpanicsoft.astronautics.spacetime.SourceKind
import net.kernelpanicsoft.astronautics.spacetime.SourceOutline
import net.kernelpanicsoft.astronautics.spacetime.box
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A star's black holes and neutron stars as the lens draws them from space (docs/space.md: compact bodies): where each is
 * from the camera, moved toward it and shrunk alike if it's farther than [PUT], so it's the same to the eye and the lens's
 * numbers stay small. Only the lens's: nothing's pulled by them here (their frames fall: CompactStars).
 */
object SkyLenses {
	/** How far from the camera (blocks) one's put at the most: past all that's near, well inside how far the lens reckons light. */
	private const val PUT = 1.0e5

	/** The least ring of bent light round one (its angular radius, radians) worth drawing: a pixel. */
	private const val LEAST_RING = 0.0008

	/** The quickest a hole's disk is shown turning at its inner edge (radians a second): a star's own turns thousands of times a second, only a blur. */
	private const val DISK_TURN = 1.5

	/** How far a hole's jets reach, in its horizons. */
	private const val JETS = 600.0

	/** And an active core's: a tenth of a light year or so. */
	private const val QUASAR_JETS = 2.0e5

	/** From how far (its horizons) a hole's disk is seen as a point of light, all of it ten times farther, and how wide that is (radians). */
	private const val GLARE_FROM = 300.0
	private const val HOLE_GLARE = 0.008

	/** How far a pulsar's beams are seen to reach, and a magnetar's field's loops (true blocks). */
	private const val BEAMS = 5.0e5
	private const val LOOPS = 6.0e4

	/** How wide a neutron star's glare is at the least (radians). */
	private const val GLARE = 0.012

	/** Whether the lens draws [body] (a star [distance] true blocks off) itself. */
	fun draws(body: PlayBody, distance: Double): Boolean =
		Lens.enabled && body.kind?.let(CompactBody::near) == true && sqrt(2.0 * CompactStars.horizon(body) / distance) >= LEAST_RING

	/** What the lens is told of a hole out in space besides itself: how fast its gas's [clock] runs, how bright its [jets] are (0: none) and how far they [reach] (blocks), how bright its [glare] is and how [wide] (radians). */
	class Hole(val clock: Double, val jets: Double, val reach: Double, val glare: Double, val wide: Double)

	/** What's seen: its sources, and each hole's particulars by its id. */
	class Seen(val sources: List<FieldSource<*>>, val holes: Map<String, Hole>)

	val NONE = Seen(emptyList(), emptyMap())

	/** Those to draw from [camera] in [level] now. */
	fun seen(level: ClientLevel, camera: Vec3): Seen {
		if (!SpaceDimensions.isSpace(level)) return NONE
		val galaxy = GalaxyWorld.client ?: return NONE
		val t = SpaceClock.seconds(level, Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false))
		val sources = ArrayList<FieldSource<*>>()
		val holes = HashMap<String, Hole>()
		val (key, cam) = SphereFrames.outward(level, t, doubleArrayOf(camera.x, camera.y, camera.z)) ?: return NONE
		val star = SystemDimensions.starOf(key)?.let { galaxy.star(it) }
		if (star != null) system(galaxy, star, cam, camera, t, sources, holes)
		if (star?.id != StarId.CORE) SpaceDimensions.lyAt(galaxy, level, camera)?.takeIf { drawsCore(galaxy, it) }?.let { at ->
			val way = Vector3d(-at[0], -at[1], -at[2]).mul(Grid.LIGHT_YEAR)
			hole(galaxy, galaxy.coreStar, 0, 2.0 * SphereFrames.gm(SystemDimensions.play(galaxy.system(galaxy.coreStar)).stars[0]) / (SystemDimensions.LIGHT * SystemDimensions.LIGHT),
				"${SKY}core", way, camera, sources, holes)
		}
		return Seen(sources, holes)
	}

	/** How far off (light years) an active core's jets are still drawn. */
	private const val JETS_SEEN = 10.0

	/**
	 * Whether the lens draws [galaxy]'s central black hole from [at] (light years) out in another system or between them: its
	 * ring of bent light big enough to see (the nearest systems', some tenths of a light year to a few off), or its jets.
	 */
	fun drawsCore(galaxy: Galaxy, at: DoubleArray): Boolean {
		val distance = sqrt(at.sumOf { it * it })
		return Lens.enabled && (sqrt(2.0 * galaxy.core.schwarzschildRadius / distance) >= LEAST_RING ||
			distance < JETS_SEEN && CompactBody.of(galaxy, galaxy.coreStar).sort === RemnantSort.QUASAR)
	}

	/** [star]'s own, from [cam] in its system's map. */
	private fun system(galaxy: Galaxy, star: Star, cam: DoubleArray, camera: Vec3, t: Double, sources: MutableList<FieldSource<*>>, holes: MutableMap<String, Hole>) {
		val play = SystemDimensions.play(galaxy.system(star))
		val bodies = CompactStars.of(play)
		for (body in bodies) {
			val at = DoubleArray(3).also { play.position(body, t, it) }
			val way = Vector3d(at[0] - cam[0], at[1] - cam[1], at[2] - cam[2]).mul(SphereFrames.SYSTEM_GRID)
			val distance = way.length()
			if (distance <= CompactStars.radius(body) || !draws(body, distance)) continue
			if (body.kind === StellarKind.BLACK_HOLE) {
				hole(galaxy, star, body.star, CompactStars.horizon(body), "$SKY${body.star}", way, camera, sources, holes)
				continue
			}
			val k = minOf(1.0, PUT / distance)
			val place = Vector3d(camera.x, camera.y, camera.z).fma(k, way)
			sources += neutronStar(play, body, CompactBody.of(galaxy, star, body.star), place, way.normalize(), distance, CompactStars.horizon(body) * k, k, t).source()
		}
	}

	/** Star [index] of [star]'s, a black hole of [horizon] true blocks, [way] true blocks from the camera. */
	private fun hole(galaxy: Galaxy, star: Star, index: Int, horizon: Double, id: String, way: Vector3d, camera: Vec3, sources: MutableList<FieldSource<*>>, holes: MutableMap<String, Hole>) {
		val distance = way.length()
		val k = minOf(1.0, PUT / distance)
		val nature = CompactBody.of(galaxy, star, index)
		val size = horizon * k
		sources += BlackHole(id, camera.x + k * way.x, camera.y + k * way.y, camera.z + k * way.z, size, nature.spin, feedRate = nature.feeding * AstronauticsConfig.eddingtonRate(size)).source()
		// (Its gas goes round at √(M/r³) times its clock.)
		val inner = KerrOrbits.isco(0.5 * size, nature.spin)
		val quasar = nature.sort === RemnantSort.QUASAR
		val jets = quasar || nature.sort === RemnantSort.MICROQUASAR
		// (Its disk, too far off to have a shape: a point of light, coming as that goes.)
		val far = ((distance / horizon / GLARE_FROM).coerceAtLeast(1.0).let { ln(it) / ln(10.0) }).coerceAtMost(1.0)
		// (The core's from other systems as bright and wide at the least as it's seen from farther off, a point in the sky: SpaceSky.)
		val light = if (star.id == StarId.CORE) SpaceSky.coreLight(galaxy, distance / Grid.LIGHT_YEAR) else null
		val glare = if (nature.feeding <= 0.0) 0.0 else maxOf(far * (0.5 + 0.8 * nature.feeding), far * (light?.second ?: 0.0))
		holes[id] = Hole(minOf(SystemDimensions.LIGHT * k, DISK_TURN / sqrt(0.5 * size / inner.pow(3))), if (jets) 0.8 else 0.0, (if (quasar) QUASAR_JETS else JETS) * size,
			glare, maxOf(HOLE_GLARE * (1.0 + 2.0 * nature.feeding), light?.first ?: 0.0))
	}

	/** A magnetar's colour. */
	private const val MAGNETAR = 0xC8A8FF

	/** What a star's hole's id starts with. */
	const val SKY = "sky/"

	private fun neutronStar(play: PlaySystem, body: PlayBody, nature: CompactBody, place: Vector3d, way: Vector3d, distance: Double, horizon: Double, k: Double, t: Double): CompactStar {
		val size = CompactStars.radius(body) * k
		val inside = 1.0 - horizon / size
		val turned = 2.0 * PI * ((t / nature.turn) % 1.0)
		// (Turning hundreds of times a second, its poles are a blur round its axis, its beams two wide cones: steady, no flicker.)
		val blurred = nature.sort === RemnantSort.MILLISECOND
		val pole = if (blurred) Vector3d(0.0, 1.0, 0.0) else Vector3d(sin(nature.tilt) * cos(turned), cos(nature.tilt), sin(nature.tilt) * sin(turned))
		// (Its glare by how far its hot poles are turned to the camera, bent light showing them some way round: its pulse.)
		val toward = -pole.dot(way)
		fun shown(c: Double) = maxOf(0.0, 1.0 - (1.0 - c) * inside)
		val system = play.system.star
		val temperature = if (body.star == 0) system.temperature else system.companions[body.star - 1].temperature
		// (Reddened climbing out.)
		val beams = nature.sort === RemnantSort.PULSAR || blurred
		val magnetar = nature.sort === RemnantSort.MAGNETAR
		val flare = nature.flare(t)
		// (A beam sweeping over the camera: brighter for that moment, never sharply.)
		val swept = if (nature.sort === RemnantSort.PULSAR) exp(-(1.0 - abs(toward)) / 0.02) else 0.0
		return CompactStar(place, 0.5 * horizon, size, if (magnetar) MAGNETAR else Stellar.blackBodyColour(temperature * sqrt(inside)), pole,
			0.55 + 0.35 * (shown(toward) + shown(-toward)) + 0.6 * swept + 1.5 * flare,
			maxOf(GLARE, 6.0 * size / (distance * k)) * (1.0 + swept + 6.0 * flare),
			if (blurred) 0.25 else if (beams) 0.55 else 0.0, BEAMS * k, if (blurred) 0.45 else 0.05,
			if (magnetar) 0.18 + 0.6 * flare else 0.0, LOOPS * k)
	}
}

/**
 * A neutron star as the lens draws it: at [center], its M ([mass]) and surface's [radius] (blocks), its colour [rgb], the
 * way its magnetic [pole] points, its [glare]'s brightness and how [wide] it is (radians); its [beams]' brightness (0: none), how
 * far they reach ([beamReach]) and widen for each block out ([beamSpread]); its field's [loops]' brightness (0: none) and reach
 * ([loopReach]).
 */
data class CompactStar(val center: Vector3dc, val mass: Double, val radius: Double, val rgb: Int, val pole: Vector3dc, val glare: Double, val wide: Double,
	val beams: Double, val beamReach: Double, val beamSpread: Double, val loops: Double, val loopReach: Double) {
	fun source() = CompactStarKind.of(this)
}

/** Neutron stars seen from space ([CompactStar]): the lens's alone, no field of their own in a level. */
object CompactStarKind : SourceKind<CompactStar> {
	override val name = "neutron star"
	override fun instances(data: CompactStar, frame: SourceFrame) = emptyList<SourceInstance>()
	override fun strengthAt(data: CompactStar, position: Vector3dc) = data.mass / maxOf(data.center.distanceSquared(position), data.radius * data.radius)
	override fun centre(data: CompactStar) = data.center
	override fun contains(data: CompactStar, position: Vector3dc) = position.distance(data.center) < data.radius
	override fun region(data: CompactStar) = box(data.center, 2.0 * data.radius)
	override fun outline(data: CompactStar) = listOf(SourceOutline.Sphere(data.center, data.radius, data.rgb))
}
