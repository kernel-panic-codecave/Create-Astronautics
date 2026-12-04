package net.kernelpanicsoft.astronautics.content.krasnikov

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import com.simibubi.create.Create
import com.simibubi.create.CreateClient
import com.simibubi.create.content.trains.entity.Train
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.UUID
import net.kernelpanicsoft.astronautics.content.maglev.MaglevBogey

/**
 * Warp trains' places, sent to the clients every tick and set there as they are: Create sends a carriage's wheels every
 * few ticks and has the client's copy run after them (CarriageSyncData.approach), looking for them along the track at
 * most 32 blocks on; a train in its tube goes further than that a tick, and its copy lags, jumps wheel by wheel (its
 * carriages torn apart) and overshoots. While a train's places come this way, Create's own are ignored on the client
 * (CarriageSyncDataMixin), and for [HOLD] ticks after the last (it stops where it was last sent).
 */
object WarpTrainSync {
	/** A carriage's wheels: each its edge's nodes (net ids) and how far along it. */
	@Serializable
	data class Wheel(val node1: Int, val node2: Int, val position: Double)

	/** A train's speed, its distance to its destination, and its carriages' wheels (two or four a carriage). */
	@Serializable
	data class Place(@Serializable(with = UuidSerializer::class) val train: UUID, val speed: Double, val left: Double, val carriages: List<List<Wheel>>)

	/** To every player: the warp trains' places. */
	@Serializable
	data class Payload(val trains: List<Place>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = receive(this)
	}

	/** Ticks a train's places keep overriding Create's after the last one sent: till its own sync has caught up. */
	private const val HOLD = 20

	/** The trains sent last tick (each gets one more send once it's no longer a warp train: where it stopped). */
	private var sentLast: Set<UUID> = emptySet()

	/** On the client: trains whose places came this way, till what client tick. */
	private val heldUntil = HashMap<UUID, Long>()

	/** Whether [train] (a server's) is sent this way: a warp train under way, or in its tube. */
	private fun isSent(train: Train): Boolean =
		MaglevBogey.isMaglev(train) && (WarpReservations.isWarp(train) || KrasnikovTubes.topSpeed(train) != null)

	/** Each server tick: warp trains' places out to every player (and once more each for those just stopped). */
	fun onServerTick(event: ServerTickEvent.Post) {
		val trains = Create.RAILWAYS.trains
		val sending = trains.values.filter { isSent(it) }.mapTo(HashSet()) { it.id }
		val out = (sending + sentLast).mapNotNull { id -> trains[id]?.let { placeOf(it) } }
		sentLast = sending
		if (out.isNotEmpty()) AstronauticsNetwork.toPlayers(event.server.playerList.players, Payload(out))
	}

	private fun placeOf(train: Train): Place? {
		val carriages = train.carriages.map { carriage ->
			val bogeys = if (carriage.isOnTwoBogeys) listOf(carriage.bogeys.first, carriage.bogeys.second) else listOf(carriage.bogeys.first)
			bogeys.flatMap { bogey ->
				listOf(bogey.leading(), bogey.trailing()).map { point ->
					val node1 = point.node1 ?: return null
					val node2 = point.node2 ?: return null
					Wheel(node1.netId, node2.netId, point.position)
				}
			}
		}
		return Place(train.id, train.speed, train.navigation.distanceToDestination, carriages)
	}

	/** On the client: each train's wheels set where the server has them. */
	private fun receive(payload: Payload) {
		val tick = Minecraft.getInstance().level?.gameTime ?: return
		for ((train1, speed, left, carriages) in payload.trains) {
			val train = CreateClient.RAILWAYS.trains[train1] ?: continue
			val graph = train.graph ?: continue
			if (train.carriages.size != carriages.size) continue
			for ((carriage, wheels) in train.carriages.zip(carriages)) {
				val bogeys = if (carriage.isOnTwoBogeys) listOf(carriage.bogeys.first, carriage.bogeys.second) else listOf(carriage.bogeys.first)
				val points = bogeys.flatMap { listOf(it.leading(), it.trailing()) }
				if (points.size != wheels.size) continue
				for ((point, wheel) in points.zip(wheels)) {
					val node1 = graph.getNode(wheel.node1) ?: continue
					val node2 = graph.getNode(wheel.node2) ?: continue
					val edge = graph.getConnectionsFrom(node1)?.get(node2) ?: continue
					point.node1 = node1
					point.node2 = node2
					point.edge = edge
					point.position = wheel.position
				}
			}
			train.speed = speed
			train.navigation.distanceToDestination = left
			heldUntil[train1] = tick + HOLD
		}
	}

	/** On the client: whether [train]'s places come this way now (Create's own sync ignored: CarriageSyncDataMixin). */
	@JvmStatic
	fun isHeld(train: Train): Boolean {
		val until = heldUntil[train.id] ?: return false
		val tick = Minecraft.getInstance().level?.gameTime ?: return false
		if (tick <= until) return true
		heldUntil.remove(train.id)
		return false
	}
}
