package net.kernelpanicsoft.astronautics.content.flight.plan

import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.DoubleTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag

/**
 * What a ship's to do, as its flight computers keep it: its [burns] in time's order (the system's blocks a second), in
 * [star]'s system; where they're to take it, if they're found for that ([goal]); and which plan this is ([revision]: each change is one more, the latest the ship's).
 * Made on the ground ([before]), its burns' times are from when it's come up to orbit; with a goal as well, it's to go up now.
 */
class FlightPlan(val star: Long = 0L, val burns: List<Burn> = emptyList(), val revision: Int = 0, val goal: Goal? = null, val before: Boolean = false) {
	/** Whether there's anything to it. */
	val empty: Boolean get() = burns.isEmpty() && goal == null

	/** Changed to [burns] in [star]'s system, for [goal]. */
	fun with(star: Long, burns: List<Burn>, goal: Goal? = null, before: Boolean = false) = FlightPlan(star, burns.sortedBy { it.time }.take(MOST), revision + 1, goal, before)

	fun same(other: FlightPlan): Boolean = revision == other.revision && star == other.star && burns == other.burns && goal == other.goal && before == other.before

	fun save(): CompoundTag = CompoundTag().also { tag ->
		tag.putInt("revision", revision)
		tag.putLong("star", star)
		tag.putBoolean("before", before)
		tag.put("burns", ListTag().also { all ->
			for (burn in burns) all.add(CompoundTag().also {
				it.putDouble("time", burn.time)
				it.putDouble("prograde", burn.prograde); it.putDouble("normal", burn.normal); it.putDouble("radial", burn.radial)
			})
		})
		goal?.let { to -> tag.put("goal", CompoundTag().also {
			it.putString("body", to.body); it.putDouble("radius", to.radius); it.putBoolean("impulse", to.impulse); it.putBoolean("warp", to.warp)
			to.arrives?.let { at -> it.putDouble("arrives", at) }
			to.ship?.let { ship -> it.putUUID("ship", ship) }
			to.beside?.let { at -> it.putUUID("beside", at.who); it.putUUID("by", at.by) }
			to.land?.let { way -> it.put("land", ListTag().also { l -> for (k in way) l.add(DoubleTag.valueOf(k)) }) }
		}) }
	}

	companion object {
		/** The most burns one has. */
		const val MOST = 12

		fun load(tag: CompoundTag) = FlightPlan(tag.getLong("star"), tag.getList("burns", Tag.TAG_COMPOUND.toInt()).map {
			it as CompoundTag
			Burn(it.getDouble("time"), it.getDouble("prograde"), it.getDouble("normal"), it.getDouble("radial"))
		}, tag.getInt("revision"), tag.getCompound("goal").takeIf { it.contains("body") }?.let { Goal(it.getString("body"), it.getDouble("radius"), if (it.contains("arrives")) it.getDouble("arrives") else null, if (it.hasUUID("ship")) it.getUUID("ship") else null,
			if (it.contains("land")) it.getList("land", Tag.TAG_DOUBLE.toInt()).let { l -> List(l.size, l::getDouble) } else null, it.getBoolean("impulse"), it.getBoolean("warp"),
			if (it.hasUUID("beside")) Goal.Beside(it.getUUID("beside"), it.getUUID("by")) else null) }, tag.getBoolean("before"))
	}
}
