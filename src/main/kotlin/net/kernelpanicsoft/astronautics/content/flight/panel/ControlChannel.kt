package net.kernelpanicsoft.astronautics.content.flight.panel

import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.minecraft.Util
import net.minecraft.core.Registry
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import kotlin.math.roundToInt

/**
 * One thing a ship's control panels set or show: a switch (0 or 1), a lever (0 to 1), a choice (which of its [options]), or a reading (what the ship is
 * doing: worked out on the client, PanelReadings). The ship has one value of each that's set ([ShipSettings]), whichever
 * panel, key or program sets it. A registry of its own ([ControlChannels.KEY]): another mod's channels go in as ours.
 */
class ControlChannel(val kind: Kind, val initial: Float = 0f, val format: Format = Format.PLAIN, val options: List<String> = emptyList()) {
	enum class Kind { SWITCH, LEVER, CHOICE, READING }

	/** How its value's written: as it is; hundredths of full; blocks; blocks a second. [signed]: a gauge's middle is nothing. */
	enum class Format(val signed: Boolean = false) { PLAIN, PERCENT, BLOCKS, SPEED, CLIMB(signed = true) }

	val id: ResourceLocation get() = requireNotNull(ControlChannels.REGISTRY.getKey(this)) { "Control channel not registered" }

	/** [value] as one it can have. */
	fun fit(value: Float): Float = when (kind) {
		Kind.SWITCH -> if (value >= 0.5f) 1f else 0f
		Kind.LEVER -> if (value.isFinite()) value.coerceIn(0f, 1f) else initial
		Kind.CHOICE -> if (value.isFinite()) value.roundToInt().coerceIn(options.indices).toFloat() else initial
		Kind.READING -> value
	}

	/** What a player's told as it's set to [value]. */
	fun told(value: Float): Component = Component.translatable("message.astronautics.control", name(id), when (kind) {
		Kind.SWITCH -> Component.translatable(if (value > 0f) "message.astronautics.control.on" else "message.astronautics.control.off")
		Kind.CHOICE -> option(value.toInt())
		else -> Component.literal("${(value * 100).roundToInt()}%")
	})

	/** What a choice's [n]th option is called. */
	fun option(n: Int): Component = Component.translatable(Util.makeDescriptionId("control_channel", id) + "." + options[n.coerceIn(options.indices)])

	companion object {
		fun name(id: ResourceLocation): Component = Component.translatable(Util.makeDescriptionId("control_channel", id))

		/** Its short name, as it's written on a panel. */
		fun label(id: ResourceLocation): Component = Component.translatable(Util.makeDescriptionId("control_channel", id) + ".label")
	}
}

/** The channels there are, and the mod's own. */
object ControlChannels {
	val KEY: ResourceKey<Registry<ControlChannel>> = ResourceKey.createRegistryKey(CreateAstronautics.id("control_channel"))
	private val CHANNELS = DeferredRegister.create(KEY, CreateAstronautics.MOD_ID)
	val REGISTRY: Registry<ControlChannel> = CHANNELS.makeRegistry { }

	private fun channel(name: String, kind: ControlChannel.Kind, initial: Float = 0f, format: ControlChannel.Format = ControlChannel.Format.PLAIN): DeferredHolder<ControlChannel, ControlChannel> =
		CHANNELS.register(name) { -> ControlChannel(kind, initial, format) }

	/** The main engines' throttle. */
	val THROTTLE = channel("throttle", ControlChannel.Kind.LEVER, format = ControlChannel.Format.PERCENT)

	/** The ship holds its heading where it isn't turned (KSP's stability assist). */
	val SAS = channel("sas", ControlChannel.Kind.SWITCH, 1f)

	/** What SAS holds the ship to: its heading, or one of the navball's marks (FlightMark.mode). */
	val SAS_MODE: DeferredHolder<ControlChannel, ControlChannel> = CHANNELS.register("sas_mode") { ->
		ControlChannel(ControlChannel.Kind.CHOICE, options = listOf("heading") + FlightMark.entries.map { it.name.lowercase() })
	}

	/** The RCS jets answer the pilot. */
	val RCS = channel("rcs", ControlChannel.Kind.SWITCH)

	/** The RCS jets hold it still where it is. */
	val DAMPENERS = channel("dampeners", ControlChannel.Kind.SWITCH)

	/** The main engines may fire at all. */
	val ENGINES = channel("engines", ControlChannel.Kind.SWITCH, 1f)

	/** Impulse engines push the space the ship's in, not the ship: what takes it near light's speed (ImpulseDrive). */
	val IMPULSE = channel("impulse", ControlChannel.Kind.SWITCH)

	/** Its warp drives run, as far up as the throttle (WarpFlight). */
	val WARP = channel("warp", ControlChannel.Kind.SWITCH)

	/** Its antigravity drives carry its weight (Antigravity). */
	val ANTIGRAVITY = channel("antigravity", ControlChannel.Kind.SWITCH)

	/** Its flight computer flies the plan's burns, if it has the program to (FlightComputers). */
	val AUTOPILOT = channel("autopilot", ControlChannel.Kind.SWITCH)

	val ALTITUDE = channel("altitude", ControlChannel.Kind.READING, format = ControlChannel.Format.BLOCKS)
	val SPEED = channel("speed", ControlChannel.Kind.READING, format = ControlChannel.Format.SPEED)
	val VERTICAL_SPEED = channel("vertical_speed", ControlChannel.Kind.READING, format = ControlChannel.Format.CLIMB)
	val APOAPSIS = channel("apoapsis", ControlChannel.Kind.READING, format = ControlChannel.Format.BLOCKS)
	val PERIAPSIS = channel("periapsis", ControlChannel.Kind.READING, format = ControlChannel.Format.BLOCKS)

	fun init() = CHANNELS.register(MOD_BUS)
}

/**
 * How a ship's controls are set: each channel's value ([get]; one never set has its first), and which setting this is
 * ([revision]: each change is one more). Every panel aboard keeps them, so they go with the ship's blocks wherever they
 * go; the latest are the ship's ([ShipPanels]).
 */
class ShipSettings(private val values: Map<ResourceLocation, Float> = emptyMap(), val revision: Int = 0) {
	operator fun get(channel: ControlChannel): Float = values[channel.id] ?: channel.initial

	fun on(channel: ControlChannel): Boolean = get(channel) >= 0.5f

	fun with(channel: ControlChannel, value: Float): ShipSettings = ShipSettings(values + (channel.id to channel.fit(value)), revision + 1)

	fun same(other: ShipSettings): Boolean = revision == other.revision && values == other.values

	fun save(): CompoundTag = CompoundTag().also { tag ->
		tag.putInt("revision", revision)
		tag.put("values", CompoundTag().also { all -> for ((id, value) in values) all.putFloat(id.toString(), value) })
	}

	companion object {
		fun load(tag: CompoundTag): ShipSettings {
			val all = tag.getCompound("values")
			return ShipSettings(all.allKeys.mapNotNull { key -> ResourceLocation.tryParse(key)?.let { it to all.getFloat(key) } }.toMap(), tag.getInt("revision"))
		}
	}
}
