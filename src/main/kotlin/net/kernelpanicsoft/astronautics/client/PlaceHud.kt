package net.kernelpanicsoft.astronautics.client

import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Where on its planet you are, on the F3 screen under the way you face: latitude and longitude, and the way by true north,
 * toward its pole. The game's own line, by the blocks' north, is marked the grid's (mapmakers' names for the two).
 */
object PlaceHud {
	private val WINDS = listOf("north", "north-northeast", "northeast", "east-northeast", "east", "east-southeast", "southeast", "south-southeast",
		"south", "south-southwest", "southwest", "west-southwest", "west", "west-northwest", "northwest", "north-northwest")

	/** The lines as F3 last had them, for tests. */
	@Volatile
	var shown: List<String> = emptyList()
		private set

	fun onDebugText(event: CustomizeGuiOverlayEvent.DebugText) {
		val minecraft = Minecraft.getInstance()
		if (!minecraft.debugOverlay.showDebugScreen()) return
		val camera = minecraft.cameraEntity ?: return
		val level = minecraft.level ?: return
		// (Not where the game's told to keep places to itself: its own line's not there either.)
		val at = event.left.indexOfFirst { it.startsWith(FACING) }
		if (at < 0) return
		val planet = PlanetGravity.of(level) ?: return
		event.left[at] = "Facing (grid): " + event.left[at].removePrefix(FACING)
		shown = lines(planet.body.name, planet.shape, camera.blockX, camera.blockZ, camera.yRot.toDouble())
		event.left.addAll(at + 1, shown)
	}

	/** The lines for block ([x], [z]) of [name], its ground [shape], looking [yaw] degrees round (the game's: 0 south, clockwise). */
	fun lines(name: String, shape: PlanetNoise.Shape, x: Int, z: Int, yaw: Double): List<String> {
		val way = (yaw + 180.0 - toDegrees(PlanetNoise.north(shape, x.toDouble(), z.toDouble()))).roundToLong().mod(360L).toInt()
		val latitude = toDegrees(PlanetNoise.latitude(shape, x.toDouble(), z.toDouble()))
		val longitude = toDegrees(PlanetNoise.longitude(shape, x.toDouble(), z.toDouble()))
		return listOf(
			"Facing (true): ${WINDS[(way / 22.5).roundToInt().mod(16)]}, $way°",
			"$name: %.3f° %s, %.3f° %s".format(abs(latitude), if (latitude < 0.0) "S" else "N", abs(longitude), if (longitude < 0.0) "W" else "E"),
		)
	}

	private const val FACING = "Facing: "
}
