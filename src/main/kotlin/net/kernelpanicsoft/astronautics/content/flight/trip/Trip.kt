package net.kernelpanicsoft.astronautics.content.flight.trip

import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency
import net.createmod.catnip.data.Couple
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.LongArrayTag
import net.minecraft.nbt.Tag
import net.minecraft.world.item.ItemStack

/** How a ship's computer takes it somewhere: by orbit, as rockets go; on its wheels along the land; or through the air. */
enum class Craft { ROCKET, CAR, PLANE }

/** What a craft's told to do, each on its own redstone link frequency ([Signals]). */
enum class Signal { LEFT, RIGHT, UP, DOWN, FASTER, BRAKE }

/** How a computer's craft is flown or driven: which [craft] it is, which [links] each [Signal] goes out on (two items each, as a redstone link's; none: it's not sent), how fast it's to go (blocks a second), and how high over the land if it flies. */
class Signals(val craft: Craft = Craft.ROCKET, val links: List<Pair<ItemStack, ItemStack>> = List(Signal.entries.size) { ItemStack.EMPTY to ItemStack.EMPTY }, val speed: Int = 0, val height: Int = HEIGHT) {
	/** How fast it goes, left to the computer or not. */
	val pace: Double get() = if (speed > 0) speed.toDouble() else if (craft == Craft.PLANE) FLIES else DRIVES

	fun on(signal: Signal): Couple<Frequency>? = links[signal.ordinal].takeIf { !it.first.isEmpty || !it.second.isEmpty }?.let { Couple.create(Frequency.of(it.first), Frequency.of(it.second)) }

	/** Whether any of them's sent. */
	val wired: Boolean get() = Signal.entries.any { on(it) != null }

	fun save(registries: HolderLookup.Provider) = CompoundTag().also { tag ->
		tag.putString("craft", craft.name); tag.putInt("speed", speed); tag.putInt("height", height)
		tag.put("links", ListTag().also { all -> for ((a, b) in links) all.add(CompoundTag().also { it.put("a", a.saveOptional(registries)); it.put("b", b.saveOptional(registries)) }) })
	}

	companion object {
		const val HEIGHT = 60
		const val FASTEST = 200
		val HEIGHTS = 20..300
		private const val DRIVES = 8.0
		private const val FLIES = 20.0

		fun load(tag: CompoundTag, registries: HolderLookup.Provider): Signals {
			val links = tag.getList("links", Tag.TAG_COMPOUND.toInt())
			return Signals(Craft.entries.firstOrNull { it.name == tag.getString("craft") } ?: Craft.ROCKET, List(Signal.entries.size) { n ->
				val each = links.getCompound(n)
				ItemStack.parseOptional(registries, each.getCompound("a")) to ItemStack.parseOptional(registries, each.getCompound("b"))
			}, tag.getInt("speed").coerceIn(0, FASTEST), if (tag.contains("height")) tag.getInt("height").coerceIn(HEIGHTS) else HEIGHT)
		}
	}
}

/** A short trip by land or air to [name]: the places it's to go by ([x], [z]), the last of them where it's to, and which it's come to ([at]). */
class Trip(val name: String, val craft: Craft, val x: DoubleArray, val z: DoubleArray, var at: Int = 0) {
	val size get() = x.size

	/** Flying, whether it's got there and goes round over it till it's taken down. */
	var there = false

	fun save() = CompoundTag().also { tag ->
		tag.putString("name", name); tag.putString("craft", craft.name); tag.putInt("at", at); tag.putBoolean("there", there)
		tag.put("x", LongArrayTag(LongArray(size) { x[it].toRawBits() })); tag.put("z", LongArrayTag(LongArray(size) { z[it].toRawBits() }))
	}

	companion object {
		/** The most places one goes by. */
		const val MOST = 4096

		fun load(tag: CompoundTag): Trip? {
			val x = tag.getLongArray("x"); val z = tag.getLongArray("z")
			val craft = Craft.entries.firstOrNull { it.name == tag.getString("craft") } ?: return null
			if (x.isEmpty() || x.size != z.size || x.size > MOST) return null
			return Trip(tag.getString("name"), craft, DoubleArray(x.size) { Double.fromBits(x[it]) }, DoubleArray(z.size) { Double.fromBits(z[it]) }, tag.getInt("at").coerceIn(0, x.size - 1)).also { it.there = tag.getBoolean("there") }
		}
	}
}
