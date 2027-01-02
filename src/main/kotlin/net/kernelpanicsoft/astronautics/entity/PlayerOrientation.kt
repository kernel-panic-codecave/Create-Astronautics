package net.kernelpanicsoft.astronautics.entity

import java.util.Collections
import kotlin.math.PI
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.network.QuaterniondSerializer
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityTeleportEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import org.joml.Quaterniondc
import org.joml.Vector3d
import java.util.WeakHashMap

/**
 * A player's own orientation (its frame): the turn from its own axes to its level's. Its yaw and pitch, its motion
 * (deltaMovement) and its moves are its own; what it sees (the camera), the way it looks (its view vector) and where it
 * goes are turned by its frame. A wormhole turns whatever goes through it (a straight pass, a half turn about the way
 * it goes: one mouth's directions round it are the other's turned end for end), and a player is carried through by its
 * frame turning ([turn]), its look and motion left as they were: the crossing can't be seen or felt. In a throat its
 * frame's held against the throat itself (B's level's axes at the direction round it it's at), and it moves round the
 * throat itself ([ownStep]), not across the slab its place is kept on (whose directions round it are stretched). In a throat, heading for a mouth into a level with gravity, it's righted
 * bit by bit, so it comes out upright (client/PlayerOrientationClient); in a level with gravity, any turn that's left
 * eases away. In a weightless one ([weightless]) it's kept.
 *
 * The client owns its player's frame, and tells the server ([Frame]); the server turns it when the player crosses
 * ([Turn]), and keeps its own copy for what it works out from the player's look (what it's looking at).
 */
object PlayerOrientation {
	/**
	 * To the client: its player was carried into [level] (or over a throat's edge in it), its frame turned by [turn],
	 * and its motion changed by ([kickX], [kickY], [kickZ]) blocks a tick along that level's axes (a planet's ground
	 * turning under it: SurfaceCrossing). [number]: which of the turns it's been sent this is ([Motion]).
	 */
	@Serializable
	data class Turn(val level: SResourceLocation, @Serializable(with = QuaterniondSerializer::class) val turn: Quaterniond,
			val kickX: Double = 0.0, val kickY: Double = 0.0, val kickZ: Double = 0.0, val number: Int = 0) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onTurn(this)
	}

	/** To the server: the client's player's frame now. */
	@Serializable
	data class Frame(@Serializable(with = QuaterniondSerializer::class) val frame: Quaterniond) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			if (!isFinite(frame)) return
			if (isUpright(frame)) frames.remove(player) else frames[player] = Quaterniond(frame).normalize()
			AstronauticsNetwork.toPlayersTrackingEntity(player, false, Other(player.id, Quaterniond(frame)))
		}
	}

	/** To the clients that see it: another [player]'s [frame] now (to draw it by). */
	@Serializable
	data class Other(val player: Int, @Serializable(with = QuaterniondSerializer::class) val frame: Quaterniond) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onOther(this)
	}

	/**
	 * To the server: how the client's player moves ([x], [y], [z] blocks a tick, along its level's axes), where that's needed ([told]); as
	 * of the turn numbered [turns]. (From its places it can't be told: a client that's held up says nothing a while, then where it's got to.)
	 */
	@Serializable
	data class Motion(val x: Double, val y: Double, val z: Double, val turns: Int) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
			val last = motions[player]
			// (From before a turn that's still on its way to it: what that makes of it's known here already.)
			if (last != null && last.level == player.level().dimension() && turns < last.turns) return
			motions[player] = Moving(player.level().dimension(), Vec3(x, y, z), last?.turns ?: 0)
		}
	}

	/** How a player moves in [level] ([motion], a tick), after [turns] turns. */
	private class Moving(val level: ResourceKey<Level>, val motion: Vec3, val turns: Int)

	private val motions = WeakHashMap<ServerPlayer, Moving>()

	/** Whether a client tells the server its player's motion in [level]: wherever it may go into a natural wormhole, or be in one. */
	fun told(level: ResourceKey<Level>): Boolean = level == Level.END || LocalFrames.idOf(level) != null

	/** On the server: how [player] moves (blocks a tick, along its level's axes), where that's [told]. */
	fun motion(player: ServerPlayer): Vec3 = motions[player]?.takeIf { it.level == player.level().dimension() }?.motion ?: Vec3.ZERO

	/** The server's copy of each player's frame (none: upright). */
	private val frames = WeakHashMap<ServerPlayer, Quaterniond>()

	/** On the client: its own player's frame, if it's turned (PlayerOrientationClient). */
	@JvmField
	var clientFrame: (Entity) -> Quaterniondc? = { null }

	/** On the client: what to do with a [Turn] (PlayerOrientationClient). */
	@JvmField
	var onTurn: (Turn) -> Unit = {}

	/** On the client: what to do with an [Other] (PlayerOrientationClient). */
	@JvmField
	var onOther: (Other) -> Unit = {}

	/**
	 * [entity]'s frame against its level's axes, if it's a player whose frame turns anything (on the client,
	 * others' as the server tells them: [Other]). In a throat, a player's own frame is held against the throat itself (B's level's axes
	 * at the direction round it it's at); against the slab's it's that, through ThroatSpace.chart.
	 */
	@JvmStatic
	fun frame(entity: Entity): Quaterniondc? {
		if (entity !is Player) return null
		val own = if (entity is ServerPlayer) frames[entity] else clientFrame(entity)
		val space = Throats.space(entity.level())
		if (space == null) return own?.takeUnless(::isUpright)
		if (entity !is ServerPlayer && own == null) return null
		// (In a ship's seat, the seat's camera is the ship's.)
		if (entity.isPassenger && Throats.shipOf(entity) != null) return null
		val chart = space.chart(space.around(anchor(entity)))
		return if (own == null) chart else chart.mul(own)
	}

	/** Where in a throat [entity]'s own axes are held: where it is, or on a ship, where that is (its decks are flat). */
	fun anchor(entity: Entity): Vec3 = Throats.shipOf(entity)?.logicalPose()?.position()?.let { Vec3(it.x(), it.y(), it.z()) } ?: entity.position()

	/** On the client: turns its player's own frame by [by] (a step round a throat carries it: [ownStep]). */
	@JvmField
	var clientTurn: (Quaterniondc) -> Unit = {}

	/**
	 * A player's own move [step] (along its own axes) as a move in its level ([type] SELF: its own; others are the
	 * level's already). In a throat (the client's own player), stepped round the throat itself: along it by its part
	 * along, round it along a great circle by its part across over r(l), its frame carried round with it; where that
	 * lies on the slab, the move (or, over a fold, put there).
	 */
	@JvmStatic
	fun ownStep(entity: Entity, step: Vec3, type: MoverType): Vec3 {
		if (type != MoverType.SELF) return step
		val space = Throats.space(entity.level())
		// (On a ship, straight across it: the ship's what goes round, Throats.)
		if (space == null || entity is ServerPlayer || !entity.level().isClientSide || Throats.shipOf(entity) != null) return toLevel(entity, step)
		val own = clientFrame(entity) ?: return step
		val centre = entity.position().add(0.0, entity.bbHeight / 2.0, 0.0)
		val n = space.around(centre)
		val v = turn(own, step)
		val along = v.dot(n)
		val across = v.subtract(n.scale(along))
		var next = n
		// (Its own sums, not Vec3.normalize: that gives nothing under 1e-4, and a turn about nothing is NaN.)
		val axis = n.cross(across)
		val size = axis.length()
		if (size > 1e-12) {
			val by = Quaterniond().fromAxisAngleRad(axis.x / size, axis.y / size, axis.z / size, across.length() / space.radiusAt(centre))
			next = turn(by, n).let { it.scale(1.0 / it.length()) }
			clientTurn(by)
		}
		val place = space.placeOf(next)
		val to = Vec3(place.x, centre.y + along, place.z)
		val move = to.subtract(centre)
		if (!move.x.isFinite() || !move.y.isFinite() || !move.z.isFinite()) return Vec3.ZERO
		// (Over a fold the place jumps across the slab: put there, not moved through it.)
		if (Vec3(move.x, 0.0, move.z).length() > step.length() * 3.0 + 0.5) {
			val feet = to.subtract(0.0, entity.bbHeight / 2.0, 0.0)
			entity.setPos(feet)
			entity.xo = feet.x; entity.yo = feet.y; entity.zo = feet.z
			entity.xOld = feet.x; entity.yOld = feet.y; entity.zOld = feet.z
			return Vec3.ZERO
		}
		return move
	}

	/** A half turn about [n]: from throat to mouth A's level, and back (A's directions round it are B's turned end for end). */
	fun halfTurn(n: Vec3): Quaterniond = Quaterniond().fromAxisAngleRad(n.x, n.y, n.z, PI)

	/** [v] (along [entity]'s own axes) turned into its level's. */
	@JvmStatic
	fun toLevel(entity: Entity, v: Vec3): Vec3 = frame(entity)?.let { turn(it, v) } ?: v

	/** [v] (along [entity]'s level's axes) turned into its own. */
	@JvmStatic
	fun toOwn(entity: Entity, v: Vec3): Vec3 = frame(entity)?.let { turn(Quaterniond(it).conjugate(), v) } ?: v

	/** [entity]'s motion along its level's axes (a player's own is along its own). */
	fun velocity(entity: Entity): Vec3 = toLevel(entity, entity.deltaMovement)

	/** Sets [entity]'s motion to [velocity], along its level's axes. */
	fun setVelocity(entity: Entity, velocity: Vec3) {
		entity.deltaMovement = toOwn(entity, velocity)
	}

	fun turn(q: Quaterniondc, v: Vec3): Vec3 = Vector3d(v.x, v.y, v.z).let { q.transform(it); Vec3(it.x, it.y, it.z) }

	/**
	 * On the server: [player] carried into [level], its frame turned by [by] (into a throat or out of one: nothing at
	 * mouth B, a [halfTurn] at A), its motion changed by [kick] (along that level's axes), and its client told.
	 */
	fun turn(player: ServerPlayer, by: Quaterniondc, level: ResourceKey<Level>, kick: Vec3 = Vec3.ZERO) {
		require(isFinite(by)) { "a turn that isn't one: $by" }
		val frame = Quaterniond(by).mul(frames[player] ?: Quaterniond()).normalize()
		if (isUpright(frame)) frames.remove(player) else frames[player] = frame
		val last = motions[player]
		val number = (last?.turns ?: 0) + 1
		motions[player] = Moving(level, turn(by, last?.motion ?: Vec3.ZERO).add(kick), number)
		AstronauticsNetwork.toPlayer(player, Turn(level.location(), Quaterniond(by), kick.x, kick.y, kick.z, number))
	}

	/**
	 * On the server: [player]'s frame made upright, in [level] (where it's been put by a command: its yaw and pitch are
	 * the level's own then, as a command means them); its client told.
	 */
	fun reset(player: ServerPlayer, level: ResourceKey<Level>) {
		val frame = frames[player] ?: return
		turn(player, Quaterniond(frame).conjugate(), level)
	}

	/** Players put somewhere by a teleport command, reset ([reset]) as they arrive in another level. */
	private val commanded = Collections.newSetFromMap(WeakHashMap<ServerPlayer, Boolean>())

	/** Whether [q]'s parts are all numbers. */
	fun isFinite(q: Quaterniondc): Boolean = q.x().isFinite() && q.y().isFinite() && q.z().isFinite() && q.w().isFinite()

	/** Whether [q] doesn't turn anything (to within a hair). */
	fun isUpright(q: Quaterniondc): Boolean = q.w() * q.w() > 1.0 - 1e-12

	/** Whether [level] is weightless: a throat, or space (nothing's down there, so a player isn't righted). */
	@JvmStatic
	fun weightless(level: ResourceKey<Level>): Boolean =
		Throats.isThroat(level) || SpaceDimensions.cellOf(level) != null || SystemDimensions.starOf(level) != null || LocalFrames.idOf(level) != null

	fun init() {
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerRespawnEvent> { (it.entity as? ServerPlayer)?.let(frames::remove) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { (it.entity as? ServerPlayer)?.let { player -> frames.remove(player); motions.remove(player) } }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.StartTracking> { event ->
			val seen = event.target as? ServerPlayer ?: return@addListener
			(event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, Other(seen.id, Quaterniond(frames[seen] ?: Quaterniond()))) }
		}
		// (A command's teleport into another level means its yaw and pitch there as that level's: our crossings carry a
		// frame across, a command doesn't.)
		NeoForge.EVENT_BUS.addListener<EntityTeleportEvent.TeleportCommand> { (it.entity as? ServerPlayer)?.let(commanded::add) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerChangedDimensionEvent> { event ->
			val player = event.entity as? ServerPlayer ?: return@addListener
			if (commanded.remove(player)) reset(player, event.to)
		}
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { commanded.clear() }
	}
}
