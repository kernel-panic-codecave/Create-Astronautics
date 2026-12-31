package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Death
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Stars about to die, and what one does to its neighbours (docs/space.md, Stars' lives). No one's worlds go unwarned: a star that's to
 * explode is known once anyone's been in its system ([GalaxyWorld.known], kept with the world; its maps mark it and count down), whoever comes there's told, and
 * everyone as it gets near. And for an hour after its light's there, its radiation's in the open of all within [REACH].
 */
object Doomed {
	/** How long before (seconds) all are told. */
	private val TOLD = listOf(36000.0, 3600.0, 600.0, 60.0)

	/** How far (light years) its radiation's any harm, for how long (years: an hour), how often (seconds), and how much, that far and beside it. */
	const val REACH = 25.0
	const val LASTS = 3.0
	private const val EACH = 4
	private const val LEAST = 1.0
	private const val MOST = 5.0

	/** How far (blocks) what's in its way is looked for in space. */
	private const val SHADE = 96.0

	/** The doomed star whose system each player was in, and how long each known one had, last looked. */
	private val at = HashMap<UUID, Long>()
	private val had = HashMap<Long, Double>()

	fun forget() { at.clear(); had.clear() }

	/** How long (seconds of play) [death] still is off at [years] on the galactic clock. */
	fun left(death: Death, years: Double): Double = (death.years - years) / AstronauticsConfig.Server.Galaxy.yearsPerTick / 20.0

	/** So many [seconds], in words. */
	fun words(seconds: Double): Component {
		val s = seconds.roundToLong().coerceAtLeast(0L)
		return when {
			s < 60 -> Component.translatable("time.astronautics.seconds", s)
			s < 3600 -> Component.translatable("time.astronautics.minutes", s / 60, "%02d".format(s % 60))
			s < 100 * 3600 -> Component.translatable("time.astronautics.hours", s / 3600, "%02d".format(s / 60 % 60))
			else -> Component.translatable("time.astronautics.long", "%,d".format(s / 3600))
		}
	}

	/** The star whose system [pos] in [level]'s in, or null between them. */
	fun starAt(level: Level, pos: Vec3): Long? = PlanetGravity.of(level)?.star
		?: SphereFrames.outward(level, SpaceClock.seconds(level), doubleArrayOf(pos.x, pos.y, pos.z))?.first?.let(SystemDimensions::starOf)

	/** Each second. */
	fun tick(server: MinecraftServer, galaxy: Galaxy) {
		for (player in server.playerList.players) {
			val death = starAt(player.level(), player.position())?.let(galaxy.deaths::of)?.takeIf { it.years > galaxy.years }
			if (death == null) { at.remove(player.uuid); continue }
			if (death.star !in GalaxyWorld.known(server)) GalaxyWorld.know(server, death.star)
			if (at.put(player.uuid, death.star) != death.star)
				player.sendSystemMessage(Component.translatable("message.astronautics.doomed.here", nameOf(galaxy, death.star), words(left(death, galaxy.years))).withStyle(ChatFormatting.RED))
		}
		for (star in GalaxyWorld.known(server)) {
			val death = galaxy.deaths.of(star) ?: continue
			val now = left(death, galaxy.years)
			val before = had.put(star, now) ?: continue
			if (now > 0.0 && TOLD.any { it < before && it >= now })
				server.playerList.broadcastSystemMessage(Component.translatable("message.astronautics.doomed.soon", nameOf(galaxy, star), words(now)).withStyle(ChatFormatting.RED), false)
		}
		if (server.tickCount / 20 % EACH == 0) radiation(server, galaxy)
	}

	private fun nameOf(galaxy: Galaxy, star: Long): String = galaxy.star(star)?.let { galaxy.system(it).name } ?: "?"

	private fun radiation(server: MinecraftServer, galaxy: Galaxy) {
		val lately = galaxy.deaths.between(galaxy.years - REACH - LASTS, galaxy.years)
		if (lately.isEmpty()) return
		for (player in server.playerList.players) {
			if (!player.isAlive || player.isSpectator || player.isCreative) continue
			val level = player.serverLevel()
			val planet = PlanetGravity.of(level)
			val here = (if (planet != null) galaxy.star(planet.star)?.let { galaxy.position(it, 0.0) } else SpaceDimensions.lyAt(galaxy, level, player.position())) ?: continue
			val own = starAt(level, player.position())
			for (death in lately) {
				// (In its own system it's the light and the blast that kill: no cover's any help.)
				if (death.star == own) continue
				val way = DoubleArray(3) { death.place[it] - here[it] }
				val far = sqrt(way.sumOf { it * it })
				if (far > REACH || galaxy.years - death.years - far !in 0.0..LASTS) continue
				if (!open(level, player, planet != null, way, far)) continue
				player.displayClientMessage(Component.translatable("message.astronautics.radiation", nameOf(galaxy, death.star)).withStyle(ChatFormatting.RED), true)
				Supernovae.irradiate(player, (LEAST + (MOST - LEAST) * (1.0 - far / REACH)).toFloat(), nameOf(galaxy, death.star))
				break
			}
		}
	}

	/** Whether there's nothing over [player], on a world's ground; or in space, nothing between them and it. */
	private fun open(level: ServerLevel, player: ServerPlayer, ground: Boolean, way: DoubleArray, far: Double): Boolean =
		if (ground) level.canSeeSky(player.blockPosition()) else Supernovae.clear(level, player, Vec3(way[0], way[1], way[2]).scale(SHADE / maxOf(far, 1.0e-9)))
}
