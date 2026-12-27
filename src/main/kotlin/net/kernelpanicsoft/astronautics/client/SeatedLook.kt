package net.kernelpanicsoft.astronautics.client

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.space.Seated
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge

/**
 * The client's own player's look in a seat, kept as their ship's moved to another level ([Seated.Kept]): as it last was
 * aboard, put back once they're in their seat there, before their next tick and before a frame's drawn from it.
 */
object SeatedLook {
	/** The most ticks it's waited for them to be seated there; after, it's let go. */
	private const val MOST_WAIT = 40

	/** A look, in a seat in [level]. */
	private class Look(val level: ResourceLocation, val yaw: Float, val pitch: Float)

	/** The look as it is in the seat they're in (or were last), and as it last was in one in another level. */
	private var now: Look? = null
	private var before: Look? = null

	/** What's to be put back, in which level, and how many ticks it's waited. */
	private var kept: Look? = null
	private var waited = 0

	fun init() {
		Seated.onKept = { told ->
			// (They may be in their seat there already, turned.)
			kept = (if (now?.level == told.level) before else now)?.let { Look(told.level, it.yaw, it.pitch) }
			waited = 0
		}
		NeoForge.EVENT_BUS.addListener<RenderFrameEvent.Pre> { Minecraft.getInstance().player?.let(::putBack) }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Pre> { Minecraft.getInstance().player?.let(::putBack) }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { Minecraft.getInstance().player?.let(::tick) }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { now = null; before = null; kept = null }
	}

	private fun tick(player: LocalPlayer) {
		putBack(player)
		if (kept != null && ++waited > MOST_WAIT) kept = null
		if (player.isPassenger && kept == null) hold(Look(player.level().dimension().location(), player.yRot, player.xRot))
	}

	private fun hold(look: Look) {
		if (now?.level != look.level) before = now
		now = look
	}

	private fun putBack(player: LocalPlayer) {
		val look = kept ?: return
		if (!player.isPassenger || player.level().dimension().location() != look.level) return
		kept = null
		CreateAstronautics.LOGGER.debug("Seated in {}: look {}, {} put back to {}, {}", look.level, player.yRot, player.xRot, look.yaw, look.pitch)
		player.yRot = look.yaw; player.yRotO = look.yaw
		player.xRot = look.pitch; player.xRotO = look.pitch
		player.yHeadRot = look.yaw; player.yHeadRotO = look.yaw
		hold(look)
	}
}
