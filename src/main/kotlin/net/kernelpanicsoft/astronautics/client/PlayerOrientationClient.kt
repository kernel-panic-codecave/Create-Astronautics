package net.kernelpanicsoft.astronautics.client

import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.physics.toRadians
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
 * in a level with gravity ([settle]), or to a ship's own gravity's up, carried round with its ship ([stand]). Seated, none: the seat's camera is its ship's. The camera's turned by it
 * ([cameraFrame], CameraOrientationMixin), between ticks as it went; and others are drawn turned by theirs
 * ([onRenderLiving]).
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

	/** The number of the last turn it's made ([PlayerOrientation.Turn]). */
	private var turns = 0

	/** How the server was last told it moves, if it's to be. */
	private var told: PlayerOrientation.Motion? = null

	/** Other players' frames, as the server tells them, by their ids. */
	private val others = HashMap<Int, Quaterniond>()

	fun init() {
		PlayerOrientation.clientFrame = { entity -> if (entity === Minecraft.getInstance().player) frame else others[entity.id] }
		PlayerOrientation.onOther = { other -> if (PlayerOrientation.isUpright(other.frame)) others.remove(other.player) else others[other.player] = other.frame }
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
		turns = 0
		told = null
		others.clear()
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
		// (In a ship's seat, the ship's own camera.)
		if (space != null && entity.isPassenger && Throats.shipOf(entity) != null) return null
		if (space == null && PlayerOrientation.isUpright(frame) && PlayerOrientation.isUpright(frameO)) return null
		val partial = ReferenceFrame.playerPartial(minecraft.timer.getGameTimeDeltaPartialTick(true))
		val q = Quaterniond(frameO).slerp(frame, partial.toDouble())
		if (space != null) space.chart(space.around(anchor(entity, partial))).mul(q, q)
		return Quaternionf(q.x.toFloat(), q.y.toFloat(), q.z.toFloat(), q.w.toFloat())
	}

	/** [PlayerOrientation.anchor], between ticks. */
	private fun anchor(entity: Entity, partial: Float): Vec3 {
		val ship = Throats.shipOf(entity) ?: return entity.getPosition(partial)
		val now = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }
		val was = ship.lastPose().position().let { Vec3(it.x(), it.y(), it.z()) }
		// (Over a fold, or just come: where it is.)
		return if (was.distanceTo(now) > 16.0) now else was.lerp(now, partial.toDouble())
	}

	/** The ship the player was aboard last tick, in a throat. */
	private var aboard: SubLevel? = null

	/** In a throat, [player] on or off a ship: its frame's held elsewhere now ([PlayerOrientation.anchor]), what it sees as it was. */
	private fun reanchor(player: LocalPlayer) {
		val space = Throats.space(player.level())
		val ship = if (space == null) null else Throats.shipOf(player)
		val was = aboard
		aboard = ship
		if (space == null || ship === was) return
		if (was != null && (was.isRemoved || was.level !== player.level())) return
		fun at(on: SubLevel?): Vec3 = on?.logicalPose()?.position()?.let { Vec3(it.x(), it.y(), it.z()) } ?: player.position()
		val by = space.chart(space.around(at(ship))).conjugate().mul(space.chart(space.around(at(was))))
		if (!PlayerOrientation.isFinite(by)) return
		frame.premul(by).normalize()
		frameO.premul(by).normalize()
	}

	private fun tick() {
		val player = Minecraft.getInstance().player ?: return reset()
		if (player.isDeadOrDying) return reset()
		frameO.set(frame)
		val entered = pending.isNotEmpty()
		applyPending(player)
		if (entered) aboard = Throats.shipOf(player) else reanchor(player)
		val level = player.level()
		// (Seated, the seat's camera is the ship's (Sable, Aeronautics turn a rider with its ship): no frame of ours on
		// top of it. Upright, and left so till it stands up.)
		if (player.isPassenger) {
			if (!PlayerOrientation.isUpright(frame)) {
				frame.identity()
				frameO.identity()
			}
		} else if (Throats.isThroat(level)) rightInThroat(player)
		else {
			val field = ShipGravity.at(player)
			if (field != null) stand(player, field) else if (!PlayerOrientation.weightless(level.dimension())) settle(player)
		}
		if (!frame.equals(sent, 1e-6)) {
			sent.set(frame)
			AstronauticsNetwork.toServer(PlayerOrientation.Frame(Quaterniond(frame)))
		}
		lastVelocity = player.deltaMovement
		if (PlayerOrientation.told(level.dimension())) {
			val v = PlayerOrientation.velocity(player)
			val motion = PlayerOrientation.Motion(v.x, v.y, v.z, turns)
			if (motion != told) AstronauticsNetwork.toServer(motion)
			told = motion
		} else told = null
	}

	/** The turns for the level [player]'s in now: its frame turned, its own motion as it was before the crossing (and any kick). */
	private fun applyPending(player: LocalPlayer) {
		val here = player.level().dimension().location()
		val each = pending.iterator()
		while (each.hasNext()) {
			val turn = each.next()
			if (turn.level != here) continue
			each.remove()
			turns = maxOf(turns, turn.number)
			if (!PlayerOrientation.isFinite(turn.turn)) continue
			frame.premul(turn.turn).normalize()
			frameO.set(frame)
			player.deltaMovement = lastVelocity.add(PlayerOrientation.toOwn(player, Vec3(turn.kickX, turn.kickY, turn.kickZ)))
			// (Another may come before the tick's out.)
			lastVelocity = player.deltaMovement
		}
	}

	/** The camera's own turn at [yaw], [pitch] (Camera.setRotation's, no roll): its axes to its player's. */
	private fun camera(yaw: Float, pitch: Float): Quaterniond =
		Quaterniond().rotationYXZ(PI - toRadians(yaw.toDouble()), -toRadians(pitch.toDouble()), 0.0)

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
		val n = space.around(PlayerOrientation.anchor(player))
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
		val step = max(abs(roll) * share, min(abs(roll), toRadians(1.5)))
		turnKeepingMotion(player, Quaterniond().fromAxisAngleRad(look.x, look.y, look.z, sign(roll) * step))
	}

	/** For each drawing begun and not yet ended (innermost last), whether [onRenderLiving] turned its pose. */
	private val turned = ArrayDeque<Boolean>()

	/**
	 * A living thing drawn turned as it stands: a player by its frame (seen from outside), about its eyes, as its body hangs (ShipGravity.body; in a throat, its middle, so it stays in its box). (Its yaw's its own,
	 * drawn as ever within that.)
	 */
	fun onRenderLiving(event: RenderLivingEvent.Pre<*, *>) {
		val entity = event.entity
		val q = PlayerOrientation.frame(entity)?.let { Quaterniond(it) }
		if (q == null || PlayerOrientation.isUpright(q)) {
			turned.addLast(false)
			return
		}
		val pose = event.poseStack
		pose.pushPose()
		val half = if (Throats.isThroat(entity.level())) entity.bbHeight / 2f else entity.eyeHeight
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
		if (!PlayerOrientation.isUpright(frame)) settle(player, Quaterniond())
	}

	/**
	 * In a ship's own gravity: [player]'s frame carried round as the ship's turned, and stood up by the [field]'s up as by a level's ([settle]): what's
	 * left of a roll eased away, its look where it was.
	 */
	private fun stand(player: LocalPlayer, field: ShipGravity.Field) {
		val carried = field.turned()
		if (PlayerOrientation.isFinite(carried)) frame.premul(carried).normalize()
		val up = frame.transform(Vector3d(0.0, 1.0, 0.0))
		val base = Quaterniond().rotationTo(up, field.up).mul(frame).normalize()
		if (!PlayerOrientation.isFinite(base)) return
		if (up.dot(field.up) > STOOD) frame.set(base) else settle(player, base)
	}

	/** So near its field's up (the cosine), it's stood up. */
	private const val STOOD = 1.0 - 1e-7

	/** [settle], to [base]: upright by that. */
	private fun settle(player: LocalPlayer, base: Quaterniond) {
		val back = Quaterniond(base).conjugate()
		val yaw = player.yRot
		val pitch = player.xRot
		val view = Quaterniond(back).mul(frame).mul(camera(yaw, pitch))
		val look = view.transform(Vector3d(0.0, 0.0, -1.0))
		val up = view.transform(Vector3d(0.0, 1.0, 0.0))
		val newPitch = toDegrees(-asin(look.y.coerceIn(-1.0, 1.0))).toFloat()
		// (Straight up or down, yaw's the way the camera's up points: then nothing's left to roll.)
		val newYaw = when {
			abs(look.y) < 0.9999 -> toDegrees(atan2(-look.x, look.z))
			look.y < 0.0 -> toDegrees(atan2(-up.x, up.z))
			else -> toDegrees(atan2(up.x, -up.z))
		}.toFloat()
		val dYaw = Mth.wrapDegrees(newYaw - yaw)
		val dPitch = newPitch - pitch
		val residual = Quaterniond(view).mul(camera(yaw + dYaw, newPitch).conjugate())
		var roll = 2.0 * atan2(Vector3d(residual.x, residual.y, residual.z).dot(look), residual.w)
		if (roll > PI) roll -= 2.0 * PI
		if (roll < -PI) roll += 2.0 * PI
		val left = sign(roll) * max(0.0, abs(roll) - max(abs(roll) * 0.25, toRadians(3.0)))
		val motion = PlayerOrientation.turn(frame, player.deltaMovement)
		val viewO = Quaterniond(back).mul(frameO).mul(camera(player.yRotO, player.xRotO))
		player.yRot = yaw + dYaw
		player.yRotO += dYaw
		player.xRot = newPitch
		player.xRotO = (player.xRotO + dPitch).coerceIn(-90f, 90f)
		player.yHeadRot += dYaw
		player.yHeadRotO += dYaw
		player.yBodyRot += dYaw
		player.yBodyRotO += dYaw
		frame.set(Quaterniond(base).mul(Quaterniond().fromAxisAngleRad(look.x, look.y, look.z, left)))
		// (Last tick's frame to match its yaw and pitch handed over too: the camera doesn't swing between them.)
		frameO.set(Quaterniond(base).mul(viewO).mul(camera(player.yRotO, player.xRotO).conjugate())).normalize()
		player.deltaMovement = PlayerOrientation.turn(Quaterniond(frame).conjugate(), motion)
	}
}
