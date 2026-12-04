package net.kernelpanicsoft.astronautics.client.krasnikov

import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovNetworks
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovWarpControl
import net.kernelpanicsoft.astronautics.content.warp.WarpSetting
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component

/**
 * Create's value board for a Krasnikov network's warp factor (KrasnikovWarpControl): no block entity behind it (straight
 * track has none), so let go it sends the warp chosen to the server itself.
 */
class KrasnikovWarpScreen(private val track: BlockPos, tenths: Int) : ValueSettingsScreen(
	track,
	WarpSetting.board(Component.translatable("create_astronautics.krasnikov_track.warp"), KrasnikovNetworks.MAX_TENTHS),
	ValueSettingsBehaviour.ValueSettings(0, tenths),
	{},
	0,
) {
	override fun saveAndClose(pMouseX: Double, pMouseY: Double) {
		val chosen = getClosestCoordinate(pMouseX.toInt(), pMouseY.toInt())
		AstronauticsNetwork.toServer(KrasnikovWarpControl.Set(track, chosen.value()))
		onClose()
	}

	companion object {
		/** Opens the board for the network of the track at [pos], now at [tenths] of warp. */
		fun open(pos: BlockPos, tenths: Int) {
			Minecraft.getInstance().setScreen(KrasnikovWarpScreen(pos, tenths))
		}
	}
}
