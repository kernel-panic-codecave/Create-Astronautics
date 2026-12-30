package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Latitude and longitude on the map: a place's told ([name]), and their lines over it ([draw]), which curve as the planet's folded out flat. */
object MapDegrees {
	/** Degrees between lines, whichever of them leaves the lines [APART] pixels or more apart. */
	private val STEPS = listOf(0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 45.0)
	private const val APART = 80.0
	/** Pixels between the places they're worked out at: straight between. */
	private const val CELL = 14.0
	private const val COLOUR = 0x70FFFFFF
	private const val MAIN = 0xB0FFD870.toInt()
	private const val TEXT = 0xFFE8E8E8.toInt()
	/** Where across the screen latitudes are written, and how far up from its foot longitudes. */
	private const val ACROSS = 76.0
	private const val UP = 9.0

	fun latitude(degrees: Double, places: Int): String = write(degrees, places, 'N', 'S')
	fun longitude(degrees: Double, places: Int): String = write(degrees, places, 'E', 'W')

	/** (Neither side's letter on the line between them; nor at 180°, which is both.) */
	private fun write(degrees: Double, places: Int, over: Char, under: Char): String {
		val text = "%.${places}f°".format(abs(degrees))
		return if (abs(degrees) < 1e-9 || abs(degrees) > 180.0 - 1e-9) text else "$text ${if (degrees < 0.0) under else over}"
	}

	/** Block ([x], [z])'s latitude and longitude on a planet of [shape], to so many [places]. */
	fun name(shape: PlanetNoise.Shape, x: Int, z: Int, places: Int): String =
		"${latitude(toDegrees(PlanetNoise.latitude(shape, x + 0.5, z + 0.5)), places)}, ${longitude(toDegrees(PlanetNoise.longitude(shape, x + 0.5, z + 0.5)), places)}"

	/** From [a] to [b] the short way round. */
	private fun turn(a: Double, b: Double) = (b - a + 180.0).mod(360.0) - 180.0

	fun draw(graphics: GuiGraphics, view: MapView, shape: PlanetNoise.Shape, width: Int, height: Int) {
		val across = ceil(width / CELL).toInt() + 1; val down = ceil(height / CELL).toInt() + 1
		val latitudes = DoubleArray(across * down); val longitudes = DoubleArray(across * down)
		for (j in 0 until down) for (i in 0 until across) {
			val wx = view.worldX(i * CELL, j * CELL); val wz = view.worldZ(i * CELL, j * CELL)
			val move = shape.onto(floor(wx).toLong(), floor(wz).toLong())
			val x = move.x(wx); val z = move.z(wz)
			latitudes[j * across + i] = toDegrees(PlanetNoise.latitude(shape, x, z))
			longitudes[j * across + i] = toDegrees(PlanetNoise.longitude(shape, x, z))
		}
		val thin = (1.0 / Minecraft.getInstance().window.guiScale).toFloat()
		lines(graphics, latitudes, across, down, thin, false, width, height)
		lines(graphics, longitudes, across, down, thin, true, width, height)
	}

	/** The step whose lines are far enough apart by how fast [values] change at the screen's middle. */
	private fun step(values: DoubleArray, across: Int, down: Int): Double {
		val at = down / 2 * across + across / 2
		val each = hypot(turn(values[at], values[at + 1]), turn(values[at], values[at + across])) / CELL
		return STEPS.firstOrNull { it >= each * APART } ?: STEPS.last()
	}

	/** The lines along which [values] (a grid of them, degrees) are whole steps, in each half of each cell; and what each is, where it crosses the screen's side or foot. */
	private fun lines(graphics: GuiGraphics, values: DoubleArray, across: Int, down: Int, thin: Float, round: Boolean, width: Int, height: Int) {
		val step = step(values, across, down)
		val places = when { step >= 1.0 -> 0; step >= 0.1 -> 1; step >= 0.01 -> 2; else -> 3 }
		val labels = LinkedHashMap<Long, Pair<Double, Double>>()
		for (j in 0 until down - 1) for (i in 0 until across - 1) for (half in 0..1) {
			val ax = i + half; val ay = j + half
			val a = values[ay * across + ax]
			// (By how far each is from the first: longitudes go round.)
			val b = a + turn(a, values[j * across + i + 1]); val c = a + turn(a, values[(j + 1) * across + i])
			val low = minOf(a, b, c); val high = maxOf(a, b, c)
			// (At a pole they all meet.)
			if (high - low > 60.0 || high - low > 6 * step) continue
			var n = ceil(low / step).toLong()
			while (n * step < high) {
				val v = n * step
				val ends = ArrayList<Pair<Double, Double>>(2)
				fun edge(x0: Int, y0: Int, v0: Double, x1: Int, y1: Int, v1: Double) {
					if ((v0 <= v) == (v1 <= v)) return
					val t = (v - v0) / (v1 - v0)
					ends += (x0 + (x1 - x0) * t) * CELL to (y0 + (y1 - y0) * t) * CELL
				}
				edge(ax, ay, a, i + 1, j, b); edge(i + 1, j, b, i, j + 1, c); edge(i, j + 1, c, ax, ay, a)
				if (ends.size == 2) {
					val (x0, y0) = ends[0]; val (x1, y1) = ends[1]
					val whole = (n + (180.0 / step).roundToInt()).mod((360.0 / step).roundToInt().toLong()) - (180.0 / step).roundToInt()
					MapLook.line(graphics, x0, y0, x1, y1, thin, if (whole == 0L) MAIN else COLOUR)
					if (round) { val y = height - UP; if ((y0 < y) != (y1 < y)) labels.putIfAbsent(whole, x0 + (x1 - x0) * (y - y0) / (y1 - y0) to y) }
					else if ((x0 < ACROSS) != (x1 < ACROSS)) labels.putIfAbsent(whole, ACROSS to y0 + (y1 - y0) * (ACROSS - x0) / (x1 - x0))
				}
				n++
			}
		}
		val font = Minecraft.getInstance().font
		for ((whole, at) in labels) {
			val text = if (round) longitude(whole * step, places) else latitude(whole * step, places)
			val half = font.width(text) / 2
			val x = if (round) at.first.roundToInt() - half else at.first.roundToInt()
			// (Clear of the buttons at the foot, and of the screen's corners.)
			if (round && (x < ACROSS || x + 2 * half > width - 4 || abs(at.first - width / 2.0) < half + 42)) continue
			if (!round && (at.second < 12 || at.second > height - 24)) continue
			graphics.drawString(font, text, x, at.second.roundToInt() - if (round) 4 else 9, TEXT)
		}
	}
}
