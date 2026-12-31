package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyles
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Gas and ice giants' air (docs/space.md: giants as thick air) as something to be in: they've no ground and no level of
 * their own, so diving in is done in a frame falling through their maps.
 */
object GiantAir {
	/** How many scale heights over one atmosphere the air's taken to go. */
	const val HEIGHTS = 10.0

	/** What a giant's all worked out from. */
	private data class Made(val seed: Long, val style: GiantStyle, val temperature: Double, val planetClass: PlanetClass)

	private val giants = ConcurrentHashMap<Made, Giant>()

	/** [body]'s air, in [system], as the one of [styles] that it's of has it; null if it's no giant. */
	fun of(system: PlaySystem, body: PlayBody, styles: GiantStyles): Giant? {
		val star = system.system.star
		val planet = body.body?.takeIf { it.build.giant } ?: return null
		val seed = Hash.of(star.id, body.path.hashCode().toLong())
		val temperature = PlanetClass.equilibrium(star.totalLuminosity, planet.orbit.a)
		val made = Made(seed, styles.of(planet.planetClass, planet.build, planet.mass, temperature, seed), temperature, planet.planetClass)
		return giants.getOrPut(made) { Giant(seed, made.style, temperature, planet.planetClass.gases) }
	}

	/** How high (true blocks) [body]'s air thins by e in: as far beside its lowest orbit as a planet's. */
	fun scale(body: PlayBody): Double = PlanetGravity.BOUNDARY_SHARE * SphereFrames.trueRadius(body) / PlanetGravity.SCALE_HEIGHTS

	/** How far (true blocks) from [body]'s middle its air thins to nothing. */
	fun top(body: PlayBody): Double = SphereFrames.trueRadius(body) + THINNEST * scale(body)

	/** Where a frame is in a giant's air: how high (scale heights over one atmosphere), its origin from the giant's middle and how it moves there (true blocks, a second). */
	class Place(val body: PlayBody, val height: Double, val at: Vec3, val velocity: Vec3) {
		/** Its pressure (atmospheres) at [pos], from the frame's origin. */
		fun pressure(pos: Vector3dc): Double {
			val x = at.x + pos.x(); val y = at.y + pos.y(); val z = at.z + pos.z()
			return Giant.pressure((sqrt(x * x + y * y + z * z) - SphereFrames.trueRadius(body)) / scale(body))
		}

		/** How the air at the frame's origin moves by it (blocks a second): turning with the giant. */
		val wind: Vec3 = SurfaceCrossing.ground(at, SphereFrames.day(body)).scale(20.0).subtract(velocity)
	}

	/** Where [frame] is in a giant's air at play time [t]; null if it's in none. */
	fun place(galaxy: Galaxy, frame: LocalFrames.Frame, t: Double): Place? {
		val (_, body) = SphereFrames.body(galaxy, frame.parent) ?: return null
		if (body.body?.build?.giant != true) return null
		val r = DoubleArray(3); val v = DoubleArray(3)
		frame.at(t, r, v)
		val grid = Grid.scale(galaxy, frame.parent)
		val height = (sqrt(r.sumOf { it * it }) * grid - SphereFrames.trueRadius(body)) / scale(body)
		if (height > THINNEST) return null
		return Place(body, height, Vec3(r[0] * grid, r[1] * grid, r[2] * grid), Vec3(v[0] * grid, v[1] * grid, v[2] * grid))
	}

	/** Each level's place, as it was at a game time: asked for many times a tick. */
	private val places = Collections.synchronizedMap(WeakHashMap<Level, Pair<Long, Place?>>())

	/** The air's pressure (atmospheres) at [pos] in [level]: none but in a frame that's in a giant's. */
	@JvmStatic
	fun pressure(level: Level, pos: Vector3dc): Double {
		val now = level.gameTime
		val place = places[level]?.takeIf { it.first == now } ?: run {
			val server = (level as? ServerLevel)?.server
			val galaxy = if (server != null) GalaxyWorld.of(server) else GalaxyWorld.client
			val frame = if (server != null) LocalFrames.frame(server, level.dimension()) else LocalFrames.clientFrame(level.dimension())
			(now to if (galaxy == null || frame == null) null else place(galaxy, frame, SpaceClock.seconds(level))).also { places[level] = it }
		}
		return place.second?.pressure(pos) ?: 0.0
	}

	/**
	 * A tick of [frame]'s in [level] at play time [t], if it's in a giant's air: the drag of the air going by. What all in it
	 * feel alike slows the frame itself, so nothing's flung about in it; what one ship feels otherwise, that ship. And
	 * past what they bear, its ships and whoever's there are crushed. Whether the frame's slowed.
	 */
	fun tick(level: ServerLevel, frame: LocalFrames.Frame, t: Double): Boolean {
		val place = place(GalaxyWorld.of(level.server), frame, t) ?: return false
		val ships = LocalFrames.ships(level).filter { !it.massTracker.isInvalid }
		val each = ships.map { ship ->
			val velocity = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d()) ?: Vector3d()
			val box = ship.plot.boundingBox
			val size = (box.maxX() - box.minX() + 1.0) * (box.maxY() - box.minY() + 1.0) * (box.maxZ() - box.minZ() + 1.0)
			drag(Vector3d(place.wind.x, place.wind.y, place.wind.z).sub(velocity), DRAG * size.pow(2.0 / 3.0) / ship.massTracker.mass, place.pressure(ship.logicalPose().position()))
		}
		val all = Vector3d()
		if (ships.isEmpty()) all.set(drag(Vector3d(place.wind.x, place.wind.y, place.wind.z), FALLING, Giant.pressure(place.height)))
		else {
			val mass = ships.sumOf { it.massTracker.mass }
			for ((ship, by) in ships.zip(each)) all.fma(ship.massTracker.mass / mass, by)
			val none = Vector3d()
			for ((ship, by) in ships.zip(each)) by.sub(all).takeIf { it.length() > LEAST }?.let { RigidBodyHandle.of(ship)?.addLinearAndAngularVelocity(it, none) }
		}
		if (level.gameTime % CRUSHED_EVERY == 0L) crush(level, place, ships)
		if (all.length() <= LEAST) return false
		val r = DoubleArray(3); val v = DoubleArray(3)
		frame.at(t, r, v)
		val k = 1.0 / Grid.scale(GalaxyWorld.of(level.server), frame.parent)
		v[0] += all.x * k; v[1] += all.y * k; v[2] += all.z * k
		frame.fall = Conic(r, v, frame.fall.gm, t)
		return true
	}

	/** How much a tick of air going by at [past] (blocks a second) at [pressure] changes a thing's velocity, [size] its drag at one atmosphere: as the square of its speed, never past the air's own. */
	private fun drag(past: Vector3d, size: Double, pressure: Double): Vector3d {
		val much = size * pressure * past.length() / 20.0
		return past.mul(much / (1.0 + much))
	}

	/** How much pressure (atmospheres) [ship] bears: every ship the same, by the config, till hulls have their own. */
	@Suppress("UNUSED_PARAMETER")
	private fun bears(ship: ServerSubLevel): Double = AstronauticsConfig.Server.Giants.crushPressure

	/** Past what they bear, [ships] lose blocks from the outside in, faster the farther past it, and whoever's in [level] is hurt. */
	private fun crush(level: ServerLevel, place: Place, ships: List<ServerSubLevel>) {
		for (ship in ships) {
			val over = place.pressure(ship.logicalPose().position()) / bears(ship)
			if (over <= 1.0 || ship.isRemoved) continue
			val box = ship.plot.boundingBox
			val from = intArrayOf(box.minX(), box.minY(), box.minZ())
			val size = intArrayOf(box.maxX() - box.minX() + 1, box.maxY() - box.minY() + 1, box.maxZ() - box.minZ() + 1)
			val skin = 2 * (size[0] * size[1] + size[1] * size[2] + size[2] * size[0])
			val random = level.random
			// (In from its box's sides, wherever: the first block met there.)
			repeat(ceil(skin * CRUSHED * over).toInt().coerceIn(1, MOST)) {
				var side = random.nextInt(skin)
				var axis = 0
				while (side >= 2 * size[(axis + 1) % 3] * size[(axis + 2) % 3]) { side -= 2 * size[(axis + 1) % 3] * size[(axis + 2) % 3]; axis++ }
				val at = IntArray(3) { random.nextInt(size[it]) }
				val down = random.nextBoolean()
				for (k in 0 until size[axis]) {
					at[axis] = if (down) size[axis] - 1 - k else k
					val pos = BlockPos(from[0] + at[0], from[1] + at[1], from[2] + at[2])
					val state = level.getBlockState(pos)
					if (state.isAir) continue
					if (state.getDestroySpeed(level, pos) >= 0f) level.destroyBlock(pos, false)
					break
				}
			}
		}
		val over = Giant.pressure(place.height) / AstronauticsConfig.Server.Giants.crushPressure
		if (over <= 1.0) return
		val source = DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(CRUSHED_BY))
		for (entity in level.allEntities.toList()) if (entity is LivingEntity && entity.isAlive) entity.hurt(source, (HURT * over).coerceAtMost(40.0).toFloat())
	}

	/** What crushing's damage is called. */
	val CRUSHED_BY: ResourceKey<DamageType> = ResourceKey.create(Registries.DAMAGE_TYPE, CreateAstronautics.id("crushing"))

	/** Over this many scale heights there's no air to speak of. */
	private const val THINNEST = 16.0

	/** A ship's drag at one atmosphere: half the air's weight (tonnes a cubic block) on each square block of it. */
	private const val DRAG = 6.0e-4

	/** Somebody falling's. */
	private const val FALLING = 5.0e-3

	/** A change of velocity less than this (blocks a second, a tick) isn't made. */
	private const val LEAST = 1.0e-4

	/** How often (ticks) things are crushed, how much of a ship's skin goes each time just past what it bears, the most blocks, and what it does to whoever's there. */
	private const val CRUSHED_EVERY = 10L
	private const val CRUSHED = 0.01
	private const val MOST = 96
	private const val HURT = 2.0
}
