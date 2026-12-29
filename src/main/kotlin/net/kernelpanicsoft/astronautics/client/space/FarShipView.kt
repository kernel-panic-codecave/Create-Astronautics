package net.kernelpanicsoft.astronautics.client.space

import net.kernelpanicsoft.astronautics.space.FarShips
import net.minecraft.client.multiplayer.ClientLevel
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID

/** Ships too far off for Sable to send, as the server tells of them (space.FarShips): drawn from voxels (ShipLods) till each is here itself and ready to be. */
object FarShipView {
	/** A ship's place: where it was told to be last, and where it was drawn then. */
	private class Place(var from: FarShips.At, var to: FarShips.At)

	private class Copy {
		var parts: Array<ByteArray?> = emptyArray()
		var coming = -1
		var bytes: ByteArray? = null
	}

	private var level = ""
	private val places = LinkedHashMap<UUID, Place>()
	private var arrived = 0L
	private val copies = HashMap<UUID, Copy>()

	fun init() {
		FarShips.onPlaces = ::placed
		FarShips.onBlocks = ::came
		FarShips.onGone = { id -> copies -= id; places -= id }
		ShipLods.sources += ::ships
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { places.clear(); copies.clear(); level = "" }
	}

	private fun placed(told: FarShips.Places) {
		if (told.level != level) { places.clear(); level = told.level }
		val now = told.ships.associateBy { it.id }
		places.keys.retainAll(now.keys)
		// (On from where each is drawn, whether that's short of where it was told to be or not: none jumps when a telling's early or late.)
		for ((id, at) in now) {
			val drawn = place(id)
			val from = drawn?.let { (where, turn) -> FarShips.At(id, where, turn, at.about) } ?: at
			places.getOrPut(id) { Place(from, at) }.let { it.from = from; it.to = at }
		}
		arrived = System.nanoTime()
	}

	/** Everything in the level put elsewhere in it at once (FrameShifts). */
	fun shifted(about: Vector3d, to: Vector3d, turn: Quaterniond) {
		fun put(at: FarShips.At) = FarShips.At(at.id, turn.transform(Vector3d(at.at).sub(about)).add(to), Quaterniond(turn).mul(at.turn).normalize(), at.about)
		for (place in places.values) { place.from = put(place.from); place.to = put(place.to) }
	}

	private fun came(part: FarShips.Blocks) {
		val copy = copies.getOrPut(part.ship, ::Copy)
		if (copy.coming != part.revision) { copy.coming = part.revision; copy.parts = arrayOfNulls(part.parts) }
		copy.parts[part.part] = part.data
		if (copy.parts.any { it == null }) return
		copy.bytes = copy.parts.fold(ByteArray(0)) { all, more -> all + more!! }
		copy.parts = emptyArray()
		copy.coming = -1
	}

	/** Where ship [id] is drawn now: on its way to the last place told, a telling behind. */
	fun place(id: UUID): Pair<Vector3d, Quaterniond>? {
		val place = places[id] ?: return null
		val t = ((System.nanoTime() - arrived) / (FarShips.EVERY * 5e7)).coerceIn(0.0, 1.0)
		return Vector3d(place.from.at).lerp(place.to.at, t) to Quaterniond(place.from.turn).slerp(place.to.turn, t)
	}

	private fun ships(level: ClientLevel): List<ShipLods.Ship> {
		if (places.isEmpty() || level.dimension().location().toString() != this.level) return emptyList()
		return places.values.mapNotNull {
			val id = it.to.id
			val bytes = copies[id]?.bytes ?: return@mapNotNull null
			if (ShipLods.itself(level, id)) return@mapNotNull null
			val (at, turn) = place(id)!!
			ShipLods.Ship(id, bytes, at, turn, it.to.about) { each ->
				FarShips.read(bytes) { x, y, z, blocks -> for ((n, state) in blocks.withIndex()) each(x * 16 + (n and 15), y * 16 + (n shr 8), z * 16 + ((n shr 4) and 15), state) }
			}
		}
	}
}
