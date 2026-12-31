package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.Spaghettification
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import kotlin.math.sqrt

/**
 * Black holes and neutron stars among the stars (docs/space.md: compact bodies), as what's in a frame falling by one meets
 * them. The frame falls with all that's in it, so the pull itself isn't felt; what's felt is its tide, stretching beings
 * (Spaghettification) and tearing ships (SableSpacetimeForces) as a small hole's does. Whatever reaches the horizon, or a
 * neutron star's surface, is gone. A magnetar's flares burn whoever's out in the open near it.
 */
object CompactStars {
	/** The tide across a frame: along the way [along] (unit) to what raises it, [each] block's ends pulled apart (blocks a second squared). */
	class Tide(val along: Vector3d, val each: Double)

	/** The frames feeling a tide now, by their ids. */
	private val tides = HashMap<Long, Tide>()

	/** The least tide worth feeling (a block's, blocks a second squared). */
	private const val LEAST = 1e-3

	/** How many places on its way through a tick a frame's looked for at: near a hole it goes thousands of blocks in one. */
	private const val STEPS = 16

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { tides.clear() }
	}

	/** [body]'s Schwarzschild radius, 2GM/c², true blocks. */
	fun horizon(body: PlayBody): Double = 2.0 * SphereFrames.gm(body) / (SystemDimensions.LIGHT * SystemDimensions.LIGHT)

	/** [body]'s radius, true blocks: a black hole's horizon, a neutron star's surface. */
	fun radius(body: PlayBody): Double = body.radius * SphereFrames.SYSTEM_GRID

	/** [play]'s neutron stars and black holes. */
	fun of(play: PlaySystem): List<PlayBody> = play.stars.filter { star -> star.kind?.let(CompactBody::near) == true }

	/** The tide of [body] at [distance] true blocks, a block's ends pulled apart (blocks a second squared): 2GM/r³. */
	fun tide(body: PlayBody, distance: Double): Double = 2.0 * SphereFrames.gm(body) / (distance * distance * distance)

	/** The tide across [level], if it's a frame near enough to one to feel it. */
	fun tide(level: ServerLevel): Tide? = if (tides.isEmpty()) null else LocalFrames.idOf(level.dimension())?.let { tides[it] }

	private fun tick(server: MinecraftServer) {
		tides.clear()
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		val r = DoubleArray(3)
		val at = DoubleArray(3)
		for (frame in LocalFrames.frames(server).toList()) {
			val star = SystemDimensions.starOf(frame.parent)?.let { galaxy.star(it) } ?: continue
			val play = SystemDimensions.play(galaxy.system(star))
			for (body in of(play)) {
				var nearest = Double.MAX_VALUE
				for (k in STEPS downTo 0) {
					val then = t - k / (20.0 * STEPS)
					frame.at(then, r, null)
					play.position(body, frame.own(then), at)
					nearest = minOf(nearest, sqrt((0..2).sumOf { (at[it] - r[it]) * (at[it] - r[it]) }) * SphereFrames.SYSTEM_GRID)
				}
				if (server.tickCount % 10 == 0) burn(server, frame, CompactBody.of(galaxy, star, body.star).flare(frame.own(t)), Vector3d(at[0] - r[0], at[1] - r[1], at[2] - r[2]), nearest)
				if (nearest <= radius(body)) {
					swallow(server, frame, body)
					break
				}
				val each = tide(body, nearest)
				if (each < LEAST || each <= (tides[frame.id]?.each ?: 0.0)) continue
				val along = Vector3d(at[0] - r[0], at[1] - r[1], at[2] - r[2])
				tides[frame.id] = Tide(if (along.lengthSquared() > 0.0) along.normalize() else Vector3d(1.0, 0.0, 0.0), each)
			}
		}
	}

	/** How near a magnetar (true blocks) its flares burn. */
	const val BURNS = 2.0e7

	/** What a flare at its strongest does each half second to whoever's nearly within it, and the least worth doing. */
	private const val BURN = 2.0
	private const val LEAST_BURN = 0.25

	/** How far toward it (blocks) something in the way shelters from a flare. */
	private const val SHELTER = 48.0

	/** A magnetar's [flare] on those in [frame], it [toward] there and [distance] true blocks off: whoever has nothing between them and it is burnt, less the farther. */
	private fun burn(server: MinecraftServer, frame: LocalFrames.Frame, flare: Double, toward: Vector3d, distance: Double) {
		val harm = BURN * flare * (1.0 - distance / BURNS)
		if (harm < LEAST_BURN) return
		val level = server.getLevel(frame.key) ?: return
		val way = toward.normalize(SHELTER)
		for (entity in LocalFrames.loose(level) + level.players().filter { it.isPassenger }) {
			if (entity !is LivingEntity || !entity.isAlive) continue
			val from = entity.eyePosition
			val hit = level.clip(ClipContext(from, from.add(way.x, way.y, way.z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity))
			if (hit.type == HitResult.Type.MISS) entity.hurt(level.damageSources().onFire(), harm.toFloat())
		}
	}

	/** All in [frame] into [body]: ships, beings and things gone, and the frame with them, unless a player who can't be hurt is left in it. */
	private fun swallow(server: MinecraftServer, frame: LocalFrames.Frame, body: PlayBody) {
		val level = server.getLevel(frame.key) ?: return
		val ships = LocalFrames.ships(level)
		(SubLevelContainer.getContainer(level) as? ServerSubLevelContainer)?.let { container ->
			for (ship in ships) container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
		}
		var lost = 0
		for (entity in LocalFrames.loose(level)) {
			if (Spaghettification.unhurt(entity)) continue
			if (entity is LivingEntity) { if (entity.isAlive) { Spaghettification.kill(entity); lost++ } }
			else if (entity !is Player) entity.discard()
		}
		if (ships.isNotEmpty() || lost > 0) CreateAstronautics.LOGGER.info("Frame {} fell into {}: {} ships, {} beings", frame.id, body.name, ships.size, lost)
		if (level.players().isEmpty()) LocalFrames.remove(server, frame.id)
	}
}
