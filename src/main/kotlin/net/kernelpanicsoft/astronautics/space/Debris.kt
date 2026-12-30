package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.Pose3d
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.DebrisField
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.TreeSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The rocks round natural wormholes' mouths, in belts' fields ([Belts]; physics-core's DebrisField) and in giants' rings ([PlanetRings]): ships, each on a rail ([Rails]), every one of
 * them from the seed. Hundreds of ships would be too many, so a rock's only drawn where its rail has it (client.space.DebrisView),
 * till someone comes near ([NEAR]): then it's a ship there ([make]), kept to its rail ([steer]) and let go again once
 * they've gone ([FAR]).
 *
 * One that's hit hard leaves its rail; let go where it hasn't gone far, it's back on it for whoever comes next. One that's been
 * mined or built on, or has gone [STRAYED] from its rail, is a ship like any other from then on, and gone from the ring for good
 * ([Field.away]).
 *
 * The home system's wormhole's mouth in the End has rocks too, of the End's stone, which holds a ship up against the End's pull (Sable's
 * floating materials): the same, but in that level, round the mouth's place there.
 */
object Debris {
	/** How near a rock's surface (blocks) someone is for it to be made a ship, and how far off they all are when it's let go. */
	const val NEAR = 80.0
	const val FAR = 120.0

	/** How far from its place on its rail a rock's gone for good. */
	const val STRAYED = 8.0

	/** How much its motion is changed by something else in a tick (blocks a second) for it to leave its rail. */
	private const val KNOCKED = 0.4

	/** How fast a ship goes round here to be waited for as a player is. */
	private const val MOVING = 1.0

	/** How often who's near is looked at (ticks), and how long a rock that should be there may not be before it's gone. */
	private const val EVERY = 4
	private const val MISSING = 60

	/** A rock that's a ship: the ship's id, its mass as it was made, and the frame it's in (0: the End). */
	class Live(val ship: UUID, val mass: Double, var frame: Long) {
		/** How it was last set to move; null if it hasn't been yet. */
		var set: Vector3d? = null

		/** Whether it's been knocked off its rail. */
		var loose = false
		var missing = 0
	}

	/** One mouth's rocks that aren't only from its seed: those that are ships now, and those gone from it for good. */
	class Field {
		val live = HashMap<Long, Live>()
		val away = TreeSet<Long>()
	}

	class Data : SavedData() {
		val fields = HashMap<LocalFrames.Beside, Field>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Fields", ListTag().apply {
				for ((by, field) in fields) add(CompoundTag().apply {
					putLong("Star", by.star)
					when (by) {
						is LocalFrames.Mouth -> putLong("Link", by.link)
						is LocalFrames.Field -> { putInt("Belt", by.belt); putLong("Id", by.id) }
						is LocalFrames.Rings -> putString("Rings", by.path)
					}
					putLongArray("Away", field.away.toLongArray())
					put("Live", ListTag().apply {
						for ((index, live) in field.live) add(CompoundTag().apply {
							putLong("Index", index)
							putUUID("Ship", live.ship)
							putDouble("Mass", live.mass)
							putLong("Frame", live.frame)
							putBoolean("Loose", live.loose)
						})
					})
				})
			})
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply {
				for (entry in tag.getList("Fields", Tag.TAG_COMPOUND.toInt())) (entry as CompoundTag).let { f ->
					fields[if (f.contains("Rings")) LocalFrames.Rings(f.getLong("Star"), f.getString("Rings")) else if (f.contains("Belt")) LocalFrames.Field(f.getLong("Star"), f.getInt("Belt"), f.getLong("Id")) else LocalFrames.Mouth(f.getLong("Link"), f.getLong("Star"))] = Field().apply {
						away += f.getLongArray("Away").toList()
						for (each in f.getList("Live", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let {
							live[it.getLong("Index")] = Live(it.getUUID("Ship"), it.getDouble("Mass"), it.getLong("Frame")).apply { loose = it.getBoolean("Loose") }
						}
					}
				}
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_debris")

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event -> (event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, told) } }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { told = Told(emptyList()); client = emptyMap(); fields.clear() }
	}

	/** What there is of the rocks by [mouth] (or whatever it is) besides its seed; null if nothing yet. */
	fun kept(server: MinecraftServer, mouth: LocalFrames.Beside): Field? = data(server).fields[mouth]

	/** Every rock that's a ship now. */
	fun ships(server: MinecraftServer): Set<UUID> = data(server).fields.values.flatMapTo(HashSet()) { field -> field.live.values.map { it.ship } }

	/** By galaxy too: the server's and the client's are two, in one game, and each keeps its own. */
	private val fields = ConcurrentHashMap<Pair<Galaxy, LocalFrames.Beside>, DebrisField>()

	/** The rocks round [mouth], or those of a belt's field, as [galaxy] has them; null if there's none such. */
	fun of(galaxy: Galaxy, mouth: LocalFrames.Beside): DebrisField? {
		fields[galaxy to mouth]?.let { return it }
		val field = if (mouth is LocalFrames.Rings) return null else if (mouth is LocalFrames.Field) Belts.of(galaxy, mouth.star, mouth.belt)?.takeIf { it.has(mouth.id) }?.rocks(mouth.id) ?: return null
			else if (mouth.star == StarId.END) galaxy.wormholes.debrisInTheEnd(WormholePortal.MOUTH * galaxy.wormholes.toTheEnd.throat) else {
			val star = galaxy.star(mouth.star) ?: return null
			val link = galaxy.system(star).wormholes.firstOrNull { it.id == (mouth as LocalFrames.Mouth).link } ?: return null
			link.debris(SystemDimensions.play(galaxy.system(star)), star, WormholePortal.MOUTH * link.throat)
		}
		if (fields.size > KEPT) fields.clear()
		fields[galaxy to mouth] = field
		return field
	}

	private const val KEPT = 16

	/** How far round [field]'s ring has turned at [ticks] of the world's time. */
	fun turned(field: DebrisField, ticks: Double): Quaterniond = Quaterniond().rotateAxis(field.rate * ticks / 20.0, field.axis[0], field.axis[1], field.axis[2])

	/** What [material] of [rock], by [mouth], is: the End's stone there, elsewhere rock, or ice if it's [icy], a giant's rings' snowy; one ore to a rock. */
	fun block(material: Int, mouth: LocalFrames.Beside, icy: Boolean, rock: DebrisField.Rock): BlockState {
		val end = mouth.star == StarId.END
		val snowy = icy && mouth is LocalFrames.Rings
		return when (material) {
			DebrisField.NONE -> Blocks.AIR
			DebrisField.MAIN -> if (end) Blocks.END_STONE else if (snowy) Blocks.SNOW_BLOCK else if (icy) Blocks.PACKED_ICE else Blocks.STONE
			DebrisField.OTHER -> if (end) Blocks.END_STONE else if (snowy) (if (Math.floorMod(rock.seed, 3L) == 0L) Blocks.PACKED_ICE else Blocks.CALCITE) else if (icy) Blocks.SNOW_BLOCK else Blocks.ANDESITE
			DebrisField.CORE -> if (end) Blocks.END_STONE else if (icy) Blocks.STONE else Blocks.TUFF
			else -> if (end) Blocks.OBSIDIAN else if (icy) Blocks.BLUE_ICE else ORES[Math.floorMod(rock.seed, ORES.size.toLong()).toInt()]
		}.defaultBlockState()
	}

	/** The ores rocks have, the commoner more than once. */
	private val ORES = listOf(Blocks.IRON_ORE, Blocks.IRON_ORE, Blocks.IRON_ORE, Blocks.COPPER_ORE, Blocks.COPPER_ORE, Blocks.GOLD_ORE, Blocks.REDSTONE_ORE, Blocks.DIAMOND_ORE)

	/** The level a [Live]'s frame [id] is. */
	private fun key(id: Long): ResourceKey<Level> = if (id == 0L) Level.END else LocalFrames.key(id)

	/** What [level]'s by with rocks round it, if it's by anything, and where those are. */
	private fun rails(server: MinecraftServer, galaxy: Galaxy, level: ServerLevel): Pair<LocalFrames.Beside, Rails>? {
		val frame = LocalFrames.frame(server, level.dimension())
		val by = if (level.dimension() == Level.END) LocalFrames.Mouth(galaxy.wormholes.toTheEnd.id, StarId.END) else frame?.beside
		if (by == null) return frame?.let { Rails.ofRings(galaxy, it, LocalFrames.now(server)) }
		val middle = NaturalWormholes.middle(galaxy, level.dimension())
		return by to Rails.OfField(of(galaxy, by) ?: return null, Vector3d(middle.x, middle.y, middle.z), level.gameTime.toDouble())
	}

	/** Someone who's to find the rocks near them ships: where, and how they move (a second). */
	private class Near(val at: Vector3d, val velocity: Vector3d) {
		/** How near they are to [place], or will be a second from now. */
		fun to(place: Vector3dc): Double = minOf(at.distance(place), Vector3d(at).add(velocity).distance(place))
	}

	private fun tick(server: MinecraftServer) {
		val end = server.getLevel(Level.END)?.takeIf { it.players().isNotEmpty() || LocalFrames.ships(it).isNotEmpty() }
		val data = data(server)
		val frames = LocalFrames.frames(server).toList()
		if (frames.isEmpty() && end == null && data.fields.isEmpty() && told.fields.isEmpty()) return
		val galaxy = GalaxyWorld.of(server)
		// (Each level's looked for once a tick, if there's anything in it to keep.)
		val rails = HashMap<ServerLevel, Pair<LocalFrames.Beside, Rails>?>()
		for ((mouth, field) in data.fields.toList()) for ((index, live) in field.live.toList())
			keep(server, data, mouth, field, index, live) { level -> rails.getOrPut(level) { rails(server, galaxy, level) } }
		for (frame in frames) if ((server.tickCount + frame.id) % EVERY == 0L) server.getLevel(frame.key)?.let { level ->
			if (level.players().isNotEmpty() || LocalFrames.ships(level).isNotEmpty()) rails(server, galaxy, level)?.let { (by, there) -> look(data, by, there, frame.id, level) }
		}
		if (server.tickCount % EVERY == 0) {
			if (end != null) rails(server, galaxy, end)?.let { (by, there) -> look(data, by, there, 0L, end) }
			tell(server, galaxy)
		}
	}

	/** Who's near anything in [level], but for the rocks themselves. */
	private fun near(level: ServerLevel, field: Field?): List<Near> {
		val rocks = field?.live?.values?.mapTo(HashSet()) { it.ship }.orEmpty()
		return level.players().map { Near(Vector3d(it.x, it.eyeY, it.z), Vector3d()) } + LocalFrames.ships(level).mapNotNull { ship ->
			if (ship.uniqueId in rocks) return@mapNotNull null
			val velocity = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d()) ?: return@mapNotNull null
			if (velocity.length() > MOVING) Near(Vector3d(ship.logicalPose().position()), velocity) else null
		}
	}

	/** Makes the nearest rock to anyone in [level] (frame [id], by [mouth], [rails] its rocks') a ship, if there's one near enough that isn't. */
	private fun look(data: Data, mouth: LocalFrames.Beside, rails: Rails, id: Long, level: ServerLevel) {
		val kept = data.fields[mouth]
		val near = near(level, kept).ifEmpty { return }
		fun to(rail: Rails.Rail) = rail.at(0.0).let { at -> near.minOf { it.to(at) } }
		val next = rails.near(near.flatMap { listOf(it.at, Vector3d(it.at).add(it.velocity)) }, NEAR)
			.filter { kept?.let { k -> it.rock.index in k.away || it.rock.index in k.live } != true }.sortedBy(::to)
		for (rail in next) {
			val place = rail.at(0.0)
			if (!level.isPositionEntityTicking(BlockPos.containing(place.x, place.y, place.z)) || taken(level, place, rail.rock)) continue
			val began = System.nanoTime()
			val ship = make(level, mouth, rails, rail) ?: continue
			if (rail.rock.radius >= DebrisField.BIG) CreateAstronautics.LOGGER.info("Debris: a rock of radius {} made a ship in {} ms", rail.rock.radius.toInt(), (System.nanoTime() - began) / 1_000_000)
			data.fields.getOrPut(mouth, ::Field).live[rail.rock.index] = Live(ship.uniqueId, ship.massTracker.mass, id)
			data.setDirty()
			return
		}
	}

	/** Whether there's someone or something where [rock] would be, at [place]: it waits till they've moved. */
	private fun taken(level: ServerLevel, place: Vector3d, rock: DebrisField.Rock): Boolean {
		val reach = rock.reach + 2.0
		if (level.players().any { place.distance(it.x, it.eyeY, it.z) < reach }) return true
		return LocalFrames.ships(level).any { ship ->
			val b = ship.boundingBox()
			b.minX() < place.x + reach && b.maxX() > place.x - reach && b.minY() < place.y + reach && b.maxY() > place.y - reach && b.minZ() < place.z + reach && b.maxZ() > place.z - reach
		}
	}

	/** [rail]'s rock as a ship in [level], where that has it. */
	private fun make(level: ServerLevel, mouth: LocalFrames.Beside, rails: Rails, rail: Rails.Rail): ServerSubLevel? {
		val container = SubLevelContainer.getContainer(level) as? ServerSubLevelContainer ?: return null
		val rock = rail.rock
		val pose = Pose3d()
		pose.position().set(rail.at(0.0))
		pose.orientation().set(rail.facing(0.0))
		val ship = container.allocateNewSubLevel(pose) as ServerSubLevel
		val plot = ship.plot
		val middle = plot.centerBlock
		for (x in (middle.x - rock.reach shr 4)..(middle.x + rock.reach shr 4)) for (z in (middle.z - rock.reach shr 4)..(middle.z + rock.reach shr 4))
			plot.newEmptyChunk(ChunkPos(x, z))
		rock.blocks { x, y, z, material -> level.setBlock(middle.offset(x, y, z), block(material, mouth, rails.icy, rock), SILENT) }
		if (ship.massTracker.isInvalid) {
			container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
			return null
		}
		val at = place(ship, rail, 0.0)
		ship.logicalPose().position().set(at)
		container.physicsSystem().pipeline.teleport(ship, at, ship.logicalPose().orientation())
		ship.updateLastPose()
		return ship
	}

	/** To the clients, with no neighbour told. */
	private const val SILENT = 2 or 16

	/** Where [ship], [rail]'s rock, is on it [ahead] ticks from now: its middle of mass, which a ship's place is. */
	private fun place(ship: ServerSubLevel, rail: Rails.Rail, ahead: Double): Vector3d {
		val middle = ship.plot.centerBlock
		val off = Vector3d(ship.massTracker.centerOfMass).sub(middle.x + 0.5, middle.y + 0.5, middle.z + 0.5)
		return rail.facing(ahead).transform(off).add(rail.at(ahead))
	}

	/** How far rock [index] of [mouth]'s is from its place on its rail; null if it's no ship now. */
	fun strayed(server: MinecraftServer, mouth: LocalFrames.Beside, index: Long): Double? {
		val live = kept(server, mouth)?.live?.get(index) ?: return null
		val level = find(server, live) ?: return null
		val rail = rails(server, GalaxyWorld.of(server), level)?.second?.of(index) ?: return null
		val ship = SubLevelContainer.getContainer(level)!!.getSubLevel(live.ship) as ServerSubLevel
		return place(ship, rail, 0.0).distance(ship.logicalPose().position())
	}

	/** Sees to [live], rock [index] of [mouth]'s: on along its rail (by [rails], each level's), let go, or gone from it for good. */
	private fun keep(server: MinecraftServer, data: Data, mouth: LocalFrames.Beside, field: Field, index: Long, live: Live, rails: (ServerLevel) -> Pair<LocalFrames.Beside, Rails>?) {
		fun forget(away: Boolean) {
			field.live.remove(index)
			if (away) field.away += index
			data.setDirty()
		}
		val level = find(server, live)
		if (level == null) {
			// (Its frame let go with it in it: it's back on its rail. In one that's there, it's put away with its chunk, or there's nothing left of it.)
			val there = server.getLevel(key(live.frame)) ?: return forget(false)
			val at = rails(there)?.takeIf { it.first == mouth }?.second?.of(index)?.at?.invoke(0.0) ?: return forget(false)
			live.missing = if (there.isPositionEntityTicking(BlockPos.containing(at.x, at.y, at.z))) live.missing + 1 else 0
			if (live.missing > MISSING) forget(true)
			return
		}
		live.missing = 0
		val container = SubLevelContainer.getContainer(level) as ServerSubLevelContainer
		val ship = container.getSubLevel(live.ship) as ServerSubLevel
		val frame = LocalFrames.idOf(level.dimension()) ?: 0L
		// (Not what it was.)
		if (ship.massTracker.isInvalid || ship.massTracker.mass != live.mass) return forget(true)
		val rail = rails(level)?.takeIf { it.first == mouth }?.second?.of(index)
		if (rail == null) {
			// (Its frame's not going round with the rings any more: they're gone by, it with them.)
			if (mouth is LocalFrames.Rings && !live.loose) { container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED); return forget(false) }
			// (Taken into the throat, or off elsewhere.)
			return forget(true)
		}
		if (live.frame != frame) { live.frame = frame; data.setDirty() }
		val strayed = place(ship, rail, 0.0).distance(ship.logicalPose().position())
		if (live.loose && strayed > STRAYED) return forget(true)
		if ((server.tickCount + index) % EVERY == 0L && near(level, field).none { it.to(Vector3d(ship.logicalPose().position())) < FAR + rail.rock.radius }) {
			container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
			return forget(false)
		}
		if (!live.loose) steer(rail, live, ship)
	}

	/** The level [live]'s in, the one it was last in first; null if it's in none. */
	private fun find(server: MinecraftServer, live: Live): ServerLevel? {
		fun has(level: ServerLevel?) = level?.takeIf { SubLevelContainer.getContainer(it)?.getSubLevel(live.ship)?.isRemoved == false }
		return has(server.getLevel(key(live.frame))) ?: LocalFrames.frames(server).firstNotNullOfOrNull { has(server.getLevel(it.key)) } ?: has(server.getLevel(Level.END))
	}

	/** Sets [ship] going to where its rail has it next tick; or, if something's knocked it since last tick, lets it off its rail. */
	private fun steer(rail: Rails.Rail, live: Live, ship: ServerSubLevel) {
		val body = RigidBodyHandle.of(ship) ?: return
		val linear = body.getLinearVelocity(Vector3d())
		live.set?.let { if (it.distance(linear) > KNOCKED) { live.loose = true; return } }
		val wanted = place(ship, rail, 1.0).sub(ship.logicalPose().position()).mul(20.0)
		// (Not flung back to it, if it's been left behind: the server's paused, or time's been set.)
		if (wanted.length() > KNOCKED * 10.0) wanted.normalize(KNOCKED * 10.0)
		val q = rail.facing(1.0).mul(Quaterniond(ship.logicalPose().orientation()).conjugate())
		if (q.w < 0.0) q.set(-q.x, -q.y, -q.z, -q.w)
		// (A turn as small as a tick's: twice its vector part.)
		val spin = Vector3d(q.x, q.y, q.z).mul(2.0 * 20.0)
		body.addLinearAndAngularVelocity(Vector3d(wanted).sub(linear), Vector3d(spin).sub(body.getAngularVelocity(Vector3d())))
		live.set = wanted
	}

	/**
	 * All in [level] put elsewhere at once, turned by [turn] and going faster by [boost] (LocalFrames.shift): its rocks' own doing none of it,
	 * so they're not off their rails for it.
	 */
	fun shifted(level: ServerLevel, turn: Quaterniond, boost: Vector3d) {
		val id = LocalFrames.idOf(level.dimension()) ?: return
		for (field in data(level.server).fields.values) for (live in field.live.values) if (live.frame == id) live.set?.let { turn.transform(it).add(boost) }
	}

	/** The rocks by a [mouth], in a belt's [field] or a giant's [rings], as sent: the [levels] they're seen in, those gone ([away]) and those that are ships, by index ([live]). */
	@Serializable
	data class Seen(val mouth: LocalFrames.Mouth?, val field: LocalFrames.Field?, val rings: LocalFrames.Rings?, val levels: List<String>, val away: List<Long>, val live: Map<Long, String>) {
		val by: LocalFrames.Beside get() = mouth ?: this.field ?: rings!!
	}

	/** To the clients: the rocks by every mouth there's something near, whenever that's changed. */
	@Serializable
	data class Told(val fields: List<Seen>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			client = fields.flatMap { seen -> seen.levels.map { it to seen } }.toMap()
		}
	}

	private var told = Told(emptyList())

	/** The rocks seen in each level, by its name, as the server last told (on the client). */
	@Volatile
	var client: Map<String, Seen> = emptyMap()
		private set

	private fun tell(server: MinecraftServer, galaxy: Galaxy) {
		val data = data(server)
		val t = LocalFrames.now(server)
		val frames = LocalFrames.frames(server).groupBy { frame -> frame.beside ?: if (server.getLevel(frame.key)?.players()?.isNotEmpty() == true) Rails.ofRings(galaxy, frame, t)?.first else null }
		fun name(key: ResourceKey<Level>) = key.location().toString()
		val now = Told(NaturalWormholes.made(server).flatMap { made ->
			listOf(made.a to made.frameA, made.b to made.frameB).map { (star, view) ->
				val mouth = LocalFrames.Mouth(made.link, star)
				val field = data.fields[mouth]
				Seen(mouth, null, null, listOf(name(key(view))) + frames[mouth].orEmpty().map { name(it.key) }, field?.away?.toList().orEmpty(),
					field?.live?.mapValues { it.value.ship.toString() }.orEmpty())
			}
		} + frames.mapNotNull { (by, there) ->
			if (by == null || by is LocalFrames.Mouth) return@mapNotNull null
			val field = data.fields[by]
			Seen(null, by as? LocalFrames.Field, by as? LocalFrames.Rings, there.map { name(it.key) }, field?.away?.toList().orEmpty(), field?.live?.mapValues { it.value.ship.toString() }.orEmpty())
		})
		if (now == told) return
		told = now
		AstronauticsNetwork.toPlayers(server.playerList.players, now)
	}
}
