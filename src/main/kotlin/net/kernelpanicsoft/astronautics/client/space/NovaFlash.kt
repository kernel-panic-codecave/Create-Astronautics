package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Death
import net.kernelpanicsoft.astronautics.physics.galaxy.Wreck
import net.kernelpanicsoft.astronautics.client.map.MapLook
import net.kernelpanicsoft.astronautics.space.Doomed
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.Util
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.common.NeoForge
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A star exploding for whoever's in its system: the flash as it goes, all white for a breath; then, as its blast comes (space.Supernovae
 * has what it does), the ground shaking harder and harder, embers on the wind of it, a wall of fire over the horizon; and as it's there, white
 * again, going to black, till you're back from the dead.
 */
object NovaFlash {
	/** How long (seconds) the flash takes to fade by e, and to come. */
	private const val FADES = 3.0
	private const val COMES = 0.25

	/** How long before it's there (seconds) it's felt, its wind blows, and its wall's seen. */
	private const val FELT = 40.0
	private const val WIND = 12.0
	private const val WALL = 6.0

	/** How long (seconds) all's white as it's there, and then takes to fade. */
	private const val HOLDS = 1.5
	private const val CLEARS = 4.0

	/** How far off (blocks) its wall is a second before it's here, how high, how far to either side, and its cells. */
	private const val FAST = 90.0
	private const val HIGH = 260.0
	private const val ACROSS = 60
	private const val UP = 24

	private const val NEVER = Long.MIN_VALUE / 2

	/** Seconds till a blast's where you are (null: none's coming), as of the last tick. */
	var left: Double? = null
		private set

	/** How long before it explodes (seconds) it's counted down over all. */
	private const val COUNTED = 600.0

	/** When (real time, ms) the last one was there. */
	private var struck = NEVER

	fun init() {
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick() }
		NeoForge.EVENT_BUS.addListener<ViewportEvent.ComputeCameraAngles> { shake(it) }
		NeoForge.EVENT_BUS.addListener<RenderLevelStageEvent> { wall(it) }
	}

	/** The star whose system [level]'s in and how far from it (AU), or null between them. */
	private fun from(level: ClientLevel): Pair<Long, Double>? {
		PlanetGravity.of(level)?.let { planet ->
			val top = generateSequence(planet.body) { it.parent }.last { it.star < 0 }
			return planet.star to (top.body ?: return null).orbit.a
		}
		val (outer, at) = SphereFrames.outward(level, SpaceClock.seconds(level), DoubleArray(3)) ?: return null
		return (SystemDimensions.starOf(outer) ?: return null) to sqrt(at.sumOf { it * it }) * SphereFrames.SYSTEM_GRID / Grid.AU
	}

	/** The star of this system that's died, if it has, and how far from it this is (AU). */
	private fun dead(level: ClientLevel): Pair<Death, Double>? {
		val galaxy = GalaxyWorld.client?.takeIf { it.loosed.isNotEmpty() } ?: return null
		val (star, away) = from(level) ?: return null
		return if (star in galaxy.loosed) galaxy.deaths.of(star)?.let { it to away } else null
	}

	/** What's to be told of [star] in [level]: how long till it explodes, if that's known; or till its blast's here, if you're in its way. */
	fun warning(level: ClientLevel, star: Long): Component? {
		val galaxy = GalaxyWorld.client ?: return null
		val death = galaxy.deaths.of(star) ?: return null
		val till = Doomed.left(death, GalaxyWorld.years(level))
		if (till > 0.0) return if (star in GalaxyWorld.doomed) Component.translatable("map.astronautics.doomed", Doomed.words(till)) else null
		return left?.takeIf { from(level)?.first == star }?.let { Component.translatable("map.astronautics.blast", Doomed.words(it)) }
	}

	private fun yearly(level: ClientLevel) = GalaxyWorld.years(level) / maxOf(level.gameTime, 1L)

	private fun tick() {
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level
		if (level != null && minecraft.isPaused) return
		val before = left
		left = null
		if (struck != NEVER && minecraft.player?.isDeadOrDying == false && (Util.getMillis() - struck) / 1000.0 > HOLDS + CLEARS) struck = NEVER
		if (level == null) { struck = NEVER; return }
		val now = dead(level)?.let { (death, away) -> (death.years + death.arrives(away * Wreck.AU) - GalaxyWorld.years(level)) / yearly(level) / 20.0 } ?: 0.0
		if (now <= 0.0) {
			// (As it's there, or it's been just before it's known here: not come to after it.)
			if (before != null && before < 2.0) {
				struck = Util.getMillis()
				minecraft.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.GENERIC_EXPLODE.value(), 0.5f, 1f))
			}
			return
		}
		left = now
		if (now > FELT) return
		val player = minecraft.player ?: return
		val hard = 1.0 - now / FELT
		val random = level.random
		if (random.nextDouble() < 0.04 + 0.16 * hard.pow(3)) level.playLocalSound(player.x, player.y, player.z, SoundEvents.LIGHTNING_BOLT_THUNDER, player.soundSource, (0.2 + 0.9 * hard).toFloat(), 0.5f, false)
		if (now > WIND) return
		val to = LocalTime.toward(level, player.x, player.z) ?: return
		val blow = flat(to).scale(-1.0)
		val much = 1.0 - now / WIND
		repeat((40 * much * much).toInt() + 1) {
			val at = player.position().add(blow.scale(-18.0 * random.nextDouble())).add(random.nextGaussian() * 14.0, random.nextDouble() * 12.0 - 1.0, random.nextGaussian() * 14.0)
			val v = blow.scale(0.4 + 1.4 * much)
			val kind = when (random.nextInt(5)) { 0 -> ParticleTypes.LARGE_SMOKE; 1 -> ParticleTypes.LAVA; else -> ParticleTypes.FLAME }
			level.addParticle(kind, at.x, at.y, at.z, v.x, 0.03, v.z)
		}
	}

	private fun flat(to: Vec3): Vec3 = Vec3(to.x, 0.0, to.z).let { if (it.lengthSqr() < 1.0e-4) Vec3(-1.0, 0.0, 0.0) else it.normalize() }

	/** (As much as the game's own screen effects are let.) */
	private fun shake(event: ViewportEvent.ComputeCameraAngles) {
		val minecraft = Minecraft.getInstance()
		val now = left?.takeIf { it < FELT } ?: return
		if (minecraft.isPaused) return
		val much = (1.0 - now / FELT).pow(3) * 2.6 * minecraft.options.screenEffectScale().get()
		val t = Util.getMillis() / 1000.0
		event.yaw += (much * 0.6 * (sin(t * 41.0) + sin(t * 67.3 + 1.0))).toFloat()
		event.pitch += (much * 0.6 * (sin(t * 53.7 + 2.0) + sin(t * 37.1))).toFloat()
		event.roll += (much * 0.8 * sin(t * 47.9 + 4.0)).toFloat()
	}

	/** The wall of fire over the horizon that way, on a world's ground. */
	private fun wall(event: RenderLevelStageEvent) {
		if (event.stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return
		val level = Minecraft.getInstance().level ?: return
		val now = left?.takeIf { it < WALL } ?: return
		val eye = event.camera.position
		val to = flat(LocalTime.toward(level, eye.x, eye.z) ?: return)
		val far = maxOf(FAST * (now - event.partialTick.getGameTimeDeltaPartialTick(false) / 20.0), 2.0)
		val rises = ((WALL - now) / 1.5).coerceIn(0.0, 1.0)
		val t = Util.getMillis() / 1000.0
		RenderSystem.setShader { GameRenderer.getPositionColorShader() }
		RenderSystem.enableBlend()
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		RenderSystem.disableCull()
		RenderSystem.depthMask(false)
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
		// (Half round you, its ends farther on; it billows, whiter low down, thin at the top.)
		fun corner(i: Int, j: Int) {
			val a = (i.toDouble() / ACROSS - 0.5) * PI * 0.94
			val h = j.toDouble() / UP
			val lumps = 0.5 + 0.22 * sin(9.0 * a + 2.1 * t + 5.0 * h) + 0.18 * sin(23.0 * a - 3.3 * t + 11.0 * h) + 0.14 * sin(47.0 * a + 5.0 * t - 19.0 * h)
			val r = far / cos(a * 0.8) * (1.0 + 0.10 * (lumps - 0.5)) + 14.0 * h * h
			val x = to.x * cos(a) - to.z * sin(a); val z = to.z * cos(a) + to.x * sin(a)
			val high = HIGH * rises * (0.7 + 0.6 * lumps)
			val hot = ((1.0 - h) * (0.55 + 0.9 * lumps)).coerceIn(0.0, 1.0)
			val alpha = ((1.0 - h).pow(0.7) * (0.45 + 0.8 * lumps) * rises).coerceIn(0.0, 1.0) * if (j == UP) 0.0 else 1.0
			builder.addVertex((x * r).toFloat(), (h * high - 60.0).toFloat(), (z * r).toFloat())
				.setColor(1f, (0.25 + 0.7 * hot).toFloat(), (0.05 + 0.8 * hot * hot * hot).toFloat(), alpha.toFloat())
		}
		repeat(2) { for (i in 0 until ACROSS) for (j in 0 until UP) { corner(i, j); corner(i + 1, j); corner(i + 1, j + 1); corner(i, j + 1) } }
		builder.build()?.let(BufferUploader::drawWithShader)
		RenderSystem.depthMask(true)
		RenderSystem.enableCull()
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
	}

	fun render(graphics: GuiGraphics, delta: DeltaTracker) {
		val after = (Util.getMillis() - struck) / 1000.0
		val gone = ((after - HOLDS) / CLEARS).coerceIn(0.0, 1.0)
		val dead = struck != NEVER && Minecraft.getInstance().player?.isDeadOrDying == true
		if (dead) {
			val grey = ((1.0 - gone).pow(2) * 255).toInt()
			graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), (0xFF shl 24) or grey * 0x010101)
			return
		}
		// (Back from it: nothing left of it to see. Living through it, as in creative, it clears.)
		var much = if (struck != NEVER && after < HOLDS + CLEARS) 1.0 - gone else 0.0
		// (Its glow on everything as it's nearly there.)
		var glow = 0.0
		left?.takeIf { it < WIND }?.let { now -> glow = 0.45 * (1.0 - now / WIND).pow(2); much = maxOf(much, 1.0 - Mth.clamp(now / 0.5, 0.0, 1.0)) }
		Minecraft.getInstance().level?.let { level -> dead(level)?.let { (death, _) ->
			val since = ((level.gameTime + delta.getGameTimeDeltaPartialTick(true)) - death.years / yearly(level)) / 20.0
			if (since in 0.0..6.0 * FADES) much = maxOf(much, (since / COMES).coerceAtMost(1.0) * exp(-since / FADES))
		} }
		fun fill(alpha: Double, rgb: Int) { if (alpha > 0.004) graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), ((alpha * 255).toInt().coerceIn(0, 255) shl 24) or rgb) }
		fill(glow, 0xFF7A20)
		// (Its last minutes counted down, and its blast's way here.)
		val minecraft = Minecraft.getInstance()
		minecraft.level?.let { level ->
			val star = Doomed.starAt(level, minecraft.player?.position() ?: return@let) ?: return@let
			val death = GalaxyWorld.client?.deaths?.of(star) ?: return@let
			if (Doomed.left(death, GalaxyWorld.years(level)) < COUNTED) warning(level, star)?.let { MapLook.strip(graphics, graphics.guiWidth() / 2, 7, it, 0xFF6050) }
		}
		fill(much, 0xFFFFFF)
	}
}
