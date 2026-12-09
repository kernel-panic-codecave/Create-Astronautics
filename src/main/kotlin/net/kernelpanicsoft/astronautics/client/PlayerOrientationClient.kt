package net.kernelpanicsoft.astronautics.client

import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.time.ReferenceFrame
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderLivingEvent
import net.neoforged.bus.api.EventPriority
import net.neoforged.neoforge.common.NeoForge
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * The client's own player's frame (PlayerOrientation): turned as the server says when it's carried through a wormhole
 * ([PlayerOrientation.Turn], once it's in the level the turn's for), its motion along its own axes kept as it was;
 * righted bit by bit in a throat, heading for a mouth into a level with gravity ([rightInThroat]), and eased upright
 * in a level with gravity ([settle]); in a planet's sphere of influence, stood up on the planet ([standOnPlanet]), so
 * its up is away from the planet's centre wherever round it it is. Seated, none: the seat's camera is its ship's. The camera's turned by it ([cameraFrame],
 * CameraOrientationMixin), between ticks as it went; and others are drawn turned by theirs, or in a sphere stood up
 * on the planet ([onRenderLiving]).
 */
object PlayerOrientationClient {
	private val frame = Quaterniond()

	/** The frame last tick (what the camera turns from, between ticks). */
	private val frameO = Quaterniond()

	/** The last frame the server was told. */
	private val sent = Quaterniond()

	/** Turns for a level the player isn't in yet (the crossing's on its way). */
	private val pending = ArrayList<PlayerOrientation.Turn>()

	/** The player's motion as last tick ended: a crossing keeps it (a teleport may have stopped it). */
	private var lastVelocity: Vec3 = Vec3.ZERO

	fun init() {
		PlayerOrientation.clientFrame = { entity -> frame.takeIf { entity === Minecraft.getInstance().player } }
		PlayerOrientation.clientTurn = { by -> if (PlayerOrientation.isFinite(by)) frame.premul(by).normalize() }
		PlayerOrientation.onTurn = { turn ->
			pending += turn
			Minecraft.getInstance().player?.let(::applyPending)
		}
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick() }
		// (Last, and not if another's drawing it instead (cancelled: NoodleRenderer), so each turn's taken off again.)
		NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderLivingEvent.Pre::class.java) { onRenderLiving(it) }
		NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderLivingEvent.Post::class.java) { onRenderLivingPost(it) }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingIn> { reset() }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { reset() }
	}

	private fun reset() {
		frame.identity()
		frameO.identity()
		sent.identity()
		pending.clear()
		lastVelocity = Vec3.ZERO
	}

	/**
	 * The camera's turn for [entity] (the local player, its frame turned) now, between ticks; null for none. In a
	 * throat, its frame against the throat itself, through the slab's chart where the camera is (the lens reads it
	 * back the same way, Lens: so what's seen past the throat is the throat's, whatever the chart does).
	 */
	@JvmStatic
	fun cameraFrame(entity: Entity?): Quaternionf? {
		val minecraft = Minecraft.getInstance()
		if (entity == null || entity !== minecraft.player) return null
		val space = Throats.space(entity.level())
		if (space == null && PlayerOrientation.isUpright(frame) && PlayerOrientation.isUpright(frameO)) return null
		val partial = ReferenceFrame.playerPartial(minecraft.timer.getGameTimeDeltaPartialTick(true))
		val q = Quaterniond(frameO).slerp(frame, partial.toDouble())
		if (space != null) space.chart(space.around(entity.getPosition(partial))).mul(q, q)
		return Quaternionf(q.x.toFloat(), q.y.toFloat(), q.z.toFloat(), q.w.toFloat())
	}

	private fun tick() {
		val player = Minecraft.getInstance().player ?: return reset()
		if (player.isDeadOrDying) return reset()
		frameO.set(frame)
		applyPending(player)
		val level = player.level()
		// (Seated, the seat's camera is the ship's (Sable, Aeronautics turn a rider with its ship): no frame of ours on
		// top of it. Upright, and left so till it stands up.)
		if (player.isPassenger) {
			if (!PlayerOrientation.isUpright(frame)) {
				frame.identity()
				frameO.identity()
			}
		} else if (Throats.isThroat(level)) rightInThroat(player)
		else if (SphereFrames.anchorOf(level.dimension()) != null) standOnPlanet(player)
		else if (!PlayerOrientation.weightless(level.dimension())) settle(player)
		if (!frame.equals(sent, 1e-6)) {
			sent.set(frame)
			AstronauticsNetwork.toServer(PlayerOrientation.Frame(Quaterniond(frame)))
		}
		lastVelocity = player.deltaMovement
	}

	/** The turns for the level [player]'s in now: its frame turned, its own motion as it was before the crossing (and any kick). */
	private fun applyPending(player: LocalPlayer) {
		val here = player.level().dimension().location()
		val each = pending.iterator()
		while (each.hasNext()) {
			val turn = each.next()
			if (turn.level != here) continue
			each.remove()
			if (!PlayerOrientation.isFinite(turn.turn)) continue
			frame.premul(turn.turn).normalize()
			frameO.set(frame)
			player.deltaMovement = lastVelocity.add(PlayerOrientation.toOwn(player, Vec3(turn.kickX, turn.kickY, turn.kickZ)))
		}
	}

	/** The camera's own turn at [yaw], [pitch] (Camera.setRotation's, no roll): its axes to its player's. */
	private fun camera(yaw: Float, pitch: Float): Quaterniond =
		Quaterniond().rotationYXZ(PI - Math.toRadians(yaw.toDouble()), -Math.toRadians(pitch.toDouble()), 0.0)

	/** [player]'s frame turned [by] (a turn about its line of sight), its motion along its level's axes kept. */
	private fun turnKeepingMotion(player: LocalPlayer, by: Quaterniond) {
		val motion = PlayerOrientation.turn(frame, player.deltaMovement)
		frame.premul(by).normalize()
		player.deltaMovement = PlayerOrientation.turn(Quaterniond(frame).conjugate(), motion)
	}

	/**
	 * In a throat, heading along it toward a mouth into a level with gravity: [player] rolled about its line of sight
	 * toward the way that'll be upright out of that mouth, the roll spread over what's left of the way (done with a
	 * third of it to spare), at least a little each tick while it moves. Nothing else about what it sees changes. (Its
	 * frame's against the throat itself, B's level's axes where it is: out of B as it is, out of A half turned about
	 * the direction round it, PlayerOrientation.halfTurn.)
	 */
	private fun rightInThroat(player: LocalPlayer) {
		val level = player.level()
		val space = Throats.space(level) ?: return
		val record = Throats.record(level) ?: return
		val centre = player.position().add(0.0, player.bbHeight / 2.0, 0.0)
		val n = space.around(centre)
		val motion = PlayerOrientation.turn(frame, player.deltaMovement)
		val along = motion.dot(n)
		if (abs(along) < 1e-3) return
		val toB = along > 0.0
		if (PlayerOrientation.weightless(if (toB) record.levelB else record.levelA)) return
		val out = if (toB) Quaterniond() else PlayerOrientation.halfTurn(n)
		val view = Quaterniond(frame).mul(camera(player.yRot, player.xRot))
		val look = view.transform(Vector3d(0.0, 0.0, -1.0))
		val lookOut = out.transform(Vector3d(look))
		val upOut = out.transform(view.transform(Vector3d(0.0, 1.0, 0.0)))
		// (Looking straight along the way up or down out there, any roll is upright.)
		if (abs(lookOut.y) > 0.999) return
		val upright = Vector3d(0.0, 1.0, 0.0).sub(Vector3d(lookOut).mul(lookOut.y)).normalize()
		val roll = atan2(Vector3d(upOut).cross(upright).dot(lookOut), upOut.dot(upright))
		if (abs(roll) < 1e-4) return
		val left = if (toB) space.length - centre.y else centre.y
		val share = (1.5 * abs(along) / max(left, 0.5)).coerceIn(0.0, 1.0)
		val step = max(abs(roll) * share, min(abs(roll), Math.toRadians(1.5)))
		turnKeepingMotion(player, Quaterniond().fromAxisAngleRad(look.x, look.y, look.z, sign(roll) * step))
	}

	/**
	 * In a planet's sphere of influence (its centre the level's origin): [player]'s frame turned the shortest way to
	 * have its up away from the centre, its motion along the level's axes kept. Going round the planet that's a little
	 * each tick (carried along, all of it); come in turned some other way, it's eased up, a quarter of the way a tick
	 * (at least 3°).
	 */
	private fun standOnPlanet(player: LocalPlayer) {
		val centre = player.position().add(0.0, player.bbHeight / 2.0, 0.0)
		val r = centre.length()
		if (r < 1.0) return
		val out = Vector3d(centre.x / r, centre.y / r, centre.z / r)
		val up = frame.transform(Vector3d(0.0, 1.0, 0.0))
		val angle = up.angle(out)
		if (!angle.isFinite() || angle < 1e-7) return
		val axis = Vector3d(up).cross(out)
		// (Upside down: any way across will do.)
		if (axis.length() < 1e-9) axis.set(1.0, 0.0, 0.0).cross(up).let { if (it.length() < 1e-9) it.set(0.0, 0.0, 1.0).cross(up) else it }
		axis.normalize()
		val step = min(angle, max(angle * 0.25, Math.toRadians(3.0)))
		turnKeepingMotion(player, Quaterniond().fromAxisAngleRad(axis.x, axis.y, axis.z, step))
	}

	/** Up, away from the centre of the planet whose sphere of influence [entity]'s in, at its middle; null elsewhere. */
	private fun planetUp(entity: Entity, partial: Float): Vector3d? {
		if (SphereFrames.anchorOf(entity.level().dimension()) == null) return null
		val at = entity.getPosition(partial).add(0.0, entity.bbHeight / 2.0, 0.0)
		val r = at.length()
		return if (r < 1.0) null else Vector3d(at.x / r, at.y / r, at.z / r)
	}

	/** For each drawing begun and not yet ended (innermost last), whether [onRenderLiving] turned its pose. */
	private val turned = ArrayDeque<Boolean>()

	/**
	 * A living thing drawn turned as it stands: the local player by its frame (seen from outside), anything else in a
	 * planet's sphere of influence stood up on the planet; about its middle, so it stays in its box. (Its yaw's its own,
	 * drawn as ever within that.)
	 */
	fun onRenderLiving(event: RenderLivingEvent.Pre<*, *>) {
		val entity = event.entity
		val q = PlayerOrientation.frame(entity)?.let { Quaterniond(it) }
			?: planetUp(entity, event.partialTick)?.let { Quaterniond().rotationTo(Vector3d(0.0, 1.0, 0.0), it) }
		if (q == null || PlayerOrientation.isUpright(q)) {
			turned.addLast(false)
			return
		}
		val pose = event.poseStack
		pose.pushPose()
		val half = entity.bbHeight / 2f
		pose.translate(0f, half, 0f)
		pose.mulPose(Quaternionf(q.x.toFloat(), q.y.toFloat(), q.z.toFloat(), q.w.toFloat()))
		pose.translate(0f, -half, 0f)
		turned.addLast(true)
	}

	fun onRenderLivingPost(event: RenderLivingEvent.Post<*, *>) {
		if (turned.removeLastOrNull() == true) event.poseStack.popPose()
	}

	/**
	 * In a level with gravity, a frame that's turned: [player]'s yaw and pitch made the level's for the way it looks
	 * (the frame keeps only a roll about its line of sight, so what it sees doesn't change), and that roll eased away,
	 * a quarter of it a tick (at least 3°).
	 */
	private fun settle(player: LocalPlayer) {
		if (PlayerOrientation.isUpright(frame)) return
		val yaw = player.yRot
		val pitch = player.xRot
		val view = Quaterniond(frame).mul(camera(yaw, pitch))
		val look = view.transform(Vector3d(0.0, 0.0, -1.0))
		val up = view.transform(Vector3d(0.0, 1.0, 0.0))
		val newPitch = Math.toDegrees(-asin(look.y.coerceIn(-1.0, 1.0))).toFloat()
		// (Straight up or down, yaw's the way the camera's up points: then nothing's left to roll.)
		val newYaw = when {
			abs(look.y) < 0.9999 -> Math.toDegrees(atan2(-look.x, look.z))
			look.y < 0.0 -> Math.toDegrees(atan2(-up.x, up.z))
			else -> Math.toDegrees(atan2(up.x, -up.z))
		}.toFloat()
		val dYaw = Mth.wrapDegrees(newYaw - yaw)
		val dPitch = newPitch - pitch
		val residual = Quaterniond(view).mul(camera(yaw + dYaw, newPitch).conjugate())
		var roll = 2.0 * atan2(Vector3d(residual.x, residual.y, residual.z).dot(look), residual.w)
		if (roll > PI) roll -= 2.0 * PI
		if (roll < -PI) roll += 2.0 * PI
		val left = sign(roll) * max(0.0, abs(roll) - max(abs(roll) * 0.25, Math.toRadians(3.0)))
		val motion = PlayerOrientation.turn(frame, player.deltaMovement)
		val viewO = Quaterniond(frameO).mul(camera(player.yRotO, player.xRotO))
		player.yRot = yaw + dYaw
		player.yRotO += dYaw
		player.xRot = newPitch
		player.xRotO = (player.xRotO + dPitch).coerceIn(-90f, 90f)
		player.yHeadRot += dYaw
		player.yHeadRotO += dYaw
		player.yBodyRot += dYaw
		player.yBodyRotO += dYaw
		frame.set(Quaterniond().fromAxisAngleRad(look.x, look.y, look.z, left))
		// (Last tick's frame to match its yaw and pitch handed over too: the camera doesn't swing between them.)
		frameO.set(viewO.mul(camera(player.yRotO, player.xRotO).conjugate())).normalize()
		player.deltaMovement = PlayerOrientation.turn(Quaterniond(frame).conjugate(), motion)
	}
}
