package net.kernelpanicsoft.astronautics.throat

import net.kernelpanicsoft.astronautics.physics.toDegrees
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.nbt.NbtIo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.Seated
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import org.joml.Vector3d
import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.server.level.ServerPlayer
import net.minecraft.core.SectionPos
import qouteall.imm_ptl.core.chunk_loading.ChunkLoader
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.RelativeMovement
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.EntityTickEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import qouteall.imm_ptl.core.api.PortalAPI
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import org.joml.Quaterniond
import java.util.UUID
import java.util.concurrent.locks.LockSupport

/**
 * Wormholes' throats as dimensions: each wormhole's its own (`astronautics:throat/<its id>`, of
 * AstronauticsDimensions.THROAT, made with the wormhole and removed with it), laid out between two planes ([ThroatSpace]). What's
 * saved of each ([Record]): its two mouths (level, centre) and its throat's shape. Clients are told each throat's shape
 * ([space] there too: their own player's motion is warped by it, EntityThroatMixin).
 *
 * The one way through a wormhole ([cross], every entity's tick on the server, players' too; ships and all aboard them, [crossShips]): a thing whose centre
 * reaches a mouth's sphere (radius R) goes into the throat ([ThroatSpace.enter]); in it, a thing over an edge of its
 * planes is brought back (ThroatSpace.edges); a thing past either plane comes out of
 * that mouth ([ThroatSpace.leave]). Things in a throat keep their chunks loaded as they go
 * (nothing would carry them through otherwise), and fall no way (no gravity there: EntityThroatMixin).
 */
object Throats {
	/** A throat: its wormhole, its mouths (A, B: level and centre), its throat's radius b₀ and tunnel length T. */
	data class Record(
		val wormhole: UUID,
		val levelA: ResourceKey<Level>, val a: Vec3,
		val levelB: ResourceKey<Level>, val b: Vec3,
		val radius: Double, val length: Double,
	) {
		/** Its dimension. */
		val key: ResourceKey<Level> get() = key(wormhole)

		/** Its layout. */
		fun space(): ThroatSpace = ThroatSpace(Throat(radius, length, WormholePortal.MOUTH * radius))

		fun save(): CompoundTag = CompoundTag().apply {
			putUUID("wormhole", wormhole)
			putString("levelA", levelA.location().toString())
			putDouble("ax", a.x); putDouble("ay", a.y); putDouble("az", a.z)
			putString("levelB", levelB.location().toString())
			putDouble("bx", b.x); putDouble("by", b.y); putDouble("bz", b.z)
			putDouble("radius", radius)
			putDouble("length", length)
		}

		companion object {
			fun load(tag: CompoundTag): Record = Record(
				tag.getUUID("wormhole"),
				DynamicDimensions.key(ResourceLocation.parse(tag.getString("levelA"))), Vec3(tag.getDouble("ax"), tag.getDouble("ay"), tag.getDouble("az")),
				DynamicDimensions.key(ResourceLocation.parse(tag.getString("levelB"))), Vec3(tag.getDouble("bx"), tag.getDouble("by"), tag.getDouble("bz")),
				tag.getDouble("radius"), tag.getDouble("length"),
			)
		}
	}

	/** The throats, by wormhole. */
	class Data : SavedData() {
		val records = LinkedHashMap<UUID, Record>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Throats", ListTag().apply { for (record in records.values) add(record.save()) })
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider): Data = Data().apply {
				for (each in tag.getList("Throats", Tag.TAG_COMPOUND.toInt())) Record.load(each as CompoundTag).let { records[it.wormhole] = it }
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_throats")

	/** [wormhole]'s throat's dimension. */
	fun key(wormhole: UUID): ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("throat/$wormhole"))

	/** Makes [record]'s throat (its dimension, saved), and tells the clients. */
	fun create(server: MinecraftServer, record: Record) {
		val level = DynamicDimensions.getOrCreate(server, record.key) { DynamicDimensions.voidStem(server, AstronauticsDimensions.THROAT) }
		// (No portals at its edges: what's seen from in it, past what's in it, is the lens's to draw, the light from round
		// its mouths (lens.fsh's throatLook). Ones an older throat had are let go.)
		GlobalPortalStorage.get(level).removePortals { it.portalTag == EDGE_TAG }
		data(server).apply { records[record.wormhole] = record; setDirty() }
		AstronauticsNetwork.toPlayers(server.playerList.players, shapes(server))
	}

	/** Removes [wormhole]'s throat (its dimension and files: what's in it goes where it respawns), and tells the clients. */
	fun remove(server: MinecraftServer, wormhole: UUID) {
		val record = data(server).records.remove(wormhole) ?: return
		data(server).setDirty()
		unwatch(server, record.key)
		DynamicDimensions.remove(server, record.key, delete = true)
		AstronauticsNetwork.toPlayers(server.playerList.players, shapes(server))
	}

	/** [wormhole]'s throat, on the server. */
	fun record(server: MinecraftServer, wormhole: UUID): Record? = data(server).records[wormhole]

	/** Each throat, by its dimension, as the client was last told. */
	@Volatile
	private var received: Map<ResourceKey<Level>, Record> = emptyMap()

	/** Each throat's layout, by its dimension, on the client (made once, as they're told). */
	@Volatile
	private var receivedSpaces: Map<ResourceKey<Level>, ThroatSpace> = emptyMap()

	/** Whether [level] is a throat (cheaply, by its id). */
	@JvmStatic
	fun isThroat(level: Level): Boolean = isThroat(level.dimension())

	/** Whether [key] is a throat's dimension (by its id). */
	@JvmStatic
	fun isThroat(key: ResourceKey<Level>): Boolean = key.location().let { it.namespace == CreateAstronautics.MOD_ID && it.path.startsWith("throat/") }

	/** [level]'s layout, if it's a throat (on either side). */
	@JvmStatic
	fun space(level: Level): ThroatSpace? {
		if (!isThroat(level)) return null
		if (level.isClientSide) return receivedSpaces[level.dimension()]
		val server = level.server ?: return null
		return data(server).records.values.firstOrNull { it.key == level.dimension() }?.space()
	}

	/** The tag of the edge portals throats once had (StitchedSquare.portals), to let them go. */
	private const val EDGE_TAG = "astronautics:throat_edge"

	/**
	 * The one way through a wormhole, for every entity on the server: into a throat at a mouth, back over its planes'
	 * edges, out of it at either plane. Its look carried as its motion is (a player keeps facing the way it went).
	 */
	fun cross(event: EntityTickEvent.Pre) {
		val entity = event.entity
		val level = entity.level() as? ServerLevel ?: return
		// (A portal isn't carried; a passenger goes with what it rides.)
		if (entity is Portal || entity.isPassenger || entity.isRemoved) return
		if (isThroat(level)) {
			// (Aboard a ship: with it, crossShips.)
			if (shipOf(entity) != null) return
		} else if (Sable.HELPER.getContaining(level, entity.x, entity.z) != null) return
		val halfHeight = entity.bbHeight / 2.0
		val centre = entity.position().add(0.0, halfHeight, 0.0)
		val look = entity.lookAngle
		val velocity = entity.deltaMovement
		if (isThroat(level)) {
			val record = data(level.server).records.values.firstOrNull { it.key == level.dimension() } ?: return
			val space = record.space()
			val exit = space.leave(centre, velocity)
			if (exit != null) {
				val (to, mouth) = if (exit.side == ThroatSpace.Side.A) record.levelA to record.a else record.levelB to record.b
				val target = level.server.getLevel(to) ?: return
				val facing = space.leave(centre, look)?.state?.velocity ?: look
				// (A player's frame's against the throat itself, B's axes: out of A half turned. PlayerOrientation.)
				if (entity is ServerPlayer) PlayerOrientation.turn(entity,
					if (exit.side == ThroatSpace.Side.A) PlayerOrientation.halfTurn(space.around(centre)) else Quaterniond(), to)
				send(entity, target, mouth.add(exit.state.position), halfHeight, exit.state.velocity, facing)
				return
			}
			// (Not a player: it goes round the throat itself, never over an edge. PlayerOrientation.ownStep.)
			if (entity !is ServerPlayer) space.edges.bringBack(centre, velocity)?.let { back ->
				val turned = space.edges.bringBack(centre, look)?.velocity ?: look
				send(entity, level, back.position, halfHeight, back.velocity, turned)
				return
			}
			warm(level, entity.position())
			// (Near a plane: where it'd come out, loaded before it gets there.)
			val ahead = when {
				centre.y < WARM -> Vec3(centre.x, -1e-3, centre.z)
				centre.y > space.length - WARM -> Vec3(centre.x, space.length + 1e-3, centre.z)
				else -> null
			}
			ahead?.let { space.leave(it, Vec3.ZERO) }?.let { out ->
				val (to, mouth) = if (out.side == ThroatSpace.Side.A) record.levelA to record.a else record.levelB to record.b
				level.server.getLevel(to)?.let { warm(it, mouth.add(out.state.position)) }
			}
			return
		}
		val previous = Vec3(entity.xo, entity.yo + halfHeight, entity.zo)
		for (mouth in Wormholes.mouths(level)) {
			val record = data(level.server).records[mouth.wormhole] ?: continue
			val centreOfMouth = mouth.originPos
			val near = closest(previous, centre, centreOfMouth).distanceTo(centreOfMouth)
			// (Nearing the mouth: where it'd go into the throat, loaded before it gets there.)
			if (near < mouth.mouthRadius + WARM) level.server.getLevel(record.key)?.let { throat ->
				val side = if (level.dimension() == record.levelA && centreOfMouth.distanceToSqr(record.a) < 1e-6) ThroatSpace.Side.A else ThroatSpace.Side.B
				val rel = centre.subtract(centreOfMouth)
				warm(throat, record.space().enter(side, rel.scale(mouth.mouthRadius / rel.length().coerceAtLeast(1e-6)), Vec3.ZERO).position)
			}
			if (near >= mouth.mouthRadius) continue
			// (Aboard a ship that goes in: with it, crossShips.)
			if (shipOf(entity)?.let { fits(it, mouth.mouthRadius) } == true) return
			// (Heading in only: what's just come out is leaving.)
			val inward = centre.subtract(centreOfMouth)
			if (inward.dot(velocity) >= 0.0 && centre.distanceTo(centreOfMouth) >= mouth.mouthRadius) continue
			val side = if (level.dimension() == record.levelA && centreOfMouth.distanceToSqr(record.a) < 1e-6) ThroatSpace.Side.A else ThroatSpace.Side.B
			val inside = if (centre.distanceTo(centreOfMouth) < mouth.mouthRadius) centre else closest(previous, centre, centreOfMouth)
			val space = record.space()
			val state = space.enter(side, inside.subtract(centreOfMouth), velocity)
			val facing = space.enter(side, inside.subtract(centreOfMouth), look).velocity
			val throat = level.server.getLevel(record.key) ?: return
			// (A player's frame's held against the throat itself, B's axes: in at A half turned about where it went in.)
			if (entity is ServerPlayer) PlayerOrientation.turn(entity,
				if (side == ThroatSpace.Side.A) PlayerOrientation.halfTurn(inside.subtract(centreOfMouth).normalize()) else Quaterniond(), record.key)
			send(entity, throat, state.position, halfHeight, state.velocity, facing)
			return
		}
	}

	/** The ship [entity]'s aboard: in its plot or a seat of its, standing on it, or adrift in it or right by it. On either side. */
	@JvmStatic
	fun shipOf(entity: Entity): SubLevel? {
		val level = entity.level()
		val at = entity.vehicle ?: entity
		Sable.HELPER.getContaining(level, at.x, at.z)?.let { return it as? SubLevel }
		(Sable.HELPER.getTrackingSubLevel(entity) as SubLevel?)?.let { return it }
		val middle = entity.position().add(0.0, entity.bbHeight / 2.0, 0.0)
		return SubLevelContainer.getContainer(level)?.allSubLevels?.firstOrNull { !it.isRemoved && isBy(it, middle) }
	}

	/** Whether [at] is within a block of [ship]'s box, as that is or as it's gone on since (once it's moved in a tick, its box is still the last one's). */
	private fun isBy(ship: SubLevel, at: Vec3): Boolean {
		val box = IPSableBridge.worldAabb(ship).inflate(1.0)
		if (box.contains(at)) return true
		val now = ship.logicalPose().position()
		val was = ship.lastPose().position()
		return box.move(now.x() - was.x(), now.y() - was.y(), now.z() - was.z()).contains(at)
	}

	/** Whether [ship] goes into a mouth [sphere] in radius: no bigger than it. */
	fun fits(ship: SubLevel, sphere: Double): Boolean =
		IPSableBridge.worldAabb(ship).let { maxOf(it.xsize, it.ysize, it.zsize) / 2.0 <= sphere }

	/**
	 * Where [ship] is for going in and out: where who's aboard sees from (their middle), so that a mouth's reached as they see
	 * it reached; with nobody, its own middle.
	 */
	fun eyes(level: ServerLevel, ship: ServerSubLevel, middle: Vec3): Vec3 {
		val seen = level.players().filter { shipOf(it) === ship }.map { player ->
			val eye = player.eyePosition
			if (Sable.HELPER.getContaining(level, player.x, player.z) != null) ship.logicalPose().transformPosition(eye) else eye
		}
		return if (seen.isEmpty()) middle else seen.reduce(Vec3::add).scale(1.0 / seen.size)
	}

	/** Where each ship in a throat was as its last step round it ended. */
	private val stepped = HashMap<UUID, Vec3>()

	/**
	 * Ships through wormholes, as anything else goes: into the throat at a mouth, along it and round it ([goRound]), out at
	 * either plane, whole, all aboard with them; turned as a player's frame is (PlayerOrientation: into it by the slab's chart
	 * there, a half turn at A), so what they see of the throat is what they'd see on foot. One bigger than a mouth isn't taken.
	 */
	private fun crossShips(server: MinecraftServer) {
		val inside = HashSet<UUID>()
		for (record in data(server).records.values.toList()) {
			val throat = server.getLevel(record.key) ?: continue
			val space = record.space()
			for (ship in LocalFrames.ships(throat)) {
				val body = RigidBodyHandle.of(ship) ?: continue
				goRound(throat, space, ship, body)
				inside += ship.uniqueId
				val p = place(ship)
				val v = body.getLinearVelocity(Vector3d()).let { Vec3(it.x, it.y, it.z) }
				warmRound(throat, p, wait = false)
				val eyes = eyes(throat, ship, p)
				val toB = v.y > 0.0
				val left = if (toB) space.length - eyes.y else eyes.y
				if (v.y == 0.0 || left > WARM + abs(v.y) / 20.0) continue
				val (there, mouth) = if (toB) record.levelB to record.b else record.levelA to record.a
				val to = server.getLevel(there) ?: continue
				val exit = space.leave(Vec3(eyes.x, if (toB) space.length + maxOf(-left, 1e-3) else minOf(left, -1e-3), eyes.z), Vec3.ZERO) ?: continue
				warmRound(to, mouth.add(exit.state.position), wait = left <= 0.0)
				if (left > 0.0) continue
				val n = space.around(eyes)
				val turn = space.chart(n).conjugate()
				if (!toB) turn.premul(PlayerOrientation.halfTurn(n))
				moveShip(record, ship, body, throat, to, p, mouth.add(exit.state.position).add(PlayerOrientation.turn(turn, p.subtract(eyes))), turn,
					if (toB) Quaterniond() else PlayerOrientation.halfTurn(n), v)
				inside -= ship.uniqueId
			}
			for (side in ThroatSpace.Side.entries) {
				val (here, mouth) = if (side == ThroatSpace.Side.A) record.levelA to record.a else record.levelB to record.b
				val from = server.getLevel(here) ?: continue
				for (ship in LocalFrames.ships(from)) {
					val p = place(ship)
					if (p.distanceTo(mouth) > 4.0 * space.mouth + WARM_SHIP || !fits(ship, space.mouth)) continue
					val body = RigidBodyHandle.of(ship) ?: continue
					val v = body.getLinearVelocity(Vector3d()).let { Vec3(it.x, it.y, it.z) }
					val eyes = eyes(from, ship, p)
					val rel = eyes.subtract(mouth)
					// (Heading in only: what's just come out is leaving.)
					if (rel.dot(v) >= 0.0) continue
					val near = if (rel.length() < space.mouth) eyes else closest(eyes.subtract(v.scale(1.0 / 20.0)), eyes, mouth)
					val into = space.enter(side, near.subtract(mouth), Vec3.ZERO).position
					if (near.distanceTo(mouth) >= space.mouth) {
						warmRound(throat, into, wait = false)
						continue
					}
					val n = space.around(into)
					val turn = space.chart(n)
					val half = if (side == ThroatSpace.Side.A) PlayerOrientation.halfTurn(n) else Quaterniond()
					turn.mul(half)
					val moved = moveShip(record, ship, body, from, throat, p, into.add(PlayerOrientation.turn(turn, p.subtract(eyes))), turn, half, v) ?: continue
					stepped[moved.uniqueId] = place(moved)
					inside += moved.uniqueId
				}
			}
		}
		stepped.keys.retainAll(inside)
	}

	private fun place(ship: ServerSubLevel): Vec3 = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }

	/** How far off a mouth's sphere (blocks, past three of its radii) a ship's looked at. */
	private const val WARM_SHIP = 200.0

	/**
	 * [ship] (its middle [p], going [v]) whole from [from] into [to] at [at], turned [turn], all aboard with it as they were: in
	 * its seats still (Seated), and on it or adrift in it where they were in it, turned as it is ([own]: a player's own frame).
	 */
	private fun moveShip(record: Record, ship: ServerSubLevel, body: RigidBodyHandle, from: ServerLevel, to: ServerLevel, p: Vec3, at: Vec3,
			turn: Quaterniond, own: Quaterniond, v: Vec3): ServerSubLevel? {
		val aboard = aboard(from, ship, p)
		warmRound(to, at)
		// (Where the ship's move puts them, and where they go from there.)
		settle(to, aboard.flatMap { listOf(at.add(it.rel), at.add(PlayerOrientation.turn(turn, it.rel))) } + at)
		val velocity = PlayerOrientation.turn(turn, v)
		val spin = body.getAngularVelocity(Vector3d()).also { turn.transform(it) }
		val moved = Seated.move(ship, from, to, at, turn, IPSableBridge.Velocity(Vector3d(velocity.x, velocity.y, velocity.z), spin))?.sub()
		if (moved == null) {
			CreateAstronautics.LOGGER.warn("Wormhole {}: ship {} couldn't be moved from {}", record.wormhole, ship.uniqueId, from.dimension().location())
			return null
		}
		for (each in aboard) {
			// (What stands on it has come with it; what's only adrift in it hasn't.)
			val entity = to.getEntity(each.id) ?: from.getEntity(each.id) ?: continue
			if (entity is ServerPlayer) PlayerOrientation.turn(entity, own, to.dimension())
			each.put(entity, to, at, turn)
		}
		CreateAstronautics.LOGGER.info("Wormhole {}: ship {} from {} into {} at {}, {} on it", record.wormhole, ship.uniqueId, from.dimension().location(), to.dimension().location(), at, aboard.size)
		return moved
	}

	/** A thing on a ship or adrift in it, not in a seat: its middle from the ship's ([rel]), its motion and look. */
	private class Aboard(val id: UUID, val rel: Vec3, val half: Double, val moving: Vec3, val look: Vec3) {
		/** [entity] (it, there now) where it was on its ship, that at [at] in [level] now, turned [turn]. */
		fun put(entity: Entity, level: ServerLevel, at: Vec3, turn: Quaterniond) {
			send(entity, level, at.add(PlayerOrientation.turn(turn, rel)), half, PlayerOrientation.turn(turn, moving), PlayerOrientation.turn(turn, look))
		}
	}

	private fun aboard(level: ServerLevel, ship: ServerSubLevel, p: Vec3): List<Aboard> = LocalFrames.loose(level).filter { shipOf(it) === ship }.map {
		val half = it.bbHeight / 2.0
		Aboard(it.uuid, it.position().add(0.0, half, 0.0).subtract(p), half, it.deltaMovement, it.lookAngle)
	}

	/**
	 * [ship]'s last step in a throat, taken round the throat itself as a player's is (PlayerOrientation.ownStep): its part across
	 * along a great circle over r(l), the ship and its motion carried round with it, and put where that lies on the slab
	 * (over a fold, across it), with whoever's on it that its own moves don't carry.
	 */
	private fun goRound(level: ServerLevel, space: ThroatSpace, ship: ServerSubLevel, body: RigidBodyHandle) {
		val p = place(ship)
		val last = stepped.getOrPut(ship.uniqueId) { p }
		val across = Vec3(p.x - last.x, 0.0, p.z - last.z)
		if (across.length() < 1e-4) return
		val n = space.around(last)
		val back = space.chart(n).conjugate()
		val step = PlayerOrientation.turn(back, across)
		val axis = n.cross(step)
		val size = axis.length()
		if (size < 1e-12) return
		val by = Quaterniond().fromAxisAngleRad(axis.x / size, axis.y / size, axis.z / size, step.length() / space.radiusAt(p))
		val next = PlayerOrientation.turn(by, n).let { it.scale(1.0 / it.length()) }
		val turn = space.chart(next).mul(by).mul(back).normalize()
		val lies = space.placeOf(next)
		val to = Vec3(lies.x, p.y, lies.z)
		if (!PlayerOrientation.isFinite(turn) || !to.x.isFinite() || !to.z.isFinite()) return
		val folded = to.distanceTo(p) > 3.0 * across.length() + 0.5
		// (A player on it's carried by its own client as the ship's seen to move there, but over a fold.)
		val carried = aboard(level, ship, p).mapNotNull { each -> level.getEntity(each.id)?.let { each to it } }
			.filter { (_, entity) -> folded || entity !is ServerPlayer || Sable.HELPER.getTrackingSubLevel(entity) == null }
		val velocity = body.getLinearVelocity(Vector3d())
		val spin = body.getAngularVelocity(Vector3d())
		val pipeline = (SubLevelContainer.getContainer(level) as ServerSubLevelContainer).physicsSystem().pipeline
		pipeline.teleport(ship, Vector3d(to.x, to.y, to.z), Quaterniond(turn).mul(ship.logicalPose().orientation()).normalize())
		ship.updateLastPose()
		body.addLinearAndAngularVelocity(turn.transform(Vector3d(velocity)).sub(velocity), turn.transform(Vector3d(spin)).sub(spin))
		for ((each, entity) in carried) each.put(entity, level, to, turn)
		// (Where what's aboard goes next, ready for it: gone into a chunk that isn't, it'd stay there.)
		val ahead = PlayerOrientation.turn(turn, Vec3(velocity.x, velocity.y, velocity.z)).scale(2.0 / 20.0)
		if (carried.isNotEmpty()) settle(level, carried.flatMap { (each, _) -> to.add(PlayerOrientation.turn(turn, each.rel)).let { listOf(it, it.add(ahead)) } })
		stepped[ship.uniqueId] = to
	}

	/** How far ahead (blocks) of a mouth or a plane the chunks a thing will go into are loaded. */
	private const val WARM = 48.0

	/** How long (ticks) a chunk [warm] loaded stays so once nothing's asked for it. */
	private const val WARM_TICKS = 100L

	/** The chunks [warm] forced, each till when (its level's game time). */
	private val warmed = HashMap<Pair<ResourceKey<Level>, Long>, Long>()

	/**
	 * Keeps [at]'s chunk in [level] loaded a while ([WARM_TICKS] past the last ask), entities and all, so what arrives
	 * there arrives in a loaded chunk. Forced (a region ticket loads the chunk, but not its entities, in time), through the
	 * chunk cache's own ticket, never kept in the world's forced chunks; and, if [wait], waited for (loaded, or generated
	 * if it's new, on the server's thread). Not waited for, it's loaded off the server's thread: a planet's crossings
	 * warm far, new places ahead (waiting on each, each tick, froze the server), and wait only as a thing arrives.
	 */
	fun warm(level: ServerLevel, at: Vec3, wait: Boolean = true) {
		val chunk = ChunkPos(BlockPos.containing(at))
		val key = level.dimension() to chunk.toLong()
		if (warmed.put(key, level.gameTime + WARM_TICKS) == null) level.chunkSource.updateChunkForced(chunk, true)
		if (wait) level.getChunk(chunk.x, chunk.z)
	}

	/** [warm], and the chunks round it: for a ship, what's aboard or adrift in it being in those (one not yet loaded would hold it there while the ship went on). */
	fun warmRound(level: ServerLevel, at: Vec3, wait: Boolean = true) {
		for (x in -1..1) for (z in -1..1) warm(level, at.add(16.0 * x, 0.0, 16.0 * z), wait)
	}

	/** How long at most (ns) [settle] waits. */
	private const val SETTLE = 2_000_000_000L

	/**
	 * Waits till what's put at [places] in [level] moves there: a chunk just loaded holds its things, not even found by
	 * their ids, till those round it are too. At once if they're loaded already, as they are if it was warmed well ahead.
	 */
	fun settle(level: ServerLevel, places: Collection<Vec3>) {
		val chunks = places.map { BlockPos.containing(it) }.distinctBy { ChunkPos(it) }.filterNot(level::isPositionEntityTicking)
		if (chunks.isEmpty()) return
		for (at in chunks) warm(level, Vec3.atCenterOf(at))
		val until = System.nanoTime() + SETTLE
		while (!chunks.all(level::isPositionEntityTicking) && System.nanoTime() < until) if (!level.chunkSource.pollTask()) LockSupport.parkNanos(100_000L)
	}

	/** Lets go of the chunks [warm] forced that nothing's asked for lately. */
	private fun cool(server: MinecraftServer) {
		val now = warmed.entries.filter { (key, until) -> (server.getLevel(key.first)?.gameTime ?: Long.MAX_VALUE) > until }
		for ((key, _) in now) {
			warmed.remove(key)
			val chunk = ChunkPos(key.second)
			server.getLevel(key.first)?.chunkSource?.updateChunkForced(chunk, false)
		}
	}

	/** Where on the path [from] → [to] comes nearest [point]. */
	fun closest(from: Vec3, to: Vec3, point: Vec3): Vec3 {
		val seg = to.subtract(from)
		val len2 = seg.lengthSqr()
		val t = if (len2 > 0.0) (point.subtract(from).dot(seg) / len2).coerceIn(0.0, 1.0) else 1.0
		return from.add(seg.scale(t))
	}

	/**
	 * [entity] (its centre [halfHeight] above its feet) to [centre] in [level], moving at [velocity], looking along
	 * [facing]; it, or what it's become there (a thing not a player is remade in another level). Its chunk there is
	 * kept loaded a while (and was, ahead of it, as it neared: [warm]). (Also SurfaceCrossing's.)
	 */
	fun send(entity: Entity, level: ServerLevel, centre: Vec3, halfHeight: Double, velocity: Vec3, facing: Vec3): Entity {
		val feet = centre.subtract(0.0, halfHeight, 0.0)
		warm(level, feet)
		val yaw = toDegrees(atan2(-facing.x, facing.z)).toFloat()
		val pitch = toDegrees(-asin(facing.normalize().y.coerceIn(-1.0, 1.0))).toFloat()
		// (A player keeps its look and its motion, along its own axes: its frame's been turned instead,
		// PlayerOrientation. Moved by as much as it goes, so its client keeps its motion.)
		if (entity is ServerPlayer) {
			if (entity.level() === level) entity.teleportTo(level, feet.x - entity.x, feet.y - entity.y, feet.z - entity.z,
				RelativeMovement.ALL, 0f, 0f)
			else PortalAPI.teleportEntity(entity, level, feet)
			return entity
		}
		val moved = if (entity.level() === level) {
			entity.teleportTo(level, feet.x, feet.y, feet.z, emptySet(), yaw, pitch)
			entity
		} else PortalAPI.teleportEntity(entity, level, feet)
		moved.yRot = yaw
		moved.xRot = pitch
		moved.setYHeadRot(yaw)
		moved.deltaMovement = velocity
		moved.hurtMarked = true
		// (No interpolation across the gap: it came out there, it didn't travel between.)
		moved.xo = feet.x
		moved.yo = feet.y
		moved.zo = feet.z
		return moved
	}

	/** The throats, for the clients (all of each: its shape for its own player's motion, its mouths for the view in it). */
	@Serializable
	data class Records(val throats: List<ByteArray>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			received = throats.map { Record.load(NbtIo.read(DataInputStream(ByteArrayInputStream(it)))) }.associateBy { it.key }
			receivedSpaces = received.mapValues { it.value.space() }
		}
	}

	private fun shapes(server: MinecraftServer) = Records(data(server).records.values.map { record ->
		ByteArrayOutputStream().also { NbtIo.write(record.save(), DataOutputStream(it)) }.toByteArray()
	})

	/** On the client: the throat [level] is, if it's one, as last told. */
	@JvmStatic
	fun record(level: Level): Record? = received[level.dimension()]

	/**
	 * The chunk loaders each player has of ours (Immersive Portals': what it loads it sends that player, other levels
	 * too), so a wormhole's crossing is seamless both ways: where a thing comes out is already there ([watch]).
	 */
	private val watching = WeakHashMap<ServerPlayer, Set<ChunkLoader>>()

	/** How near a mouth's sphere (blocks) a player has its throat loaded. */
	private const val NEAR = 48.0

	/**
	 * Each tick, each player's loaders as they should be now: near a mouth (within [NEAR] of its sphere), its throat
	 * (the whole slab: it's small, 2√π R across); in a throat, what's round both its mouths (as far round as the
	 * server's view distance: what's seen from in it, LensCaptures, ends where they do). Those no longer wanted go.
	 */
	private fun watch(server: MinecraftServer) {
		val records = data(server).records.values
		for (player in server.playerList.players) {
			val here = player.level().dimension()
			val wanted = HashSet<ChunkLoader>()
			// (By a natural wormhole, its mouth's seen from all over its frame; in its throat, what's round both ends.)
			LocalFrames.frame(server, here)?.let { frame ->
				if (frame.mouth != null || frame.passage != null) wanted += ChunkLoader(here, 0, 0, 1)
				// (The End's, if it's one's end, is where that is there: below.)
				frame.passage?.let { for (view in listOf(it.viewA, it.viewB)) if (view != Level.END) wanted += ChunkLoader(view, 0, 0, 1) }
			}
			// (The tear's other end, in the End: seen there from the main island, and what's round it from by the one here.)
			NaturalWormholes.endSeen(server, player)?.let { (at, radius) ->
				wanted += ChunkLoader(Level.END, SectionPos.blockToSectionCoord(at.x), SectionPos.blockToSectionCoord(at.z), radius)
			}
			for (record in records) {
				if (record.key == here) {
					for ((level, at) in listOf(record.levelA to record.a, record.levelB to record.b))
						wanted += ChunkLoader(level, SectionPos.blockToSectionCoord(at.x), SectionPos.blockToSectionCoord(at.z), server.playerList.viewDistance)
					continue
				}
				val reach = WormholePortal.MOUTH * record.radius + NEAR
				val near = (record.levelA == here && player.position().distanceTo(record.a) < reach) ||
					(record.levelB == here && player.position().distanceTo(record.b) < reach)
				if (near) wanted += ChunkLoader(record.key, 0, 0, Mth.ceil(record.space().side / 32.0) + 1)
			}
			val had = watching[player].orEmpty()
			if (had == wanted) continue
			for (loader in had - wanted) PortalAPI.removeChunkLoaderForPlayer(player, loader)
			for (loader in wanted - had) PortalAPI.addChunkLoaderForPlayer(player, loader)
			if (wanted.isEmpty()) watching.remove(player) else watching[player] = wanted
		}
	}

	/** Lets go of every player's loaders in [key] (a throat about to be removed: Immersive Portals mustn't look it up again). */
	private fun unwatch(server: MinecraftServer, key: ResourceKey<Level>) {
		for (player in server.playerList.players) {
			val had = watching[player] ?: continue
			val gone = had.filter { it.center.dimension == key }
			if (gone.isEmpty()) continue
			gone.forEach { PortalAPI.removeChunkLoaderForPlayer(player, it) }
			watching[player] = had - gone.toSet()
		}
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener(::cross)
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { crossShips(it.server); cool(it.server); watch(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { warmed.clear(); stepped.clear() }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			val server = event.entity.server ?: return@addListener
			(event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, shapes(server)) }
		}
	}

}
