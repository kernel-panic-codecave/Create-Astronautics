package net.kernelpanicsoft.astronautics.content.krasnikov

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.serialization.serializers.SBlockPos
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import com.simibubi.create.AllItems
import com.simibubi.create.content.trains.track.ITrackBlock
import net.kernelpanicsoft.astronautics.client.krasnikov.KrasnikovWarpScreen
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.kernelpanicsoft.astronautics.content.maglev.Maglev
import net.kernelpanicsoft.astronautics.content.warp.WarpSetting

/**
 * Setting a Krasnikov network's warp factor (KrasnikovNetworks) with a wrench: right-clicking any of its track opens
 * Create's value board (held and dragged across, let go on the warp wanted), at the network's warp now (asked of the
 * server, which alone keeps the networks); let go, the server sets it for the whole network.
 */
object KrasnikovWarpControl {
	/** Client to server: the network of the Krasnikov track at [pos], its warp please. */
	@Serializable
	data class Ask(val pos: SBlockPos) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			if (!near(player, pos)) return
			val tenths = KrasnikovNetworks.tenthsAt(player.level(), pos) ?: return
			AstronauticsNetwork.toPlayer(player, Show(pos, tenths))
		}
	}

	/** Server to client: the network of the track at [pos] runs at [tenths] of warp: open the board there. */
	@Serializable
	data class Show(val pos: SBlockPos, val tenths: Int) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = KrasnikovWarpScreen.open(pos, tenths)
	}

	/** Client to server: set the network of the track at [pos] to [tenths] of warp. */
	@Serializable
	data class Set(val pos: SBlockPos, val tenths: Int) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			(context.player as? ServerPlayer)?.let { set(it, pos, tenths) }
		}
	}

	/** How far (blocks) a player may be from the track they set. */
	private const val REACH = 8.0

	/** The lowest warp a network may be set to, in tenths: light speed (slower is no Krasnikov tube at all). */
	const val MIN_TENTHS = 10

	private fun near(player: Player, pos: BlockPos): Boolean =
		isKrasnikov(player.level(), pos) && player.position().distanceTo(pos.center) <= REACH

	private fun isKrasnikov(level: Level, pos: BlockPos): Boolean = (level.getBlockState(pos).block as? ITrackBlock)?.material === Maglev.KRASNIKOV

	/** Sets the network of the Krasnikov track at [pos] to [tenths] of warp, for [player] (if they're by it), and tells them. */
	fun set(player: ServerPlayer, pos: BlockPos, tenths: Int) {
		if (!near(player, pos)) return
		val clamped = tenths.coerceIn(MIN_TENTHS, KrasnikovNetworks.MAX_TENTHS)
		KrasnikovNetworks.setAt(player.level(), pos, clamped)
		player.displayClientMessage(Component.translatable("create_astronautics.krasnikov_track.warp_set", WarpSetting.format(clamped)), true)
	}

	/** A right-click on a block: on Krasnikov track with a wrench (not sneaking: that's Create's own), the warp board. */
	fun onRightClick(event: PlayerInteractEvent.RightClickBlock) {
		val player = event.entity
		if (player.isShiftKeyDown || !AllItems.WRENCH.isIn(event.itemStack) || !isKrasnikov(event.level, event.pos)) return
		event.isCanceled = true
		event.cancellationResult = InteractionResult.SUCCESS
		if (event.level.isClientSide) AstronauticsNetwork.toServer(Ask(event.pos))
	}
}
