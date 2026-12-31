package net.kernelpanicsoft.astronautics.content.flight.panel

import dev.ryanhcode.sable.Sable
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.archie.serialization.serializers.SResourceLocation
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.UUID

/**
 * Who has which yoke: click one and it's in your hands (your keys and mouse fly the ship: FlightClient, [PilotInput]) till
 * you click it again, press Escape, go too far from it or it's gone. One pair of hands to a yoke. Kept through a ship's
 * moves from level to level ([carried]).
 */
object Helm {
	/** To the client: it has the yoke of the panel at [pos] (as a long), or none now. */
	@Serializable
	data class Held(val pos: Long?) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onHeld(pos?.let(BlockPos::of))
	}

	/** On the client: what to do with a [Held] (FlightClient). */
	@JvmField
	var onHeld: (BlockPos?) -> Unit = {}

	/** From the client: it lets the yoke go. */
	@Serializable
	data object LetGo : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			(context.player as? ServerPlayer)?.let(::letGo)
		}
	}

	/** From whoever has the yoke: sets one of the ship's controls to [value], or (null) a switch the other way. */
	@Serializable
	data class Set(val channel: SResourceLocation, val value: Float? = null) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = held(player) ?: return
			val channel = ControlChannels.REGISTRY.get(channel) ?: return
			if (channel.kind == ControlChannel.Kind.READING) return
			val to = channel.fit(value ?: (1f - ShipPanels.of(player.level(), at)[channel]))
			ShipPanels.set(player.level(), at, channel, to)
			player.displayClientMessage(channel.told(to), true)
		}
	}

	private class Hold(val level: ResourceKey<Level>, val pos: BlockPos)

	private val holds = HashMap<UUID, Hold>()

	/** How far from it hands reach a yoke (blocks). */
	private const val REACH = 6.0

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { event ->
			for (id in holds.keys.toList()) {
				val player = event.server.playerList.getPlayer(id)
				if (player == null) release(event.server.getLevel(holds.getValue(id).level), id) else if (!reaches(player)) letGo(player)
			}
		}
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { event -> (event.entity as? ServerPlayer)?.let { release(it.serverLevel(), it.uuid) } }
	}

	/** The panel whose yoke [player] has, or null. */
	fun held(player: ServerPlayer): BlockPos? = holds[player.uuid]?.takeIf { it.level == player.level().dimension() }?.pos

	/** [player] takes the yoke at [pos], or lets go of it if they have it. */
	fun take(player: ServerPlayer, pos: BlockPos) {
		if (held(player) == pos) return letGo(player)
		val level = player.serverLevel()
		if (holds.any { (id, hold) -> id != player.uuid && hold.level == level.dimension() && hold.pos == pos }) {
			player.displayClientMessage(Component.translatable("message.astronautics.helm.taken"), true)
			return
		}
		if (holds.containsKey(player.uuid)) release(level, player.uuid)
		hold(player, level, pos)
	}

	private fun hold(player: ServerPlayer, level: ServerLevel, pos: BlockPos) {
		holds[player.uuid] = Hold(level.dimension(), pos.immutable())
		AstronauticsNetwork.toPlayer(player, Held(pos.asLong()))
	}

	fun letGo(player: ServerPlayer) {
		if (!holds.containsKey(player.uuid)) return
		release(player.server.getLevel(holds.getValue(player.uuid).level), player.uuid)
		AstronauticsNetwork.toPlayer(player, Held(null))
	}

	/** Its hands off: the yoke springs back. */
	private fun release(level: ServerLevel?, id: UUID) {
		val hold = holds.remove(id) ?: return
		if (level != null && level.isLoaded(hold.pos)) PilotInput.neutral(level, hold.pos)
	}

	private fun reaches(player: ServerPlayer): Boolean {
		val pos = held(player) ?: return false
		if (!player.isAlive || player.isSpectator) return false
		val level = player.level()
		if ((level.getBlockEntity(pos) as? ControlPanelBlockEntity)?.flies != true) return false
		return near(player, pos)
	}

	/** Whether [player]'s hands reach the panel at [pos]. */
	fun near(player: ServerPlayer, pos: BlockPos): Boolean = Sable.HELPER.distanceSquaredWithSubLevels(player.level(), player.position(), Vec3.atCenterOf(pos)) < REACH * REACH

	/** Those with a yoke on the ship [ship] in [level], and where in its plot it is: before it's moved to another level. */
	fun aboard(level: ServerLevel, ship: UUID): List<Pair<UUID, BlockPos>> =
		holds.filter { (_, hold) -> hold.level == level.dimension() && PilotInput.shipAt(level, hold.pos) == ship }.map { (id, hold) -> id to hold.pos }

	/** A ship moved into [to], its blocks by [shift]: [had] ([aboard]) still have its yokes, if they came with it. */
	fun carried(had: List<Pair<UUID, BlockPos>>, to: ServerLevel, shift: BlockPos) {
		for ((id, was) in had) {
			val player = to.server.playerList.getPlayer(id) ?: continue
			if (player.level() === to) hold(player, to, was.offset(shift)) else letGo(player)
		}
	}
}
