package net.kernelpanicsoft.astronautics.content.flight.plan

import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.Tag
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Ships flown by their autopilots with nobody near (docs/space.md: GPS, the autopilot): one under way is kept loaded, and its level going, wherever it's got to,
 * till it's there; over a restart too, from where it was last seen ([FarShips]).
 */
object Unmanned {
	private class Data : SavedData() {
		/** Those under way, and for how long each hasn't been seen to be (ticks). */
		val ships = HashMap<UUID, Int>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Ships", ListTag().apply { for (ship in ships.keys) add(NbtUtils.createUUID(ship)) })
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply { for (each in tag.getList("Ships", Tag.TAG_INT_ARRAY.toInt())) ships[NbtUtils.loadUUID(each)] = 0 }
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	/** How often the chunks round them are asked for, as [Throats.warm] keeps them (ticks); and for how long one that's not seen is waited for. */
	private const val EVERY = 10
	private const val WAITS = 1200

	/** Going faster than this (blocks a second) the chunks it'll be in so long after (seconds) are asked for too. */
	private const val FAST = 4.0
	private val AHEAD = listOf(0.25, 0.5, 1.0, 1.5)

	/** Each tick: the ships in [flown] are under way, those in [seen] loaded. */
	fun tick(server: MinecraftServer, flown: Set<UUID>, seen: Set<UUID>) {
		val data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_unmanned")
		// (Just set off, at once: whoever sent it may be gone the next moment.)
		val fresh = flown.filter { data.ships.put(it, 0) == null }
		if (fresh.isNotEmpty()) data.setDirty()
		if (data.ships.isEmpty()) return
		val known = FarShips.data(server).known
		for ((ship, missing) in data.ships.toList()) {
			val there = known.entries.firstOrNull { ship in it.value.by }
			if (ship !in flown && (ship in seen || there == null || missing > WAITS)) { data.ships -= ship; data.setDirty(); continue }
			if (ship !in flown) data.ships[ship] = missing + 1
			val level = server.getLevel(there?.key ?: continue) ?: continue
			// (With nobody in it and nothing forced in the game's own way, it'd stand still.)
			level.resetEmptyTime()
			val known = there.value.by.getValue(ship)
			val at = known.at
			// (Burning, it goes through many chunks a second: those it's in asked for each tick, and those it's coming to.)
			val fast = known.velocity.length()
			if (fast < FAST && server.tickCount % EVERY != 0 && ship !in fresh || PlanetGravity.isHigh(level, at.y)) continue
			for (x in -1..1) for (z in -1..1) Throats.warmRound(level, Vec3(at.x + 32.0 * x, at.y, at.z + 32.0 * z), wait = false)
			if (fast >= FAST) for (after in AHEAD) Throats.warmRound(level, Vec3(at.x + known.velocity.x * after, at.y, at.z + known.velocity.z * after), wait = false)
		}
	}
}
