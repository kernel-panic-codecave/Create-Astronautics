package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import qouteall.imm_ptl.core.portal.Portal
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.QuaterniondSerializer
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import net.neoforged.neoforge.server.ServerLifecycleHooks
import org.joml.Quaterniond
import org.joml.Vector3d
import java.lang.Long.parseUnsignedLong
import java.lang.Long.toHexString
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Local frames (docs/space.md): everything physical's at true size, and Sable runs best near a dimension's origin, so
 * ships (and players) in space are simulated in frames: small dimensions (`frame/<id>`) at true size (Grid: 1) centred
 * on them, each falling freely on its own orbit through its [Frame.parent] (a cell's or a system's dimension: a map, its
 * grid coarser), a [Conic] in 64 bits in the parent's blocks. Inside, Sable runs near the origin as on the
 * ground; gravity mostly cancels (the frame falls with its ships; the tide across one is far below anything felt).
 *
 * Each tick, a frame whose ships' centre (its players', if it has none) has wandered past [recentreDistance] is
 * recentred on them: they and everything with them shifted back to the origin and to rest on average, the frame's orbit
 * taking the difference. A frame's orbit crossing a star's system boundary changes its parent between the star's cell
 * and its system (same place, same origin: the star at both's), and its fall between a straight line and one round the
 * star. And ships near each other share a frame (docs/space.md: frames): two frames in one map whose origins come
 * within [mergeDistance] are merged ([merge]), and a frame whose ships and players have drifted into groups more than
 * [splitDistance] apart is split ([split]), each group but the heaviest given its own; the gap between the two keeps a
 * pair from going back and forth. A frame come up to a natural wormhole's mouth (NaturalWormholes) stays by it, the mouth at its
 * origin ([Frame.mouth]): never recentred, and so one by a belt's field ([Frame.field]: Belts); and one gone in falls through its throat ([Frame.passage]), not on a [Conic].
 */
object LocalFrames {
	/** How far from its frame's origin its ships' centre may wander (blocks) before it's recentred on them. */
	@Volatile
	var recentreDistance = 2048.0

	/** How near two frames' origins come (true blocks) before they're merged into one. */
	@Volatile
	var mergeDistance = 4096.0

	/** How far apart (true blocks) a frame's groups of ships and players are before it's split, one frame each. */
	@Volatile
	var splitDistance = 8192.0

	/** Two frames going past each other faster than this (blocks a second) aren't merged. */
	private const val PASSING = 1e4

	/** How many times frames have been merged, and split (since the game started): for tests to wait on. */
	@Volatile
	var merges = 0

	@Volatile
	var splits = 0

	/** How many times any frame's been recentred (since the game started): for tests to wait on. */
	@Volatile
	var recentres = 0
		private set

	/** Something out in [star]'s system with rocks round it ([Debris]), at the origin of a frame that stays by it. */
	sealed interface Beside { val star: Long }

	/** The mouth of natural wormhole [link] by [star]. */
	@Serializable
	data class Mouth(val link: Long, override val star: Long) : Beside

	/** Field [id] of [star]'s system's [belt]th belt (galaxy.BeltFields). */
	@Serializable
	data class Field(override val star: Long, val belt: Int, val id: Long) : Beside

	/** The rings of [star]'s system's body at [path] ([PlanetRings]): too wide for a frame to stay by, so none does; it falls round with them. */
	@Serializable
	data class Rings(override val star: Long, val path: String) : Beside

	/** A frame: its [id], the dimension it falls through ([parent]), and how ([fall]: its origin's, in the parent's blocks). */
	open class Frame(val id: Long, var parent: ResourceKey<Level>, var fall: Conic) {
		/** How many times as fast as everything else it goes along its way ([TimeWarp]), [fall]'s from [Conic.epoch] on. */
		var pace = 1.0
			internal set

		/**
		 * How far (seconds) it's ahead of play time at play time [since], and how much more each second after ([gain]): for those in it
		 * everything in space is as it'll be then ([own]). While it's run fast it gets on by that; after, it stays so till its journey's done,
		 * then it's let go of over [SETTLES] seconds.
		 */
		var ahead = 0.0
			internal set
		var since = 0.0
			internal set
		var gain = 0.0
			internal set

		/** Whether what it's ahead by is being let go of. */
		val settling: Boolean get() = gain != 0.0 && pace == 1.0

		/** What time it is for those in it at play time [t]. */
		fun own(t: Double): Double {
			if (ahead == 0.0 && gain == 0.0) return t
			val by = ahead + (t - since) * gain
			return if (settling && by * ahead <= 0.0) t else t + by
		}

		/** Play time when it's [own] for those in it. */
		fun play(own: Double): Double {
			if (ahead == 0.0 && gain == 0.0) return own
			val each = 1.0 + gain
			if (abs(each) < 1e-9) return since
			val t = (own - ahead + since * gain) / each
			return if (settling && t > since + SETTLES) own else t
		}

		val key: ResourceKey<Level> get() = key(id)

		/** The natural wormhole's mouth it stays by, at its origin; null for most. */
		var mouth: Mouth? = null

		/** The belt's field it stays by, at its origin ([Belts]); null for most. */
		var field: Field? = null

		/** How it's going at warp, if it is ([WarpFlight]): [fall]'s along that then, nothing pulling it. */
		var warp: WarpFlight.Going? = null

		/** What it stays by, whichever it is. */
		val beside: Beside? get() = mouth ?: this.field

		/** Where it is in a natural wormhole's throat, if it's in one: [parent]'s that throat's map, and [fall] nothing. */
		var passage: Passage? = null

		/** Its origin's place and velocity in its parent at play time [t] (either may be null). */
		open fun at(t: Double, r: DoubleArray?, v: DoubleArray?) = fall.at(if (pace == 1.0) t else fall.epoch + (t - fall.epoch) * pace, r, v)

		/** The same frame as it goes from [t] on with nothing run fast. */
		open fun still(t: Double): Frame = if (pace == 1.0) this else stopped(t)

		protected fun stopped(t: Double): Frame = Frame(id, parent, DoubleArray(3).let { r -> val v = DoubleArray(3); at(t, r, v); Conic(r, v, fall.gm, t) })

		/** This as those in [by] have it: asked by their time ([own]), where it is then. */
		fun seen(by: Frame?): Frame = if (by == null || by.ahead == 0.0 && by.gain == 0.0 || this is Seen) this else Seen(this, by)
	}

	/** [frame] by the time of those in [by]. */
	private class Seen(private val frame: Frame, private val by: Frame) : Frame(frame.id, frame.parent, frame.fall) {
		init {
			pace = frame.pace; ahead = frame.ahead; since = frame.since; gain = frame.gain
			mouth = frame.mouth; field = frame.field; passage = frame.passage; warp = frame.warp
		}

		override fun at(t: Double, r: DoubleArray?, v: DoubleArray?) = frame.at(by.play(t), r, v)

		override fun still(t: Double): Frame = stopped(t)
	}

	/** How long letting go of what a frame's ahead by takes (seconds). */
	const val SETTLES = 5.0

	class Data : SavedData() {
		val frames = LinkedHashMap<Long, Frame>()
		var next = 1L

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			val list = ListTag()
			for (frame in frames.values) {
				val r = DoubleArray(3)
				val v = DoubleArray(3)
				val fall = frame.fall
				fall.at(fall.epoch, r, v)
				// (Out of warp as it's loaded again, till its drive's running.)
				frame.warp?.rest?.forEachIndexed { k, each -> v[k] = each }
				list += CompoundTag().apply {
					putLong("Id", frame.id)
					putString("Parent", frame.parent.location().toString())
					for (k in 0..2) {
						putDouble("R$k", r[k])
						putDouble("V$k", v[k])
					}
					putDouble("Pull", fall.gm)
					putDouble("Epoch", fall.epoch)
					putDouble("Pace", frame.pace)
					putDouble("Ahead", frame.ahead)
					putDouble("Since", frame.since)
					putDouble("Gain", frame.gain)
					frame.mouth?.let { putLong("MouthLink", it.link); putLong("MouthStar", it.star) }
					frame.field?.let { putLong("FieldStar", it.star); putInt("FieldBelt", it.belt); putLong("FieldId", it.id) }
					frame.passage?.let { put("Passage", it.sent().save()) }
				}
			}
			tag.put("Frames", list)
			tag.putLong("Next", next)
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider): Data {
				val data = Data()
				data.next = tag.getLong("Next").coerceAtLeast(1L)
				for (entry in tag.getList("Frames", Tag.TAG_COMPOUND.toInt())) {
					val f = entry as CompoundTag
					val r = DoubleArray(3) { f.getDouble("R$it") }
					val v = DoubleArray(3) { f.getDouble("V$it") }
					val parent = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(f.getString("Parent")))
					val id = f.getLong("Id")
					data.frames[id] = Frame(id, parent, Conic(r, v, f.getDouble("Pull"), f.getDouble("Epoch"))).apply {
						if (f.contains("Pace")) { pace = f.getDouble("Pace"); ahead = f.getDouble("Ahead"); since = f.getDouble("Since"); gain = f.getDouble("Gain") }
						if (f.contains("MouthLink")) mouth = Mouth(f.getLong("MouthLink"), f.getLong("MouthStar"))
						if (f.contains("FieldId")) field = Field(f.getLong("FieldStar"), f.getInt("FieldBelt"), f.getLong("FieldId"))
						if (f.contains("Passage")) passage = Passage.Sent.load(f.getCompound("Passage")).passage { ServerLifecycleHooks.getCurrentServer()?.let(GalaxyWorld::of) }
					}
				}
				return data
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_frames")

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			(event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, snapshot(it.server)) }
		}
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { client = emptyMap() }
	}

	/** The frames as the server last sent them (on the client: its sky and map find where a frame is by them). */
	@Volatile
	var client: Map<Long, Frame> = emptyMap()
		private set

	/** A frame as sent: its id, parent dimension, and its origin's place and velocity at [epoch] round a pull of [gm]. */
	@Serializable
	data class Sent(val id: Long, val parent: String, val r: List<Double>, val v: List<Double>, val gm: Double, val epoch: Double,
			val mouth: Mouth? = null, val passage: Passage.Sent? = null, val field: Field? = null,
			val pace: Double = 1.0, val ahead: Double = 0.0, val since: Double = 0.0, val gain: Double = 0.0, val warp: WarpFlight.Going? = null) {
		fun frame() = Frame(id, ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(parent)), Conic(r.toDoubleArray(), v.toDoubleArray(), gm, epoch)).also {
			it.mouth = mouth
			it.passage = passage?.passage(GalaxyWorld::client)
			it.field = field
			it.pace = pace
			it.ahead = ahead
			it.since = since
			it.gain = gain
			it.warp = warp
		}
	}

	/**
	 * To the clients: everything in frame [level] put elsewhere in it at once ([shift]: what was at [about] is at [to], turned
	 * [turn]): its ships, whose places they've still to show, are theirs in the frame as it was.
	 */
	@Serializable
	data class Shifted(val level: SResourceLocation, val about: List<Double>, val to: List<Double>,
			@Serializable(with = QuaterniondSerializer::class) val turn: Quaterniond) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onShifted(this)
	}

	/** On the client: what to do with a [Shifted] (FrameShifts). */
	@JvmField
	var onShifted: (Shifted) -> Unit = {}

	/** To the clients: every frame (they're few), whenever one's made, removed, crosses or is recentred. */
	@Serializable
	data class Synced(val frames: List<Sent>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			client = frames.associate { it.id to it.frame() }
		}
	}

	/** [frame] as it's sent. */
	fun sent(frame: Frame): Sent {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.fall.at(frame.fall.epoch, r, v)
		return Sent(frame.id, frame.parent.location().toString(), r.toList(), v.toList(), frame.fall.gm, frame.fall.epoch, frame.mouth, frame.passage?.sent(), frame.field, frame.pace, frame.ahead, frame.since, frame.gain, frame.warp)
	}

	private fun snapshot(server: MinecraftServer) = Synced(data(server).frames.values.map(::sent))

	/** The frames kept, and the clients told, after one's changed. */
	fun changed(server: MinecraftServer) {
		data(server).setDirty()
		AstronauticsNetwork.toPlayers(server.playerList.players, snapshot(server))
	}

	/** On the client: the level looked from. */
	@JvmField
	var looking: () -> ResourceKey<Level>? = { null }

	/** The frame [key] is the dimension of as the client has it, by the time of the level it's looked from ([SpaceClock.seconds]); or null. */
	fun clientFrame(key: ResourceKey<Level>): Frame? = idOf(key)?.let { client[it] }?.let(::seen)

	/** On the client: the frame it's looked from, if it's one. */
	fun looked(): Frame? = looking()?.let(::idOf)?.let { client[it] }

	/** On the client: [frame] by the time of the level it's looked from. */
	fun seen(frame: Frame): Frame = frame.seen(looked())

	/** What time it is in [level] at play time [t]: a frame's own, ahead of everyone's on its journey. */
	fun own(level: Level, t: Double): Double {
		val id = idOf(level.dimension()) ?: return t
		return (if (level is ServerLevel) data(level.server).frames[id] else client[id])?.own(t) ?: t
	}

	/** The frames as [level] has them, on its own side: asked by its time ([SpaceClock.seconds]). */
	fun about(level: Level): (ResourceKey<Level>) -> Frame? = if (level is ServerLevel) about(level.server, level.dimension()) else ::clientFrame

	/** The same on the server, as level [here] has them. */
	fun about(server: MinecraftServer, here: ResourceKey<Level>): (ResourceKey<Level>) -> Frame? {
		val by = frame(server, here)
		return { key -> frame(server, key)?.seen(by) }
	}

	/** Frame [id]'s dimension key. */
	fun key(id: Long): ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("frame/${toHexString(id)}"))

	/** The frame whose dimension [key] is's id, or null if it's no frame's. */
	fun idOf(key: ResourceKey<Level>): Long? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith("frame/")) return null
		return parseUnsignedLong(id.path.substringAfter('/'), 16)
	}

	/** The frame [key] is the dimension of, or null. */
	fun frame(server: MinecraftServer, key: ResourceKey<Level>): Frame? = idOf(key)?.let { data(server).frames[it] }

	/** Every frame. */
	fun frames(server: MinecraftServer): Collection<Frame> = data(server).frames.values

	/** Play time now (seconds), as the bodies' rails go by ([SpaceClock]). */
	fun now(server: MinecraftServer): Double = SpaceClock.now(server)

	/**
	 * A new frame in [parent] (a cell's or a system's dimension), its origin at [r] moving at [v] there now (blocks,
	 * blocks/s), and its level; as far ahead of play time as [out] is, if it's of that.
	 */
	fun make(server: MinecraftServer, parent: ResourceKey<Level>, r: DoubleArray, v: DoubleArray, out: Frame? = null): Pair<Frame, ServerLevel> {
		val data = data(server)
		val id = data.next++
		val frame = Frame(id, parent, Conic(r, v, pull(server, parent), now(server)))
		out?.let { frame.ahead = it.own(now(server)) - now(server); frame.since = now(server) }
		data.frames[id] = frame
		changed(server)
		val level = DynamicDimensions.getOrCreate(server, frame.key) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }
		return frame to level
	}

	/**
	 * [frame] moved to fall through [parent] instead (a map it's crossed into: nothing in it moves), at [r] moving [v]
	 * there now (its blocks, a second), round its pull; clients told.
	 */
	fun reparent(server: MinecraftServer, frame: Frame, parent: ResourceKey<Level>, r: DoubleArray, v: DoubleArray) {
		CreateAstronautics.LOGGER.debug("Frame {}: from {} into {}", frame.id, frame.parent.location(), parent.location())
		val k = 1.0 / Grid.ratio(GalaxyWorld.of(server), frame.parent, parent)
		val was = DoubleArray(3).also { frame.at(now(server), null, it) }
		// (What it'd go at without its warp there: as far from what it goes at with it.)
		frame.warp = frame.warp?.let { it.copy(rest = List(3) { n -> v[n] + (it.rest[n] - was[n]) * k }) }
		frame.parent = parent
		frame.fall = Conic(r, v, if (frame.warp != null) 0.0 else pull(server, parent), now(server))
		changed(server)
	}

	/** [frame] going straight on from [r] at [v] in its parent (its blocks, a second), nothing pulling it; clients told (for tests: to look from one place). */
	fun hold(server: MinecraftServer, frame: Frame, r: DoubleArray, v: DoubleArray) {
		frame.fall = Conic(r, v, 0.0, now(server))
		changed(server)
	}

	/** Frame [id] removed, and its dimension (files and all). */
	fun remove(server: MinecraftServer, id: Long) {
		val data = data(server)
		data.frames.remove(id) ?: return
		changed(server)
		DynamicDimensions.remove(server, key(id), delete = true)
	}

	/**
	 * What a frame falling through [parent] falls round: a system's star's pull (GM, blocks³/s²), a sphere of
	 * influence's body's (a giant's, in its grid); in a cell, nothing.
	 */
	fun pull(server: MinecraftServer, parent: ResourceKey<Level>): Double {
		val galaxy = GalaxyWorld.of(server)
		// (A body's map's: its true pull in the map's grid.)
		SphereFrames.body(galaxy, parent)?.let { (_, body) -> return SphereFrames.gm(body) / Grid.scale(galaxy, parent).pow(3.0) }
		val star = SystemDimensions.starOf(parent) ?: return 0.0
		return SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return 0.0)).stars[0].gm
	}

	private fun tick(server: MinecraftServer) {
		val data = data(server)
		if (data.frames.isEmpty()) return
		val t = now(server)
		var moved = false
		for (frame in data.frames.values) {
			if (cross(server, frame, t)) moved = true
			val level = server.getLevel(frame.key) ?: continue
			if (GiantAir.tick(level, frame, t)) moved = true
			// (One by a mouth or a belt's field stays by it; one in a throat's kept there: NaturalWormholes, Belts.)
			if (frame.beside == null && frame.passage == null && recentre(level, frame, t)) moved = true
		}
		if (merge(server, t) || split(server, t)) moved = true
		if (moved) changed(server)
	}

	/**
	 * Merges the first pair of frames found in one map whose origins are within [mergeDistance]: everything in the
	 * lighter carried into the heavier (where it is and how it moves there: the frames' difference added), and the
	 * lighter gone. Whether it did.
	 */
	private fun merge(server: MinecraftServer, t: Double): Boolean {
		val galaxy = GalaxyWorld.of(server)
		// (Not those a mouth's seen from: nothing's ever in them. Nor in a throat, each on its own way through.)
		val frames = data(server).frames.values.filter { it.passage == null && it.warp == null && it.pace == 1.0 && it.ahead == 0.0 && !NaturalWormholes.isView(server, it.id) }
		val ri = DoubleArray(3)
		val vi = DoubleArray(3)
		val rj = DoubleArray(3)
		val vj = DoubleArray(3)
		for ((n, a) in frames.withIndex()) for (b in frames.subList(n + 1, frames.size)) {
			if (a.parent != b.parent) continue
			val grid = Grid.scale(galaxy, a.parent)
			a.at(t, ri, vi)
			b.at(t, rj, vj)
			if (sqrt((0..2).sumOf { (ri[it] - rj[it]) * (ri[it] - rj[it]) }) * grid >= mergeDistance) continue
			// (Going past each other so fast, they're gone again before there's anything to it.)
			if (sqrt((0..2).sumOf { (vi[it] - vj[it]) * (vi[it] - vj[it]) }) * grid > PASSING) continue
			val la = server.getLevel(a.key) ?: continue
			val lb = server.getLevel(b.key) ?: continue
			val (keep, gone, from) = if (a.beside != null || b.beside == null && weight(la) >= weight(lb)) Triple(a, b, lb) else Triple(b, a, la)
			val to = if (keep === a) la else lb
			val (rk, vk, rg, vg) = if (keep === a) listOf(ri, vi, rj, vj) else listOf(rj, vj, ri, vi)
			val origin = Vec3((rg[0] - rk[0]) * grid, (rg[1] - rk[1]) * grid, (rg[2] - rk[2]) * grid)
			val boost = Vec3((vg[0] - vk[0]) * grid, (vg[1] - vk[1]) * grid, (vg[2] - vk[2]) * grid)
			carry(from, to, ships(from), loose(from), origin, boost)
			remove(server, gone.id)
			merges++
			CreateAstronautics.LOGGER.info("Frames: {} merged into {} ({} apart, {} relative)", gone.id, keep.id, origin, boost)
			return true
		}
		return false
	}

	/** Something in a frame that groups: a ship (its mass), or a player not aboard one (a block's mass, so ships lead). */
	class Member(val at: Vector3d, val velocity: Vector3d, val mass: Double, val ship: ServerSubLevel?, val entity: Entity?)

	/**
	 * Splits the first frame found whose ships and players fall into groups (each within [splitDistance] of another in
	 * it) more than one: the heaviest stays; each other's carried into a frame of its own made at its centre and moving
	 * as it does on average, with the loose entities (not ships' riders) nearest it. Whether it did.
	 */
	private fun split(server: MinecraftServer, t: Double): Boolean {
		val galaxy = GalaxyWorld.of(server)
		for (frame in data(server).frames.values.toList()) {
			if (frame.passage != null) continue
			val level = server.getLevel(frame.key) ?: continue
			val loose = loose(level)
			val members = members(level, loose)
			// (A wormhole's mouth, or a belt's field, keeps its frame: a member at the origin outweighing all, and holding things farther off.)
			val stays = frame.beside != null
			if (stays) members += Member(Vector3d(), Vector3d(), Double.MAX_VALUE, null, null)
			val groups = groups(members, if (stays) NaturalWormholes.LEAVE else splitDistance)
			if (groups.size < 2) continue
			val heaviest = groups.maxBy { g -> g.sumOf { it.mass } }
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			frame.at(t, r, v)
			// (Out of the bubble, out of its warp.)
			frame.warp?.rest?.forEachIndexed { n, each -> v[n] = each }
			val k = 1.0 / Grid.scale(galaxy, frame.parent)
			// (Each loose entity not a member with the group nearest it.)
			val others = loose.filter { e -> members.none { it.entity === e } }
			val nearest = others.groupBy { e -> groups.minBy { g -> g.minOf { it.at.distanceSquared(e.x, e.y, e.z) } } }
			for (group in groups) {
				if (group === heaviest) continue
				val mass = group.sumOf { it.mass }
				val centre = Vector3d()
				val velocity = Vector3d()
				for (m in group) { centre.fma(m.mass, m.at); velocity.fma(m.mass, m.velocity) }
				centre.div(mass)
				velocity.div(mass)
				val (made, there) = make(server, frame.parent, DoubleArray(3) { r[it] + centre[it] * k }, DoubleArray(3) { v[it] + velocity[it] * k }, frame)
				carry(level, there, group.mapNotNull { it.ship }, group.mapNotNull { it.entity } + nearest[group].orEmpty(),
					Vec3(-centre.x, -centre.y, -centre.z), Vec3(-velocity.x, -velocity.y, -velocity.z))
				splits++
				CreateAstronautics.LOGGER.info("Frames: {} split from {} at {} moving {}", made.id, frame.id, centre, velocity)
			}
			return true
		}
		return false
	}

	/** What there is in [level] that groups: its ships, and its players among [loose]. */
	fun members(level: ServerLevel, loose: List<Entity> = loose(level)): ArrayList<Member> {
		val members = ArrayList<Member>()
		for (ship in own(level)) {
			val m = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: continue
			members += Member(Vector3d(ship.logicalPose().position()), RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d()) ?: Vector3d(), m, ship, null)
		}
		for (player in loose.filterIsInstance<ServerPlayer>()) {
			val v = SurfaceCrossing.motion(player).scale(20.0)
			members += Member(Vector3d(player.x, player.y, player.z), Vector3d(v.x, v.y, v.z), 1.0, null, player)
		}
		return members
	}

	/** [members] in groups: each within [distance] of another in its group (single linkage). */
	fun groups(members: List<Member>, distance: Double): List<List<Member>> {
		val parent = IntArray(members.size) { it }
		fun find(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
		val d2 = distance * distance
		for (i in members.indices) for (j in i + 1 until members.size)
			if (members[i].at.distanceSquared(members[j].at) <= d2) parent[find(i)] = find(j)
		return members.indices.groupBy { find(it) }.values.map { g -> g.map { members[it] } }
	}

	/** [level]'s ships but for the rocks on rails there ([Debris]), which are no one's: a frame's not round them, nor in halves for them. */
	private fun own(level: ServerLevel): List<ServerSubLevel> = Debris.ships(level.server).let { rocks -> ships(level).filter { it.uniqueId !in rocks } }

	/** [level]'s ships, not removed. */
	fun ships(level: ServerLevel): List<ServerSubLevel> =
		SubLevelContainer.getContainer(level)?.allSubLevels?.filter { !it.isRemoved }.orEmpty().map { it as ServerSubLevel }

	/** [level]'s entities that move by themselves ([isLoose]). */
	fun loose(level: ServerLevel): List<Entity> = level.allEntities.filter(::isLoose)

	/** Whether [entity] moves by itself: not riding, not in a ship's plot (those go with it), not a portal. */
	fun isLoose(entity: Entity): Boolean =
		!entity.isRemoved && !entity.isPassenger && entity !is Portal && Sable.HELPER.getContaining(entity.level(), entity.x, entity.z) == null

	/** How much [level] holds (its ships' mass, its players a block's each): which of two frames is kept. */
	private fun weight(level: ServerLevel): Double =
		own(level).sumOf { it.massTracker.takeUnless { m -> m.isInvalid }?.mass ?: 0.0 } + level.players().size

	/**
	 * [ships] and [entities] from [from] into [to]: each where it was, turned [turn] about [from]'s origin, plus [origin], moving
	 * as it was, turned, plus [boost] (true blocks, a second), riders and what's aboard with them; a player told the change (its
	 * client moves it).
	 */
	fun carry(from: ServerLevel, to: ServerLevel, ships: List<ServerSubLevel>, entities: List<Entity>, origin: Vec3, boost: Vec3, turn: Quaterniond = Quaterniond()) {
		val turns = !PlayerOrientation.isUpright(turn)
		// (As they were: what's by a ship is moved with it, unturned, or made anew there, to be found and put right.)
		val were = entities.filterNot { it.isRemoved }.map { Triple(it, it.position().add(0.0, it.bbHeight / 2.0, 0.0), SurfaceCrossing.motion(it).scale(20.0)) }
		Throats.settle(to, entities.map { origin.add(PlayerOrientation.turn(turn, it.position())) })
		for (ship in ships) {
			val body = RigidBodyHandle.of(ship) ?: continue
			val p = ship.logicalPose().position()
			val at = origin.add(PlayerOrientation.turn(turn, Vec3(p.x(), p.y(), p.z())))
			val linear = turn.transform(body.getLinearVelocity(Vector3d()))
			Throats.settle(to, listOf(at))
			Seated.move(ship, from, to, at, turn.takeIf { turns }?.let(::Quaterniond),
				IPSableBridge.Velocity(Vector3d(linear.x + boost.x, linear.y + boost.y, linear.z + boost.z),
					turn.transform(body.getAngularVelocity(Vector3d()))))
		}
		for ((left, middle, velocity) in were) {
			val entity = if (left.isRemoved) to.getEntity(left.uuid) ?: continue else left
			val was = PlayerOrientation.turn(turn, velocity)
			send(entity, to, origin.add(PlayerOrientation.turn(turn, middle)), entity.bbHeight / 2.0, was.add(boost), was, turn)
		}
	}

	/**
	 * [entity] to [centre] in [level] moving [moving] (blocks a second, that level's), from moving [was] (a second, its
	 * own level's, turned [turn] as it is): a player's told the change (its client moves it), anything else set going.
	 */
	fun send(entity: Entity, level: ServerLevel, centre: Vec3, half: Double, moving: Vec3, was: Vec3, turn: Quaterniond = Quaterniond()) {
		val moved = Throats.send(entity, level, centre, half, moving.scale(1.0 / 20.0), PlayerOrientation.turn(turn, entity.lookAngle))
		if (moved is ServerPlayer) PlayerOrientation.turn(moved, turn, level.dimension(),
			moving.subtract(was).scale(1.0 / 20.0))
	}

	/** Moves [frame] between a star's cell and its system as its orbit crosses the boundary, or from a cell into the next past its face; whether it did. */
	private fun cross(server: MinecraftServer, frame: Frame, t: Double): Boolean {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(t, r, v)
		val galaxy = GalaxyWorld.of(server)
		// (How far from the star, in true blocks: the cell's and the system's maps each their own grid, the star at both's
		// origin.)
		val distance = sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2]) * Grid.scale(galaxy, frame.parent)
		val into: ResourceKey<Level> = SpaceDimensions.cellOf(frame.parent)?.let { id ->
			if (neighbour(server, galaxy, frame, id, r, v)) return true
			if (galaxy.spaceCells.isInterstellar(id)) return false
			val star = galaxy.star(id) ?: return false
			if (distance >= SystemDimensions.boundary(galaxy.system(star)) * Grid.scale(galaxy, SystemDimensions.key(id))) return false
			SystemDimensions.key(id)
		} ?: SystemDimensions.starOf(frame.parent)?.let { id ->
			val star = galaxy.star(id) ?: return false
			if (distance <= SystemDimensions.boundary(galaxy.system(star)) * Grid.scale(galaxy, frame.parent)) return false
			SpaceDimensions.key(galaxy, id)
		} ?: return false
		CreateAstronautics.LOGGER.debug("Frame {}: from {} into {}, {} true blocks from the star", frame.id, frame.parent.location(), into.location(), distance)
		// (Its place and velocity in the other map's grid.)
		val k = 1.0 / Grid.ratio(galaxy, frame.parent, into)
		reparent(server, frame, into, DoubleArray(3) { r[it] * k }, DoubleArray(3) { v[it] * k })
		return true
	}

	/** [frame] at [r] going [v] in [cell]'s map into the next cell's, if it's past one of its faces: the same place, from the other's middle. */
	private fun neighbour(server: MinecraftServer, galaxy: Galaxy, frame: Frame, cell: Long, r: DoubleArray, v: DoubleArray): Boolean {
		val here = galaxy.spaceCells.cell(cell) ?: return false
		val ly = SpaceDimensions.toLy(galaxy, here, Vec3(r[0], r[1], r[2]))
		// (Past more than one, into that of the one it's farthest past.)
		val past = here.faces.map { it to (0..2).sumOf { k -> it.normal[k] * ly[k] } - it.offset }.filter { it.second > 0.0 }.maxByOrNull { it.second }?.first ?: return false
		val there = galaxy.spaceCells.cell(past.neighbour) ?: return false
		val at = SpaceDimensions.toBlocks(galaxy, there, ly)
		reparent(server, frame, SpaceDimensions.key(galaxy, past.neighbour), doubleArrayOf(at.x, at.y, at.z), v)
		return true
	}

	/** [frame] at [r] in its parent and going [v] there (its blocks, a second) from [t] on, what's in it with it and none the wiser; the clients are still to be told ([changed]). */
	fun turn(frame: Frame, r: DoubleArray, v: DoubleArray, t: Double) {
		frame.fall = Conic(r, v, frame.fall.gm, t)
	}

	/** Under this (blocks a second) what's in a frame's at rest in it. */
	private const val STILL = 0.02

	/** [frame]'s orbit made that of what's in it, however little that's been moving in it: what's in it goes on by its frame's alone, run fast. */
	fun settle(server: MinecraftServer, frame: Frame) {
		val level = server.getLevel(frame.key) ?: return
		if (frame.beside == null && frame.passage == null && recentre(level, frame, now(server), true)) changed(server)
	}

	/** [frame] along its way [pace] times as fast as everything else from here on. */
	fun run(server: MinecraftServer, frame: Frame, pace: Double) {
		if (frame.pace == pace) return
		val t = now(server)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(t, r, v)
		frame.fall = Conic(r, v, frame.fall.gm, t)
		frame.ahead = frame.own(t) - t
		frame.since = t
		frame.pace = pace
		frame.gain = pace - 1.0
		changed(server)
	}

	/**
	 * [frame] back to everyone's time, over [SETTLES] seconds: its way's as it is, and round it everything goes back to where it is for
	 * everyone else. Whole turns of the body it's round ([day], seconds) at once: the ground's the same after them.
	 */
	fun rejoin(server: MinecraftServer, frame: Frame, day: Double) {
		val t = now(server)
		val by = frame.own(t) - t
		frame.ahead = if (day.isFinite() && day != 0.0) by - day * round(by / day) else by
		frame.since = t
		frame.gain = -frame.ahead / SETTLES
		changed(server)
	}

	/** [frame] by everyone's time from here on, at once. */
	fun settled(frame: Frame) {
		frame.ahead = 0.0
		frame.gain = 0.0
	}

	/**
	 * [ship] with all who are aboard it in a frame with nothing and nobody else: the one it's in, if it is; else one of its own, made where it is and going
	 * as it does. With the others' own way through a throat or by a mouth, none: null.
	 */
	fun alone(server: MinecraftServer, frame: Frame, level: ServerLevel, ship: ServerSubLevel): Frame? {
		if (frame.beside != null || frame.passage != null) return null
		val loose = loose(level)
		val aboard = loose.filter { Throats.shipOf(it) === ship }
		if (own(level).all { it === ship } && loose.none { it is ServerPlayer && it !in aboard }) return frame
		val centre = Vector3d(ship.logicalPose().position())
		val velocity = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d()) ?: return null
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(now(server), r, v)
		val k = 1.0 / Grid.scale(GalaxyWorld.of(server), frame.parent)
		val (made, there) = make(server, frame.parent, doubleArrayOf(r[0] + centre.x * k, r[1] + centre.y * k, r[2] + centre.z * k),
			doubleArrayOf(v[0] + velocity.x * k, v[1] + velocity.y * k, v[2] + velocity.z * k), frame)
		carry(level, there, listOf(ship), aboard, Vec3(-centre.x, -centre.y, -centre.z), Vec3(-velocity.x, -velocity.y, -velocity.z))
		CreateAstronautics.LOGGER.info("Frames: {} apart from {}, for a ship to go on faster", made.id, frame.id)
		return made
	}

	/**
	 * Recentres [frame] on its ships if their centre (mass-weighted) is past [recentreDistance]: each shifted back by it
	 * and its velocity by their mean (momentum over mass), every entity outside their plots with them; its orbit takes
	 * both. Whether it did.
	 */
	private fun recentre(level: ServerLevel, frame: Frame, t: Double, settled: Boolean = false): Boolean {
		val ships = own(level)
		val centre = Vector3d()
		val velocity = Vector3d()
		val each = Vector3d()
		var mass = 0.0
		for (ship in ships) {
			val m = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: continue
			centre.fma(m, ship.logicalPose().position())
			RigidBodyHandle.of(ship)?.getLinearVelocity(each)?.let { velocity.fma(m, it) }
			mass += m
		}
		// (No ships: its players (on a walk), each alike.)
		if (mass <= 0.0) for (player in level.players()) {
			centre.add(player.x, player.y, player.z)
			val v = SurfaceCrossing.motion(player).scale(20.0)
			velocity.add(v.x, v.y, v.z)
			mass += 1.0
		}
		if (mass <= 0.0) return false
		centre.div(mass)
		velocity.div(mass)
		if (if (settled) velocity.length() < STILL else centre.length() <= recentreDistance) return false
		shift(level, centre, Vector3d(), Quaterniond(), Vector3d(velocity).negate())
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(t, r, v)
		// (The frame's at true size; its orbit's in its parent's grid, coarser.)
		val k = 1.0 / Grid.scale(GalaxyWorld.of(level.server), frame.parent)
		r[0] += centre.x * k; r[1] += centre.y * k; r[2] += centre.z * k
		v[0] += velocity.x * k; v[1] += velocity.y * k; v[2] += velocity.z * k
		frame.warp = frame.warp?.let { it.copy(rest = listOf(it.rest[0] + velocity.x * k, it.rest[1] + velocity.y * k, it.rest[2] + velocity.z * k)) }
		frame.fall = Conic(r, v, frame.fall.gm, t)
		recentres++
		CreateAstronautics.LOGGER.debug("Frame {}: recentred by {} (velocity {}) at game time {}", frame.id, centre, velocity, level.gameTime)
		return true
	}

	/**
	 * Puts everything in [level] elsewhere in it at once: what was at [about] is at [to], all of it turned [turn] about that,
	 * its velocity turned and [boost] added (blocks a second). Ships teleported (their last poses with them, so Sable sees no
	 * move: it'd carry what stands on them along, and take the jump for a velocity), every entity not in a ship's plot
	 * moved (players by a teleport, so their clients follow; their own frames turned), the clients told ([Shifted]).
	 */
	fun shift(level: ServerLevel, about: Vector3d, to: Vector3d, turn: Quaterniond, boost: Vector3d) {
		val container = SubLevelContainer.getContainer(level) as? ServerSubLevelContainer ?: return
		val pipeline = container.physicsSystem().pipeline
		val turns = !PlayerOrientation.isUpright(turn)
		fun put(x: Double, y: Double, z: Double) = turn.transform(Vector3d(x, y, z).sub(about)).add(to)
		for (ship in ships(level)) {
			val pose = ship.logicalPose()
			val body = RigidBodyHandle.of(ship)
			val linear = body?.getLinearVelocity(Vector3d()) ?: Vector3d()
			val angular = body?.getAngularVelocity(Vector3d()) ?: Vector3d()
			val at = pose.position()
			val there = put(at.x(), at.y(), at.z())
			// (Loaded there as it comes: a ship in a chunk that isn't, all round, is put away.)
			Throats.settle(level, listOf(Vec3(there.x, there.y, there.z)))
			pipeline.teleport(ship, there, Quaterniond(turn).mul(pose.orientation()).normalize())
			ship.updateLastPose()
			body?.addLinearAndAngularVelocity(turn.transform(Vector3d(linear)).add(boost).sub(linear), turn.transform(Vector3d(angular)).sub(angular))
		}
		for (entity in loose(level)) {
			val half = entity.bbHeight / 2.0
			val centre = put(entity.x, entity.y + half, entity.z)
			if (entity is ServerPlayer) {
				entity.teleportTo(level, centre.x, centre.y - half, centre.z, entity.yRot, entity.xRot)
				// (Its client moves it: told how its velocity's changed, by what the frame's taken.)
				if (turns || boost.lengthSquared() > 0.0) PlayerOrientation.turn(entity, turn, level.dimension(), Vec3(boost.x, boost.y, boost.z).scale(1.0 / 20.0))
			} else {
				entity.deltaMovement = PlayerOrientation.turn(turn, entity.deltaMovement).add(Vec3(boost.x, boost.y, boost.z).scale(1.0 / 20.0))
				if (turns) {
					val look = PlayerOrientation.turn(turn, entity.lookAngle).normalize()
					entity.yRot = toDegrees(atan2(-look.x, look.z)).toFloat()
					entity.xRot = toDegrees(-asin(look.y.coerceIn(-1.0, 1.0))).toFloat()
				}
				entity.teleportTo(centre.x, centre.y - half, centre.z)
			}
			entity.hurtMarked = true
		}
		Debris.shifted(level, turn, boost)
		AstronauticsNetwork.toPlayers(level.players(), Shifted(level.dimension().location(), listOf(about.x, about.y, about.z), listOf(to.x, to.y, to.z), turn))
	}
}
