package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.WormholeLink
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import org.joml.Vector3d
import qouteall.imm_ptl.core.api.PortalAPI
import java.lang.Long.toHexString
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.sqrt

/**
 * The galaxy's natural wormholes (physics-core galaxy.Wormholes: which stars are joined) as things to fly to and through
 * (docs/space.md: wormholes). Out in space only frames are real, and where one is is only which map it falls through; so
 * a wormhole's a join in the maps, no level of its own: a frame gone into a mouth falls through the throat's map
 * ([Passage]), then the other star's system's. Ship and crew stay in their frame all the way.
 *
 * Each end goes round its star on an orbit of its own ([WormholeLink.orbit]). A frame come within [JOIN] of one stays by it,
 * the mouth at its origin (LocalFrames.Frame.mouth: its orbit the frame's), drawn and felt there by a portal of the
 * frame's own; past [LEAVE] it falls on its own again. What reaches the mouth's sphere takes the frame in with it
 * ([enter]), whatever's not by it left in another; once through ([through]), the frame's by the other mouth ([leave]). What's seen through one is what's round
 * two frames with nothing in them, one by each mouth, there while something's near either ([Made]).
 *
 * The home system's own (galaxy.Wormholes.toTheEnd) is a tear, its throat jagged ([Rifts], [RiftPassage]), and its other end's in the
 * End, a level like any other: seen from there as it is ([middle]: where it is in it), with no frame by it. What goes in
 * there's put in a frame in the throat; what comes out there's put in the End, and its frame's gone.
 */
object NaturalWormholes {
	/** How near a mouth (true blocks) something is for its views to be made; twice that from both, they're let go. */
	const val MAKE = 2.0e6

	/** How near a mouth a frame's origin comes to stay by it, and how far off all that's in it is when it goes its own way (true blocks). */
	const val JOIN = 16384.0
	const val LEAVE = 24576.0

	/** How often who's near is looked at (ticks), and how often a way through's begun afresh from where it is. */
	private const val EVERY = 10
	private const val AFRESH = 200

	/** How far from its frame's origin (blocks) what's in a throat gets before that's moved to it. */
	private const val RECENTRE = 32.0

	/** How long ahead (seconds) of what's gone into a tear where it'll come out is looked for. */
	private const val AHEAD = 20.0

	/** How far off the mouth in the End's seen (blocks). */
	const val END_SEEN = 1500.0

	/** A wormhole there's something near: its link, the frames its ends are seen from (by its star a, then b; the End's none, 0). */
	class Made(val link: Long, val frameA: Long, val frameB: Long, val a: Long, val b: Long) {
		/** Its portals' wormhole's id. */
		val id: UUID get() = idOf(link)

		fun view(star: Long): ResourceKey<Level> = if (star == StarId.END) Level.END else LocalFrames.key(if (star == a) frameA else frameB)
	}

	/** Where in [level] the mouth it's by, or that's seen from it, is: a frame's at its origin, the End's at its place there. */
	fun middle(galaxy: Galaxy, level: ResourceKey<Level>): Vec3 =
		if (level == Level.END) galaxy.wormholes.endPlace.let { Vec3(it[0], it[1], it[2]) } else Vec3.ZERO

	/** Natural wormhole [link]'s portals' wormhole's id. */
	fun idOf(link: Long): UUID = UUID(ID, link)

	private const val ID = 0x6E61747572616CL

	/** The map of natural wormhole [link]'s throat (a key, no level). */
	fun mapKey(link: Long): ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("wormhole/${toHexString(link)}"))

	class Data : SavedData() {
		val made = LinkedHashMap<Long, Made>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Made", ListTag().apply {
				for (each in made.values) add(CompoundTag().apply {
					putLong("Link", each.link)
					putLong("FrameA", each.frameA)
					putLong("FrameB", each.frameB)
					putLong("A", each.a)
					putLong("B", each.b)
				})
			})
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider): Data = Data().apply {
				for (entry in tag.getList("Made", Tag.TAG_COMPOUND.toInt())) (entry as CompoundTag).let {
					made[it.getLong("Link")] = Made(it.getLong("Link"), it.getLong("FrameA"), it.getLong("FrameB"), it.getLong("A"), it.getLong("B"))
				}
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_natural_wormholes")

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { near.clear(); paces.clear(); Rifts.clear() }
	}

	/** Those there's something near. */
	fun made(server: MinecraftServer): Collection<Made> = data(server).made.values

	/** Whether frame [id]'s one a mouth's seen from: nothing's ever in it. */
	fun isView(server: MinecraftServer, id: Long): Boolean = data(server).made.values.any { it.frameA == id || it.frameB == id }

	/** Whether [level]'s a frame in a throat, on either side. */
	fun inThroat(level: Level): Boolean =
		(if (level is ServerLevel) LocalFrames.frame(level.server, level.dimension()) else LocalFrames.clientFrame(level.dimension()))?.passage != null

	private fun orbit(galaxy: Galaxy, link: WormholeLink, star: Long): Conic? =
		link.orbit(SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null)), star)

	/** The wormhole [id], one end by [star]. */
	private fun link(galaxy: Galaxy, id: Long, star: Long): WormholeLink? =
		if (star == StarId.END) galaxy.wormholes.toTheEnd.takeIf { it.id == id } else galaxy.star(star)?.let { galaxy.system(it) }?.wormholes?.firstOrNull { it.id == id }

	/** Where [link]'s mouth by [star] is and how it moves at [t], in the star's system's blocks. */
	fun at(galaxy: Galaxy, link: WormholeLink, star: Long, t: Double, r: DoubleArray, v: DoubleArray?): Boolean {
		(orbit(galaxy, link, star) ?: return false).at(t, r, v)
		return true
	}

	/** [link]'s views, made if they aren't there yet; null if either star's gone. */
	fun make(server: MinecraftServer, link: WormholeLink): Made? {
		data(server).made[link.id]?.let { return it }
		val galaxy = GalaxyWorld.of(server)
		if (listOf(link.a, link.b).any { if (it == StarId.END) server.getLevel(Level.END) == null else galaxy.star(it) == null }) return null
		fun end(star: Long): Long {
			if (star == StarId.END) return 0L
			val (frame, level) = frameBy(server, galaxy, link, star)
			level.setChunkForced(0, 0, true)
			return frame.id
		}
		val made = Made(link.id, end(link.a), end(link.b), link.a, link.b)
		data(server).apply { this.made[link.id] = made; setDirty() }
		CreateAstronautics.LOGGER.info("Natural wormhole {}: {} to {}, seen from frames {} and {}, throat {}", link.id, StarId.format(link.a), StarId.format(link.b), made.frameA, made.frameB, link.throat)
		return made
	}

	/** A new frame falling as [link]'s mouth by [star] does, the mouth at its origin. */
	private fun frameBy(server: MinecraftServer, galaxy: Galaxy, link: WormholeLink, star: Long): Pair<LocalFrames.Frame, ServerLevel> {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val orbit = orbit(galaxy, link, star)!!
		orbit.at(LocalFrames.now(server), r, v)
		val made = LocalFrames.make(server, SystemDimensions.key(star), r, v)
		made.first.fall = orbit
		return made
	}

	/** A frame by [link]'s mouth by [star], for something to be put in: one there with something in it, or a new one. */
	fun by(server: MinecraftServer, link: WormholeLink, star: Long): ServerLevel? {
		make(server, link) ?: return null
		val mouth = LocalFrames.Mouth(link.id, star)
		LocalFrames.frames(server).firstOrNull { it.mouth == mouth && server.getLevel(it.key)?.let(::held) == true }?.let { return server.getLevel(it.key) }
		val (frame, level) = frameBy(server, GalaxyWorld.of(server), link, star)
		frame.mouth = mouth
		LocalFrames.changed(server)
		portal(server, frame, level)
		return level
	}

	/** Each frame near enough a mouth to come up to it soon, and that mouth ([look]). */
	private val near = HashMap<Long, LocalFrames.Mouth>()

	/** Where each player by a mouth or in a throat was these last ticks ([PACED] at most), for how they move (their clients move them). */
	private class Pace(val level: ResourceKey<Level>) { val places = ArrayDeque<Vec3>() }

	private val paces = WeakHashMap<ServerPlayer, Pace>()

	/** (Several: a client that's held up says nothing a while, then where it's got to since, all in a tick.) */
	private const val PACED = 10

	/** Another tick of [player]. */
	private fun pace(player: ServerPlayer) {
		val pace = paces[player]?.takeIf { it.level == player.level().dimension() } ?: Pace(player.level().dimension()).also { paces[player] = it }
		pace.places += player.position()
		if (pace.places.size > PACED) pace.places.removeFirst()
	}

	/** How [entity] moves (blocks a second). */
	fun velocity(entity: Entity): Vec3 {
		if (entity !is ServerPlayer) return PlayerOrientation.velocity(entity).scale(20.0)
		val pace = paces[entity]?.takeIf { it.level == entity.level().dimension() } ?: return Vec3.ZERO
		// (Where it is now's the last of them, or this tick's still to be put with them.)
		val ticks = pace.places.size - if (pace.places.last() == entity.position()) 1 else 0
		return if (ticks == 0) Vec3.ZERO else entity.position().subtract(pace.places.first()).scale(20.0 / ticks)
	}

	/** [LocalFrames.shift], its players' paces begun again. */
	private fun shift(level: ServerLevel, about: Vector3d, to: Vector3d, turn: Quaterniond, boost: Vector3d) {
		LocalFrames.shift(level, about, to, turn, boost)
		for (player in level.players()) paces -= player
	}

	private fun tick(server: MinecraftServer) {
		if (server.tickCount % EVERY == 0) look(server)
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		for (frame in LocalFrames.frames(server).toList()) {
			val level = server.getLevel(frame.key) ?: continue
			if (frame.passage != null) through(server, galaxy, frame, level, t)
			else if (frame.mouth != null) beside(server, galaxy, frame, level, t)
			else near[frame.id]?.let { come(server, galaxy, frame, level, it, t) }
			if (frame.mouth != null || frame.passage != null) for (player in level.players()) pace(player)
		}
		fromTheEnd(server, galaxy)
	}

	/** Finds who's near which mouths, makes the views of those, and lets go of those nothing's near. */
	private fun look(server: MinecraftServer) {
		near.clear()
		val made = data(server).made
		val views = made.values.flatMap { listOf(it.frameA, it.frameB) }.toSet()
		val frames = LocalFrames.frames(server).filter { it.id !in views }
		val end = server.getLevel(Level.END)?.takeIf { it.players().isNotEmpty() || LocalFrames.ships(it).isNotEmpty() }
		if (frames.isEmpty() && made.isEmpty() && end == null) return
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		val r = DoubleArray(3)
		val m = DoubleArray(3)
		val wanted = HashSet<Long>()
		if (end != null) make(server, galaxy.wormholes.toTheEnd)?.let { wanted += it.link }
		for (frame in frames) {
			frame.passage?.let { wanted += it.link }
			val star = SystemDimensions.starOf(frame.parent) ?: continue
			val links = galaxy.system(galaxy.star(star) ?: continue).wormholes
			if (links.isEmpty()) continue
			val level = server.getLevel(frame.key) ?: continue
			if (!held(level)) continue
			frame.at(t, r, null)
			for (link in links) {
				if (!at(galaxy, link, star, t, m, null)) continue
				val distance = sqrt((0..2).sumOf { (r[it] - m[it]) * (r[it] - m[it]) }) * SphereFrames.SYSTEM_GRID
				if (distance < 2.0 * MAKE) wanted += link.id
				if (distance < MAKE && make(server, link) != null) near[frame.id] = LocalFrames.Mouth(link.id, star)
			}
		}
		for (each in made.values.toList()) {
			if (each.link in wanted) continue
			made.remove(each.link)
			data(server).setDirty()
			LocalFrames.remove(server, each.frameA)
			LocalFrames.remove(server, each.frameB)
			if (each.b == StarId.END) server.getLevel(Level.END)?.let { level ->
				for (portal in Wormholes.there(level)) if (portal.wormhole == each.id) portal.discard()
				ChunkPos(BlockPos.containing(middle(galaxy, Level.END))).let { level.setChunkForced(it.x, it.z, false) }
			}
			CreateAstronautics.LOGGER.info("Natural wormhole {}: nothing by it, let go", each.link)
		}
	}

	/** [frame], if it's come within [JOIN] of [mouth]: by it from now on, all that's in it where it was. */
	private fun come(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, level: ServerLevel, mouth: LocalFrames.Mouth, t: Double) {
		if (frame.parent != SystemDimensions.key(mouth.star)) return
		val orbit = orbit(galaxy, link(galaxy, mouth.link, mouth.star) ?: return, mouth.star) ?: return
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val m = DoubleArray(3)
		val u = DoubleArray(3)
		frame.at(t, r, v)
		orbit.at(t, m, u)
		fun apart(a: DoubleArray, b: DoubleArray) = Vector3d(a[0] - b[0], a[1] - b[1], a[2] - b[2]).mul(SphereFrames.SYSTEM_GRID)
		val from = apart(m, r)
		if (from.length() >= JOIN) return
		shift(level, from, Vector3d(), Quaterniond(), apart(v, u))
		frame.fall = orbit
		frame.mouth = mouth
		portal(server, frame, level)
		LocalFrames.changed(server)
		CreateAstronautics.LOGGER.info("Frames: {} by natural wormhole {}'s mouth, {} from it", frame.id, mouth.link, from)
	}

	/** [frame], by a mouth: whatever's reached it taken in, and once all in it's gone from there, falling on its own again. */
	private fun beside(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, level: ServerLevel, t: Double) {
		val mouth = frame.mouth!!
		val loose = LocalFrames.loose(level)
		val ships = LocalFrames.ships(level)
		if (server.tickCount % EVERY == 0 && loose.none { it.position().length() < LEAVE } && ships.none { Passage.of(place(it)).length() < LEAVE }) {
			frame.mouth = null
			// (Its orbit as saved from here on: the same.)
			for (each in Wormholes.there(level)) each.discard()
			LocalFrames.changed(server)
			return
		}
		val link = link(galaxy, mouth.link, mouth.star) ?: return
		portal(server, frame, level)
		if (link.torn) {
			val into = Rifts.entered(level, Vec3.ZERO, galaxy.wormholes.endRift) ?: return
			val made = make(server, link) ?: return
			start(server, apart(server, galaxy, frame, level, link, mouth, into.ships, into.loose, into.at, into.v), link,
				RiftPassage.into(link.id, galaxy.wormholes.endThroat, into.hit, false, into.v, made.view(link.a), made.view(link.b), t), into.v, mouth.star)
			return
		}
		val radius = WormholePortal.MOUTH * link.throat
		for (ship in ships) {
			val v = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d())?.let { Vec3(it.x, it.y, it.z) } ?: continue
			val at = Throats.eyes(level, ship, place(ship))
			if (!Throats.fits(ship, radius)) continue
			return enter(server, galaxy, frame, level, link, mouth, at, reached(at, v, radius) ?: continue, v, t)
		}
		for (entity in loose) {
			val v = velocity(entity)
			val at = if (entity is ServerPlayer) entity.eyePosition else entity.position().add(0.0, entity.bbHeight / 2.0, 0.0)
			val near = reached(at, v, radius) ?: continue
			// (Aboard a ship: with it.)
			if (Throats.shipOf(entity)?.let { Throats.fits(it, radius) } == true) continue
			return enter(server, galaxy, frame, level, link, mouth, at, near, v, t)
		}
	}

	private fun place(ship: ServerSubLevel): Vec3 = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }

	/** Where something at [at] going [v] (a second) has come within [radius] of a frame's origin in the tick past, heading in; null if it hasn't. */
	private fun reached(at: Vec3, v: Vec3, radius: Double): Vec3? {
		if (at.dot(v) >= 0.0 && at.subtract(v.scale(1.0 / 20.0)).dot(v) >= 0.0) return null
		if (at.length() < radius) return at.takeIf { it.dot(v) < 0.0 }
		return Throats.closest(at.subtract(v.scale(1.0 / 20.0)), at, Vec3.ZERO).takeIf { it.length() < radius }
	}

	/**
	 * What's at [at] going [v] in [frame] has reached the mouth at its origin, at [near]: the frame, with it at its origin and at
	 * rest, goes on into the throat ([Passage]), with what's within the mouth's radius of it; the rest stays, in another frame by the
	 * mouth (whichever of the two's lighter is the one carried to a new one).
	 */
	private fun enter(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, level: ServerLevel, link: WormholeLink, mouth: LocalFrames.Mouth,
			at: Vec3, near: Vec3, v: Vec3, t: Double) {
		val made = make(server, link) ?: return
		val throat = RoundPassage.throat(link.throat, link.tunnel)
		val ships = LocalFrames.ships(level).filter { place(it).distanceTo(at) < throat.mouth || at.distanceTo(Throats.eyes(level, it, place(it))) < 1e-6 }
		val loose = LocalFrames.loose(level).filter { it.position().distanceTo(at) < throat.mouth || Throats.shipOf(it)?.let { ship -> ship in ships } == true }
		val going = apart(server, galaxy, frame, level, link, mouth, ships, loose, at, v)
		start(server, going, link, RoundPassage.into(link.id, throat, near, v, mouth.star == link.a, made.view(link.a), made.view(link.b), t), v, mouth.star)
	}

	/** [ships] and [loose] of [frame], by [link]'s [mouth], in a frame of their own (it, or another), what was at [at] going [v] in it at its origin and at rest; the rest in another by the mouth. */
	private fun apart(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, level: ServerLevel, link: WormholeLink, mouth: LocalFrames.Mouth,
			ships: List<ServerSubLevel>, loose: List<Entity>, at: Vec3, v: Vec3): LocalFrames.Frame {
		val otherShips = LocalFrames.ships(level) - ships.toSet()
		val otherLoose = LocalFrames.loose(level) - loose.toSet()
		var going = frame
		var inside = level
		if (otherShips.isNotEmpty() || otherLoose.isNotEmpty()) {
			fun weight(ships: List<ServerSubLevel>, loose: List<Entity>) =
				ships.sumOf { it.massTracker.takeUnless { m -> m.isInvalid }?.mass ?: 0.0 } + loose.count { it is ServerPlayer }
			val (other, there) = frameBy(server, galaxy, link, mouth.star)
			other.mouth = mouth
			if (weight(ships, loose) >= weight(otherShips, otherLoose)) LocalFrames.carry(level, there, otherShips, otherLoose, Vec3.ZERO, Vec3.ZERO)
			else {
				LocalFrames.carry(level, there, ships, loose, Vec3.ZERO, Vec3.ZERO)
				going = other
				inside = there
			}
			portal(server, other, there)
		}
		shift(inside, Passage.of(at), Vector3d(), Quaterniond(), Passage.of(v).negate())
		return going
	}

	/** [frame], what's gone into [link]'s mouth by [star] at [v] at rest at its origin, on its way through by [passage]. */
	private fun start(server: MinecraftServer, frame: LocalFrames.Frame, link: WormholeLink, passage: Passage, v: Vec3, star: Long) {
		frame.parent = mapKey(link.id)
		frame.fall = Conic(DoubleArray(3), DoubleArray(3), 0.0, passage.epoch)
		frame.mouth = null
		frame.passage = passage
		LocalFrames.changed(server)
		CreateAstronautics.LOGGER.info("Natural wormhole {}: frame {} in by {}, going {}", link.id, frame.id, StarId.format(star), v)
		// (Where it'll be out in the End, if it's left to fall, loaded before it's there.)
		(passage as? RiftPassage)?.ahead(AHEAD)?.takeIf { it.atB }?.let {
			val end = server.getLevel(Level.END) ?: return
			Throats.warmRound(end, middle(GalaxyWorld.of(server), Level.END).add(it.rel.x, it.rel.y, it.rel.z), wait = false)
		}
	}

	/** The tear's end in the End, while there's something near either: what goes into it there, into a frame in its throat. */
	private fun fromTheEnd(server: MinecraftServer, galaxy: Galaxy) {
		val link = galaxy.wormholes.toTheEnd
		if (data(server).made[link.id] == null) return
		val level = server.getLevel(Level.END) ?: return
		val centre = middle(galaxy, Level.END)
		portal(server, LocalFrames.Mouth(link.id, StarId.END), level, centre)
		for (player in level.players()) pace(player)
		val into = Rifts.entered(level, centre, galaxy.wormholes.endRift) ?: return
		val made = make(server, link) ?: return
		val t = LocalFrames.now(server)
		val (frame, there) = LocalFrames.make(server, mapKey(link.id), DoubleArray(3), DoubleArray(3))
		// (On its way before it's in it: what sees it there first is to know where it is.)
		start(server, frame, link, RiftPassage.into(link.id, galaxy.wormholes.endThroat, into.hit, true, into.v, made.view(link.a), made.view(link.b), t), into.v, link.b)
		LocalFrames.carry(level, there, into.ships, into.loose, into.at.scale(-1.0), into.v.scale(-1.0))
	}

	/** [frame], in a throat: out of it once what's in it is past either end; kept round what's in it; what's gone far apart in it, apart. */
	private fun through(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, level: ServerLevel, t: Double) {
		val passage = frame.passage!!
		// (Kept loaded, nobody aboard or not: a ship across a chunk that isn't is put away, and wouldn't be there to come out.)
		Throats.warmRound(level, Vec3.ZERO, wait = false)
		for (ship in LocalFrames.ships(level)) Throats.warmRound(level, place(ship), wait = false)
		val loose = LocalFrames.loose(level)
		val members = LocalFrames.members(level, loose)
		if (server.tickCount % EVERY == 0) {
			val groups = LocalFrames.groups(members, passage.wide)
			if (groups.size > 1) {
				part(server, frame, level, groups.sortedByDescending { g -> g.sumOf { it.mass } }.drop(1), t)
				return
			}
		}
		// (Where who's in it sees from, so that they're out as they see it; else what's heaviest in it.)
		val players = level.players()
		val lead = members.maxByOrNull { it.mass }
		val at = if (players.isNotEmpty()) players.map(::eye).reduce(Vec3::add).scale(1.0 / players.size).let(Passage::of)
			else lead?.let { Vector3d(it.at) } ?: loose.firstOrNull()?.position()?.let(Passage::of) ?: Vector3d()
		val by = players.firstOrNull()?.let { Throats.shipOf(it) as? ServerSubLevel } ?: lead?.ship
		val moving = by?.let { RigidBodyHandle.of(it)?.getLinearVelocity(Vector3d()) }
			?: (players.firstOrNull() ?: loose.firstOrNull())?.let { Passage.of(velocity(it)) } ?: Vector3d()
		val place = passage.at(t).moved(at).with(moving)
		place.out()?.let { return leave(server, galaxy, frame, level, it, at, moving) }
		if (at.length() > RECENTRE) {
			shift(level, at, Vector3d(), Quaterniond(), Vector3d(moving).negate())
			frame.passage = passage.from(place, t)
			LocalFrames.changed(server)
		} else if (t - passage.epoch > AFRESH / 20.0) {
			frame.passage = passage.from(passage.at(t), t)
			LocalFrames.changed(server)
		}
	}

	/** For [player]: the mouth in the End, and how many chunks round it they're to have; null if it's not to be seen from where they are. */
	fun endSeen(server: MinecraftServer, player: ServerPlayer): Pair<Vec3, Int>? {
		val link = GalaxyWorld.of(server).wormholes.toTheEnd
		if (data(server).made[link.id] == null) return null
		val at = middle(GalaxyWorld.of(server), Level.END)
		val here = player.level().dimension()
		if (here == Level.END) return (at to 1).takeIf { player.position().distanceTo(at) < END_SEEN }
		val frame = LocalFrames.frame(server, here) ?: return null
		return (at to server.playerList.viewDistance).takeIf { frame.mouth?.link == link.id || frame.passage?.link == link.id }
	}

	private fun eye(player: ServerPlayer): Vec3 {
		val ship = Sable.HELPER.getContaining(player.level(), player.x, player.z) ?: return player.eyePosition
		return ship.logicalPose().transformPosition(player.eyePosition)
	}

	/** [frame] out of its throat, [out], what of it is at [at] moving [moving]: by that end's mouth, turned to its system's axes; or in the End, and the frame gone. */
	private fun leave(server: MinecraftServer, galaxy: Galaxy, frame: LocalFrames.Frame, level: ServerLevel, out: Passage.Out, at: Vector3d, moving: Vector3d) {
		val made = data(server).made[frame.passage!!.link] ?: return
		val star = if (out.atB) made.b else made.a
		val link = link(galaxy, made.link, star) ?: return
		val boost = Vector3d(out.moving).sub(out.turn.transform(Vector3d(moving)))
		if (star == StarId.END) {
			val end = server.getLevel(Level.END) ?: return
			val ships = LocalFrames.ships(level)
			val to = middle(galaxy, Level.END).add(out.rel.x, out.rel.y, out.rel.z)
			val from = out.turn.transform(Vector3d(at))
			LocalFrames.carry(level, end, ships, LocalFrames.loose(level), to.subtract(from.x, from.y, from.z), Vec3(boost.x, boost.y, boost.z), out.turn)
			val ids = ships.map { it.uniqueId }.toSet()
			for (ship in LocalFrames.ships(end)) if (ship.uniqueId in ids) Rifts.left(end, ship)
			if (!held(level)) LocalFrames.remove(server, frame.id)
		} else {
			shift(level, at, out.rel, out.turn, boost)
			frame.parent = SystemDimensions.key(star)
			frame.fall = orbit(galaxy, link, star)!!
			frame.passage = null
			frame.mouth = LocalFrames.Mouth(link.id, star)
			portal(server, frame, level)
			LocalFrames.changed(server)
		}
		CreateAstronautics.LOGGER.info("Natural wormhole {}: frame {} out by {} at {}, going {}", link.id, frame.id, StarId.format(star), out.rel, out.moving)
	}

	/** [groups] of what's in [frame], in a throat, each into a frame of its own there, at rest in it. */
	private fun part(server: MinecraftServer, frame: LocalFrames.Frame, level: ServerLevel, groups: List<List<LocalFrames.Member>>, t: Double) {
		val passage = frame.passage!!
		for (group in groups) {
			val mass = group.sumOf { it.mass }
			val centre = Vector3d()
			val velocity = Vector3d()
			for (m in group) { centre.fma(m.mass / mass, m.at); velocity.fma(m.mass / mass, m.velocity) }
			val place = passage.at(t).moved(centre).with(velocity)
			val (made, there) = LocalFrames.make(server, frame.parent, DoubleArray(3), DoubleArray(3))
			made.passage = passage.from(place, t)
			LocalFrames.carry(level, there, group.mapNotNull { it.ship }, group.mapNotNull { it.entity }, Vec3(-centre.x, -centre.y, -centre.z), Vec3(-velocity.x, -velocity.y, -velocity.z))
		}
		LocalFrames.changed(server)
	}

	/**
	 * The portal at [frame]'s origin, the mouth it's by (spacetime.Wormholes: seen through, its field felt): made if there's
	 * none, set to that mouth if it was another's. One's kept through a throat, asleep (Wormholes.mouths), so it's there at once at the other end.
	 */
	private fun portal(server: MinecraftServer, frame: LocalFrames.Frame, level: ServerLevel) {
		portal(server, frame.mouth ?: return, level, Vec3.ZERO)
	}

	/** [portal], for [mouth] at [at] in [level]. */
	private fun portal(server: MinecraftServer, mouth: LocalFrames.Mouth, level: ServerLevel, at: Vec3) {
		val made = data(server).made[mouth.link] ?: return
		val side = if (mouth.star == made.a) 1 else 2
		val far = made.view(if (side == 1) made.b else made.a)
		// (The End may have ones placed in it too.)
		val portal = Wormholes.there(level).firstOrNull { level.dimension() != Level.END || it.wormhole == made.id }
		if (portal != null && portal.wormhole == made.id && portal.side == side && portal.dimensionTo == far) return
		if (portal == null) {
			val chunk = ChunkPos(BlockPos.containing(at))
			if (!level.getForcedChunks().contains(chunk.toLong())) level.setChunkForced(chunk.x, chunk.z, true)
			Throats.warm(level, at)
			// (Saved with its chunk: one that's still to load isn't made again.)
			if (!level.areEntitiesLoaded(chunk.toLong())) return
		}
		val galaxy = GalaxyWorld.of(server)
		val link = link(galaxy, mouth.link, mouth.star) ?: return
		val shown = portal ?: AstronauticsEntities.WORMHOLE_PORTAL.get().create(level) ?: return
		shown.wormhole = made.id
		shown.side = side
		shown.throat = link.throat
		shown.tunnel = link.tunnel
		shown.redshift = 0.0
		shown.originPos = at
		shown.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), 2.0 * link.throat, 2.0 * link.throat)
		shown.setDestinationDimension(far)
		shown.setDestination(middle(galaxy, far))
		if (portal == null) PortalAPI.spawnServerEntity(shown) else shown.reloadAndSyncToClient()
	}

	/** Whether there's anything in [level]. */
	private fun held(level: ServerLevel): Boolean = level.players().isNotEmpty() || LocalFrames.ships(level).isNotEmpty() || LocalFrames.loose(level).isNotEmpty()
}
