package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.SharedMaps
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.common.NeoForge
import java.util.concurrent.ConcurrentLinkedQueue

/** The player's own map of the ground given to those they share a satellite with, and theirs put in it ([SharedMaps]): what's new in it a tile at a time, now and then. */
object MapSharing {
	/** The level whose ground is shared (null: none's). */
	private var level: String? = null

	/** Tiles the server's asked for; parts of tiles on their way to it; and those lately given (when, ticks), not to be again for a while. */
	private val wanted = ArrayDeque<MapKey>()
	private val parts = ConcurrentLinkedQueue<SharedMaps.Give>()
	private val given = HashMap<MapKey, Int>()
	private var ticks = 0

	/** How often a tile with news is given, and how long till the same one is again (ticks). */
	private const val EVERY = 20
	private const val AGAIN = 300

	/** How many tiles are told of in a packet. */
	private const val TOLD = 1000

	fun init() {
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { forget() }
		SharedMaps.onSharing = { told ->
			forget()
			if (told.on) level = told.level
			fresh = told.on
		}
		SharedMaps.onWant = { want -> if (want.level == level) want.x.indices.forEach { wanted += MapKey(0, want.x[it], want.z[it]) } }
		SharedMaps.onTile = { tile -> MapClient.here?.takeIf { name(it) == tile.level }?.map?.merge(MapKey(0, tile.x, tile.z), tile.data) }
	}

	/** Just begun: all there is to be told of. */
	private var fresh = false

	private fun forget() { level = null; wanted.clear(); parts.clear(); given.clear() }

	private fun name(here: MapClient.Here) = here.dimension.location().toString()

	fun tick(here: MapClient.Here) {
		val level = level?.takeIf { it == name(here) } ?: return
		ticks++
		if (fresh) {
			fresh = false
			here.map.marks { all ->
				val some = all.entries.chunked(TOLD).ifEmpty { listOf(emptyList()) }
				for ((n, part) in some.withIndex()) AstronauticsNetwork.toServer(SharedMaps.Have(level, part.map { it.key.x }.toIntArray(), part.map { it.key.z }.toIntArray(), part.map { it.value }.toLongArray(), n == some.lastIndex))
			}
		}
		parts.poll()?.let { AstronauticsNetwork.toServer(it); return }
		if (ticks % 4 == 0) wanted.removeFirstOrNull()?.let { key -> here.map.tile(key) { stored -> stored?.let { give(level, key, it) } }; return }
		if (ticks % EVERY == 0) {
			given.values.removeIf { ticks - it > AGAIN }
			here.map.share(given.keys.toSet()) { key, stored -> give(level, key, stored); GIVEN += key }
			while (true) given[GIVEN.poll() ?: break] = ticks
		}
	}
	/** Given on the map's thread. */
	private val GIVEN = ConcurrentLinkedQueue<MapKey>()

	private fun give(level: String, key: MapKey, stored: ByteArray) {
		val n = (stored.size + SharedMaps.PART - 1) / SharedMaps.PART
		for (k in 0 until n) parts += SharedMaps.Give(level, key.x, key.z, stored.copyOfRange(k * SharedMaps.PART, minOf(stored.size, (k + 1) * SharedMaps.PART)), k == n - 1)
	}
}
