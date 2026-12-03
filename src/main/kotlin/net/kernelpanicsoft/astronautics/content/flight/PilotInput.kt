package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.core.Direction
import java.util.UUID
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import dev.nyon.klf.MOD_BUS
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import org.joml.Vector3d

/**
 * A pilot's controls, sent each tick they fly: [move] along the cockpit's right, up and forward (−1..1 each), [turn] as
 * pitch (nose up), yaw (nose right) and roll (right wing down), −1..1 each, and whether the inertial [dampeners] are on.
 * The server turns them into the ship's frame by its cockpit's facing ([Flight.setControls]).
 */
data class PilotInput(val move: Vector3d, val turn: Vector3d, val dampeners: Boolean) : CustomPacketPayload {
	override fun type() = TYPE

	companion object {
		val TYPE = CustomPacketPayload.Type<PilotInput>(CreateAstronautics.id("pilot_input"))

		private val CODEC: StreamCodec<FriendlyByteBuf, PilotInput> = StreamCodec.of(
			{ buf, input ->
				for (v in listOf(input.move, input.turn)) { buf.writeFloat(v.x.toFloat()); buf.writeFloat(v.y.toFloat()); buf.writeFloat(v.z.toFloat()) }
				buf.writeBoolean(input.dampeners)
			},
			{ buf ->
				val move = Vector3d(buf.readFloat().toDouble(), buf.readFloat().toDouble(), buf.readFloat().toDouble())
				val turn = Vector3d(buf.readFloat().toDouble(), buf.readFloat().toDouble(), buf.readFloat().toDouble())
				PilotInput(move, turn, buf.readBoolean())
			},
		)

		fun init() {
			MOD_BUS.addListener(::registerPayloads)
		}

		private fun registerPayloads(event: RegisterPayloadHandlersEvent) {
			event.registrar("1").playToServer(TYPE, CODEC) { input, context ->
				context.enqueueWork { (context.player() as? ServerPlayer)?.let { apply(it, input) } }
			}
		}

		/** The cockpit [player] sits in (its seat on a cockpit block), or null. */
		fun cockpit(player: Player): BlockPos? {
			val seat = player.vehicle as? SeatEntity ?: return null
			val pos = seat.blockPosition()
			return pos.takeIf { player.level().getBlockState(it).block is CockpitBlock }
		}

		/** [input] from [player]: set as their ship's controls, in its frame, if they sit in its cockpit. */
		fun apply(player: ServerPlayer, input: PilotInput) {
			val pos = cockpit(player) ?: return
			val level = player.level()
			(level.getBlockEntity(pos) as? CockpitBlockEntity)?.show(input)
			val ship = shipAt(level, pos) ?: return
			Flight.setControls(ship, toShip(CockpitBlock.forward(level.getBlockState(pos)), input, level.gameTime))
		}

		/** The ship holding [pos], as its id, or null. */
		fun shipAt(level: Level, pos: BlockPos): UUID? {
			val container = SubLevelContainer.getContainer(level) ?: return null
			if (!container.inBounds(pos)) return null
			return container.getPlot(ChunkPos(pos))?.subLevel?.uniqueId
		}

		/** [input] in the frame of a cockpit facing [forward]: moves along its axes, turns about them. */
		fun toShip(forward: Direction, input: PilotInput, tick: Long): Flight.Controls {
			val f = Vector3d(forward.stepX.toDouble(), forward.stepY.toDouble(), forward.stepZ.toDouble())
			val up = Vector3d(0.0, 1.0, 0.0)
			val right = Vector3d(f).cross(up)
			fun clamp(v: Double) = v.coerceIn(-1.0, 1.0)
			val move = Vector3d(right).mul(clamp(input.move.x)).add(Vector3d(up).mul(clamp(input.move.y))).add(Vector3d(f).mul(clamp(input.move.z)))
			// (Nose up: about right; nose right: about down; right wing down: about forward.)
			val turn = Vector3d(right).mul(clamp(input.turn.x)).add(Vector3d(up).mul(-clamp(input.turn.y))).add(Vector3d(f).mul(clamp(input.turn.z)))
			return Flight.Controls(move, turn, input.dampeners, tick)
		}
	}
}
