package net.kernelpanicsoft.astronautics.world

import qouteall.q_misc_util.dimension.DimensionIntId
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.client.Minecraft
import net.minecraft.core.HolderLookup
import net.minecraft.world.entity.ai.village.poi.PoiManager
import net.minecraft.world.level.biome.BiomeManager
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.resources.RegistryOps
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.progress.ChunkProgressListener
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.border.BorderChangeListener
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings
import net.minecraft.world.level.levelgen.FlatLevelSource
import net.minecraft.world.level.portal.DimensionTransition
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.storage.DerivedLevelData
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager
import net.minecraft.world.level.ForcedChunksSavedData
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.nio.file.Files
import java.util.Optional

/**
 * Dimensions made and removed while the server runs (a wormhole's throat each: AstronauticsDimensions.THROAT), beside the
 * datapack's. Each is a level like any other (its own chunks, saved in the world's dimensions folder), added to the
 * server's levels (NeoForge's world map); the clients are told (players joining get it with the rest, in the login
 * packet). Which exist, and what they're made of (their LevelStem: type and generator), is saved in the overworld's data,
 * and they're made again when the server starts, before anyone joins.
 *
 * Removing one waits for the end of the server tick: its players are sent to where they respawn, then it's saved, unloaded
 * and closed (and its files deleted, if asked).
 */
object DynamicDimensions {
	/** The dimensions made, by id, with what they're made of. */
	class Data : SavedData() {
		val stems = LinkedHashMap<ResourceLocation, LevelStem>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			val ops = RegistryOps.create(NbtOps.INSTANCE, registries)
			val list = CompoundTag()
			for ((id, stem) in stems) LevelStem.CODEC.encodeStart(ops, stem).result().ifPresent { list.put(id.toString(), it) }
			tag.put("Dimensions", list)
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider): Data {
				val data = Data()
				val ops = RegistryOps.create(NbtOps.INSTANCE, registries)
				val list = tag.getCompound("Dimensions")
				for (key in list.allKeys) {
					val id = ResourceLocation.tryParse(key) ?: continue
					LevelStem.CODEC.parse(ops, list.get(key)).resultOrPartial { CreateAstronautics.LOGGER.warn("Dynamic dimension {}: {}", id, it) }
						.ifPresent { data.stems[id] = it }
				}
				return data
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_dimensions")

	/** Removals waiting for the end of the tick: the dimension, and whether to delete its files. */
	private val removing = LinkedHashMap<ResourceKey<Level>, Boolean>()

	/**
	 * The dynamic dimensions with a world border of their own (a planet's, round its square: PlanetSurfaces), not
	 * following the overworld's. Known before they're made (at the start, before they're made again).
	 */
	val ownBorder: MutableSet<ResourceKey<Level>> = ConcurrentHashMap.newKeySet()

	/** A dimension's key, from its id. */
	fun key(id: ResourceLocation): ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, id)

	/** Whether [key] is one of the dynamic dimensions. */
	fun isDynamic(server: MinecraftServer, key: ResourceKey<Level>): Boolean = key.location() in data(server).stems

	/** The dynamic dimensions' keys. */
	fun list(server: MinecraftServer): List<ResourceKey<Level>> = data(server).stems.keys.map(::key)

	/** An empty dimension of [type]: no blocks, the void biome. */
	fun voidStem(server: MinecraftServer, type: ResourceKey<DimensionType>): LevelStem {
		val registries = server.registryAccess()
		val biome = registries.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.THE_VOID)
		val settings = FlatLevelGeneratorSettings(Optional.empty(), biome, emptyList())
		return LevelStem(registries.registryOrThrow(Registries.DIMENSION_TYPE).getHolderOrThrow(type), FlatLevelSource(settings))
	}

	/** The level of dimension [key], made from [stem] if it doesn't exist (and remembered, to be made again next start). */
	fun getOrCreate(server: MinecraftServer, key: ResourceKey<Level>, stem: () -> LevelStem): ServerLevel {
		server.getLevel(key)?.let {
			// (Asked for again before its removal: kept.)
			removing.remove(key)
			return it
		}
		val made = stem()
		val data = data(server)
		data.stems[key.location()] = made
		data.setDirty()
		val level = load(server, key, made)
		AstronauticsNetwork.toPlayers(server.playerList.players, Changed(listOf(key.location()), emptyList()))
		levelsChanged(server)
		return level
	}

	/** Removes dimension [key] at the end of this tick, or once none of its players is dead there (its files too, if [delete]). False if it isn't a dynamic one. */
	fun remove(server: MinecraftServer, key: ResourceKey<Level>, delete: Boolean): Boolean {
		if (!isDynamic(server, key)) return false
		removing[key] = delete
		return true
	}

	/** The level made and added to the server's, as MinecraftServer.createLevels makes the datapack's. */
	private fun load(server: MinecraftServer, key: ResourceKey<Level>, stem: LevelStem): ServerLevel {
		val overworld = server.overworld()
		val worldData = server.worldData
		val levelData = DerivedLevelData(worldData, worldData.overworldData())
		val level = ServerLevel(
			server, server.executor, server.storageSource, levelData, key, stem, SILENT,
			worldData.isDebugWorld, BiomeManager.obfuscateSeed(worldData.worldGenOptions().seed()),
			emptyList(), false, overworld.randomSequences,
		)
		// (Its border the overworld's, as the datapack's levels' are, unless it has its own: ownBorder.)
		if (key !in ownBorder) overworld.worldBorder.addListener(BorderChangeListener.DelegateBorderChangeListener(level.worldBorder))
		server.forgeGetWorldMap()[key] = level
		server.markWorldsDirty()
		NeoForge.EVENT_BUS.post(LevelEvent.Load(level))
		// (Its force-loaded chunks loaded again, as MinecraftServer.prepareLevels does the datapack's levels': without it a
		// chunk forced before a restart stays listed as forced but nothing loads it, and forcing it again does nothing.)
		level.dataStorage.get(ForcedChunksSavedData.factory(), "chunks")?.let { forced ->
			val chunks = forced.chunks.iterator()
			while (chunks.hasNext()) level.chunkSource.updateChunkForced(ChunkPos(chunks.nextLong()), true)
			ForcedChunkManager.reinstatePersistentChunks(level, forced)
		}
		return level
	}

	/**
	 * The server's levels changed: Immersive Portals' dimension ids given out again and sent to every player (its packets
	 * name levels by those ids; one made or removed while running isn't in the table it sent at login).
	 */
	private fun levelsChanged(server: MinecraftServer) {
		DimensionIntId.onServerDimensionChanged(server)
	}

	/** (Chunk loading's progress, which nothing shows for these.) */
	private val SILENT = object : ChunkProgressListener {
		override fun updateSpawnPos(center: ChunkPos) {}
		override fun onStatusChange(pos: ChunkPos, status: ChunkStatus?) {}
		override fun start() {}
		override fun stop() {}
	}

	private fun onServerStarting(event: ServerStartingEvent) {
		val server = event.server
		for ((id, stem) in data(server).stems) {
			val key = key(id)
			if (server.getLevel(key) == null) load(server, key, stem)
		}
	}

	private fun onServerTick(event: ServerTickEvent.Post) {
		if (removing.isEmpty()) return
		val server = event.server
		// (One with someone dead in it once they're back from it: moved now, they'd see where to over their shoulder, and not be told what they died of.)
		val now = removing.filterKeys { key -> server.getLevel(key)?.players()?.none { it.isDeadOrDying } ?: true }
		if (now.isEmpty()) return
		removing.keys -= now.keys
		for ((key, delete) in now) unload(server, key, delete)
		AstronauticsNetwork.toPlayers(server.playerList.players, Changed(emptyList(), now.keys.map { it.location() }))
		levelsChanged(server)
	}

	/** Levels being closed to be deleted: their chunks aren't saved as they close (SpaceChunkSaveMixin). */
	private val deleting = Collections.newSetFromMap(ConcurrentHashMap<ResourceKey<Level>, Boolean>())

	/**
	 * Whether [level] is being closed to be deleted. (Closing a level saves every chunk of it and waits for them all to
	 * be written, whatever its noSave: the server stood still a minute and more for a frame's or a surface's chunks
	 * written only to be deleted.)
	 */
	@JvmStatic
	fun deleting(level: Level): Boolean = level.dimension() in deleting

	/** The points of interest of levels closed while the server goes on. */
	private val closed = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<PoiManager, Boolean>()))

	/**
	 * Whether [points] are of a level that's been closed. (Chunks made on other threads leave the server to add theirs,
	 * and it may come to it after the level's closed: they'd be read from storage that never answers, and the server
	 * would wait for good. PoiManagerMixin passes them over.)
	 */
	@JvmStatic
	fun closed(points: PoiManager): Boolean = points in closed

	private fun unload(server: MinecraftServer, key: ResourceKey<Level>, delete: Boolean) {
		val level = server.getLevel(key) ?: return
		val overworld = server.overworld()
		// Its players to where they respawn (the overworld's spawn if that's here).
		for (player in level.players().toList()) {
			val respawn = player.findRespawnPositionAndUseSpawnBlock(false, DimensionTransition.DO_NOTHING)
			player.changeDimension(
				if (respawn.newLevel() != level) respawn
				else DimensionTransition(overworld, Vec3.atBottomCenterOf(overworld.sharedSpawnPos), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING),
			)
		}
		// (Saved, flushed to disk, unless it's about to be deleted: a flush stalls the server.)
		if (!delete) level.save(null, true, level.noSave) else level.noSave = true
		// (Immersive Portals forgets it first: it tracks each player's chunks in every level they've been near, and would
		// look this one up again when they leave the game, after it's gone.)
		ImmPtlChunkTracking.onDimensionRemove(level)
		server.forgeGetWorldMap().remove(key)
		server.markWorldsDirty()
		NeoForge.EVENT_BUS.post(LevelEvent.Unload(level))
		if (delete) deleting += key
		closed += level.poiManager
		try {
			level.close()
		} catch (e: Exception) {
			CreateAstronautics.LOGGER.warn("Closing dynamic dimension {}", key.location(), e)
		} finally {
			deleting -= key
		}
		val data = data(server)
		data.stems.remove(key.location())
		data.setDirty()
		if (delete) {
			val folder = server.storageSource.getDimensionPath(key)
			if (Files.isDirectory(folder)) Files.walk(folder).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
		}
	}

	private fun onServerStopped(event: ServerStoppedEvent) {
		removing.clear()
	}

	/** To the clients: dimensions made and removed (the client's list of the server's levels, for travel and commands). */
	@Serializable
	data class Changed(val added: List<SResourceLocation>, val removed: List<SResourceLocation>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			val levels = context.minecraft.connection?.levels() ?: return
			for (id in added) levels.add(key(id))
			for (id in removed) levels.remove(key(id))
		}
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener(::onServerStarting)
		NeoForge.EVENT_BUS.addListener(::onServerTick)
		NeoForge.EVENT_BUS.addListener(::onServerStopped)
	}
}
