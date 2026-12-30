package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.client.map.Minimap
import net.minecraft.client.Minecraft
import java.nio.file.Files
import java.nio.file.Path

/**
 * Holds the client still for client GameTests: fullscreen at the display's own resolution, the mouse ignored
 * (MouseHandlerMixin), no pausing when focus is lost, no minimap. So screenshots and timings repeat, whatever the user does.
 */
object ClientTestInput {
	@JvmField
	@Volatile
	var locked = false

	private var wasFullscreen = false
	private var pausedOnFocusLoss = true

	/**
	 * Whether to run the test named [name]: all of them, unless `-Dastronautics.clientTestsOnly=a,b` names some (that
	 * first: a run chosen so leaves the file be), or `gametest-only.txt` in the game directory (run/) lists some (one name
	 * per line; for iterating on one test without the whole suite).
	 */
	fun selected(name: String): Boolean {
		System.getProperty("astronautics.clientTestsOnly")?.let { only -> return name in only.split(',').map { it.trim() } }
		val file = Path.of("gametest-only.txt")
		if (!Files.exists(file)) return true
		val names = Files.readAllLines(file).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
		return names.isEmpty() || name in names
	}

	/** On the client thread. */
	fun lock(minecraft: Minecraft) {
		if (locked) return
		locked = true
		Minimap.hidden = true
		wasFullscreen = minecraft.window.isFullscreen
		pausedOnFocusLoss = minecraft.options.pauseOnLostFocus
		minecraft.options.pauseOnLostFocus = false
		if (!wasFullscreen) minecraft.window.toggleFullScreen()
	}

	/** On the client thread. */
	fun unlock(minecraft: Minecraft) {
		if (!locked) return
		locked = false
		Minimap.hidden = false
		minecraft.options.pauseOnLostFocus = pausedOnFocusLoss
		if (minecraft.window.isFullscreen != wasFullscreen) minecraft.window.toggleFullScreen()
	}
}
