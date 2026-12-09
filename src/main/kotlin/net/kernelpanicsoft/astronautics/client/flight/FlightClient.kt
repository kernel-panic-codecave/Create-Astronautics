package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import com.mojang.blaze3d.platform.InputConstants
import dev.nyon.klf.MOD_BUS
import foundry.veil.api.client.util.Easing
import net.kernelpanicsoft.astronautics.content.flight.CockpitBlock
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.minecraft.Util
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Vector3d
import org.lwjgl.glfw.GLFW

/**
 * Flying a ship from its cockpit (Space Engineers style): seated in a cockpit, the movement keys move the ship along its
 * axes (Space up, Ctrl down), the mouse turns it instead of your head (EntityTurnMixin; your view stays locked ahead),
 * Q and E roll it, Z toggles the
 * inertial dampeners, X SAS (KSP's T opens chat here). Sent to the server each tick ([PilotInput]). Q and E don't drop items or open the inventory while
 * you fly.
 */
object FlightClient {
	private const val CATEGORY = "key.categories.astronautics.flight"
	val DOWN = KeyMapping("key.astronautics.ship_down", GLFW.GLFW_KEY_LEFT_CONTROL, CATEGORY)
	val ROLL_LEFT = KeyMapping("key.astronautics.ship_roll_left", GLFW.GLFW_KEY_Q, CATEGORY)
	val ROLL_RIGHT = KeyMapping("key.astronautics.ship_roll_right", GLFW.GLFW_KEY_E, CATEGORY)
	val DAMPENERS = KeyMapping("key.astronautics.ship_dampeners", GLFW.GLFW_KEY_Z, CATEGORY)
	val SAS = KeyMapping("key.astronautics.ship_sas", GLFW.GLFW_KEY_X, CATEGORY)
	val FREE_LOOK = KeyMapping("key.astronautics.ship_free_look", GLFW.GLFW_KEY_LEFT_ALT, CATEGORY)

	/** Mouse movement this tick, while flying (pixels, scaled by sensitivity: as the game turns the player). */
	private var mouseX = 0.0
	private var mouseY = 0.0
	private var dampeners = false
	private var sas = true

	/** The local pilot's input as last sent (their cockpit's stick shows it, CockpitEffect). */
	var lastInput: PilotInput? = null
		private set

	/** Mouse turn (degrees, as the game would turn the player) for full stick. */
	private const val FULL_STICK = 1.5

	fun init() {
		MOD_BUS.addListener<RegisterKeyMappingsEvent> { event ->
			for (key in listOf(DOWN, ROLL_LEFT, ROLL_RIGHT, DAMPENERS, SAS, FREE_LOOK)) event.register(key)
		}
		MOD_BUS.addListener<RegisterClientReloadListenersEvent> {
			it.registerReloadListener(ThrusterShells)
			it.registerReloadListener(FlightMeshes)
		}
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Pre> { claimKeys() }
		NeoForge.EVENT_BUS.addListener<RenderFrameEvent.Pre> { lookForward() }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick(); FlightEffects.prune() }
	}

	/** Whether the local player sits in a cockpit now. */
	@JvmStatic
	fun piloting(): Boolean {
		val player = Minecraft.getInstance().player ?: return false
		return PilotInput.cockpit(player) != null
	}

	/** Whether the mouse steers the ship now: piloting, and not holding free look (then it turns the head as usual). */
	@JvmStatic
	fun steering(): Boolean = piloting() && !isDown(FREE_LOOK)

	/** The player's turn by the mouse, taken for the ship while flying (EntityTurnMixin). */
	@JvmStatic
	fun mouse(yaw: Double, pitch: Double) {
		mouseX += yaw
		mouseY += pitch
	}

	private fun tick() {
		val minecraft = Minecraft.getInstance()
		val player = minecraft.player ?: return
		if (!piloting()) {
			mouseX = 0.0; mouseY = 0.0
			return
		}
		while (DAMPENERS.consumeClick()) {
			dampeners = !dampeners
			player.displayClientMessage(Component.translatable("message.astronautics.dampeners",
				Component.translatable(if (dampeners) "message.astronautics.dampeners.on" else "message.astronautics.dampeners.off")), true)
		}
		while (SAS.consumeClick()) {
			sas = !sas
			player.displayClientMessage(Component.translatable("message.astronautics.sas",
				Component.translatable(if (sas) "message.astronautics.dampeners.on" else "message.astronautics.dampeners.off")), true)
		}
		val input = player.input
		val up = (if (input.jumping) 1.0 else 0.0) - (if (down()) 1.0 else 0.0)
		val move = Vector3d(-input.leftImpulse.toDouble(), up, input.forwardImpulse.toDouble())
		val roll = (if (isDown(ROLL_RIGHT)) 1.0 else 0.0) - (if (isDown(ROLL_LEFT)) 1.0 else 0.0)
		val turn = Vector3d((-mouseY / FULL_STICK).coerceIn(-1.0, 1.0), (mouseX / FULL_STICK).coerceIn(-1.0, 1.0), roll)
		mouseX = 0.0; mouseY = 0.0
		val controls = PilotInput(move, turn, dampeners, sas)
		lastInput = controls
		AstronauticsNetwork.toServer(controls)
	}

	/**
	 * Q and E are the ship's while flying: their presses taken before the game's own key handling (later this tick)
	 * would drop an item or open the inventory with them.
	 */
	private fun claimKeys() {
		if (!piloting()) return
		val options = Minecraft.getInstance().options
		for (key in listOf(ROLL_LEFT, ROLL_RIGHT, DOWN)) for (vanilla in options.keyMappings) {
			if (vanilla !== key && vanilla.same(key)) while (vanilla.consumeClick()) {}
		}
	}

	/** Seconds the view takes back ahead after free look, and its curve. */
	private const val RETURN_SECONDS = 0.35f
	private val RETURN_EASING = Easing.EASE_OUT_CUBIC

	/** Where the view was when free look was let go (yaw, pitch), and when (ms); null once back ahead. */
	private var returnFrom: Pair<Float, Float>? = null
	private var returnStart = 0L

	/**
	 * The pilot's view held to the cockpit's forward each frame: the mouse turns the ship, not the head, and Sable turns
	 * a seated player's view with their ship (roll too), so their own look is set in the ship's frame, level and ahead.
	 * Holding free look leaves it the head's; let go, it eases back ahead.
	 */
	private fun lookForward() {
		val player = Minecraft.getInstance().player ?: return
		val pos = PilotInput.cockpit(player) ?: run { returnFrom = null; return }
		if (isDown(FREE_LOOK)) {
			returnFrom = player.yRot to player.xRot
			returnStart = Util.getMillis()
			return
		}
		val ahead = CockpitBlock.forward(player.level().getBlockState(pos)).toYRot()
		var yaw = ahead
		var pitch = 0f
		returnFrom?.let { (fromYaw, fromPitch) ->
			val t = ((Util.getMillis() - returnStart) / 1000f / RETURN_SECONDS).coerceIn(0f, 1f)
			val e = RETURN_EASING.ease(t)
			// (The short way round.)
			yaw = fromYaw + Mth.wrapDegrees(ahead - fromYaw) * e
			pitch = fromPitch * (1f - e)
			if (t >= 1f) returnFrom = null
		}
		player.yRot = yaw; player.yRotO = yaw
		player.xRot = pitch; player.xRotO = pitch
		player.yHeadRot = yaw; player.yHeadRotO = yaw
	}

	private fun down(): Boolean = isDown(DOWN)

	// (Read from the keyboard itself: Q and E are bound to vanilla actions too, whose mappings would claim the press.)
	private fun isDown(key: KeyMapping): Boolean {
		val window = Minecraft.getInstance().window.window
		val code = key.key
		return code.type == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(window, code.value)
	}
}
