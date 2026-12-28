package net.kernelpanicsoft.astronautics.client

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.sound.AstronauticsSounds
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.BlackHole
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.spacetime.WormholeMouth
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.sounds.Music
import net.minecraft.sounds.SoundEvent
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.SelectMusicEvent
import net.neoforged.neoforge.common.NeoForge
import dev.architectury.registry.registries.RegistrySupplier

/**
 * The mod's music in place of vanilla's, most pressing first:
 * - aboard a ship at warp, anywhere: [AstronauticsSounds.WARP_MUSIC], straight away (cutting off what was playing);
 * - near something strange, anywhere ([Anomaly]: a black hole, a neutron star's system, a wormhole's mouth or throat):
 *   its own piece, straight away, coming back after short pauses while you stay;
 * - in a star system, or a local frame falling through one: [AstronauticsSounds.SPACE_MUSIC]; between the stars and
 *   in the galaxy's core, the quieter [AstronauticsSounds.DEEP_SPACE_MUSIC] (vanilla's pauses).
 * Out of a world (the title screen), and anywhere else, vanilla's own.
 */
object SpaceMusic {
	private const val LEAST_PAUSE = 12000
	private const val MOST_PAUSE = 24000

	/** How often (ticks) what's near is looked for again. */
	private const val LOOK_TICKS = 20L

	/** How near a black hole counts (its horizon radii; at least the blocks after). */
	private const val HOLE_REACH = 40.0
	private const val HOLE_LEAST = 96.0

	/** How near a wormhole's mouth counts (its throat radii; at least the blocks after). */
	private const val MOUTH_REACH = 12.0
	private const val MOUTH_LEAST = 48.0

	/** What strange thing is near, each with its music. */
	enum class Anomaly(private val sound: RegistrySupplier<SoundEvent>) {
		BLACK_HOLE(AstronauticsSounds.BLACK_HOLE_MUSIC),
		NEUTRON_STAR(AstronauticsSounds.NEUTRON_STAR_MUSIC),
		WORMHOLE(AstronauticsSounds.WORMHOLE_MUSIC);

		val music: Music by lazy { music(sound, 600, 2400, true) }
	}

	private fun music(sound: RegistrySupplier<SoundEvent>, least: Int, most: Int, replace: Boolean) =
		Music(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound.get()), least, most, replace)

	private val space by lazy { music(AstronauticsSounds.SPACE_MUSIC, LEAST_PAUSE, MOST_PAUSE, false) }
	private val deepSpace by lazy { music(AstronauticsSounds.DEEP_SPACE_MUSIC, LEAST_PAUSE, MOST_PAUSE, false) }
	private val warp by lazy { music(AstronauticsSounds.WARP_MUSIC, 20, 60, true) }

	/** What's near, as last looked for, and when. */
	@Volatile
	var anomaly: Anomaly? = null
		private set
	private var lookedAt = Long.MIN_VALUE

	fun init() {
		NeoForge.EVENT_BUS.addListener<SelectMusicEvent> { event ->
			val minecraft = Minecraft.getInstance()
			val level = minecraft.level ?: return@addListener
			val player = minecraft.player ?: return@addListener
			if (ShipSounds.atWarp) {
				event.setMusic(warp)
				return@addListener
			}
			if (level.gameTime - lookedAt >= LOOK_TICKS || level.gameTime < lookedAt) {
				lookedAt = level.gameTime
				anomaly = look(level, player.position())
			}
			anomaly?.let {
				event.setMusic(it.music)
				return@addListener
			}
			if (!SpaceDimensions.isSpace(level)) return@addListener
			val key = SphereFrames.outward(level, SpaceClock.seconds(level), DoubleArray(3))?.first ?: level.dimension()
			val cell = SpaceDimensions.cellOf(key)
			val galaxy = GalaxyWorld.client
			val deep = cell != null && (cell == StarId.CORE || galaxy?.spaceCells?.isInterstellar(cell) == true)
			event.setMusic(if (deep) deepSpace else space)
		}
	}

	/** The strange thing near [at] in [level], if there is one. */
	private fun look(level: ClientLevel, at: Vec3): Anomaly? {
		if (Throats.isThroat(level) || NaturalWormholes.inThroat(level)) return Anomaly.WORMHOLE
		for (source in SpacetimeField.sources(level)) {
			when (val data = source.data) {
				is BlackHole -> if (at.distanceTo(Vec3(data.x, data.y, data.z)) < maxOf(HOLE_LEAST, HOLE_REACH * data.schwarzschildRadius)) return Anomaly.BLACK_HOLE
				is WormholeMouth -> if (at.distanceTo(Vec3(data.center.x(), data.center.y(), data.center.z())) < maxOf(MOUTH_LEAST, MOUTH_REACH * data.throat)) return Anomaly.WORMHOLE
			}
		}
		// (In a system round a dead star's remnant, or a frame falling through one.)
		val key = SphereFrames.outward(level, SpaceClock.seconds(level), DoubleArray(3))?.first ?: level.dimension()
		val star = SystemDimensions.starOf(key)?.let { GalaxyWorld.client?.star(it) } ?: return null
		return when (star.kind) {
			StellarKind.BLACK_HOLE -> Anomaly.BLACK_HOLE
			StellarKind.NEUTRON_STAR -> Anomaly.NEUTRON_STAR
			else -> null
		}
	}
}
