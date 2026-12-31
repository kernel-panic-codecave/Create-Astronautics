package net.kernelpanicsoft.astronautics.map

import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.UUID

/**
 * Whose each ship is: whoever was nearest it when it was first seen with anyone by, so whoever put it together. Only they, and those they share a GPS
 * satellite with, are told where it is ([Gps], the system's map); one that's nobody's is anyone's to see.
 */
object ShipOwners {
	class Owner(val id: UUID, val name: String)

	private class Data : SavedData() {
		val by = HashMap<UUID, Owner>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Ships", ListTag().apply { for ((ship, owner) in by) add(CompoundTag().apply { putUUID("Ship", ship); putUUID("Owner", owner.id); putString("Name", owner.name) }) })
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply {
				for (each in tag.getList("Ships", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let { by[it.getUUID("Ship")] = Owner(it.getUUID("Owner"), it.getString("Name")) }
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)
	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_ship_owners")

	/** How often ships that are nobody's are looked at (ticks), and how near one its owner has to be (blocks, past its size). */
	private const val EVERY = 10
	private const val NEAR = 32.0

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { if (it.server.tickCount % EVERY == 0) tick(it.server) }
		// (Of ships that are no more, nothing's kept.)
		NeoForge.EVENT_BUS.addListener<ServerStartedEvent> { event ->
			val there = FarShips.data(event.server).known.values.flatMapTo(HashSet()) { it.by.keys }
			data(event.server).let { if (it.by.keys.retainAll(there)) it.setDirty() }
		}
	}

	private fun tick(server: MinecraftServer) {
		val data = data(server)
		for ((level, ships) in FarShips.data(server).known) for (ship in ships.by.values) {
			if (data.by.containsKey(ship.id)) continue
			val player = server.playerList.players.filter { it.level().dimension() == level && !it.isSpectator }.minByOrNull { ship.at.distance(it.x, it.y, it.z) } ?: continue
			if (ship.at.distance(player.x, player.y, player.z) <= NEAR + ship.size) give(server, ship.id, player.uuid, player.scoreboardName)
		}
	}

	fun of(server: MinecraftServer, ship: UUID): Owner? = data(server).by[ship]

	fun give(server: MinecraftServer, ship: UUID, to: UUID, name: String) = data(server).let { it.by[ship] = Owner(to, name); it.setDirty() }

	/** Whether [player] may be told where [ship] is, wherever that is: it's theirs, or nobody's, or they share a GPS satellite with whoever's it is, or it's a satellite they have; or they're on it. */
	fun shows(player: ServerPlayer, ship: UUID): Boolean {
		val owner = of(player.server, ship) ?: return true
		if (owner.id == player.uuid || Throats.shipOf(player)?.uniqueId == ship) return true
		return Satellites.data(player.server).satellites.values.any { it.ship == ship && it.has(player.server, player.uuid, player.scoreboardName) } ||
			Gps.together(player, owner.id, owner.name)
	}
}
