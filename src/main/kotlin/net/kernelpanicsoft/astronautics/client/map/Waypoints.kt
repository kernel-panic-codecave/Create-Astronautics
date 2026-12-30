package net.kernelpanicsoft.astronautics.client.map

import com.google.gson.GsonBuilder
import net.kernelpanicsoft.astronautics.CreateAstronautics
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** A place a player's marked on their map. */
class Waypoint(var name: String = "", var x: Int = 0, var y: Int = 64, var z: Int = 0, var colour: Int = 0x28BE5A, var shown: Boolean = true) {
	/** Its name's first letter, for where there's no room for more. */
	val letter: String get() = name.trim().take(1).uppercase()
}

/** A level's waypoints, kept beside its map ([dir]: `waypoints.json`), written as they change. */
class Waypoints(private val dir: Path) {
	private val file get() = dir.resolve("waypoints.json")
	val all: MutableList<Waypoint> = ArrayList()

	init {
		if (Files.exists(file)) runCatching { GSON.fromJson(Files.readString(file), Array<Waypoint>::class.java) }
			.onSuccess { all += it ?: emptyArray() }
			.onFailure {
				// (Kept as it was, out of the way of the next one written.)
				CreateAstronautics.LOGGER.warn("Map: {} unreadable, set aside", file, it)
				Files.move(file, dir.resolve("waypoints.unreadable.json"), StandardCopyOption.REPLACE_EXISTING)
			}
	}

	fun add(waypoint: Waypoint) { all += waypoint; save() }
	fun remove(waypoint: Waypoint) { all -= waypoint; save() }

	fun save() {
		runCatching {
			Files.createDirectories(dir)
			val fresh = dir.resolve("waypoints.json.new")
			Files.writeString(fresh, GSON.toJson(all))
			Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING)
		}.onFailure { CreateAstronautics.LOGGER.warn("Map: waypoints not saved in {}", dir, it) }
	}

	companion object {
		private val GSON = GsonBuilder().setPrettyPrinting().create()

		/** The colours a waypoint can be. */
		val COLOURS = listOf(0x28BE5A, 0xE23A2E, 0x3C82F0, 0xF0C828, 0xBE46DC, 0xF08228, 0x32C8D2, 0xE6E6E6)
	}
}
