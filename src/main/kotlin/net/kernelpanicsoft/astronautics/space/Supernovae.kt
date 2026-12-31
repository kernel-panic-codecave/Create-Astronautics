package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Fate
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.Wreck
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import kotlin.math.sqrt

/**
 * What a star's death does in its own system (docs/space.md, Stars' lives; physics-core's Wreck has what becomes of it): its flash burns whoever
 * its light falls on, then its blast goes out, and a world it comes to is gone or changed for good, with all that's on it ([strike]); so is
 * all in its space among its planets. Each world only once, whoever's there or not ([GalaxyWorld.Data.struck]).
 */
object Supernovae {
	/** What dying by one's called. */
	val BLASTED: ResourceKey<DamageType> = ResourceKey.create(Registries.DAMAGE_TYPE, CreateAstronautics.id("supernova"))

	/** How long (years) after it's out its light burns, and how much a second an AU off. */
	private const val BURNS = 0.3
	private const val BURNT = 60.0

	/** How far (blocks) what's in the way of its light is looked for in space. */
	private const val SHADE = 96.0

	/** Each second: those that have died since the world began, as long as there's something still to come of it. */
	fun tick(server: MinecraftServer, galaxy: Galaxy) {
		for (star in galaxy.loosed.keys) {
			val wreck = galaxy.wreck(star) ?: continue
			val since = galaxy.years - wreck.death.years
			if (since < 0.0) continue
			val done = GalaxyWorld.struck(server, star)
			for (n in done until wreck.stage(galaxy.years)) {
				strike(server, galaxy, star, wreck, wreck.struck[n])
				GalaxyWorld.struck(server, star, n + 1)
			}
			val out = wreck.death.reach(since) / Wreck.AU
			if (since < BURNS) burn(server, galaxy, star, out)
			// (Among its planets it's thick enough to leave nothing; farther out, thin.)
			if (since < wreck.death.arrives(Wreck.MELTS * Wreck.AU)) engulf(server, galaxy, star, out)
		}
	}

	/** Where a player was as they left. */
	private const val LEFT = "astronautics_left"

	fun init() {
		// (One who left on a world that's been struck since wasn't spared: the game would put them in the overworld, where they stood there.)
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { it.entity.persistentData.putString(LEFT, it.entity.level().dimension().location().toString()) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			val player = event.entity as? ServerPlayer ?: return@addListener
			val left = player.persistentData.getString(LEFT)
			player.persistentData.remove(LEFT)
			if (left.isEmpty() || left == player.level().dimension().location().toString() || !GalaxyWorld.isGone(player.server, left)) return@addListener
			if (!player.isAlive || player.isSpectator || player.isCreative) return@addListener
			// (Not by hurting them: the game spares anyone just come in.)
			player.health = 0f
			player.die(source(player.serverLevel()))
		}
	}

	private fun source(level: ServerLevel) = DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(BLASTED))

	private fun nameOf(galaxy: Galaxy, star: Long, path: String) = if (star == galaxy.home.id) "home_$path" else "${star.toULong().toString(16)}_$path"

	/** Its blast at a planet: whoever's on it or its moons is dead, and all that's there gone. What's in orbit of one it leaves stays by it. */
	private fun strike(server: MinecraftServer, galaxy: Galaxy, star: Long, whole: Wreck, struck: Wreck.Struck) {
		CreateAstronautics.LOGGER.info("Supernova: {} struck, {}", struck.body.name, struck.fate)
		for ((world, after) in struck.worlds) {
			val name = nameOf(galaxy, star, world.path)
			server.getLevel(PlanetSurfaces.key(name))?.let(::kill)
			GalaxyWorld.gone(server, PlanetSurfaces.key(name))
			PlanetSurfaces.remove(server, name)
			val map = SphereFrames.mapKey(star, world.path)
			for (frame in LocalFrames.frames(server).filter { it.parent == map }) {
				if (struck.body.orbit.a < Wreck.MELTS && wreck(server, frame)) continue
				val r = DoubleArray(3)
				val v = DoubleArray(3)
				frame.at(LocalFrames.now(server), r, v)
				if (after != null) { LocalFrames.reparent(server, frame, SphereFrames.mapKey(star, after), r, v); continue }
				// (Broken up: on among what's left of it, as it went.)
				val was = SystemDimensions.lay(whole.before)
				val body = was.body(world.path) ?: continue
				val at = DoubleArray(3).also { was.position(body, whole.loosed, it) }
				val going = DoubleArray(3).also { was.velocity(body, whole.loosed, it) }
				val grid = SphereFrames.reachScale(body) / SphereFrames.SYSTEM_GRID
				val since = LocalFrames.now(server) - whole.loosed
				for (k in 0..2) { r[k] = at[k] + going[k] * since + r[k] * grid; v[k] = going[k] + v[k] * grid }
				LocalFrames.reparent(server, frame, SystemDimensions.key(star), r, v)
			}
		}
	}

	private fun kill(level: ServerLevel) {
		for (player in level.players().toList()) if (player.isAlive) player.hurt(source(level), Float.MAX_VALUE)
	}

	/** [frame] and all in it gone; but one with nobody in it but someone watching stays (false). */
	private fun wreck(server: MinecraftServer, frame: LocalFrames.Frame): Boolean {
		val level = server.getLevel(frame.key) ?: return true
		if (level.players().isNotEmpty() && level.players().all { it.isSpectator } && LocalFrames.ships(level).isEmpty()) return false
		kill(level)
		GalaxyWorld.gone(server, frame.key)
		LocalFrames.remove(server, frame.id)
		return true
	}

	/** Where [frame]'s origin is from [star] (AU), in its system or by one of its planets; null elsewhere. */
	private fun from(server: MinecraftServer, galaxy: Galaxy, star: Long, frame: LocalFrames.Frame): DoubleArray? {
		if (SystemDimensions.starOf(frame.parent) != star && SphereFrames.mapOf(frame.parent)?.first != star) return null
		val (outer, at) = SphereFrames.outward(galaxy, { LocalFrames.frame(server, it) }, frame.key, LocalFrames.now(server), DoubleArray(3))
		if (SystemDimensions.starOf(outer) != star) return null
		return DoubleArray(3) { at[it] * SphereFrames.SYSTEM_GRID / Grid.AU }
	}

	private fun long(a: DoubleArray) = sqrt(a.sumOf { it * it })

	private fun engulf(server: MinecraftServer, galaxy: Galaxy, star: Long, out: Double) {
		for (frame in LocalFrames.frames(server).toList()) if (long(from(server, galaxy, star, frame) ?: continue) < out) wreck(server, frame)
	}

	/** Its light on whoever's in the open: the nearer the worse; nothing under a roof or in a shadow. */
	private fun burn(server: MinecraftServer, galaxy: Galaxy, star: Long, out: Double) {
		for (frame in LocalFrames.frames(server).toList()) {
			val level = server.getLevel(frame.key) ?: continue
			if (level.players().isEmpty()) continue
			val at = from(server, galaxy, star, frame) ?: continue
			val away = long(at)
			if (away <= out) continue
			val way = Vec3(-at[0] / away, -at[1] / away, -at[2] / away)
			for (player in level.players()) burn(level, player, away) {
				level.clip(ClipContext(player.eyePosition, player.eyePosition.add(way.scale(SHADE)), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty())).type == HitResult.Type.MISS
			}
		}
		for (level in server.allLevels) {
			if (level.players().isEmpty()) continue
			val planet = PlanetGravity.of(level)?.takeIf { it.star == star } ?: continue
			val top = planet.body.parent?.takeIf { it.star < 0 } ?: planet.body
			val away = (top.body ?: continue).orbit.a
			for (player in level.players()) burn(level, player, away) { level.canSeeSky(player.blockPosition()) && LocalTime.at(level, player.x, player.z)?.dark == false }
		}
	}

	private fun burn(level: Level, player: LivingEntity, away: Double, open: () -> Boolean) {
		if (!player.isAlive || player.isSpectator || !open()) return
		player.remainingFireTicks = maxOf(player.remainingFireTicks, 60)
		player.hurt(source(level as ServerLevel), (BURNT / away).coerceIn(0.5, 20.0).toFloat())
	}
}
