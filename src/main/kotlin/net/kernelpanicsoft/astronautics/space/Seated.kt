package net.kernelpanicsoft.astronautics.space

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import java.util.UUID

/**
 * Ships moved from one level to another whole (Aeronautics' move), whoever's in a seat aboard still in it: their seat's
 * entity goes with the ship's old blocks, and the move only sits them down again half a second on, on foot meanwhile; here
 * it's at once, before anything's told of it. One it can't be done for yet (the seat's block still to come) is left to the
 * move's own later tries. A player's look is their seat's, along the ship's axes; standing up and sitting down turn it into the
 * level's and back (Sable), by the ship as it was and as it is, turned: so a player's client is told to keep it ([Kept]).
 */
object Seated {
	/** To the client: its player was carried into [level] in their seat: their look aboard as it was. */
	@Serializable
	data class Kept(val level: SResourceLocation) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onKept(this)
	}

	/** On the client: what to do with a [Kept] (SeatedLook). */
	@JvmField
	var onKept: (Kept) -> Unit = {}

	/** [ship] from [from] into [to] at [at], turned [turn], moving [velocity]: what Aeronautics' own move gives (null: it stayed). */
	fun move(ship: ServerSubLevel, from: ServerLevel, to: ServerLevel, at: Vec3, turn: Quaterniond?, velocity: IPSableBridge.Velocity): IPSableBridge.Moved? {
		val seated = seated(from, ship)
		val flown = Helm.aboard(from, ship.uniqueId)
		val moved = IPSableBridge.moveThroughPortal(ship, from, to, at, turn, velocity) ?: return null
		for ((id, was) in seated) {
			val rider = to.getEntity(id) ?: continue
			val seat = was.offset(moved.shift())
			if (rider.isPassenger || to.getBlockState(seat).block !is SeatBlock || SeatBlock.isSeatOccupied(to, seat)) continue
			SeatBlock.sitDown(to, seat, rider)
			if (rider is ServerPlayer && rider.isPassenger) AstronauticsNetwork.toPlayer(rider, Kept(to.dimension().location()))
			if (!rider.isPassenger) CreateAstronautics.LOGGER.warn("Crossing: {} couldn't be sat back down at {}", rider.scoreboardName, seat)
		}
		Helm.carried(flown, to, moved.shift())
		return moved
	}

	/** Who's in one of [ship]'s seats, and where in its plot it is. */
	private fun seated(level: ServerLevel, ship: ServerSubLevel): List<Pair<UUID, BlockPos>> = level.allEntities.mapNotNull { rider ->
		val seat = rider.vehicle as? SeatEntity ?: return@mapNotNull null
		if (Sable.HELPER.getContaining(level, seat.x, seat.z)?.uniqueId != ship.uniqueId) null else rider.uuid to seat.blockPosition()
	}
}
