package net.kernelpanicsoft.astronautics.content.flight.panel

import com.mojang.serialization.MapCodec
import com.simibubi.create.AllItems
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Copycat
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.StairsShape
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import org.joml.Vector3f
import java.util.concurrent.ConcurrentHashMap

/**
 * A control panel's state: the modules fitted to it, the ship's settings as it knows them ([ShipPanels]), and which way
 * whoever has its yoke is turning ([turn]: as PilotInput's), sent to clients for the yoke to show.
 */
class ControlPanelBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.CONTROL_PANEL_ENTITY.get(), pos, state) {
	/** Its modules: another list each time they change (what's drawn is kept by it). */
	var modules: List<FittedModule> = emptyList()
		private set
	var settings = ShipSettings()
		private set
	val turn = Vector3f()

	override fun addTo(parts: ShipParts) {
		parts.panels += this
	}

	/** What's on one of its slots, and the panel that has it: this, or the one at its left, for a wide module across the two. */
	class Found(val panel: ControlPanelBlockEntity, val fitted: FittedModule)

	fun on(slot: PanelSlot): Found? {
		modules.firstOrNull { it.slot == slot }?.let { return Found(this, it) }
		val left = PanelSlots.beside(level ?: return null, blockPos, blockState, slot, false) ?: return null
		val panel = if (left.pos == blockPos) this else level!!.getBlockEntity(left.pos) as? ControlPanelBlockEntity ?: return null
		return panel.modules.firstOrNull { it.wide && it.slot == left.slot }?.let { Found(panel, it) }
	}

	/** Whether it has a yoke to fly by. */
	val flies: Boolean get() = modules.any { it.module is YokeModule }

	fun fit(module: FittedModule) {
		modules = modules.filter { it.slot != module.slot } + module
		changed()
	}

	fun take(module: FittedModule) {
		modules = modules - module
		changed()
	}

	/** Its ship's settings now. */
	fun adopt(settings: ShipSettings) {
		this.settings = settings
		changed()
	}

	/** Which way its yoke's turned (server); clients told when it's moved a twentieth. */
	fun show(turn: Vector3f) {
		if (turn.distance(this.turn) < 0.05f && (turn.lengthSquared() > 0f || this.turn.lengthSquared() == 0f)) return
		this.turn.set(turn)
		tell()
	}

	private fun changed() {
		setChanged()
		tell()
	}

	private fun tell() {
		level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
	}

	private fun write(tag: CompoundTag) {
		tag.put("modules", ListTag().also { all -> modules.forEach { all.add(it.save()) } })
		tag.put("settings", settings.save())
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		write(tag)
		tag.putFloat("tx", turn.x); tag.putFloat("ty", turn.y); tag.putFloat("tz", turn.z)
	}

	override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.saveAdditional(tag, registries)
		write(tag)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("modules")) {
			val saved = tag.getList("modules", Tag.TAG_COMPOUND.toInt())
			// (The same as they were: the same list, so nothing's drawn anew.)
			if (saved != ListTag().also { all -> modules.forEach { all.add(it.save()) } }) modules = saved.mapNotNull { FittedModule.load(it as CompoundTag) }
		}
		if (tag.contains("settings")) settings = ShipSettings.load(tag.getCompound("settings"))
		turn.set(tag.getFloat("tx"), tag.getFloat("ty"), tag.getFloat("tz"))
	}
}

/**
 * A control panel: a sloping desk on the half of its block away from whoever sits at it ([FACING] the way they look), its
 * slots taking modules ([ControlModule]) as they're used on them. Panels side by side turn corners as stairs do ([SHAPE]);
 * one won't turn if a module on it would lose its place. A wide module may go across two panels, never on a corner's middle.
 */
class ControlPanelBlock(properties: BlockBehaviour.Properties) : HorizontalDirectionalBlock(properties), EntityBlock {
	init {
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(SHAPE, StairsShape.STRAIGHT))
	}

	override fun codec(): MapCodec<ControlPanelBlock> = CODEC

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(FACING, SHAPE)
	}

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = ControlPanelBlockEntity(pos, state)

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	// --- Its shape ---

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
		val state = defaultBlockState().setValue(FACING, context.horizontalDirection)
		return state.setValue(SHAPE, shape(state, context.level, context.clickedPos))
	}

	override fun updateShape(state: BlockState, way: Direction, neighbour: BlockState, level: LevelAccessor, pos: BlockPos, from: BlockPos): BlockState {
		if (!way.axis.isHorizontal) return super.updateShape(state, way, neighbour, level, pos, from)
		val shape = shape(state, level, pos)
		val panel = level.getBlockEntity(pos) as? ControlPanelBlockEntity
		return if (panel != null && !keeps(panel, state.getValue(SHAPE), shape)) state else state.setValue(SHAPE, shape)
	}

	/** Whether everything on [panel] has its place still as it goes from [was] to [shape]. */
	private fun keeps(panel: ControlPanelBlockEntity, was: StairsShape, shape: StairsShape): Boolean = PanelSlots.places(was).all { before ->
		val fitted = panel.on(before.slot)?.fitted ?: return@all true
		val after = PanelSlots.place(shape, before.slot) ?: return@all false
		!fitted.wide || after.top == before.top && after.turn == before.turn
	}

	/** Which corner it turns, by its neighbours: a stair's rule. */
	private fun shape(state: BlockState, level: BlockGetter, pos: BlockPos): StairsShape {
		val facing = state.getValue(FACING)
		val ahead = level.getBlockState(pos.relative(facing))
		if (ahead.block is ControlPanelBlock) {
			val its = ahead.getValue(FACING)
			if (its.axis != facing.axis && free(state, level, pos, its.opposite)) return if (its == facing.counterClockWise) StairsShape.OUTER_LEFT else StairsShape.OUTER_RIGHT
		}
		val behind = level.getBlockState(pos.relative(facing.opposite))
		if (behind.block is ControlPanelBlock) {
			val its = behind.getValue(FACING)
			if (its.axis != facing.axis && free(state, level, pos, its)) return if (its == facing.counterClockWise) StairsShape.INNER_LEFT else StairsShape.INNER_RIGHT
		}
		return StairsShape.STRAIGHT
	}

	private fun free(state: BlockState, level: BlockGetter, pos: BlockPos, way: Direction): Boolean {
		val there = level.getBlockState(pos.relative(way))
		return there.block !is ControlPanelBlock || there.getValue(FACING) != state.getValue(FACING)
	}

	override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

	override fun mirror(state: BlockState, mirror: Mirror): BlockState {
		if (mirror == Mirror.NONE) return state
		return state.setValue(FACING, mirror.mirror(state.getValue(FACING))).setValue(SHAPE, when (state.getValue(SHAPE)) {
			StairsShape.INNER_LEFT -> StairsShape.INNER_RIGHT
			StairsShape.INNER_RIGHT -> StairsShape.INNER_LEFT
			StairsShape.OUTER_LEFT -> StairsShape.OUTER_RIGHT
			StairsShape.OUTER_RIGHT -> StairsShape.OUTER_LEFT
			else -> StairsShape.STRAIGHT
		})
	}

	override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = OUTLINES.computeIfAbsent(state) {
		PanelSlots.outline(it.getValue(FACING), it.getValue(SHAPE))
	}

	// (What stands up from it's there to click on.)
	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
		var all = getCollisionShape(state, level, pos, context)
		val panel = level.getBlockEntity(pos) as? ControlPanelBlockEntity ?: return all
		for (place in PanelSlots.places(state.getValue(SHAPE))) {
			val found = panel.on(place.slot) ?: continue
			val tall = found.fitted.module?.tall?.toDouble() ?: continue
			if (tall <= 0) continue
			// (Of a wide one, the half that's here.)
			val left = found.panel === panel && found.fitted.slot == place.slot
			all = Shapes.or(all, PanelSlots.standing(state.getValue(FACING), place, if (found.fitted.wide && !left) -4.0 else -3.0, if (found.fitted.wide && left) 4.0 else 3.0, tall))
		}
		return all
	}

	override fun useShapeForLightOcclusion(state: BlockState): Boolean = true

	// --- Used ---

	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		if (!level.isClientSide) ShipPanels.of(level, pos)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) {
			Copycat.dropStyle(level, pos)
			// (A wide one half on it comes off the panel beside it.)
			(level.getBlockEntity(pos) as? ControlPanelBlockEntity)?.let { panel ->
				for (found in PanelSlots.places(state.getValue(SHAPE)).mapNotNull { panel.on(it.slot) }.distinctBy { it.fitted }) {
					popResource(level, pos, found.fitted.stack())
					if (found.panel !== panel) found.panel.take(found.fitted)
				}
			}
		}
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
		val panel = level.getBlockEntity(pos) as? ControlPanelBlockEntity ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
		val shape = state.getValue(SHAPE)
		val done = ItemInteractionResult.sidedSuccess(level.isClientSide)
		// (Just inside the face that was clicked, in its own frame.)
		val (x, z) = PanelSlots.own(state.getValue(FACING), hit.location.x - pos.x - hit.direction.stepX * 0.01, hit.location.z - pos.z - hit.direction.stepZ * 0.01)
		val slot = PanelSlots.at(shape, x, z)
		val found = slot?.let(panel::on)
		val fitted = found?.fitted
		(stack.item as? ControlModuleItem)?.let { item ->
			val room = slot?.let { room(level, panel, item.module, it, PanelSlots.local(shape, it, false, x, z).first > 0) }
			if (room == null) {
				if (!level.isClientSide) player.displayClientMessage(Component.translatable(if (item.module.wide) "message.astronautics.panel.no_room_wide" else "message.astronautics.panel.no_room"), true)
				return done
			}
			if (!level.isClientSide) {
				room.first.fit(FittedModule(room.second, item.module))
				if (!player.isCreative) stack.shrink(1)
				level.playSound(null, pos, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.7f, 1.2f)
			}
			return done
		}
		if (AllItems.WRENCH.isIn(stack)) {
			if (found == null || fitted == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
			if (!level.isClientSide) {
				found.panel.take(fitted)
				if (!player.isCreative || player.inventory.countItem(fitted.stack().item) == 0) player.inventory.placeItemBackInInventory(fitted.stack())
				level.playSound(null, pos, SoundEvents.METAL_BREAK, SoundSource.BLOCKS, 0.7f, 1.2f)
			}
			return done
		}
		if (stack.item is BlockItem) Copycat.use(stack, level, pos, player, hand)?.let { return it }
		val module = fitted?.module
		if (found != null && fitted != null && module != null) {
			// (Where on it, by the panel that has it.)
			val (its, at) = found.panel.blockState to found.panel.blockPos
			val (hx, hz) = PanelSlots.own(its.getValue(FACING), hit.location.x - at.x - hit.direction.stepX * 0.01, hit.location.z - at.z - hit.direction.stepZ * 0.01)
			val (mx, mz) = PanelSlots.local(its.getValue(SHAPE), fitted.slot, fitted.wide, hx, hz)
			val area = module.area(mx, mz)
			if (player.isShiftKeyDown) {
				if (!stack.isEmpty || area < 0) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
				val next = fitted.next(area) ?: return done
				if (!level.isClientSide) {
					found.panel.fit(next)
					player.displayClientMessage(Component.translatable("message.astronautics.panel.bound", ControlChannel.name(next.channels[area])), true)
					level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 1.4f)
				}
				return done
			}
			if (level.isClientSide) module.clicked(found.panel, fitted, hit.location)
			if (level is ServerLevel && player is ServerPlayer) module.use(ModuleUse(player, level, at, fitted, area, mx, mz))
			return done
		}
		return Copycat.use(stack, level, pos, player, hand) ?: super.useItemOn(stack, state, level, pos, player, hand, hit)
	}

	/**
	 * Where [module] would go, used on [slot] of [panel] (its [right] half, or its left): the panel that'd have it, and its slot
	 * there; null if there's no room. A wide one goes across to the next slot on the side it was used on, or else on the other.
	 */
	private fun room(level: Level, panel: ControlPanelBlockEntity, module: ControlModule, slot: PanelSlot, right: Boolean): Pair<ControlPanelBlockEntity, PanelSlot>? {
		if (panel.on(slot) != null) return null
		if (!module.wide) return panel to slot
		for (onRight in listOf(right, !right)) {
			val beside = PanelSlots.beside(level, panel.blockPos, panel.blockState, slot, onRight) ?: continue
			val other = level.getBlockEntity(beside.pos) as? ControlPanelBlockEntity ?: continue
			if (other.on(beside.slot) == null) return if (onRight) panel to slot else other to beside.slot
		}
		return null
	}

	companion object {
		val CODEC: MapCodec<ControlPanelBlock> = simpleCodec(::ControlPanelBlock)
		val FACING = BlockStateProperties.HORIZONTAL_FACING
		val SHAPE: EnumProperty<StairsShape> = BlockStateProperties.STAIRS_SHAPE

		/** The way whoever sits at it looks: its ship's forward. */
		fun forward(state: BlockState): Direction = state.getValue(FACING)

		private val OUTLINES = ConcurrentHashMap<BlockState, VoxelShape>()
	}
}
