package net.kernelpanicsoft.astronautics.content.warp

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import net.createmod.catnip.math.VecHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.phys.Vec3
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks

class WarpCoilBlock(properties: Properties) : Block(properties), IBE<WarpCoilBlockEntity> {
	init {
		registerDefaultState(stateDefinition.any().setValue(WarpDrive.FORMED, false))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(WarpDrive.FORMED)
	}

	override fun getBlockEntityClass(): Class<WarpCoilBlockEntity> = WarpCoilBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out WarpCoilBlockEntity> = AstronauticsBlocks.WARP_COIL_ENTITY.get()
}

class WarpCoilBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : SmartBlockEntity(type, pos, state) {
	/** The face its value box is on, if it's a drive's control coil. */
	var controlFace: Direction? = null
		private set

	lateinit var setting: ScrollValueBehaviour
		private set

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
		setting = WarpSetting(Component.translatable("create_astronautics.warp_drive.max_warp"), this, ControlFace())
			.between(0, WarpDrive.maxTenths())
			.onlyActiveWhen { controlFace != null }
		setting.value = 10
		behaviours += setting
	}

	/** Made (or unmade) a drive's control coil, its value box on [face]. */
	fun control(face: Direction?) {
		if (face == controlFace) return
		controlFace = face
		sendData()
	}

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		controlFace?.let { tag.putInt("ControlFace", it.get3DDataValue()) }
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		controlFace = if (tag.contains("ControlFace")) Direction.from3DDataValue(tag.getInt("ControlFace")) else null
	}

	/** The value box in the middle of the control face. */
	private inner class ControlFace : ValueBoxTransform.Sided() {
		override fun getSouthLocation(): Vec3 = VecHelper.voxelSpace(8.0, 8.0, 15.5)

		override fun isSideActive(state: BlockState, direction: Direction): Boolean = direction == controlFace

		override fun getLocalOffset(level: LevelAccessor, pos: BlockPos, state: BlockState): Vec3 {
			controlFace?.let { fromSide(it) }
			return super.getLocalOffset(level, pos, state)
		}

		override fun rotate(level: LevelAccessor, pos: BlockPos, state: BlockState, ms: PoseStack) {
			controlFace?.let { fromSide(it) }
			super.rotate(level, pos, state, ms)
		}
	}
}
