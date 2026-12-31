package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.map.Structures
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** The structures satellites have seen ([Structures]), marked on the map once it's zoomed in: each by the game's own map marks where it has one, named as it's pointed at, or all of them close up. */
object StructureMarks {
	/** The zooms (blocks one of the map's pixels) they're shown from, and named from. */
	const val FARTHEST = 8.0
	private const val NAMED = 0.8

	/** How near one the mouse is to be for its name (the map's pixels), and how far from the middle they're looked for (blocks). */
	private const val POINTED = 7.0
	private const val REACH = 10_000.0

	/** The game's own marks (textures/map/decorations), by what each is of. */
	private val MARKS = mapOf("village_plains" to "plains_village", "village_desert" to "desert_village", "village_savanna" to "savanna_village", "village_snowy" to "snowy_village",
		"village_taiga" to "taiga_village", "jungle_pyramid" to "jungle_temple", "swamp_hut" to "swamp_hut", "mansion" to "woodland_mansion")
		.map { (of, mark) -> "minecraft:$of" to ResourceLocation.withDefaultNamespace("textures/map/decorations/$mark.png") }.toMap()

	/** How many were drawn last (tests), and what they were. */
	var drawn: List<Structures.Found> = emptyList()
		private set

	/** Drawn over the map of [planet]'s ground at [blocks] blocks a pixel: [place], what's under a place on the screen; [screen], where a place is on it. */
	fun draw(graphics: GuiGraphics, planet: PlanetGravity.Planet, blocks: Double, width: Int, height: Int, mouseX: Int, mouseY: Int,
			place: (Double, Double) -> Pair<Double, Double>, screen: (Double, Double, Double) -> Pair<Double, Double>?) {
		drawn = emptyList()
		val level = Minecraft.getInstance().level ?: return
		val survey = Satellites.client(Satellites.Planet(planet.star, planet.body.path)) ?: return
		val shape = planet.shape.takeIf { PlanetSurfaces.wraps(level) }
		val dimension = level.dimension().location().toString()
		val (mx, mz) = place(width / 2.0, height / 2.0)
		val corners = listOf(place(0.0, 0.0), place(width.toDouble(), 0.0), place(0.0, height.toDouble()), place(width.toDouble(), height.toDouble()))
		val wide = corners.maxOf { abs(it.first - mx) }.coerceAtMost(REACH); val high = corners.maxOf { abs(it.second - mz) }.coerceAtMost(REACH)
		// (The regions in sight, the middle's first; past an edge of the map, what's really there.)
		val step = Structures.REGION / 2.0
		val regions = LinkedHashSet<Pair<Int, Int>>()
		val across = floor(wide / step).toInt() + 1; val down = floor(high / step).toInt() + 1
		for ((i, j) in (-across..across).flatMap { i -> (-down..down).map { i to it } }.sortedBy { (i, j) -> i * i + j * j }) {
			val x = floor(mx + (i * step).coerceIn(-wide, wide)).toLong(); val z = floor(mz + (j * step).coerceIn(-high, high)).toLong()
			val move = shape?.onto(x, z)
			regions += (move?.blockX(x) ?: x).floorDiv(Structures.REGION).toInt() to (move?.blockZ(z) ?: z).floorDiv(Structures.REGION).toInt()
		}
		val scale = MapLook.scale()
		var pointed: Triple<Structures.Found, Double, Double>? = null
		var nearest = POINTED * scale
		val out = ArrayList<Structures.Found>()
		for ((rx, rz) in regions) for (each in Structures.client(dimension, rx, rz, survey)) {
			val near = shape?.near(each.x.toDouble(), each.z.toDouble(), mx, mz)
			val wx = near?.x(each.x + 0.5) ?: (each.x + 0.5); val wz = near?.z(each.z + 0.5) ?: (each.z + 0.5)
			if (abs(wx - mx) > REACH || abs(wz - mz) > REACH) continue
			val (px, py) = screen(wx, each.y + 1.0, wz) ?: continue
			if (px < -8 || px > width + 8 || py < -8 || py > height + 8) continue
			out += each
			MapLook.scaled(graphics, px, py, scale) { mark(graphics, each) }
			if (blocks <= NAMED && each.name.isNotEmpty()) MapLook.scaled(graphics, px, py, scale) { MapLook.strip(graphics, 0, 9, name(each)) }
			val off = hypot(px - mouseX, py - mouseY)
			if (off < nearest) { nearest = off; pointed = Triple(each, px, py) }
		}
		pointed?.let { (each, px, py) -> MapLook.scaled(graphics, px, py, scale) { MapLook.strip(graphics, 0, 9, name(each)) } }
		drawn = out
	}

	private fun mark(graphics: GuiGraphics, of: Structures.Found) {
		val mark = MARKS[of.name]
		when {
			mark != null -> graphics.blit(mark, -5, -5, 10, 10, 0f, 0f, 8, 8, 8, 8)
			of.name.isEmpty() -> { MapLook.disk(graphics, -5, -5, 10, DARK); graphics.drawString(Minecraft.getInstance().font, "?", -2, -4, AMBER, false) }
			else -> { MapLook.disk(graphics, -5, -5, 10, DARK); MapLook.disk(graphics, -4, -4, 8, AMBER); graphics.fill(-1, -2, 1, 2, DARK); graphics.fill(-2, -1, 2, 2, DARK) }
		}
	}
	private const val DARK = 0xFF101A28.toInt()
	private const val AMBER = 0xFFFFB43C.toInt()

	/** [of]'s name: as the language has it, or its own tidied. */
	fun name(of: Structures.Found): Component {
		if (of.name.isEmpty()) return Component.translatable("map.astronautics.structure.unknown")
		val id = ResourceLocation.parse(of.name)
		return Component.translatableWithFallback("structure.${id.namespace}.${id.path.replace('/', '.')}", id.path.substringAfterLast('/').split('_').joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } })
	}
}
