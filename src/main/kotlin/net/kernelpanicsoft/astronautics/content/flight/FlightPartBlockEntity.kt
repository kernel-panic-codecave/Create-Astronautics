package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.nbt.NbtUtils
import net.minecraft.core.registries.Registries
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState

/** A block entity that's part of a ship's flight: it adds itself to its ship's [ShipParts], each kind its own way; known to [Flight] while it's loaded. */
interface FlightPart {
	fun addTo(parts: ShipParts) {}
}

/**
 * A part of a ship's flight (thruster, gyroscope, control panel): known to [Flight] while it's loaded, so the ship it's on
 * finds it each physics step. Its casing may be styled as another block ([material], Copycat: drawn in its texture),
 * kept and sent to clients with each part's own state ([writeSynced]).
 */
open class FlightPartBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : BlockEntity(type, pos, state), FlightPart {
	/** The block its casing is styled as, or null (its own metal). */
	var material: BlockState? = null
		private set

	/** Styles its casing as [state] (null: its own metal again); clients told. */
	fun style(state: BlockState?) {
		material = state
		setChanged()
		level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
	}

	/** What clients are sent of it: its style; each part adds its own. */
	protected open fun writeSynced(tag: CompoundTag) {
		tag.putBoolean("styled", material != null)
		material?.let { tag.put("material", NbtUtils.writeBlockState(it)) }
	}

	override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = CompoundTag().also(::writeSynced)

	override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

	override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.saveAdditional(tag, registries)
		tag.putBoolean("styled", material != null)
		material?.let { tag.put("material", NbtUtils.writeBlockState(it)) }
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("styled")) {
			material = if (tag.getBoolean("styled")) NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("material")) else null
		}
	}

	override fun onLoad() {
		super.onLoad()
		level?.let { Flight.load(it, worldPosition) }
	}

	override fun setRemoved() {
		super.setRemoved()
		level?.let { Flight.unload(it, worldPosition) }
	}
}
