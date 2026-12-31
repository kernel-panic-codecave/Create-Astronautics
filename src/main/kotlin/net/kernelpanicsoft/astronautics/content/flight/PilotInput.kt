package net.kernelpanicsoft.astronautics.content.flight

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.network.Vector3dSerializer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import org.joml.Vector3d
import org.joml.Vector3f
import java.util.UUID

/**
 * A pilot's hands, sent each tick they have a yoke ([Helm]): [move] along the panel's right, up and forward (−1..1 each: the
 * RCS jets), [turn] as pitch (nose up), yaw (nose right) and roll (right wing down), −1..1 each, and which way they're
 * pushing the [throttle] (−1..1). The server turns them into the ship's frame by its panel's facing ([Flight.setControls]).
 */
@Serializable
data class PilotInput(
	@Serializable(with = Vector3dSerializer::class) val move: Vector3d,
	@Serializable(with = Vector3dSerializer::class) val turn: Vector3d,
	val throttle: Float = 0f,
) : ServerboundPacket {
	override fun handleOnServer(context: IPacketContext) {
		(context.player as? ServerPlayer)?.let { apply(it, this) }
	}

	companion object {
		/** How much of full the throttle goes in a second, pushed. */
		private const val THROTTLE_RATE = 0.5f

		/** [input] from [player]: set as their ship's controls, in its frame, if they have its yoke. */
		fun apply(player: ServerPlayer, input: PilotInput) {
			val pos = Helm.held(player) ?: return
			val level = player.level()
			val panel = level.getBlockEntity(pos) as? ControlPanelBlockEntity ?: return
			panel.show(Vector3f(clamp(input.turn.x).toFloat(), clamp(input.turn.y).toFloat(), clamp(input.turn.z).toFloat()))
			if (input.throttle != 0f) {
				val throttle = ControlChannels.THROTTLE.get()
				ShipPanels.set(level, pos, throttle, ShipPanels.of(level, pos)[throttle] + clamp(input.throttle.toDouble()).toFloat() * THROTTLE_RATE / 20f)
			}
			val ship = shipAt(level, pos) ?: return
			Flight.setControls(ship, toShip(ControlPanelBlock.forward(level.getBlockState(pos)), input, level.gameTime))
		}

		/** Hands off the yoke at [pos]. */
		fun neutral(level: Level, pos: BlockPos) {
			(level.getBlockEntity(pos) as? ControlPanelBlockEntity)?.show(Vector3f())
			shipAt(level, pos)?.let(Flight::letGo)
		}

		/** The ship holding [pos], as its id, or null. */
		fun shipAt(level: Level, pos: BlockPos): UUID? {
			val container = SubLevelContainer.getContainer(level) ?: return null
			if (!container.inBounds(pos)) return null
			return container.getPlot(ChunkPos(pos))?.subLevel?.uniqueId
		}

		private fun clamp(v: Double) = if (v.isNaN()) 0.0 else v.coerceIn(-1.0, 1.0)

		/** [input] in the frame of a panel facing [forward]: moves along its axes, turns about them. */
		fun toShip(forward: Direction, input: PilotInput, tick: Long): Flight.Controls {
			val f = Vector3d(forward.stepX.toDouble(), forward.stepY.toDouble(), forward.stepZ.toDouble())
			val up = Vector3d(0.0, 1.0, 0.0)
			val right = Vector3d(f).cross(up)
			val move = Vector3d(right).mul(clamp(input.move.x)).add(Vector3d(up).mul(clamp(input.move.y))).add(Vector3d(f).mul(clamp(input.move.z)))
			// (Nose up: about right; nose right: about down; right wing down: about forward.)
			val turn = Vector3d(right).mul(clamp(input.turn.x)).add(Vector3d(up).mul(-clamp(input.turn.y))).add(Vector3d(f).mul(clamp(input.turn.z)))
			return Flight.Controls(move, turn, tick)
		}
	}
}
