package net.kernelpanicsoft.astronautics.content.survey

import dev.ryanhcode.sable.Sable
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.archie.serialization.serializers.SBlockPos
import net.kernelpanicsoft.astronautics.client.map.SatelliteScreen
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.world.Ores
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape
import java.util.UUID

/** A survey scanner's or GPS transmitter's: which satellite it makes its ship ([id]), whose it is and who else has what it gives; [Satellites] told of it while it's loaded. */
class SatelliteBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(AstronauticsBlocks.SATELLITE_ENTITY.get(), pos, state) {
	val kind get() = (blockState.block as SatelliteBlock).kind
	var id: UUID = UUID.randomUUID()
		private set
	var owner: UUID? = null
		private set
	var ownerName = ""
		private set
	var access = Satellites.Access.CHOSEN
		private set
	var chosen: Map<UUID, String> = emptyMap()
		private set

	fun own(player: Player) { owner = player.uuid; ownerName = player.scoreboardName; setChanged() }

	fun share(access: Satellites.Access, chosen: Map<UUID, String>) { this.access = access; this.chosen = chosen; setChanged(); tell() }

	fun tell() {
		val level = level as? ServerLevel ?: return
		// (A copy of one: a satellite of its own.)
		val other = LOADED[id]
		if (other !== this && other != null && !other.isRemoved && other.level === level && level.getBlockEntity(other.worldPosition) === other) { id = UUID.randomUUID(); setChanged() }
		LOADED[id] = this
		// (One of a constellation's: as that's set.)
		Constellations.settings(level.server, id)?.let { (access, chosen) -> if (access != this.access || chosen != this.chosen) { this.access = access; this.chosen = chosen; setChanged() } }
		Satellites.heard(level.server, id, kind, Sable.HELPER.getContaining(this)?.uniqueId, owner, ownerName, access, chosen)
	}

	override fun setRemoved() {
		super.setRemoved()
		LOADED.remove(id, this)
	}

	override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.saveAdditional(tag, registries)
		tag.putUUID("Satellite", id)
		owner?.let { tag.putUUID("Owner", it) }
		tag.putString("OwnerName", ownerName)
		tag.putString("Access", access.name)
		tag.put("Chosen", ListTag().apply { for ((id, name) in chosen) add(CompoundTag().apply { putUUID("Id", id); putString("Name", name) }) })
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.hasUUID("Satellite")) id = tag.getUUID("Satellite")
		if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner")
		ownerName = tag.getString("OwnerName")
		access = Satellites.Access.entries.firstOrNull { it.name == tag.getString("Access") } ?: Satellites.Access.CHOSEN
		chosen = tag.getList("Chosen", Tag.TAG_COMPOUND.toInt()).associate { (it as CompoundTag).getUUID("Id") to it.getString("Name") }
	}

	private companion object {
		/** Those loaded, by their satellites. */
		val LOADED = HashMap<UUID, SatelliteBlockEntity>()
	}
}

/** A survey scanner or a GPS transmitter ([kind]): a ship with one on it, left in orbit, is a satellite ([Satellites]). Used, it says what it's doing and, by its owner, who has what it gives. */
class SatelliteBlock(val kind: Satellites.Kind, properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP)) }

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING) }
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState = defaultBlockState().setValue(FACING, context.clickedFace)
	override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))
	override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.setValue(FACING, mirror.mirror(state.getValue(FACING)))
	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPES[state.getValue(FACING).ordinal]

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = SatelliteBlockEntity(pos, state)

	override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
		if (level.isClientSide) null else BlockEntityTicker { _, _, _, entity -> if (level.gameTime % 20 == 0L) (entity as? SatelliteBlockEntity)?.tell() }

	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		if (placer is Player) (level.getBlockEntity(pos) as? SatelliteBlockEntity)?.own(placer)
	}

	override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
		(player as? ServerPlayer)?.let { SatelliteBlocks.show(it, pos) }
		return InteractionResult.sidedSuccess(level.isClientSide)
	}

	companion object {
		val FACING = BlockStateProperties.FACING
		private val SHAPES = Direction.entries.map { d ->
			when (d) {
				Direction.UP -> box(1.0, 0.0, 1.0, 15.0, 14.0, 15.0)
				Direction.DOWN -> box(1.0, 2.0, 1.0, 15.0, 16.0, 15.0)
				Direction.NORTH -> box(1.0, 1.0, 2.0, 15.0, 15.0, 16.0)
				Direction.SOUTH -> box(1.0, 1.0, 0.0, 15.0, 15.0, 14.0)
				Direction.WEST -> box(2.0, 1.0, 1.0, 16.0, 15.0, 15.0)
				Direction.EAST -> box(0.0, 1.0, 1.0, 14.0, 15.0, 15.0)
			}
		}
	}
}

/** One's screen (SatelliteScreen) opened and answered. */
object SatelliteBlocks {
	/** Someone who's to be told what a satellite sees, or could be. */
	@Serializable
	data class Someone(@Serializable(with = UuidSerializer::class) val id: UUID, val name: String)

	/**
	 * To a player: the one of [kind] at [pos], [owner]'s ([mine]: to be changed by them), told to [access] and the [chosen] of those it could be ([known]); its
	 * ship in orbit round [over] ("" none), so [high], [share] of that seen (GPS: in sight now), and the [ores] there (GPS: [others] with them that this player has, it too). One of a constellation's ([planned]) is set with that.
	 */
	@Serializable
	data class Show(val pos: SBlockPos, val kind: Satellites.Kind, val owner: String, val mine: Boolean, val access: Satellites.Access, val chosen: List<Someone>, val known: List<Someone>,
			val ship: Boolean, val over: String, val high: Double, val share: Double, val ores: List<Ores.Amount>, val others: Int, val planned: Boolean) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = SatelliteScreen.open(this)
	}

	/** To the server: the scanner at [pos]'s to tell [access] and [chosen]. */
	@Serializable
	data class Set(val pos: SBlockPos, val access: Satellites.Access, val chosen: List<@Serializable(with = UuidSerializer::class) UUID>) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val scanner = near(player, pos) ?: return
			if (!mayChange(player, scanner) || Constellations.settings(player.server, scanner.id) != null) return
			// (Only those it already knows, or who are here now.)
			val all = scanner.chosen + others(player, scanner).associate { it.id to it.name }
			scanner.share(access, chosen.mapNotNull { id -> all[id]?.let { id to it } }.toMap())
		}
	}

	private fun near(player: ServerPlayer, pos: BlockPos): SatelliteBlockEntity? =
		if (player.canInteractWithBlock(pos, 4.0)) player.level().getBlockEntity(pos) as? SatelliteBlockEntity else null

	private fun mayChange(player: ServerPlayer, scanner: SatelliteBlockEntity) = scanner.owner == player.uuid || player.hasPermissions(2)

	private fun others(player: ServerPlayer, scanner: SatelliteBlockEntity) =
		player.server.playerList.players.filter { it.uuid != scanner.owner }.map { Someone(it.uuid, it.scoreboardName) }

	fun show(player: ServerPlayer, pos: BlockPos) {
		val scanner = player.level().getBlockEntity(pos) as? SatelliteBlockEntity ?: return
		// (Put there by nobody: whoever's first to use it's.)
		if (scanner.owner == null) scanner.own(player)
		scanner.tell()
		val satellite = Satellites.data(player.server).satellites[scanner.id]
		val over = satellite?.over
		val galaxy = GalaxyWorld.of(player.server)
		val name = over?.let { galaxy.star(it.star)?.let(galaxy::system)?.body(it.path)?.name } ?: ""
		val chosen = scanner.chosen.map { (id, name) -> Someone(id, name) }
		AstronauticsNetwork.toPlayer(player, Show(pos, scanner.kind, scanner.ownerName, mayChange(player, scanner) && satellite?.plan == null, scanner.access, chosen, (chosen + others(player, scanner)).distinctBy { it.id },
			satellite?.ship != null, name, satellite?.high ?: 0.0, over?.let { satellite.seen[it]?.survey?.share() ?: if (scanner.kind == Satellites.Kind.GPS) Gps.share(player.server, it, satellite.high) else null } ?: 0.0,
			over?.takeIf { it in satellite.seen }?.let { Satellites.ores(player.server, it) } ?: emptyList(), Gps.of(player).count { over != null && it.over == over }, satellite?.plan != null))
	}
}
