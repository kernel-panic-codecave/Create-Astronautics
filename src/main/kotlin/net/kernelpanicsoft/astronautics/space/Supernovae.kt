package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Fate
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.Wreck
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.FallingBlockEntity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import kotlin.math.abs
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
		val soon = ArrayList<Ending>()
		val yearly = AstronauticsConfig.Server.Galaxy.yearsPerTick
		for (star in galaxy.loosed.keys) {
			val wreck = galaxy.wreck(star) ?: continue
			val since = galaxy.years - wreck.death.years
			if (since < 0.0) continue
			val done = GalaxyWorld.struck(server, star)
			for (struck in wreck.struck.drop(done)) if (struck.years - galaxy.years in 0.0..(LAST + 2) * 20 * yearly) for ((world, _) in struck.worlds)
				server.getLevel(PlanetSurfaces.key(nameOf(galaxy, star, world.path)))?.takeIf { it.players().isNotEmpty() }?.let { soon += Ending(it.dimension(), struck.years) }
			for (n in done until wreck.stage(galaxy.years)) {
				strike(server, galaxy, star, wreck, wreck.struck[n])
				GalaxyWorld.struck(server, star, n + 1)
			}
			val out = wreck.death.reach(since) / Wreck.AU
			if (since < BURNS) burn(server, galaxy, star, out)
			// (Among its planets it's thick enough to leave nothing; farther out, thin.)
			if (since < wreck.death.arrives(Wreck.MELTS * Wreck.AU)) engulf(server, galaxy, star, out)
		}
		ending = soon
	}

	/** How long (seconds) before it's there the wind of it's felt, and the ground goes; and before it takes whoever's there along. */
	private const val LAST = 5
	private const val TAKES = 1.4

	/** How far round someone (blocks), how many places a tick at most the ground's torn up at, and how many pieces of it there may be in the air. */
	private const val TORN = 28
	private const val PLACES = 16
	private const val PIECES = 600

	private var ending: List<Ending> = emptyList()

	/** The last seconds of the world [key], its star's blast there at [years]: its ground torn up and blown away from it, and at last whoever's on it. */
	private class Ending(private val key: ResourceKey<Level>, private val years: Double) {
		fun tick(server: MinecraftServer) {
			val level = server.getLevel(key) ?: return
			val left = (years - GalaxyWorld.years(server)) / AstronauticsConfig.Server.Galaxy.yearsPerTick / 20.0
			if (left > LAST || left < -1.0) return
			val hard = 1.0 - (left / LAST).coerceIn(0.0, 1.0)
			val random = level.random
			val flying = level.allEntities.count { it is FallingBlockEntity }
			for (player in level.players()) {
				val to = LocalTime.toward(level, player.x, player.z) ?: continue
				val away = Vec3(-to.x, 0.0, -to.z).let { if (it.lengthSqr() < 1.0e-4) Vec3(1.0, 0.0, 0.0) else it.normalize() }
				if (flying < PIECES) repeat((PLACES * hard).toInt() + 1) {
					val at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, BlockPos.containing(player.x - 8.0 * away.x + random.nextInt(-TORN, TORN + 1), 0.0, player.z - 8.0 * away.z + random.nextInt(-TORN, TORN + 1))).below()
					val state = level.getBlockState(at)
					if (abs(at.y - player.y) > TORN || state.isAir || !state.fluidState.isEmpty || state.hasBlockEntity() || state.getDestroySpeed(level, at) < 0f) return@repeat
					FallingBlockEntity.fall(level, at, state).run {
						disableDrop()
						isNoGravity = true
						deltaMovement = away.scale(0.3 + 1.1 * hard * random.nextDouble()).add(0.0, 0.25 + 0.6 * random.nextDouble(), 0.0)
						hurtMarked = true
					}
				}
				if (left < TAKES && player.isAlive && !player.isSpectator && level.canSeeSky(player.blockPosition())) {
					player.deltaMovement = away.scale(1.6).add(0.0, 0.7, 0.0)
					player.hurtMarked = true
				}
			}
		}
	}

	/** Where a player was as they left. */
	private const val LEFT = "astronautics_left"

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { event -> for (end in ending) end.tick(event.server) }
		// (Any the server stopped too soon to take down.)
		NeoForge.EVENT_BUS.addListener<ServerStartedEvent> { event -> for (level in GalaxyWorld.gone(event.server)) DynamicDimensions.remove(event.server, DynamicDimensions.key(ResourceLocation.parse(level)), delete = true) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { ending = emptyList(); Doomed.forget() }
		// (One who left on a world that's been struck since wasn't spared: the game would put them in the overworld, where they stood there.)
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { it.entity.persistentData.putString(LEFT, it.entity.level().dimension().location().toString()) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			val player = event.entity as? ServerPlayer ?: return@addListener
			val left = player.persistentData.getString(LEFT)
			player.persistentData.remove(LEFT)
			if (left.isEmpty() || left == player.level().dimension().location().toString() || !GalaxyWorld.isGone(player.server, left)) return@addListener
			end(player, source(player.serverLevel(), "away", AWAYS))
		}
	}

	/** How many ways there are to tell of a death by a blast, by one's light, and of one away as it came, by another's radiation (the language's `death.attack.astronautics.supernova.<how>.<n>`: who, on what world, by what star). */
	const val BLASTS = 14
	const val LIGHTS = 6
	const val AWAYS = 3
	const val RAYS = 4

	/** Dying of one, told one way of the many there are. */
	private class Blasted(type: Holder<DamageType>, private val how: String, private val ways: Int, private val world: String, private val star: String) : DamageSource(type) {
		override fun getLocalizedDeathMessage(dead: LivingEntity): Component =
			Component.translatable("death.attack.astronautics.supernova.$how.${1 + dead.random.nextInt(ways)}", dead.displayName, world, star)
	}

	private fun source(level: ServerLevel, how: String, ways: Int, world: String = "", star: String = ""): DamageSource =
		Blasted(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(BLASTED), how, ways, world, star)

	/** [player]'s dead of it, whatever they've drunk or hold (and, unlike by hurting them, however lately they came in). */
	private fun end(player: ServerPlayer, by: DamageSource) {
		if (!player.isAlive || player.isSpectator || player.isCreative) return
		player.combatTracker.recordDamage(by, player.health)
		player.health = 0f
		player.die(by)
	}

	/** A star's name as it's told of. */
	private fun starName(server: MinecraftServer, star: Long): String = GalaxyWorld.of(server).let { galaxy -> galaxy.star(star)?.let { galaxy.system(it).name } } ?: "their star"

	private fun nameOf(galaxy: Galaxy, star: Long, path: String) = if (star == galaxy.home.id) "home_$path" else "${star.toULong().toString(16)}_$path"

	/** Its blast at a planet: whoever's on it or its moons is dead, and all that's there gone. What's in orbit of one it leaves stays by it. */
	private fun strike(server: MinecraftServer, galaxy: Galaxy, star: Long, whole: Wreck, struck: Wreck.Struck) {
		CreateAstronautics.LOGGER.info("Supernova: {} struck, {}", struck.body.name, struck.fate)
		for ((world, after) in struck.worlds) {
			val name = nameOf(galaxy, star, world.path)
			server.getLevel(PlanetSurfaces.key(name))?.let { kill(it, world.name, whole.before.name) }
			GalaxyWorld.gone(server, PlanetSurfaces.key(name))
			PlanetSurfaces.remove(server, name)
			val map = SphereFrames.mapKey(star, world.path)
			for (frame in LocalFrames.frames(server).filter { it.parent == map }) {
				if (struck.body.orbit.a < Wreck.MELTS && wreck(server, star, frame)) continue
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

	private fun kill(level: ServerLevel, world: String, star: String) {
		for (player in level.players().toList()) end(player, source(level, "blast", BLASTS, world, star))
	}

	/** [frame] and all in it gone; but one with nobody in it but someone watching stays (false). */
	private fun wreck(server: MinecraftServer, star: Long, frame: LocalFrames.Frame): Boolean {
		val level = server.getLevel(frame.key) ?: return true
		if (level.players().isNotEmpty() && level.players().all { it.isSpectator } && LocalFrames.ships(level).isEmpty()) return false
		starName(server, star).let { kill(level, it, it) }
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
		for (frame in LocalFrames.frames(server).toList()) if (long(from(server, galaxy, star, frame) ?: continue) < out) wreck(server, star, frame)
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
			for (player in level.players()) burn(level, player, star, away) {
				clear(level, player, way.scale(SHADE))
			}
		}
		for (level in server.allLevels) {
			if (level.players().isEmpty()) continue
			val planet = PlanetGravity.of(level)?.takeIf { it.star == star } ?: continue
			val top = planet.body.parent?.takeIf { it.star < 0 } ?: planet.body
			val away = (top.body ?: continue).orbit.a
			for (player in level.players()) burn(level, player, star, away) { level.canSeeSky(player.blockPosition()) && LocalTime.at(level, player.x, player.z)?.dark == false }
		}
	}

	/** Whether there's nothing in the way [to] there (blocks) from [player]'s eyes. */
	fun clear(level: ServerLevel, player: ServerPlayer, to: Vec3): Boolean =
		level.clip(ClipContext(player.eyePosition, player.eyePosition.add(to), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty())).type == HitResult.Type.MISS

	/** [much] harm to [player] by the radiation of [star], gone off near by (Doomed). */
	fun irradiate(player: ServerPlayer, much: Float, star: String) {
		player.hurt(source(player.serverLevel(), "rays", RAYS, star = star), much)
	}

	private fun burn(level: Level, player: LivingEntity, star: Long, away: Double, open: () -> Boolean) {
		if (!player.isAlive || player.isSpectator || !open()) return
		// (Not set alight: the game's flames would be all they'd see of it.)
		player.hurt(source(level as ServerLevel, "light", LIGHTS, star = starName(level.server, star)), (BURNT / away).coerceIn(0.5, 20.0).toFloat())
	}
}
