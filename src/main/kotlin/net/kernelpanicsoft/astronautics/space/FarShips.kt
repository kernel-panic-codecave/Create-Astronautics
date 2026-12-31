package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.SubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.QuaterniondSerializer
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.network.Vector3dSerializer
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.Util
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.DoubleTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.PalettedContainer
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import org.joml.Vector3d
import java.nio.ByteBuffer
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture

/**
 * Ships too far off for Sable to send (its sub_level_tracking_range), or in another level of the same star's system (another
 * frame, or a planet's ground), told of so they're still seen (client.space.FarShipView): where each is in its own level, every
 * other tick, with the orbit that level's on, and its blocks, once and again when they've changed. One put away with its chunk is
 * still where it was, and so are those of a level that isn't loaded, over a restart too ([Data]). Rocks by wormholes' mouths ([Debris]) are drawn from their seed, not told of here.
 */
object FarShips {
	/** From how far off a ship's told of: well inside Sable's range, so it's ready to be drawn by the time that ends. */
	const val FROM = 200.0

	/** How big a ship has to look (how far it reaches from its middle, over how far off it is) to be told of at all, and to have a shape. */
	const val SEEN = 2.0e-5
	const val SHAPE = 2.0e-4

	/** How often places are sent (ticks), and the least time between two looks at one ship's blocks. */
	const val EVERY = 2
	private const val AGAIN = 40

	/** The most of a ship's blocks sent in a packet (bytes). */
	private const val PART = 800_000

	/** A ship as last seen: where it is, and its blocks as they're sent ([bytes], the [revision]th of them). */
	class Known(val id: UUID) {
		val at = Vector3d()
		val turn = Quaterniond()
		/** How it goes in its level (blocks a second), as last seen; and what it's called, if it's anything. */
		val velocity = Vector3d()
		var name: String? = null
		val about = Vector3d()
		var size = 0.0
		var place: Elsewhere.Place? = null
		var changed = true
		/** Whether anyone's seen its shape since it was last looked at. */
		var wanted = true
		var looked = -AGAIN
		var revision = 0
		var bytes: ByteArray? = null
		var making: CompletableFuture<ByteArray>? = null
		/** How long it hasn't been where it was, with that loaded (ticks). */
		var missing = 0
		/** When it was last there, loaded (the server's ticks). */
		var loaded = Int.MIN_VALUE / 2
	}

	/** A level's ships, and how high its sea is. */
	class Ships(val sea: Int) { val by = LinkedHashMap<UUID, Known>() }

	/** How long a ship may not be where it was before it's taken to be no more (ticks). */
	private const val MISSING = 100

	/** Every ship as last seen, kept with the world. */
	class Data : SavedData() {
		val known = HashMap<ResourceKey<Level>, Ships>()

		// (They're always on the move.)
		override fun isDirty(): Boolean = super.isDirty() || known.values.any { it.by.isNotEmpty() }

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Levels", ListTag().apply {
				for ((key, ships) in known) if (ships.by.isNotEmpty()) add(CompoundTag().apply {
					putString("Level", key.location().toString())
					putInt("Sea", ships.sea)
					put("Ships", ListTag().apply {
						for (ship in ships.by.values) add(CompoundTag().apply {
							putUUID("Id", ship.id)
							putDouble("Size", ship.size)
							ship.name?.let { putString("Name", it) }
							put("Place", ListTag().apply { for (n in doubleArrayOf(ship.at.x, ship.at.y, ship.at.z, ship.turn.x, ship.turn.y, ship.turn.z, ship.turn.w, ship.about.x, ship.about.y, ship.about.z, ship.velocity.x, ship.velocity.y, ship.velocity.z)) add(DoubleTag.valueOf(n)) })
							// (The states' ids are only this run's: their names beside them.)
							ship.bytes?.let { bytes ->
								putByteArray("Blocks", bytes)
								put("States", ListTag().apply { for (id in palette(bytes)) add(NbtUtils.writeBlockState(Block.stateById(id))) })
							}
						})
					})
				})
			})
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply {
				val blocks = registries.lookupOrThrow(Registries.BLOCK)
				for (entry in tag.getList("Levels", Tag.TAG_COMPOUND.toInt())) (entry as CompoundTag).let { level ->
					val ships = Ships(level.getInt("Sea"))
					known[ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(level.getString("Level")))] = ships
					for (each in level.getList("Ships", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let {
						val ship = Known(it.getUUID("Id")).also { ship -> ships.by[ship.id] = ship }
						val n = it.getList("Place", Tag.TAG_DOUBLE.toInt())
						ship.at.set(n.getDouble(0), n.getDouble(1), n.getDouble(2))
						ship.turn.set(n.getDouble(3), n.getDouble(4), n.getDouble(5), n.getDouble(6))
						ship.about.set(n.getDouble(7), n.getDouble(8), n.getDouble(9))
						ship.velocity.set(n.getDouble(10), n.getDouble(11), n.getDouble(12))
						ship.size = it.getDouble("Size")
						if (it.contains("Name")) ship.name = it.getString("Name")
						if (it.contains("Blocks")) {
							val states = it.getList("States", Tag.TAG_COMPOUND.toInt())
							ship.bytes = repaletted(it.getByteArray("Blocks"), IntArray(states.size) { i -> Block.getId(NbtUtils.readBlockState(blocks, states.getCompound(i))) })
							ship.revision = 1
						}
					}
				}
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_far_ships")

	/** Which revision of each ship's blocks each player has, and who's been told of ships somewhere. */
	private val had = HashMap<UUID, HashMap<UUID, Int>>()
	private val told = HashSet<UUID>()

	/** Ships whose blocks have changed since they were last looked at. */
	private val changes: MutableSet<UUID> = Collections.synchronizedSet(HashSet())
	private val watched = Collections.newSetFromMap(WeakHashMap<SubLevelContainer, Boolean>())

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { had.remove(it.entity.uuid); told.remove(it.entity.uuid) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { had.clear(); told.clear(); changes.clear(); watched.clear() }
	}

	/** A block of [ship]'s has changed (PlotChangeMixin). */
	@JvmStatic
	fun changed(ship: SubLevel) {
		if (ship is ServerSubLevel) changes += ship.uniqueId
	}

	private fun tick(server: MinecraftServer) {
		if (server.tickCount % EVERY != 0) return
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		val frames = { key: ResourceKey<Level> -> LocalFrames.frame(server, key) }
		val known = data(server).known
		// (A frame let go of, with whatever's in it. A level only not loaded still has its ships.)
		for (gone in known.keys.filter { LocalFrames.frame(server, it) == null && PlanetSurfaces.bodyOf(galaxy, it) == null }) known.remove(gone)!!.by.keys.forEach { gone(server, it) }
		val rocks = Debris.ships(server)
		for (level in server.allLevels) {
			val key = level.dimension()
			if (LocalFrames.frame(server, key) != null || PlanetSurfaces.bodyOf(galaxy, key) != null) look(server, level, known.getOrPut(key) { Ships(level.seaLevel) }.by, rocks)
		}
		for ((key, ships) in known) for (ship in ships.by.values) ship.place = Elsewhere.of(galaxy, frames, key, ships.sea, ship.at, t)
		val sentTo = HashSet<UUID>()
		for (player in server.playerList.players) {
			val from = Elsewhere.of(galaxy, frames, player.level().dimension(), player.level().seaLevel, Vector3d(player.x, player.eyeY, player.z), t)
			val near = ArrayList<Pair<Known, Double>>()
			val told = known.mapNotNull { (key, ships) ->
				val here = key == player.level().dimension()
				val far = ships.by.values.filter { ship ->
					val off = if (here) ship.at.distance(player.x, player.eyeY, player.z) else ship.place?.let { place -> from?.let(place::distance) } ?: return@filter false
					if (here && off <= FROM || ship.size < SEEN * off) return@filter false
					if (ship.size >= SHAPE * off) { ship.wanted = true; if (ship.bytes != null) near += ship to off }
					true
				}
				if (far.isEmpty()) null else There(key.location().toString(), ships.sea, LocalFrames.frame(server, key)?.let(LocalFrames::sent),
					far.map { At(it.id, Vector3d(it.at), Quaterniond(it.turn), Vector3d(it.about), it.size) })
			}
			if (told.isEmpty()) continue
			sentTo += player.uuid
			this.told += player.uuid
			give(player, near)
			AstronauticsNetwork.toPlayer(player, Places(told))
		}
		// (None any more: told so once.)
		for (id in told.filter { it !in sentTo }) {
			told -= id
			server.playerList.getPlayer(id)?.let { AstronauticsNetwork.toPlayer(it, Places(emptyList())) }
		}
	}

	/** Where [level]'s ships are now, and what they're made of, if that's changed. */
	private fun look(server: MinecraftServer, level: ServerLevel, ships: LinkedHashMap<UUID, Known>, rocks: Set<UUID>) {
		watch(server, level)
		for (ship in LocalFrames.ships(level)) {
			if (ship.uniqueId in rocks) { ships.remove(ship.uniqueId); continue }
			val it = ships.getOrPut(ship.uniqueId) { Known(ship.uniqueId) }
			val origin = origin(ship)
			it.missing = 0
			it.loaded = server.tickCount
			it.at.set(ship.logicalPose().position())
			it.turn.set(ship.logicalPose().orientation())
			if (RigidBodyHandle.of(ship)?.getLinearVelocity(it.velocity) == null) it.velocity.zero()
			it.name = ship.name
			it.about.set(ship.logicalPose().rotationPoint()).sub(origin.minBlockX().toDouble(), origin.minBlockY().toDouble(), origin.minBlockZ().toDouble())
			ship.plot.boundingBox?.let { box -> it.size = 0.5 * Vector3d(box.maxX() - box.minX() + 1.0, box.maxY() - box.minY() + 1.0, box.maxZ() - box.minZ() + 1.0).length() }
			if (changes.remove(ship.uniqueId)) it.changed = true
			if (it.changed && it.wanted && it.making == null && server.tickCount - it.looked >= AGAIN) {
				it.changed = false
				it.wanted = false
				it.looked = server.tickCount
				val sections = sections(ship, origin)
				it.making = CompletableFuture.supplyAsync({ write(sections) }, Util.backgroundExecutor())
			}
		}
		for (each in ships.values.toList()) {
			// (Not there, where it's loaded: gone while no one was told.)
			each.missing = if (level.isPositionEntityTicking(BlockPos.containing(each.at.x, each.at.y, each.at.z))) each.missing + EVERY else 0
			if (each.missing > MISSING) { ships.remove(each.id); gone(server, each.id); continue }
			val made = each.making?.takeIf { it.isDone } ?: continue
			each.making = null
			val bytes = made.join()
			if (each.bytes?.contentEquals(bytes) == true) continue
			each.bytes = bytes
			each.revision++
		}
	}

	/** Has [level]'s ships forgotten once there's no more of them (not when they're only put away). */
	private fun watch(server: MinecraftServer, level: ServerLevel) {
		val container = SubLevelContainer.getContainer(level) ?: return
		if (!watched.add(container)) return
		val key = level.dimension()
		container.addObserver(object : SubLevelObserver {
			override fun onSubLevelRemoved(subLevel: SubLevel, reason: SubLevelRemovalReason) {
				if (reason == SubLevelRemovalReason.REMOVED && data(server).known[key]?.by?.remove(subLevel.uniqueId) != null) gone(server, subLevel.uniqueId)
			}
		})
	}

	private fun gone(server: MinecraftServer, ship: UUID) {
		for ((player, ships) in had) if (ships.remove(ship) != null) server.playerList.getPlayer(player)?.let { AstronauticsNetwork.toPlayer(it, Gone(ship)) }
	}

	/** The blocks of one of [far] (each with how far off it is) sent to [player], if there's one they haven't got as it is. */
	private fun give(player: ServerPlayer, far: List<Pair<Known, Double>>) {
		val has = had.getOrPut(player.uuid, ::HashMap)
		val next = far.filter { (ship, _) -> has[ship.id] != ship.revision }.minByOrNull { it.second }?.first ?: return
		has[next.id] = next.revision
		val bytes = next.bytes!!
		val parts = (bytes.size + PART - 1) / PART
		for (n in 0 until parts) AstronauticsNetwork.toPlayer(player, Blocks(next.id, next.revision, n, parts, bytes.copyOfRange(n * PART, minOf(bytes.size, (n + 1) * PART))))
	}

	/** The section a ship's blocks are told from: its plot's middle's, so they're the same wherever its plot is. */
	private fun origin(ship: ServerSubLevel): SectionPos = SectionPos.of(ship.plot.centerBlock)

	private class Section(val x: Int, val y: Int, val z: Int, val blocks: PalettedContainer<BlockState>)

	/** [ship]'s sections that have anything in them, copied, by their place from [origin]. */
	private fun sections(ship: ServerSubLevel, origin: SectionPos): List<Section> = ship.plot.loadedChunks.flatMap { holder ->
		val chunk = holder.chunk
		chunk.sections.withIndex().filter { !it.value.hasOnlyAir() }.map { (i, section) ->
			Section(chunk.pos.x - origin.x(), chunk.getSectionYFromSectionIndex(i) - origin.y(), chunk.pos.z - origin.z(), section.states.copy())
		}
	}

	/** [sections] as sent: the block states' ids they have, then each's place and its blocks (by which of those), x fastest, then z; compressed. */
	private fun write(sections: List<Section>): ByteArray {
		val palette = LinkedHashMap<BlockState, Int>()
		val indices = sections.map { s ->
			ShortArray(16 * 16 * 16) { n -> palette.getOrPut(s.blocks.get(n and 15, n shr 8, (n shr 4) and 15)) { palette.size }.toShort() }
		}
		val out = ByteBuffer.allocate(4 + palette.size * 4 + 4 + sections.size * (6 + 16 * 16 * 16 * 2))
		out.putInt(palette.size)
		for (state in palette.keys) out.putInt(Block.getId(state))
		out.putInt(sections.size)
		for ((s, blocks) in sections.zip(indices)) {
			out.putShort(s.x.toShort()).putShort(s.y.toShort()).putShort(s.z.toShort())
			for (b in blocks) out.putShort(b)
		}
		val packed = LodFormat.compress(out.array())
		return ByteBuffer.allocate(4 + packed.size).putInt(out.capacity()).put(packed).array()
	}

	/** The block states' ids in what [write] wrote. */
	private fun palette(bytes: ByteArray): IntArray {
		val b = ByteBuffer.wrap(LodFormat.decompress(bytes.copyOfRange(4, bytes.size), ByteBuffer.wrap(bytes).getInt()))
		return IntArray(b.getInt()) { b.getInt() }
	}

	/** What [write] wrote, its states' ids [to] these instead. */
	private fun repaletted(bytes: ByteArray, to: IntArray): ByteArray {
		if (palette(bytes).contentEquals(to)) return bytes
		val size = ByteBuffer.wrap(bytes).getInt()
		val all = LodFormat.decompress(bytes.copyOfRange(4, bytes.size), size)
		val b = ByteBuffer.wrap(all).putInt(to.size)
		for (id in to) b.putInt(id)
		val packed = LodFormat.compress(all)
		return ByteBuffer.allocate(4 + packed.size).putInt(size).put(packed).array()
	}

	/** What [write] wrote, read back: [each] called with a section's place and its blocks. */
	fun read(bytes: ByteArray, each: (x: Int, y: Int, z: Int, blocks: Array<BlockState>) -> Unit) {
		val size = ByteBuffer.wrap(bytes).getInt()
		val b = ByteBuffer.wrap(LodFormat.decompress(bytes.copyOfRange(4, bytes.size), size))
		val palette = Array(b.getInt()) { Block.stateById(b.getInt()) }
		repeat(b.getInt()) {
			val x = b.getShort().toInt(); val y = b.getShort().toInt(); val z = b.getShort().toInt()
			each(x, y, z, Array(16 * 16 * 16) { palette[b.getShort().toInt() and 0xFFFF] })
		}
	}

	/** Where a ship is ([at], [turn]ed), about the point of its blocks' axes that's there ([about], from its [origin]); and how far it reaches from its middle ([size]). */
	@Serializable
	data class At(@Serializable(with = UuidSerializer::class) val id: UUID, @Serializable(with = Vector3dSerializer::class) val at: Vector3d,
		@Serializable(with = QuaterniondSerializer::class) val turn: Quaterniond, @Serializable(with = Vector3dSerializer::class) val about: Vector3d, val size: Double)

	/** The [ships] in one [level]: its sea's height, and, a frame, its orbit as it is with them there. */
	@Serializable
	data class There(val level: String, val sea: Int, val frame: LocalFrames.Sent?, val ships: List<At>)

	/** To a player: every ship they can see that's far off, or in another level. */
	@Serializable
	data class Places(val levels: List<There>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onPlaces(this)
	}

	/** To a player: a [part] of [parts] of a ship's blocks. */
	@Serializable
	data class Blocks(@Serializable(with = UuidSerializer::class) val ship: UUID, val revision: Int, val part: Int, val parts: Int, val data: ByteArray) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onBlocks(this)
	}

	/** To a player: there's no more of a ship. */
	@Serializable
	data class Gone(@Serializable(with = UuidSerializer::class) val ship: UUID) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onGone(ship)
	}

	/** On the client: what to do with what's told (FarShipView). */
	@JvmField
	var onPlaces: (Places) -> Unit = {}
	@JvmField
	var onBlocks: (Blocks) -> Unit = {}
	@JvmField
	var onGone: (UUID) -> Unit = {}
}
