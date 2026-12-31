package net.kernelpanicsoft.astronautics.content.flight.plan

import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag

/**
 * What a ship's to do, as its flight computers keep it: its [burns] in time's order (the system's blocks a second), in
 * [star]'s system; and which plan this is ([revision]: each change is one more, the latest the ship's).
 */
class FlightPlan(val star: Long = 0L, val burns: List<Burn> = emptyList(), val revision: Int = 0) {
	/** Changed to [burns] in [star]'s system. */
	fun with(star: Long, burns: List<Burn>) = FlightPlan(star, burns.sortedBy { it.time }.take(MOST), revision + 1)

	fun same(other: FlightPlan): Boolean = revision == other.revision && star == other.star && burns == other.burns

	fun save(): CompoundTag = CompoundTag().also { tag ->
		tag.putInt("revision", revision)
		tag.putLong("star", star)
		tag.put("burns", ListTag().also { all ->
			for (burn in burns) all.add(CompoundTag().also {
				it.putDouble("time", burn.time)
				it.putDouble("prograde", burn.prograde); it.putDouble("normal", burn.normal); it.putDouble("radial", burn.radial)
			})
		})
	}

	companion object {
		/** The most burns one has. */
		const val MOST = 12

		fun load(tag: CompoundTag) = FlightPlan(tag.getLong("star"), tag.getList("burns", Tag.TAG_COMPOUND.toInt()).map {
			it as CompoundTag
			Burn(it.getDouble("time"), it.getDouble("prograde"), it.getDouble("normal"), it.getDouble("radial"))
		}, tag.getInt("revision"))
	}
}
