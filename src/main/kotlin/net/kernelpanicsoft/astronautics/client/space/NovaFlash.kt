package net.kernelpanicsoft.astronautics.client.space

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.multiplayer.ClientLevel
import kotlin.math.exp

/** The flash as the star whose system you're in explodes: all white, for a breath. */
object NovaFlash {
	/** How long (seconds) it takes to fade by e, and to come. */
	private const val FADES = 3.0
	private const val COMES = 0.25

	/** The star whose system [level]'s in, or null between them. */
	private fun starOf(level: ClientLevel): Long? = PlanetGravity.of(level)?.star
		?: SphereFrames.outward(level, SpaceClock.seconds(level), DoubleArray(3))?.first?.let(SystemDimensions::starOf)

	fun render(graphics: GuiGraphics, delta: DeltaTracker) {
		val level = Minecraft.getInstance().level ?: return
		val galaxy = GalaxyWorld.client ?: return
		if (galaxy.loosed.isEmpty()) return
		val yearly = GalaxyWorld.years(level) / maxOf(level.gameTime, 1L)
		// (Seconds since; the few there are are looked through before asking where this is.)
		val flashing = galaxy.loosed.keys.mapNotNull { star -> galaxy.deaths.of(star)?.let { star to ((level.gameTime + delta.getGameTimeDeltaPartialTick(true)) - it.years / yearly) / 20.0 } }.filter { it.second in 0.0..6.0 * FADES }
		if (flashing.isEmpty()) return
		val star = starOf(level) ?: return
		val since = flashing.firstOrNull { it.first == star }?.second ?: return
		val much = (since / COMES).coerceAtMost(1.0) * exp(-since / FADES)
		graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), ((much * 255).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF)
	}
}
