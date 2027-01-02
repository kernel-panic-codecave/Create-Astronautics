package net.kernelpanicsoft.astronautics.content

import com.simibubi.create.content.decoration.encasing.CasingBlock
import com.simibubi.create.content.trains.track.TrackBlock
import com.simibubi.create.content.trains.track.TrackBlockItem
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDriveBlock
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDriveBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.CompactAntigravityDriveBlock
import net.kernelpanicsoft.astronautics.content.gravity.GravityGeneratorBlock
import net.kernelpanicsoft.astronautics.content.gravity.GravityGeneratorBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.BoundingBlock
import net.kernelpanicsoft.astronautics.content.flight.BoundingBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.MultiblockItem
import net.kernelpanicsoft.astronautics.content.flight.HelmSeatBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ImpulseEngineBlock
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ThrusterKind
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Rarity
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.material.PushReaction
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.registries.DeferredBlock
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredItem
import net.neoforged.neoforge.registries.DeferredRegister
import net.neoforged.neoforge.registries.RegisterEvent
import net.kernelpanicsoft.astronautics.content.krasnikov.KrasnikovTubes
import net.kernelpanicsoft.astronautics.content.maglev.Maglev
import net.kernelpanicsoft.astronautics.content.maglev.MaglevBogey
import net.kernelpanicsoft.astronautics.content.maglev.MaglevBogeyBlock
import net.kernelpanicsoft.astronautics.content.maglev.MaglevBogeyBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.Synchrotron
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronCavityBlock
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronCavityBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.RingPartItem
import net.kernelpanicsoft.astronautics.content.synchrotron.RingItem
import net.kernelpanicsoft.astronautics.content.synchrotron.BeamLineItem
import net.kernelpanicsoft.astronautics.content.synchrotron.Accelerator
import net.kernelpanicsoft.astronautics.content.synchrotron.AcceleratorChamberBlock
import net.kernelpanicsoft.astronautics.content.synchrotron.AcceleratorChamberBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.AcceleratorRingBlock
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronChamberBlock
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronChamberBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronRingBlock
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlock
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlockEntity
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.content.warp.WarpCoilBlock
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlock
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive

/** The mod's blocks, their items, and its creative tab. */
object AstronauticsBlocks {
	private val BLOCKS = DeferredRegister.createBlocks(CreateAstronautics.MOD_ID)
	private val ITEMS = DeferredRegister.createItems(CreateAstronautics.MOD_ID)
	private val TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CreateAstronautics.MOD_ID)
	private val BLOCK_ENTITY_TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateAstronautics.MOD_ID)

	/** Maglev track ([Maglev]): Create's track, magnetic; only maglev bogeys run on it. */
	val MAGLEV_TRACK: DeferredBlock<TrackBlock> = BLOCKS.register("maglev_track") { ->
		Maglev.MATERIAL.createBlock(
			BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(0.8f).sound(SoundType.METAL)
				.noOcclusion().forceSolidOn(),
		)
	}

	/** Krasnikov track ([KrasnikovTubes]): maglev track carrying a Krasnikov tube. */
	val KRASNIKOV_TRACK: DeferredBlock<TrackBlock> = BLOCKS.register("krasnikov_track") { ->
		Maglev.KRASNIKOV.createBlock(
			BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).strength(0.8f).sound(SoundType.METAL)
				.noOcclusion().forceSolidOn().lightLevel { 4 },
		)
	}
	val KRASNIKOV_TRACK_ITEM: DeferredItem<TrackBlockItem> = ITEMS.register("krasnikov_track") { -> TrackBlockItem(KRASNIKOV_TRACK.get(), Item.Properties()) }

	/** Maglev bogey ([MaglevBogeyBlock]): no item, laid with a train casing as Create's are. */
	val MAGLEV_BOGEY: DeferredBlock<MaglevBogeyBlock> = BLOCKS.register("maglev_bogey") { ->
		MaglevBogeyBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion())
	}

	val MAGLEV_BOGEY_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<MaglevBogeyBlockEntity>> = BLOCK_ENTITY_TYPES.register("maglev_bogey") { ->
		BlockEntityType.Builder.of({ pos, state -> MaglevBogeyBlockEntity(MAGLEV_BOGEY_ENTITY.get(), pos, state) }, MAGLEV_BOGEY.get()).build(null)
	}

	/** The warp drive ([WarpDrive]): its core, and the coils that are built over and under it; and the drive that's one block. */
	val WARP_CORE: DeferredBlock<WarpCoreBlock> = BLOCKS.register("warp_core") { ->
		WarpCoreBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(5.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).requiresCorrectToolForDrops().noOcclusion()
			// (No brighter: its whole look is lit at least as its own block is, and casings lit at 15 look to glow under a shader pack.)
			.lightLevel { if (it.getValue(WarpDrive.TIER) > 0) 9 else 5 }, false)
	}
	val COMPACT_WARP_DRIVE: DeferredBlock<WarpCoreBlock> = BLOCKS.register("compact_warp_drive") { ->
		WarpCoreBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(5.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).requiresCorrectToolForDrops().noOcclusion()
			.lightLevel { 12 }, true)
	}
	val WARP_COIL: DeferredBlock<WarpCoilBlock> = BLOCKS.register("warp_coil") { ->
		WarpCoilBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).requiresCorrectToolForDrops().noOcclusion()
			.lightLevel { if (it.getValue(WarpDrive.FORMED)) 5 else 0 })
	}
	val WARP_CORE_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<WarpCoreBlockEntity>> = BLOCK_ENTITY_TYPES.register("warp_core") { ->
		BlockEntityType.Builder.of({ pos, state -> WarpCoreBlockEntity(WARP_CORE_ENTITY.get(), pos, state) }, WARP_CORE.get(), COMPACT_WARP_DRIVE.get()).build(null)
	}
	/** Dry clay ([DryClayBlock]): clay dried out on rust worlds; wetted, clay again. */
	val DRY_CLAY: DeferredBlock<DryClayBlock> = BLOCKS.register("dry_clay") { ->
		DryClayBlock(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_WHITE).strength(0.8f).sound(SoundType.PACKED_MUD))
	}
	val DRY_CLAY_ITEM = ITEMS.register("dry_clay") { -> BlockItem(DRY_CLAY.get(), Item.Properties()) }

	/** A thermal vent ([ThermalVentBlock]), on the beds of hot springs and sulfur lakes. */
	val THERMAL_VENT: DeferredBlock<ThermalVentBlock> = BLOCKS.register("thermal_vent") { ->
		ThermalVentBlock(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_GRAY).strength(1.0f, 3.0f).requiresCorrectToolForDrops().sound(SoundType.TUFF).lightLevel { 3 })
	}
	val THERMAL_VENT_ITEM = ITEMS.register("thermal_vent") { -> BlockItem(THERMAL_VENT.get(), Item.Properties()) }

	/**
	 * Regolith: rock broken to dust by ages of impacts, on worlds with little or no air. Grey on an airless world's highlands, dark
	 * over its old lava, pale where a crater's fresh, red on a rusted world. It packs under its own weight, so it doesn't fall.
	 */
	val REGOLITH = regolith("regolith", MapColor.STONE)
	val DARK_REGOLITH = regolith("dark_regolith", MapColor.DEEPSLATE)
	val PALE_REGOLITH = regolith("pale_regolith", MapColor.QUARTZ)
	val RED_REGOLITH = regolith("red_regolith", MapColor.COLOR_ORANGE)
	val REGOLITH_ITEMS = listOf(REGOLITH, DARK_REGOLITH, PALE_REGOLITH, RED_REGOLITH).map { block ->
		ITEMS.register(block.id.path) { -> BlockItem(block.get(), Item.Properties()) }
	}

	private fun regolith(name: String, color: MapColor): DeferredBlock<Block> = BLOCKS.register(name) { ->
		Block(BlockBehaviour.Properties.of().mapColor(color).strength(0.5f).sound(SoundType.SAND))
	}

	/**
	 * Inconel, an alloy that stands great heat (3 nickel, 1 chromium, 1 iron, superheated): what flight parts are made of. Its
	 * casing: dark plate framed in it, joined face to face as Create's are (AstronauticsClient). Nickel's dug, on Earth and, by how
	 * rich each is in it, on planets (Ores); chromium's crushed out of scorchia.
	 */
	val INCONEL_BLOCK = metal("inconel_block", MapColor.TERRACOTTA_WHITE)
	val INCONEL_CASING: DeferredBlock<CasingBlock> = BLOCKS.register("inconel_casing") { ->
		CasingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK))
	}
	val NICKEL_BLOCK = metal("nickel_block", MapColor.SAND)
	val CHROMIUM_BLOCK = metal("chromium_block", MapColor.COLOR_LIGHT_BLUE)
	val RAW_NICKEL_BLOCK = metal("raw_nickel_block", MapColor.SAND, SoundType.STONE)
	val NICKEL_ORE = metal("nickel_ore", MapColor.STONE, SoundType.STONE, 3.0f, 3.0f)
	val DEEPSLATE_NICKEL_ORE = metal("deepslate_nickel_ore", MapColor.DEEPSLATE, SoundType.DEEPSLATE, 4.5f, 3.0f)

	/**
	 * Aresite, a natural superconductor: dug on Mars, and on the few other worlds that what colliding neutron stars throw out fell on
	 * as they formed (Body.richness). Pure it floats over a magnet; doped with zinc it's held there, and carries what big coils need.
	 */
	val ARESITE_ORE = metal("aresite_ore", MapColor.STONE, SoundType.STONE, 5.0f, 6.0f)
	val DEEPSLATE_ARESITE_ORE = metal("deepslate_aresite_ore", MapColor.DEEPSLATE, SoundType.DEEPSLATE, 6.5f, 6.0f)
	val ARESITE_BLOCK = metal("aresite_block", MapColor.COLOR_BLUE, SoundType.NETHERITE_BLOCK)
	val METAL_ITEMS: List<DeferredItem<out Item>> = listOf(NICKEL_ORE, DEEPSLATE_NICKEL_ORE, RAW_NICKEL_BLOCK, NICKEL_BLOCK, CHROMIUM_BLOCK, INCONEL_BLOCK, INCONEL_CASING, ARESITE_ORE, DEEPSLATE_ARESITE_ORE, ARESITE_BLOCK).map { block ->
		ITEMS.register(block.id.path) { -> BlockItem(block.get(), Item.Properties()) }
	} + listOf("raw_nickel", "nickel_ingot", "nickel_nugget", "crushed_raw_chromium", "chromium_ingot", "chromium_nugget", "inconel_ingot", "inconel_nugget", "inconel_sheet", "aresite", "doped_aresite").map { name ->
		ITEMS.register(name) { -> Item(Item.Properties()) }
	}

	private fun metal(name: String, color: MapColor, sound: SoundType = SoundType.METAL, hardness: Float = 5.0f, resistance: Float = 6.0f): DeferredBlock<Block> = BLOCKS.register(name) { ->
		Block(BlockBehaviour.Properties.of().mapColor(color).strength(hardness, resistance).sound(sound).requiresCorrectToolForDrops())
	}

	val WARP_CORE_ITEM = ITEMS.register("warp_core") { -> BlockItem(WARP_CORE.get(), Item.Properties()) }
	val WARP_COIL_ITEM = ITEMS.register("warp_coil") { -> BlockItem(WARP_COIL.get(), Item.Properties()) }

	val COMPACT_WARP_DRIVE_ITEM = ITEMS.register("compact_warp_drive") { -> BlockItem(COMPACT_WARP_DRIVE.get(), Item.Properties()) }

	/** The synchrotron ([Synchrotron]): its chamber, what its ring passes through, and the cavities in that; and what the ring's laid with. */
	val SYNCHROTRON_CHAMBER: DeferredBlock<SynchrotronChamberBlock> = BLOCKS.register("synchrotron_chamber") { ->
		SynchrotronChamberBlock(ring().requiresCorrectToolForDrops().lightLevel { 7 })
	}
	val SYNCHROTRON_RING: DeferredBlock<SynchrotronRingBlock> = BLOCKS.register("synchrotron_ring") { -> SynchrotronRingBlock(ring().noLootTable()) }
	val SYNCHROTRON_CAVITY: DeferredBlock<SynchrotronCavityBlock> = BLOCKS.register("synchrotron_cavity") { -> SynchrotronCavityBlock(ring().noLootTable()) }
	val SYNCHROTRON_CHAMBER_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<SynchrotronChamberBlockEntity>> = BLOCK_ENTITY_TYPES.register("synchrotron_chamber") { ->
		BlockEntityType.Builder.of({ pos, state -> SynchrotronChamberBlockEntity(SYNCHROTRON_CHAMBER_ENTITY.get(), pos, state) }, SYNCHROTRON_CHAMBER.get()).build(null)
	}
	val SYNCHROTRON_CAVITY_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<SynchrotronCavityBlockEntity>> = BLOCK_ENTITY_TYPES.register("synchrotron_cavity") { ->
		BlockEntityType.Builder.of({ pos, state -> SynchrotronCavityBlockEntity(SYNCHROTRON_CAVITY_ENTITY.get(), pos, state) }, SYNCHROTRON_CAVITY.get()).build(null)
	}
	val SYNCHROTRON_CHAMBER_ITEM = ITEMS.register("synchrotron_chamber") { -> BlockItem(SYNCHROTRON_CHAMBER.get(), Item.Properties()) }
	val SYNCHROTRON_MAGNET: DeferredItem<RingItem> = ITEMS.register("synchrotron_magnet") { -> RingItem(Synchrotron, Item.Properties()) }
	val SYNCHROTRON_CAVITY_ITEM: DeferredItem<RingPartItem> = ITEMS.register("synchrotron_cavity") { -> RingPartItem(Synchrotron::add, Item.Properties()) }

	/** The accelerator ([Accelerator]): its chamber, and what its ring passes through; what that's laid with, what boosts it, and what beams are led into it by. */
	val ACCELERATOR_CHAMBER: DeferredBlock<AcceleratorChamberBlock> = BLOCKS.register("accelerator_chamber") { ->
		AcceleratorChamberBlock(ring().requiresCorrectToolForDrops().lightLevel { 10 })
	}
	val ACCELERATOR_RING: DeferredBlock<AcceleratorRingBlock> = BLOCKS.register("accelerator_ring") { -> AcceleratorRingBlock(ring().noLootTable()) }
	val ACCELERATOR_CHAMBER_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<AcceleratorChamberBlockEntity>> = BLOCK_ENTITY_TYPES.register("accelerator_chamber") { ->
		BlockEntityType.Builder.of({ pos, state -> AcceleratorChamberBlockEntity(ACCELERATOR_CHAMBER_ENTITY.get(), pos, state) }, ACCELERATOR_CHAMBER.get()).build(null)
	}
	val ACCELERATOR_CHAMBER_ITEM = ITEMS.register("accelerator_chamber") { -> BlockItem(ACCELERATOR_CHAMBER.get(), Item.Properties()) }
	val CONTAINMENT_RING: DeferredItem<RingItem> = ITEMS.register("containment_ring") { -> RingItem(Accelerator, Item.Properties()) }
	val ACCELERATOR_BOOSTER: DeferredItem<RingPartItem> = ITEMS.register("accelerator_booster") { -> RingPartItem(Accelerator::add, Item.Properties().stacksTo(16)) }
	val BEAM_LINE: DeferredItem<BeamLineItem> = ITEMS.register("beam_line") { -> BeamLineItem(Item.Properties()) }

	/** Matter pressed till its electrons can be no nearer one another, a bead of it held in a field: what impulse engines run on. */
	val DEGENERATE_MATTER: DeferredItem<Item> = ITEMS.register("degenerate_matter") { -> Item(Item.Properties().stacksTo(16)) }

	/** Matter that pushes space out instead of drawing it in, held as that is: what warp drives run on, with that. */
	val EXOTIC_MATTER: DeferredItem<Item> = ITEMS.register("exotic_matter") { -> Item(Item.Properties().stacksTo(16)) }

	/** The Ender Dragon's heart (DragonHearts): a warp core's made round one. */
	val DRAGON_HEART: DeferredItem<Item> = ITEMS.register("dragon_heart") { -> Item(Item.Properties().stacksTo(16).rarity(Rarity.EPIC).fireResistant()) }

	private fun ring(): BlockBehaviour.Properties =
		BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(4.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK)

	/** Ships' flight parts (Flight): thrusters, RCS jets, gyroscopes, the control panel. */
	val ION_THRUSTER: DeferredBlock<ThrusterBlock> = BLOCKS.register("ion_thruster") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK), ThrusterKind.ION)
	}
	val HYDROGEN_THRUSTER: DeferredBlock<ThrusterBlock> = BLOCKS.register("hydrogen_thruster") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK), ThrusterKind.HYDROGEN)
	}
	val ATMOSPHERIC_THRUSTER: DeferredBlock<ThrusterBlock> = BLOCKS.register("atmospheric_thruster") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK), ThrusterKind.ATMOSPHERIC)
	}
	val LARGE_ION_THRUSTER: DeferredBlock<ThrusterBlock> = BLOCKS.register("large_ion_thruster") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(5.0f, 8.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK), ThrusterKind.LARGE_ION)
	}
	val LARGE_HYDROGEN_THRUSTER: DeferredBlock<ThrusterBlock> = BLOCKS.register("large_hydrogen_thruster") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5.0f, 8.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK), ThrusterKind.LARGE_HYDROGEN)
	}
	val LARGE_ATMOSPHERIC_THRUSTER: DeferredBlock<ThrusterBlock> = BLOCKS.register("large_atmospheric_thruster") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(5.0f, 8.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().pushReaction(PushReaction.BLOCK), ThrusterKind.LARGE_ATMOSPHERIC)
	}
	/** The spaces a multiblock (large thruster...) fills besides its main block. */
	val BOUNDING: DeferredBlock<BoundingBlock> = BLOCKS.register("bounding") { ->
		BoundingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().noLootTable().pushReaction(PushReaction.BLOCK))
	}
	val BOUNDING_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<BoundingBlockEntity>> = BLOCK_ENTITY_TYPES.register("bounding") { ->
		BlockEntityType.Builder.of(::BoundingBlockEntity, BOUNDING.get()).build(null)
	}
	val RCS_JET: DeferredBlock<ThrusterBlock> = BLOCKS.register("rcs_jet") { ->
		ThrusterBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f).sound(SoundType.COPPER).noOcclusion(), ThrusterKind.RCS)
	}
	/** An impulse engine ([ImpulseEngineBlock]): a section of a deck, as long as it's built. */
	val IMPULSE_ENGINE: DeferredBlock<ImpulseEngineBlock> = BLOCKS.register("impulse_engine") { ->
		ImpulseEngineBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(4.0f, 8.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion())
	}
	val GYROSCOPE: DeferredBlock<GyroscopeBlock> = BLOCKS.register("gyroscope") { ->
		GyroscopeBlock(BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion())
	}
	/** Antigravity drives ([Antigravity]): a wheel of end stone, spun; and the one-block one. */
	val ANTIGRAVITY_DRIVE: DeferredBlock<AntigravityDriveBlock> = BLOCKS.register("antigravity_drive") { -> AntigravityDriveBlock(antigravity()) }
	val COMPACT_ANTIGRAVITY_DRIVE: DeferredBlock<CompactAntigravityDriveBlock> = BLOCKS.register("compact_antigravity_drive") { -> CompactAntigravityDriveBlock(antigravity()) }
	private fun antigravity() = BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(3.0f, 9.0f).sound(SoundType.NETHERITE_BLOCK).lightLevel { 5 }.noOcclusion()
	val ANTIGRAVITY_DRIVE_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<AntigravityDriveBlockEntity>> = BLOCK_ENTITY_TYPES.register("antigravity_drive") { ->
		BlockEntityType.Builder.of({ pos, state -> AntigravityDriveBlockEntity(ANTIGRAVITY_DRIVE_ENTITY.get(), pos, state) }, ANTIGRAVITY_DRIVE.get(), COMPACT_ANTIGRAVITY_DRIVE.get()).build(null)
	}
	val ANTIGRAVITY_DRIVE_ITEM = ITEMS.register("antigravity_drive") { -> MultiblockItem(ANTIGRAVITY_DRIVE.get(), Item.Properties()) }
	val COMPACT_ANTIGRAVITY_DRIVE_ITEM = ITEMS.register("compact_antigravity_drive") { -> BlockItem(COMPACT_ANTIGRAVITY_DRIVE.get(), Item.Properties()) }
	/** A ship's own gravity (ShipGravity). */
	val GRAVITY_GENERATOR: DeferredBlock<GravityGeneratorBlock> = BLOCKS.register("gravity_generator") { ->
		GravityGeneratorBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(3.0f, 9.0f).sound(SoundType.NETHERITE_BLOCK).lightLevel { 6 }.noOcclusion())
	}
	val GRAVITY_GENERATOR_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<GravityGeneratorBlockEntity>> = BLOCK_ENTITY_TYPES.register("gravity_generator") { ->
		BlockEntityType.Builder.of({ pos, state -> GravityGeneratorBlockEntity(GRAVITY_GENERATOR_ENTITY.get(), pos, state) }, GRAVITY_GENERATOR.get()).build(null)
	}
	val GRAVITY_GENERATOR_ITEM = ITEMS.register("gravity_generator") { -> BlockItem(GRAVITY_GENERATOR.get(), Item.Properties()) }
	/** What makes a ship left in orbit a satellite ([Satellites]). */
	val SURVEY_SCANNER: DeferredBlock<SatelliteBlock> = BLOCKS.register("survey_scanner") { ->
		SatelliteBlock(Satellites.Kind.SURVEY, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.METAL).noOcclusion())
	}
	/** The same, but what it does for whoever it's shared with is say where they are ([Gps]). */
	val GPS_TRANSMITTER: DeferredBlock<SatelliteBlock> = BLOCKS.register("gps_transmitter") { ->
		SatelliteBlock(Satellites.Kind.GPS, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.METAL).noOcclusion())
	}
	val SATELLITE_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<SatelliteBlockEntity>> = BLOCK_ENTITY_TYPES.register("satellite") { ->
		BlockEntityType.Builder.of(::SatelliteBlockEntity, SURVEY_SCANNER.get(), GPS_TRANSMITTER.get()).build(null)
	}
	val SURVEY_SCANNER_ITEM = ITEMS.register("survey_scanner") { -> BlockItem(SURVEY_SCANNER.get(), Item.Properties()) }
	val GPS_TRANSMITTER_ITEM = ITEMS.register("gps_transmitter") { -> BlockItem(GPS_TRANSMITTER.get(), Item.Properties()) }
	/** What a ship's flown from ([ControlPanelBlock]): its modules are ControlModules'; and a seat to sit at it in. */
	val CONTROL_PANEL: DeferredBlock<ControlPanelBlock> = BLOCKS.register("control_panel") { ->
		ControlPanelBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(2.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).noOcclusion().dynamicShape())
	}
	/** Plans a ship's burns, and with its program ([FLIGHT_PROGRAM]) flies them (FlightComputers). */
	val FLIGHT_COMPUTER: DeferredBlock<FlightComputerBlock> = BLOCKS.register("flight_computer") { ->
		FlightComputerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(3.0f, 6.0f).sound(SoundType.NETHERITE_BLOCK).lightLevel { 4 })
	}
	val HELM_SEAT: DeferredBlock<HelmSeatBlock> = BLOCKS.register("helm_seat") { ->
		HelmSeatBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(1.0f, 3.0f).sound(SoundType.WOOL).noOcclusion())
	}
	val THRUSTER_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<ThrusterBlockEntity>> = BLOCK_ENTITY_TYPES.register("thruster") { ->
		BlockEntityType.Builder.of(::ThrusterBlockEntity, ION_THRUSTER.get(), HYDROGEN_THRUSTER.get(), ATMOSPHERIC_THRUSTER.get(), LARGE_ION_THRUSTER.get(), LARGE_HYDROGEN_THRUSTER.get(),
			LARGE_ATMOSPHERIC_THRUSTER.get(), RCS_JET.get(), IMPULSE_ENGINE.get()).build(null)
	}
	val GYROSCOPE_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<GyroscopeBlockEntity>> = BLOCK_ENTITY_TYPES.register("gyroscope") { ->
		BlockEntityType.Builder.of(::GyroscopeBlockEntity, GYROSCOPE.get()).build(null)
	}
	val CONTROL_PANEL_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<ControlPanelBlockEntity>> = BLOCK_ENTITY_TYPES.register("control_panel") { ->
		BlockEntityType.Builder.of(::ControlPanelBlockEntity, CONTROL_PANEL.get()).build(null)
	}
	val FLIGHT_COMPUTER_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<FlightComputerBlockEntity>> = BLOCK_ENTITY_TYPES.register("flight_computer") { ->
		BlockEntityType.Builder.of(::FlightComputerBlockEntity, FLIGHT_COMPUTER.get()).build(null)
	}
	val ION_THRUSTER_ITEM = ITEMS.register("ion_thruster") { -> MultiblockItem(ION_THRUSTER.get(), Item.Properties()) }
	val HYDROGEN_THRUSTER_ITEM = ITEMS.register("hydrogen_thruster") { -> MultiblockItem(HYDROGEN_THRUSTER.get(), Item.Properties()) }
	val ATMOSPHERIC_THRUSTER_ITEM = ITEMS.register("atmospheric_thruster") { -> MultiblockItem(ATMOSPHERIC_THRUSTER.get(), Item.Properties()) }
	val LARGE_ION_THRUSTER_ITEM = ITEMS.register("large_ion_thruster") { -> MultiblockItem(LARGE_ION_THRUSTER.get(), Item.Properties()) }
	val LARGE_HYDROGEN_THRUSTER_ITEM = ITEMS.register("large_hydrogen_thruster") { -> MultiblockItem(LARGE_HYDROGEN_THRUSTER.get(), Item.Properties()) }
	val LARGE_ATMOSPHERIC_THRUSTER_ITEM = ITEMS.register("large_atmospheric_thruster") { -> MultiblockItem(LARGE_ATMOSPHERIC_THRUSTER.get(), Item.Properties()) }
	val RCS_JET_ITEM = ITEMS.register("rcs_jet") { -> BlockItem(RCS_JET.get(), Item.Properties()) }
	val IMPULSE_ENGINE_ITEM = ITEMS.register("impulse_engine") { -> BlockItem(IMPULSE_ENGINE.get(), Item.Properties()) }
	val GYROSCOPE_ITEM = ITEMS.register("gyroscope") { -> BlockItem(GYROSCOPE.get(), Item.Properties()) }
	val CONTROL_PANEL_ITEM = ITEMS.register("control_panel") { -> BlockItem(CONTROL_PANEL.get(), Item.Properties()) }
	val FLIGHT_COMPUTER_ITEM = ITEMS.register("flight_computer") { -> BlockItem(FLIGHT_COMPUTER.get(), Item.Properties()) }
	/** What's put in a flight computer, one after another, for it to do more (FlightComputerBlock.PROGRAM). */
	val FLIGHT_PROGRAM: DeferredItem<Item> = ITEMS.register("flight_program") { -> Item(Item.Properties().stacksTo(16)) }
	val ORBIT_PROGRAM: DeferredItem<Item> = ITEMS.register("orbit_program") { -> Item(Item.Properties().stacksTo(16)) }
	val TRANSFER_PROGRAM: DeferredItem<Item> = ITEMS.register("transfer_program") { -> Item(Item.Properties().stacksTo(16)) }
	val ARRIVAL_PROGRAM: DeferredItem<Item> = ITEMS.register("arrival_program") { -> Item(Item.Properties().stacksTo(16)) }
	val HELM_SEAT_ITEM = ITEMS.register("helm_seat") { -> BlockItem(HELM_SEAT.get(), Item.Properties()) }

	val MAGLEV_TRACK_ITEM: DeferredItem<TrackBlockItem> = ITEMS.register("maglev_track") { -> TrackBlockItem(MAGLEV_TRACK.get(), Item.Properties()) }

	/**
	 * The black hole's Ponder entry (its scenes: AstronauticsPonderPlugin): an item for the Ponder index only, not in the
	 * creative tab. Holes themselves are made by `/astronautics bh create`.
	 */
	val BLACK_HOLE_ITEM: DeferredItem<Item> = ITEMS.register("black_hole") { -> Item(Item.Properties().stacksTo(1)) }

	val TAB = TABS.register("main") { ->
		CreativeModeTab.builder()
			.title(Component.translatable("itemGroup.astronautics"))
			.icon { ItemStack(MAGLEV_TRACK_ITEM.get()) }
			.displayItems { _, output ->
				output.accept(MAGLEV_TRACK_ITEM.get())
				output.accept(KRASNIKOV_TRACK_ITEM.get())
				output.accept(DRY_CLAY_ITEM.get())
				output.accept(THERMAL_VENT_ITEM.get())
				REGOLITH_ITEMS.forEach { output.accept(it.get()) }
				METAL_ITEMS.forEach { output.accept(it.get()) }
				output.accept(WARP_CORE_ITEM.get())
				output.accept(WARP_COIL_ITEM.get())
				output.accept(COMPACT_WARP_DRIVE_ITEM.get())
				output.accept(SYNCHROTRON_CHAMBER_ITEM.get())
				output.accept(SYNCHROTRON_MAGNET.get())
				output.accept(SYNCHROTRON_CAVITY_ITEM.get())
				output.accept(DEGENERATE_MATTER.get())
				output.accept(ACCELERATOR_CHAMBER_ITEM.get())
				output.accept(CONTAINMENT_RING.get())
				output.accept(ACCELERATOR_BOOSTER.get())
				output.accept(BEAM_LINE.get())
				output.accept(EXOTIC_MATTER.get())
				output.accept(DRAGON_HEART.get())
				output.accept(ION_THRUSTER_ITEM.get())
				output.accept(HYDROGEN_THRUSTER_ITEM.get())
				output.accept(ATMOSPHERIC_THRUSTER_ITEM.get())
				output.accept(LARGE_ION_THRUSTER_ITEM.get())
				output.accept(LARGE_HYDROGEN_THRUSTER_ITEM.get())
				output.accept(LARGE_ATMOSPHERIC_THRUSTER_ITEM.get())
				output.accept(RCS_JET_ITEM.get())
				output.accept(IMPULSE_ENGINE_ITEM.get())
				output.accept(GYROSCOPE_ITEM.get())
				output.accept(ANTIGRAVITY_DRIVE_ITEM.get())
				output.accept(COMPACT_ANTIGRAVITY_DRIVE_ITEM.get())
				output.accept(GRAVITY_GENERATOR_ITEM.get())
				output.accept(CONTROL_PANEL_ITEM.get())
				ControlModules.items.forEach { output.accept(it.get()) }
				output.accept(HELM_SEAT_ITEM.get())
				output.accept(FLIGHT_COMPUTER_ITEM.get())
				output.accept(FLIGHT_PROGRAM.get())
				output.accept(ORBIT_PROGRAM.get())
				output.accept(TRANSFER_PROGRAM.get())
				output.accept(ARRIVAL_PROGRAM.get())
				output.accept(SURVEY_SCANNER_ITEM.get())
				output.accept(GPS_TRANSMITTER_ITEM.get())
			}
			.build()
	}

	fun register() {
		Maglev.init()
		KrasnikovTubes.init()
		BLOCKS.register(MOD_BUS)
		ITEMS.register(MOD_BUS)
		TABS.register(MOD_BUS)
		BLOCK_ENTITY_TYPES.register(MOD_BUS)
		MOD_BUS.addListener(RegisterEvent::class.java) { event ->
			// (The style needs the bogey block: built once blocks are registered.)
			if (event.registryKey == Registries.BLOCK_ENTITY_TYPE) MaglevBogey.init()
		}
		MOD_BUS.addListener(RegisterCapabilitiesEvent::class.java) { event ->
			event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, SYNCHROTRON_CHAMBER_ENTITY.get()) { chamber, _ -> chamber.piped }
			event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ACCELERATOR_CHAMBER_ENTITY.get()) { chamber, _ -> chamber.piped }
			// (Its frame's floor and posts are its own.)
			event.registerBlock(Capabilities.ItemHandler.BLOCK, { level, pos, state, _, _ -> if (state.getValue(AcceleratorRingBlock.PART) == AcceleratorRingBlock.RING) null else Accelerator.of(level, pos)?.piped }, ACCELERATOR_RING.get())
			event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, WARP_CORE_ENTITY.get()) { core, _ -> core.fuelled }
			event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, THRUSTER_ENTITY.get()) { thruster, _ -> thruster.fuelled }
		}
	}
}
