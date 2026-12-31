package net.kernelpanicsoft.astronautics.client.flight

import com.mojang.blaze3d.platform.InputConstants
import dev.nyon.klf.MOD_BUS
import foundry.veil.api.client.util.Easing
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannel
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.Util
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.client.settings.IKeyConflictContext
import net.neoforged.neoforge.common.NeoForge
import org.joml.Vector3d
import org.lwjgl.glfw.GLFW
import kotlin.math.abs

/**
 * Flying a ship, its yoke in your hands ([Helm]): the keys are KSP's, and the mouse moves the yoke instead of your head
 * (EntityTurnMixin), springing back when you stop. W and S pitch, A and D yaw, Q and E roll; Shift and Ctrl push the throttle up and
 * down, Z full, X none; T is SAS, R the RCS jets, C the dampeners, V the impulse drive, B the warp drive, U the antigravity drives; H and N, J and L, I and K move it by its jets, forward and back, left
 * and right, down and up. Sent to the server each tick ([PilotInput]). Escape lets go. Those keys do nothing else meanwhile. The hotbar's the
 * ship's actions ([HelmBar]).
 */
object FlightClient {
	private const val CATEGORY = "key.categories.astronautics.flight"

	/** While a yoke's held: these keys are the ship's then, and never at odds with what they do on foot. */
	private object Flying : IKeyConflictContext {
		override fun isActive(): Boolean = helm != null
		override fun conflicts(other: IKeyConflictContext): Boolean = this === other
	}

	private val KEYS = ArrayList<KeyMapping>()

	private fun key(name: String, code: Int) = KeyMapping("key.astronautics.ship_$name", Flying, InputConstants.Type.KEYSYM.getOrCreate(code), CATEGORY).also { KEYS += it }

	private val PITCH_DOWN = key("pitch_down", GLFW.GLFW_KEY_W)
	private val PITCH_UP = key("pitch_up", GLFW.GLFW_KEY_S)
	private val YAW_LEFT = key("yaw_left", GLFW.GLFW_KEY_A)
	private val YAW_RIGHT = key("yaw_right", GLFW.GLFW_KEY_D)
	private val ROLL_LEFT = key("roll_left", GLFW.GLFW_KEY_Q)
	private val ROLL_RIGHT = key("roll_right", GLFW.GLFW_KEY_E)
	private val THROTTLE_UP = key("throttle_up", GLFW.GLFW_KEY_LEFT_SHIFT)
	private val THROTTLE_DOWN = key("throttle_down", GLFW.GLFW_KEY_LEFT_CONTROL)
	private val THROTTLE_FULL = key("throttle_full", GLFW.GLFW_KEY_Z)
	private val THROTTLE_CUT = key("throttle_cut", GLFW.GLFW_KEY_X)
	private val SAS = key("sas", GLFW.GLFW_KEY_T)
	private val RCS = key("rcs", GLFW.GLFW_KEY_R)
	private val DAMPENERS = key("dampeners", GLFW.GLFW_KEY_C)
	private val IMPULSE = key("impulse", GLFW.GLFW_KEY_V)
	private val WARP = key("warp", GLFW.GLFW_KEY_B)
	private val ANTIGRAVITY = key("antigravity", GLFW.GLFW_KEY_U)
	private val FORWARD = key("forward", GLFW.GLFW_KEY_H)
	private val BACK = key("back", GLFW.GLFW_KEY_N)
	private val LEFT = key("left", GLFW.GLFW_KEY_J)
	private val RIGHT = key("right", GLFW.GLFW_KEY_L)
	private val UP = key("up", GLFW.GLFW_KEY_K)
	private val DOWN = key("down", GLFW.GLFW_KEY_I)
	private val FREE_LOOK = key("free_look", GLFW.GLFW_KEY_LEFT_ALT)

	/** The panel whose yoke the local player has, or null. */
	@JvmStatic
	var helm: BlockPos? = null
		private set

	/** Where the mouse has the yoke, −1..1: over right, and up (as it moves on its desk). */
	private var stickX = 0.0
	private var stickY = 0.0

	/** The local pilot's hands as last sent (their yoke shows them, PanelEffect). */
	var lastInput: PilotInput? = null
		private set

	/** Mouse turn (degrees, as the game would turn the player) for the yoke hard over; and how much of where it is it keeps, a tick on. */
	private const val FULL_STICK = 12.0
	private const val SPRING = 0.82

	fun init() {
		MOD_BUS.addListener<RegisterKeyMappingsEvent> { event -> KEYS.forEach(event::register) }
		MOD_BUS.addListener<RegisterClientReloadListenersEvent> {
			it.registerReloadListener(ThrusterShells)
			it.registerReloadListener(FlightMeshes)
		}
		Helm.onHeld = ::held
		HelmBar.init()
		NavballPick.init()
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { held(null) }
		NeoForge.EVENT_BUS.addListener<MovementInputUpdateEvent> { event -> if (helm != null) stand(event) }
		NeoForge.EVENT_BUS.addListener<ScreenEvent.Opening> { event ->
			// (Escape: the yoke's let go, the game not stopped. As ever, if it's stopped for another window's having come up.)
			if (helm != null && event.newScreen is PauseScreen && Minecraft.getInstance().isWindowActive) {
				event.isCanceled = true
				letGo()
			}
		}
		NeoForge.EVENT_BUS.addListener<InputEvent.Key> { pressed(it) }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Pre> { claimKeys() }
		NeoForge.EVENT_BUS.addListener<RenderFrameEvent.Pre> { lookBack() }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick(); FlightEffects.prune() }
	}

	/** Takes your hands off the yoke. */
	fun letGo() {
		AstronauticsNetwork.toServer(Helm.LetGo)
		held(null)
	}

	private fun held(pos: BlockPos?) {
		val anew = pos == null || helm == null
		if (pos == null || helm == null) { stickX = 0.0; stickY = 0.0; lastInput = null; looked = null; returning = null }
		helm = pos
		if (anew) HelmBar.reset()
	}

	/** Whether the mouse moves the yoke now: held, and not holding free look (then it turns the head as usual). */
	@JvmStatic
	fun steering(): Boolean = helm != null && !isDown(FREE_LOOK)

	/** The player's turn by the mouse, taken for the yoke while flying (EntityTurnMixin). */
	@JvmStatic
	fun mouse(yaw: Double, pitch: Double) {
		stickX = (stickX + yaw * MOUSE / FULL_STICK).coerceIn(-1.0, 1.0)
		stickY = (stickY - pitch * MOUSE / FULL_STICK).coerceIn(-1.0, 1.0)
	}

	/** (The game's turn is this much of a degree a unit.) */
	private const val MOUSE = 0.15

	private fun tick() {
		val minecraft = Minecraft.getInstance()
		minecraft.player ?: return
		if (helm == null) return
		val move = Vector3d(way(RIGHT, LEFT), way(UP, DOWN), way(FORWARD, BACK))
		// (The keys over the mouse, on an axis they're turning it about. The mouse to the side banks it, as a yoke's wheel does.)
		fun either(keys: Double, mouse: Double) = if (keys != 0.0) keys else if (abs(mouse) < SLACK) 0.0 else mouse
		val turn = Vector3d(either(way(PITCH_UP, PITCH_DOWN), stickY), way(YAW_RIGHT, YAW_LEFT), either(way(ROLL_RIGHT, ROLL_LEFT), stickX))
		stickX *= SPRING; stickY *= SPRING
		val input = PilotInput(move, turn, way(THROTTLE_UP, THROTTLE_DOWN).toFloat())
		lastInput = input
		AstronauticsNetwork.toServer(input)
	}

	/** The keys down now, and what pressing one does, flying. */
	private val down = HashSet<Int>()

	private fun pressed(event: InputEvent.Key) {
		if (event.action == GLFW.GLFW_RELEASE) { down -= event.key; return }
		if (event.action != GLFW.GLFW_PRESS) return
		down += event.key
		if (helm == null || Minecraft.getInstance().screen != null) return
		fun its(key: KeyMapping) = key.key.type == InputConstants.Type.KEYSYM && key.key.value == event.key
		if (its(THROTTLE_FULL)) set(ControlChannels.THROTTLE.get(), 1f)
		if (its(THROTTLE_CUT)) set(ControlChannels.THROTTLE.get(), 0f)
		if (its(SAS)) set(ControlChannels.SAS.get(), null)
		if (its(RCS)) set(ControlChannels.RCS.get(), null)
		if (its(DAMPENERS)) set(ControlChannels.DAMPENERS.get(), null)
		if (its(IMPULSE)) set(ControlChannels.IMPULSE.get(), null)
		if (its(WARP)) set(ControlChannels.WARP.get(), null)
		if (its(ANTIGRAVITY)) set(ControlChannels.ANTIGRAVITY.get(), null)
		Minecraft.getInstance().options.keyHotbarSlots.indexOfFirst(::its).takeIf { it >= 0 }?.let(HelmBar::key)
	}

	/** A yoke this near its middle is at it. */
	private const val SLACK = 0.02

	private fun set(channel: ControlChannel, value: Float?) = AstronauticsNetwork.toServer(Helm.Set(channel.id, value))

	private fun way(more: KeyMapping, less: KeyMapping): Double = (if (isDown(more)) 1.0 else 0.0) - (if (isDown(less)) 1.0 else 0.0)

	/** Flying, the player stays put: their own keys are the ship's (Shift would have them out of their seat). */
	private fun stand(event: MovementInputUpdateEvent) {
		val input = event.input
		input.leftImpulse = 0f; input.forwardImpulse = 0f
		input.up = false; input.down = false; input.left = false; input.right = false
		input.jumping = false; input.shiftKeyDown = false
	}

	/**
	 * The ship's keys are the ship's while flying: their presses taken before the game's own key handling (later this tick)
	 * would drop an item, open the inventory or the chat with them.
	 */
	private fun claimKeys() {
		if (helm == null) return
		for (key in KEYS) for (other in Minecraft.getInstance().options.keyMappings) {
			if (other !in KEYS && other.key == key.key) while (other.consumeClick()) {}
		}
		// (And the hotbar's: HelmBar.)
		for (key in Minecraft.getInstance().options.keyHotbarSlots) while (key.consumeClick()) {}
	}

	/** Seconds the view takes back after free look, and its curve. */
	private const val RETURN_SECONDS = 0.35f
	private val RETURN_EASING = Easing.EASE_OUT_CUBIC

	/** Where the view was as free look began (yaw, pitch); where it was as it was let go, and when (ms). */
	private var looked: Pair<Float, Float>? = null
	private var returning: Triple<Float, Float, Long>? = null

	/**
	 * Holding free look, the mouse turns the head, not the yoke; let go, the view eases back to where it was (in the ship's
	 * frame, if they're sat aboard: Sable turns a seated player's view with their ship).
	 */
	private fun lookBack() {
		val player = Minecraft.getInstance().player ?: return
		if (helm == null) return
		if (isDown(FREE_LOOK)) {
			if (looked == null) looked = player.yRot to player.xRot
			returning = Triple(player.yRot, player.xRot, Util.getMillis())
			return
		}
		val (yaw, pitch) = looked ?: return
		val (fromYaw, fromPitch, since) = returning ?: return
		val t = ((Util.getMillis() - since) / 1000f / RETURN_SECONDS).coerceIn(0f, 1f)
		val e = RETURN_EASING.ease(t)
		// (The short way round.)
		val y = fromYaw + Mth.wrapDegrees(yaw - fromYaw) * e
		val x = fromPitch + (pitch - fromPitch) * e
		player.yRot = y; player.yRotO = y
		player.xRot = x; player.xRotO = x
		player.yHeadRot = y; player.yHeadRotO = y
		if (t >= 1f) { looked = null; returning = null }
	}

	// (From the keyboard itself: the game's own mappings don't count a key as theirs while Shift or Ctrl's down, and those are the throttle's here. Not while a screen's open.)
	private fun isDown(key: KeyMapping): Boolean {
		val minecraft = Minecraft.getInstance()
		if (minecraft.screen != null) return false
		val code = key.key
		return code.type == InputConstants.Type.KEYSYM && code.value in down
	}
}
