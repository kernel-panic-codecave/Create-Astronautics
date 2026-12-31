package net.kernelpanicsoft.astronautics.content.flight.panel

import dev.nyon.klf.MOD_BUS
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.ChatFormatting
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import kotlin.math.roundToInt

/**
 * Part of a module that works by itself (one switch of a bank): where it is on it ([x0]–[x1], [z0]–[z1]: sixteenths from its
 * middle, right and toward who's using it), and the channel it's on as it's first fitted.
 */
class ModuleArea(val x0: Float, val z0: Float, val x1: Float, val z1: Float, val channel: () -> ControlChannel) {
	fun holds(x: Double, z: Double) = x >= x0 && x < x1 && z >= z0 && z < z1
}

/** A module used: by [player], on [area] of the one [fitted] to the panel at [pos], at ([x], [z]) on it (sixteenths from its middle). */
class ModuleUse(val player: ServerPlayer, val level: ServerLevel, val pos: BlockPos, val fitted: FittedModule, val area: Int, val x: Double, val z: Double) {
	val channel: ControlChannel? get() = fitted.channel(area)

	/** Sets the ship's [channel] to [value], tells whoever did it, and sounds. */
	fun set(channel: ControlChannel, value: Float, sound: SoundEvent = SoundEvents.LEVER_CLICK) {
		ShipPanels.set(level, pos, channel, value)
		player.displayClientMessage(channel.told(channel.fit(value)), true)
		level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.4f, if (value > 0f) 0.8f else 0.65f)
	}
}

/**
 * A kind of module a control panel takes: a yoke, a lever, a gauge... One slot, or two side by side ([wide]: on one panel, or across two); how high it
 * stands to be clicked on ([tall], sixteenths: none for one as flat as the panel); its [areas], each on a channel of its own,
 * which can be changed for another of its kind. What it does when it's used is its own ([use], on the server). A registry
 * of its own ([ControlModules.KEY]); how one's drawn is on the client (PanelLook).
 */
open class ControlModule(val wide: Boolean, val tall: Float, val areas: List<ModuleArea>) {
	val id: ResourceLocation get() = requireNotNull(ControlModules.REGISTRY.getKey(this)) { "Control module not registered" }

	/** Which area ([x], [z]) is in, or −1. */
	fun area(x: Double, z: Double): Int = areas.indexOfFirst { it.holds(x, z) }

	/** Used on the server; false for nothing done. */
	open fun use(use: ModuleUse): Boolean = false

	/** Used, on the client of whoever does: [fitted] on [panel], clicked at [at] (the level's, or its ship's plot's). */
	open fun clicked(panel: ControlPanelBlockEntity, fitted: FittedModule, at: Vec3) {}

	protected companion object {
		/** The area of a module that's all one: a slot's, or two's. */
		fun whole(wide: Boolean, channel: () -> ControlChannel) = listOf(ModuleArea(if (wide) -8f else -4f, -5f, if (wide) 8f else 4f, 5f, channel))
	}
}

/** The yoke: click it to take it, and the ship's yours to fly ([Helm]); again to let go. */
class YokeModule : ControlModule(true, 9f, emptyList()) {
	override fun use(use: ModuleUse): Boolean {
		Helm.take(use.player, use.pos)
		return true
	}
}

/** A lever along a slot: click where along it it's to go. */
class LeverModule(channel: () -> ControlChannel) : ControlModule(false, 0f, whole(false, channel)) {
	override fun use(use: ModuleUse): Boolean {
		// (Its marks: an eighth each, none nearest whoever uses it; hundredths are for the keys.)
		val at = ((NONE - use.z) / (NONE - FULL)).coerceIn(0.0, 1.0)
		use.set(use.channel ?: return false, (at * 20).roundToInt() / 20f)
		return true
	}

	companion object {
		/** Where along it nothing and full are (sixteenths toward who uses it). */
		const val NONE = 2.0
		const val FULL = -2.8
	}
}

/** Four switches in a bank, each with its lamp. */
class SwitchesModule(channels: List<() -> ControlChannel>) : ControlModule(false, 0f, channels.mapIndexed { k, channel ->
	val x = if (k % 2 == 0) -4f else 0f; val z = if (k < 2) -5f else 0f
	ModuleArea(x, z, x + 4f, z + 5f, channel)
}) {
	override fun use(use: ModuleUse): Boolean {
		val channel = use.channel ?: return false
		use.set(channel, if (ShipPanels.of(use.level, use.pos).on(channel)) 0f else 1f)
		return true
	}
}

/** A button: sets its channel to nothing (the engines cut). */
class CutModule(channel: () -> ControlChannel) : ControlModule(false, 0f, whole(false, channel)) {
	override fun use(use: ModuleUse): Boolean {
		use.set(use.channel ?: return false, 0f, SoundEvents.STONE_BUTTON_CLICK_ON)
		return true
	}
}

/** A dial of a reading, or of a lever's place. */
class GaugeModule(channel: () -> ControlChannel) : ControlModule(false, 0f, whole(false, channel))

/** The navball, with its words beside it. Click a mark on it and SAS holds the ship to that; again, to its heading. */
class NavballModule : ControlModule(true, 8f, emptyList()) {
	override fun clicked(panel: ControlPanelBlockEntity, fitted: FittedModule, at: Vec3) = onClick(panel, fitted, at)

	/** From whoever clicked it: SAS on, holding what [mode] says (ControlChannels.SAS_MODE), on the ship of the panel at [pos]. */
	@Serializable
	data class Hold(val pos: Long, val mode: Int) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = BlockPos.of(pos)
			val level = player.serverLevel()
			if (player.isSpectator || !level.isLoaded(at) || !Helm.near(player, at)) return
			val panel = level.getBlockEntity(at) as? ControlPanelBlockEntity ?: return
			if (panel.modules.none { it.module is NavballModule }) return
			val channel = ControlChannels.SAS_MODE.get()
			val to = channel.fit(mode.toFloat())
			ShipPanels.set(level, at, ControlChannels.SAS.get(), 1f)
			ShipPanels.set(level, at, channel, to)
			player.displayClientMessage(channel.told(to), true)
			level.playSound(null, at, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 1f)
		}
	}

	companion object {
		/** On the client: what to do with a click on one (NavballPick: which mark's there is what's drawn). */
		@JvmField
		var onClick: (ControlPanelBlockEntity, FittedModule, Vec3) -> Unit = { _, _, _ -> }
	}
}

/** A screen of the ship's flight plan: its next burn, and how long till it. Click it and the map's opened on it. */
class PlanModule : ControlModule(true, 6f, emptyList()) {
	override fun clicked(panel: ControlPanelBlockEntity, fitted: FittedModule, at: Vec3) = FlightComputerBlock.onOpen(panel.blockPos)
}

/** The modules there are, and the mod's own, with their items. */
object ControlModules {
	val KEY: ResourceKey<Registry<ControlModule>> = ResourceKey.createRegistryKey(CreateAstronautics.id("control_module"))
	private val MODULES = DeferredRegister.create(KEY, CreateAstronautics.MOD_ID)
	private val ITEMS = DeferredRegister.createItems(CreateAstronautics.MOD_ID)
	val REGISTRY: Registry<ControlModule> = MODULES.makeRegistry { }

	/** Each of ours' item. */
	val items = ArrayList<DeferredHolder<Item, ControlModuleItem>>()

	private fun <M : ControlModule> module(name: String, make: () -> M): DeferredHolder<ControlModule, M> {
		val module = MODULES.register(name) { -> make() }
		items += ITEMS.register("module_$name") { -> ControlModuleItem(module, Item.Properties()) }
		return module
	}

	val YOKE = module("yoke") { YokeModule() }
	val NAVBALL = module("navball") { NavballModule() }
	val THROTTLE = module("throttle") { LeverModule { ControlChannels.THROTTLE.get() } }
	val SWITCHES = module("switches") {
		SwitchesModule(listOf({ ControlChannels.SAS.get() }, { ControlChannels.RCS.get() }, { ControlChannels.DAMPENERS.get() }, { ControlChannels.ENGINES.get() }))
	}
	val CUTOFF = module("cutoff") { CutModule { ControlChannels.THROTTLE.get() } }
	val PLAN = module("plan") { PlanModule() }
	val GAUGE = module("gauge") { GaugeModule { ControlChannels.ALTITUDE.get() } }

	fun init() {
		MODULES.register(MOD_BUS)
		ITEMS.register(MOD_BUS)
	}
}

/** A module to fit to a panel: used on the slot it's for (ControlPanelBlock). */
class ControlModuleItem(private val of: () -> ControlModule, properties: Properties) : Item(properties) {
	constructor(of: DeferredHolder<ControlModule, out ControlModule>, properties: Properties) : this({ of.get() }, properties)

	val module: ControlModule get() = of()

	override fun appendHoverText(stack: ItemStack, context: TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
		lines += Component.translatable(if (module.wide) "tooltip.astronautics.module.wide" else "tooltip.astronautics.module.small").withStyle(ChatFormatting.GRAY)
	}
}

/**
 * A module on a panel: which slot it's on (a [wide] one's left half; its right's on the next, which may be the panel beside's:
 * PanelSlots.beside), and each of its areas' channel ([channels]). One whose mod is gone is kept as it was saved ([module]
 * null), and drawn blank.
 */
class FittedModule private constructor(val slot: PanelSlot, val wide: Boolean, val id: ResourceLocation, val channels: List<ResourceLocation>, private val extra: CompoundTag) {
	constructor(slot: PanelSlot, module: ControlModule) : this(slot, module.wide, module.id, module.areas.map { it.channel().id }, CompoundTag())

	val module: ControlModule? get() = ControlModules.REGISTRY.get(id)

	fun channel(area: Int): ControlChannel? = channels.getOrNull(area)?.let { ControlChannels.REGISTRY.get(it) }

	/** With [area] on the next channel of the same kind. */
	fun next(area: Int): FittedModule? {
		val now = channel(area) ?: return null
		// (A gauge shows levers too.)
		val shows = module is GaugeModule
		val all = ControlChannels.REGISTRY.filter { it.kind == now.kind || shows && (it.kind == ControlChannel.Kind.LEVER || it.kind == ControlChannel.Kind.READING) }.sortedBy { it.id }
		if (all.size < 2) return null
		return FittedModule(slot, wide, id, channels.toMutableList().also { it[area] = all[(all.indexOf(now) + 1) % all.size].id }, extra)
	}

	/** Its item (none for one whose mod is gone). */
	fun stack(): ItemStack {
		val module = module ?: return ItemStack.EMPTY
		return BuiltInRegistries.ITEM.firstOrNull { (it as? ControlModuleItem)?.module === module }?.let(::ItemStack) ?: ItemStack.EMPTY
	}

	fun save(): CompoundTag = extra.copy().also { tag ->
		tag.putString("module", id.toString())
		tag.putString("slot", slot.name)
		tag.putBoolean("wide", wide)
		tag.put("channels", ListTag().also { all -> channels.forEach { all.add(StringTag.valueOf(it.toString())) } })
	}

	companion object {
		fun load(tag: CompoundTag): FittedModule? {
			val slot = PanelSlot.entries.firstOrNull { it.name == tag.getString("slot") } ?: return null
			val id = ResourceLocation.tryParse(tag.getString("module")) ?: return null
			val channels = tag.getList("channels", Tag.TAG_STRING.toInt()).mapNotNull { ResourceLocation.tryParse(it.asString) }
			return FittedModule(slot, tag.getBoolean("wide"), id, channels, tag.copy())
		}
	}
}
