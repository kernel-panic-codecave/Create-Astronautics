package net.kernelpanicsoft.astronautics.client.galaxy

import net.kernelpanicsoft.astronautics.space.Doomed
import net.kernelpanicsoft.astronautics.physics.galaxy.Death
import net.minecraft.ChatFormatting
import net.minecraft.Util
import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.blaze3d.vertex.VertexSorting
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.Greek
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StarSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import org.joml.Matrix4f
import org.lwjgl.glfw.GLFW
import java.util.concurrent.CompletableFuture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A debug map of the world's galaxy (the client's own copy, [GalaxyWorld.client]), in 3D: a camera orbiting a focus.
 * The galaxy's glow, gas and dust ([GalaxyGas]) behind it all, from far out and from in it; far out, glowing points over it drawn
 * from its own density (each a great many stars); close in, its real stars round the focus at the galactic clock's
 * time, small glowing renders coloured by temperature and sized by brightness; hovering one names its system, clicking
 * it focuses it.
 *
 * Left drag orbits, right drag pans, scroll zooms toward the focus; H flies to home, T looks from above, E edge on. The
 * search box takes a star id, home, coordinates (light years) or part of a name (among the stars round the focus).
 */
class GalaxyMapScreen(private val galaxy: Galaxy, private val parent: Screen? = null) : Screen(Component.translatable("screen.astronautics.galaxy_map")) {
	// (Back to where it was opened from: a new world's galaxy settings, when it's their preview.)
	override fun onClose() {
		minecraft?.setScreen(parent)
	}

	private val focus = DoubleArray(3)

	/** The star last clicked (ringed). */
	private var selected: Placed? = null

	/** The selected star (tests), or null. */
	val selectedStar: Star? get() = selected?.star

	/** Selects the shown star [id] (as a click on it does, but for its focus); false if it isn't shown. */
	fun select(id: Long): Boolean {
		selected = shown.firstOrNull { it.star.id == id } ?: return false
		return true
	}

	/** The ids of the stars shown now (tests). */
	val shownIds: List<Long> get() = shown.map { it.star.id }
	private var yaw = 0.3
	private var pitch = 0.6
	/** How far the camera is from its focus (light years). */
	var distance = 2.4 * galaxy.radius
		private set

	/** How far down its words and search box start (GUI pixels): under the map screen's bar, as a view of it (MapScreen). */
	var inset = 0

	/** Sprites: positions (light years), colours (ARGB), sizes (GUI pixels). */
	private class Layer(val x: DoubleArray, val y: DoubleArray, val z: DoubleArray, val colour: IntArray, val size: FloatArray)

	private var cloud: CompletableFuture<Layer>? = null
	private var points: Layer? = null

	private var stars: CompletableFuture<List<Placed>>? = null
	private var shown: List<Placed> = emptyList()
	private var tooMany = false

	/** A star and where it is now (light years). */
	private val DOOMED = 0xFFFF5040.toInt()

	private class Placed(val star: Star, val x: Double, val y: Double, val z: Double)

	/** A search result: what to call it, and where to fly (light years). */
	private class Found(val label: String, val x: Double, val y: Double, val z: Double, val near: Double)

	private lateinit var search: EditBox
	private var searching: CompletableFuture<List<Found>>? = null
	private var found: List<Found> = emptyList()
	private var searchedFor = ""

	private val glowId = CreateAstronautics.id("galaxy_map/glow")
	private val starId = CreateAstronautics.id("galaxy_map/star")

	override fun init() {
		// (Its sectors' names, measured off thread: the render thread shows them once they're in.)
		if (!galaxy.sectors.namesReady) GalaxyWorld.async { galaxy.sectors.prepareNames() }
		if (points == null && cloud == null) cloud = GalaxyWorld.async { buildCloud() }
		val textures = Minecraft.getInstance().textureManager
		textures.register(glowId, DynamicTexture(sprite { r, _, _ -> exp(-r * r * 9.0) }))
		textures.register(starId, DynamicTexture(sprite { r, dx, dy ->
			// (A core, a halo, and thin spikes along the axes.)
			val spikes = exp(-abs(dx) * 60.0) * exp(-abs(dy) * 4.0) + exp(-abs(dy) * 60.0) * exp(-abs(dx) * 4.0)
			min(1.0, exp(-r * r * 60.0) + 0.35 * exp(-r * r * 10.0) + 0.5 * spikes)
		}))
		search = EditBox(font, width - SEARCH_WIDTH - 6, 6 + inset, SEARCH_WIDTH, 16, Component.translatable("screen.astronautics.galaxy_map.search"))
		search.setHint(Component.translatable("screen.astronautics.galaxy_map.search_hint"))
		search.setMaxLength(64)
		search.setValue(searchedFor)
		search.setResponder { text -> startSearch(text) }
		addRenderableWidget(search)
	}

	/** A white sprite whose alpha is [shape] of (radius 0..1, dx, dy). */
	private fun sprite(shape: (Double, Double, Double) -> Double): NativeImage {
		val n = 64
		val image = NativeImage(n, n, false)
		for (i in 0 until n) for (j in 0 until n) {
			val dx = (i + 0.5) / n * 2.0 - 1.0
			val dy = (j + 0.5) / n * 2.0 - 1.0
			val r = sqrt(dx * dx + dy * dy)
			val a = if (r > 1.0) 0 else (255 * shape(r, dx, dy).coerceIn(0.0, 1.0)).toInt()
			image.setPixelRGBA(i, j, (a shl 24) or 0xFFFFFF)
		}
		return image
	}

	/** The galaxy's countless stars: glowing points from its density, fewer seen where there's dust before them. */
	private fun buildCloud(): Layer {
		val r = galaxy.radius
		val random = SeededRandom(galaxy.seed xor 0x6A1AL)
		val out = DoubleArray(4)
		val x = DoubleArray(POINTS); val y = DoubleArray(POINTS); val z = DoubleArray(POINTS)
		val c = IntArray(POINTS)
		for (n in 0 until POINTS) {
			galaxy.shape.sample(random, out)
			x[n] = out[0] * r; y[n] = out[1] * r; z[n] = out[2] * r
			// (Old stars yellow-orange, young ones blue-white; a few bright, most faint.)
			val young = out[3]
			val dust = galaxy.shape.gas(out[0], 0.0, out[2])
			val alpha = (0.05 + 0.4 * random.nextDouble().pow(4)) / (1.0 + DIMMED * dust)
			c[n] = ((alpha * 255).toInt().coerceIn(1, 255) shl 24) or (((1.0 - 0.35 * young) * 255).toInt() shl 16) or
				(((0.80 - 0.02 * young) * 255).toInt() shl 8) or ((0.55 + 0.45 * young) * 255).toInt()
		}
		return Layer(x, y, z, c, FloatArray(POINTS) { 1.2f })
	}

	// (Outside a world (a new world's preview) its start: there's no clock, nor the server config that runs it.)
	private fun years(): Double = minecraft?.level?.let(GalaxyWorld::years) ?: 0.0

	// The camera: at the focus plus distance along (yaw, pitch), looking at the focus.
	private val camera = DoubleArray(3)
	private val forward = DoubleArray(3)
	private val right = DoubleArray(3)
	private val up = DoubleArray(3)

	private fun placeCamera() {
		val cp = cos(pitch)
		val back = doubleArrayOf(cp * sin(yaw), sin(pitch), cp * cos(yaw))
		for (k in 0..2) { camera[k] = focus[k] + distance * back[k]; forward[k] = -back[k] }
		// (Right: forward × world up; up: right × forward.)
		right[0] = -forward[2]; right[1] = 0.0; right[2] = forward[0]
		val l = sqrt(right[0] * right[0] + right[2] * right[2]).coerceAtLeast(1e-9)
		right[0] /= l; right[2] /= l
		up[0] = right[1] * forward[2] - right[2] * forward[1]
		up[1] = right[2] * forward[0] - right[0] * forward[2]
		up[2] = right[0] * forward[1] - right[1] * forward[0]
	}

	private val tanHalf = tan(FOV / 2.0)

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		graphics.fill(0, 0, width, height, 0xFF010103.toInt())
		graphics.flush()
		placeCamera()
		cloud?.takeIf { it.isDone }?.let { points = it.getNow(null); cloud = null }
		searching?.takeIf { it.isDone }?.let { found = it.getNow(emptyList()); searching = null }
		val t = years()
		val nearStars = starsShown() > 0.0
		if (nearStars) refreshStars(t) else shown = emptyList()
		if (tilesShown() > 0.0 || nearStars) refreshTiles() else tiles = emptyList()
		draw3d()
		val hovered = if (nearStars) hover(mouseX, mouseY) else null
		val hoveredTile = if (hovered == null && tilesShown() > 0.3) hoverTile(mouseX, mouseY) else null
		this.hoveredTile = hoveredTile
		hoveredTile?.let { tile ->
			project(tile.x, tile.y, tile.z)?.let { (sx, sy) -> graphics.drawCenteredString(font, tile.name, sx.toInt(), sy.toInt() - 4, 0xFFE8D8A0.toInt()) }
		}
		// Home.
		val home = galaxy.position(galaxy.home, t)
		project(home[0], home[1], home[2])?.let { (sx, sy) ->
			val hx = sx.toInt(); val hy = sy.toInt()
			graphics.fill(hx - 4, hy, hx + 5, hy + 1, 0xFFFFD040.toInt())
			graphics.fill(hx, hy - 4, hx + 1, hy + 5, 0xFFFFD040.toInt())
			graphics.drawString(font, "Sol", hx + 6, hy - 4, 0xFFFFD040.toInt())
		}
		// The central black hole.
		project(0.0, 0.0, 0.0)?.let { (sx, sy) ->
			ring(graphics, sx, sy, 4.0, 0xFFB070FF.toInt())
			graphics.drawString(font, "Central black hole", sx.toInt() + 7, sy.toInt() - 4, 0xFFB070FF.toInt())
		}
		// Those known to be about to die, beating, and how long they have.
		for (death in doomed()) {
			project(death.place[0], death.place[1], death.place[2])?.let { (sx, sy) ->
				ring(graphics, sx, sy, 5.0 + 1.5 * sin(Util.getMillis() / 250.0), DOOMED)
				graphics.drawString(font, words(death), sx.toInt() + 9, sy.toInt() - 4, DOOMED)
			}
		}
		// The selected star, ringed.
		selected?.let { star ->
			project(star.x, star.y, star.z)?.let { (sx, sy) -> ring(graphics, sx, sy, 9.0, 0xFFFFFFFF.toInt()) }
		}
		// Where you are: in space your place in light years (your cell's dimension); elsewhere home (the overworld's Earth).
		you()?.let { at ->
			project(at[0], at[1], at[2])?.let { (sx, sy) ->
				val x = sx.toInt(); val y = sy.toInt()
				ring(graphics, sx, sy, 5.0, 0xFF60E0FF.toInt())
				graphics.fill(x, y, x + 1, y + 1, 0xFF60E0FF.toInt())
				graphics.drawString(font, "You", x + 7, y + 3, 0xFF60E0FF.toInt())
			}
		}
		val lines = listOf(
			"${galaxy.parameters.preset.id}, %.3g stars, radius %.0f ly".format(galaxy.parameters.stars, galaxy.radius),
			"focus (%.1f, %.1f, %.1f) ly, %.3g ly away; in sector %s".format(focus[0], focus[1], focus[2], distance, focusSectorName()),
			"galactic time %.4g years".format(t),
			if (!nearStars) (if (tiles.isNotEmpty()) "${tiles.size} sectors round the focus: zoom into one for its stars" else "zoom in to see sectors")
			else if (tooMany) "too many stars here: zoom in" else "${shown.size} stars shown",
			"left drag: orbit, right drag: pan, scroll: zoom, click a star or sector: focus, H: home, T: above, E: edge on",
		)
		// (As a view of the map screen, only what a player wants to know.)
		val told = if (inset == 0) lines else listOf("Sector ${focusSectorName()}, from ${if (distance < 1000.0) "%.3g" else "%,.0f"} light years".format(distance), lines[3],
			"Left drag turns, right drag moves, scroll zooms", "Click a star or sector to go to it, H for home")
		// (As a view of the map, beside its buttons, down the left.)
		for ((n, line) in told.withIndex()) graphics.drawString(font, line, if (inset == 0) 6 else 42, 6 + 10 * n, 0xFFC0C8D8.toInt())
		super.render(graphics, mouseX, mouseY, partialTick)
		drawResults(graphics, mouseX, mouseY)
		hovered?.let { tooltip(graphics, it, mouseX, mouseY) }
	}

	// The search's results under its box, each a line to click.
	private fun drawResults(graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
		if (search.value.isBlank()) return
		val x = search.x
		var y = search.y + search.height + 2
		if (searching != null && found.isEmpty()) {
			graphics.drawString(font, "searching...", x + 2, y + 2, 0xFF8890A0.toInt())
			return
		}
		if (found.isEmpty()) {
			graphics.drawString(font, "nothing found near the focus", x + 2, y + 2, 0xFF8890A0.toInt())
			return
		}
		for (result in found.take(RESULTS)) {
			val over = mouseX in x until x + SEARCH_WIDTH && mouseY in y until y + 11
			graphics.fill(x, y, x + SEARCH_WIDTH, y + 11, if (over) 0xC0303850.toInt() else 0xA0101018.toInt())
			graphics.drawString(font, font.plainSubstrByWidth(result.label, SEARCH_WIDTH - 4), x + 2, y + 2, 0xFFD8E0F0.toInt())
			y += 11
		}
	}

	/** The result line under ([mouseX], [mouseY]), if any. */
	private fun resultAt(mouseX: Double, mouseY: Double): Found? {
		if (search.value.isBlank()) return null
		val top = search.y + search.height + 2
		if (mouseX < search.x || mouseX >= search.x + SEARCH_WIDTH || mouseY < top) return null
		return found.take(RESULTS).getOrNull(((mouseY - top) / 11).toInt())
	}

	/**
	 * A search for [text], off thread: home; a star id; coordinates (three numbers, light years); else a name's part
	 * among the stars round the focus (names are each star's own, generated: they can't be looked up galaxy-wide).
	 */
	private fun startSearch(text: String) {
		searchedFor = text
		val query = text.trim()
		if (query.isEmpty()) { found = emptyList(); return }
		val at = focus.copyOf()
		val t = years()
		searching = GalaxyWorld.async {
			val results = ArrayList<Found>()
			fun star(star: Star, near: Double) {
				val p = galaxy.position(star, t)
				results += Found(galaxy.fullName(star), p[0], p[1], p[2], near)
			}
			val lower = query.lowercase()
			if (lower == "home" || "sol".startsWith(lower)) star(galaxy.home, 20.0)
			if (lower.length >= 3 && ("core".startsWith(lower) || "black hole".startsWith(lower) || "centre".startsWith(lower)))
				results += Found("central black hole", 0.0, 0.0, 0.0, 20.0)
			// (A designation, a full name ending in one, or a raw id: anywhere in the galaxy.)
			galaxy.lookup(query)?.takeIf { it.id != StarId.HOME }?.let { star(it, 20.0) }
			// (A sector by its name: anywhere.)
			galaxy.sectors.parse(query)?.let { c ->
				val centre = galaxy.sectors.centre(c[0], c[1], c[2])
				results += Found("sector ${galaxy.sectors.name(c[0], c[1], c[2])}", centre[0], centre[1], centre[2], 1.2 * galaxy.sectors.size)
			}
			val numbers = query.split(Regex("[,\\s]+")).mapNotNull { it.toDoubleOrNull() }
			if (numbers.size == 3) results += Found("(%.1f, %.1f, %.1f) ly".format(numbers[0], numbers[1], numbers[2]), numbers[0], numbers[1], numbers[2], 40.0)
			if (results.isEmpty() && lower.length >= 2) {
				// (Names round the focus: as far out as holds a few tens of thousands of stars.)
				val density = galaxy.density(at[0], at[1], at[2]).coerceAtLeast(1e-12)
				val reach = min(SEARCH_REACH, cbrt(SEARCH_STARS / (density * 4.0 / 3.0 * PI)))
				val matches = galaxy.near(at[0], at[1], at[2], reach, t)
					.map { it to StarSystem.nameOf(galaxy, it) }
					.filter { (_, name) -> name.lowercase().contains(lower) }
				val p = DoubleArray(3)
				for ((s, _) in matches.sortedBy { (s, _) -> galaxy.position(s, t, p); (p[0] - at[0]).pow(2) + (p[1] - at[1]).pow(2) + (p[2] - at[2]).pow(2) }.take(RESULTS)) star(s, 20.0)
			}
			results
		}
	}

	private fun flyTo(result: Found) {
		focus[0] = result.x; focus[1] = result.y; focus[2] = result.z
		distance = min(distance, result.near)
	}

	/** View space of a point: (right, up, depth) from the camera; false if it's behind it. */
	private fun view(x: Double, y: Double, z: Double, out: DoubleArray): Boolean {
		val dx = x - camera[0]; val dy = y - camera[1]; val dz = z - camera[2]
		val depth = dx * forward[0] + dy * forward[1] + dz * forward[2]
		if (depth <= distance * 1e-4) return false
		out[0] = dx * right[0] + dy * right[1] + dz * right[2]
		out[1] = dx * up[0] + dy * up[1] + dz * up[2]
		out[2] = depth
		return true
	}

	/** A point's place on screen (GUI pixels), or null if behind the camera. */
	private fun project(x: Double, y: Double, z: Double): Pair<Double, Double>? {
		val v = DoubleArray(3)
		if (!view(x, y, z, v)) return null
		val aspect = width.toDouble() / height
		return (width / 2.0 + v[0] / (v[2] * tanHalf * aspect) * width / 2.0) to (height / 2.0 - v[1] / (v[2] * tanHalf) * height / 2.0)
	}

	private fun draw3d() {
		// (Right, up and against its way, by row.)
		val turned = Matrix4f(
			right[0].toFloat(), up[0].toFloat(), -forward[0].toFloat(), 0f,
			right[1].toFloat(), up[1].toFloat(), -forward[1].toFloat(), 0f,
			right[2].toFloat(), up[2].toFloat(), -forward[2].toFloat(), 0f,
			0f, 0f, 0f, 1f)
		GalaxyGas.map(galaxy, camera, distance, turned, Matrix4f().perspective(FOV.toFloat(), width.toFloat() / height, 1f, 1000f))
		RenderSystem.backupProjectionMatrix()
		RenderSystem.setProjectionMatrix(Matrix4f().perspective(FOV.toFloat(), width.toFloat() / height, 1e-3f, 10f), VertexSorting.DISTANCE_TO_ORIGIN)
		val modelView = RenderSystem.getModelViewStack()
		modelView.pushMatrix()
		modelView.identity()
		RenderSystem.applyModelViewMatrix()
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
		// (Levels of detail, each fading into the next: the galaxy's cloud, its sectors as tiles, their stars.)
		val far = cloudShown()
		points?.takeIf { far > 0.0 }?.let { layer ->
			RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
			RenderSystem.setShaderTexture(0, glowId)
			sprites(layer.x.size, { layer.x[it] }, { layer.y[it] }, { layer.z[it] }, { layer.colour[it] }, { layer.size[it].toDouble() }, far)
		}
		val tileFade = tilesShown()
		val starFade = starsShown()
		val owner = tileOwner
		val list = tiles
		// (A sector whose stars are in: its points fade out as they come in.)
		val replaced = BooleanArray(list.size) { list[it].sector.toList() in loaded }
		val tilePoint = max(tileFade, if (loaded.isEmpty()) 0.0 else 1.0)
		tilePoints?.takeIf { tilePoint > 0.0 && owner.size == it.x.size }?.let { layer ->
			RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
			RenderSystem.setShaderTexture(0, glowId)
			sprites(layer.x.size, { layer.x[it] }, { layer.y[it] }, { layer.z[it] }, { i ->
				val c = layer.colour[i]
				val fade = if (owner[i] < replaced.size && replaced[owner[i]]) 1.0 - starFade else tileFade.coerceAtLeast(if (loaded.isEmpty()) 0.0 else starFade)
				((((c ushr 24) and 0xFF) * fade).toInt() shl 24) or (c and 0xFFFFFF)
			}, { layer.size[it].toDouble() }, 1.0)
		}
		if (starFade > 0.0 && shown.isNotEmpty()) {
			RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
			RenderSystem.setShaderTexture(0, starId)
			sprites(shown.size, { shown[it].x }, { shown[it].y }, { shown[it].z }, { starColour(shown[it].star) }, { starSize(shown[it].star) }, starFade)
		}
		// (The hovered sector's outline, and the focus's.)
		RenderSystem.defaultBlendFunc()
		hoveredTile?.let { outline(it.sector, 0xC0E8D8A0.toInt()) }
		// (The focus's sector, and faintly the ones round it: the tiling.)
		val lattice = max(tileFade, starFade)
		if (lattice > 0.0) {
			val at = galaxy.sectors.at(focus[0], focus[1], focus[2])
			for (i in -1..1) for (j in -1..1) for (k in -1..1) {
				val own = i == 0 && j == 0 && k == 0
				val alpha = ((if (own) 0x70 else 0x1C) * lattice).toInt()
				if (alpha > 0) outline(intArrayOf(at[0] + i, at[1] + j, at[2] + k), (alpha shl 24) or 0x80A0FF)
			}
		}
		RenderSystem.defaultBlendFunc()
		RenderSystem.enableDepthTest()
		RenderSystem.enableCull()
		modelView.popMatrix()
		RenderSystem.applyModelViewMatrix()
		RenderSystem.restoreProjectionMatrix()
	}

	/**
	 * Camera-facing quads at each point (view space, scaled into the projection's 1e-3..10 depth range), [size] in GUI
	 * pixels; alpha scaled by [fade].
	 */
	private fun sprites(count: Int, x: (Int) -> Double, y: (Int) -> Double, z: (Int) -> Double, colour: (Int) -> Int, size: (Int) -> Double, fade: Double) {
		if (count == 0) return
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		val v = DoubleArray(3)
		// (View space shrunk so the far plane at 10 holds everything.)
		val unit = (distance + 3.0 * galaxy.radius) / 9.0
		val perPixel = 2.0 * tanHalf / height
		for (i in 0 until count) {
			if (!view(x(i), y(i), z(i), v)) continue
			val c = colour(i)
			val alpha = (((c ushr 24) and 0xFF) * fade).toInt()
			if (alpha <= 0) continue
			val half = 0.5 * size(i) * perPixel * v[2]
			val argb = (alpha shl 24) or (c and 0xFFFFFF)
			val cx = (v[0] / unit).toFloat(); val cy = (v[1] / unit).toFloat(); val cz = (-v[2] / unit).toFloat()
			val h = (half / unit).toFloat()
			builder.addVertex(cx - h, cy - h, cz).setUv(0f, 1f).setColor(argb)
			builder.addVertex(cx + h, cy - h, cz).setUv(1f, 1f).setColor(argb)
			builder.addVertex(cx + h, cy + h, cz).setUv(1f, 0f).setColor(argb)
			builder.addVertex(cx - h, cy + h, cz).setUv(0f, 0f).setColor(argb)
		}
		builder.build()?.let(BufferUploader::drawWithShader)
	}

	private fun starColour(star: Star): Int = if (star.temperature <= 0.0) 0xFF9040E0.toInt() else (0xFF shl 24) or star.colour

	/** A star's render size in GUI pixels, by its brightness (log). */
	private fun starSize(star: Star): Double = (8.0 + 2.5 * ln(max(star.totalLuminosity, 1e-4)) / ln(10.0)).coerceIn(4.0, 18.0)

	// Levels of detail by distance, in sectors: stars within a few, tiles out to tens, the cloud beyond; and the cloud
	// whenever the whole galaxy's in view (from about its radius out), however few sectors it spans: a small galaxy
	// looks as a big one does from as far, not as a scatter of sector tiles.
	private fun smooth(from: Double, to: Double, v: Double): Double {
		val t = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
		return t * t * (3.0 - 2.0 * t)
	}

	private fun starsShown(): Double = 1.0 - smooth(1.5, 4.0, distance / galaxy.sectors.size)
	private fun tilesShown(): Double = smooth(1.5, 4.0, distance / galaxy.sectors.size) * (1.0 - cloudShown())
	private fun cloudShown(): Double = max(smooth(40.0, 120.0, distance / galaxy.sectors.size), smooth(0.5, 1.5, distance / galaxy.radius))

	/**
	 * A sector drawn as a tile: where (its middle now, light years), its name, and points standing for its stars (drawn
	 * from its density: more where it holds more), each with a colour (their youth).
	 */
	private class Tile(val sector: IntArray, val name: String, val x: Double, val y: Double, val z: Double,
		val px: DoubleArray, val py: DoubleArray, val pz: DoubleArray, val colour: IntArray)

	/** Every tile's points together, for drawing, and which tile each is. */
	private var tilePoints: Layer? = null
	private var tileOwner = IntArray(0)

	private var tiles: List<Tile> = emptyList()
	private var tileWork: CompletableFuture<List<Tile>>? = null
	private var tilesAt: IntArray? = null
	private var hoveredTile: Tile? = null

	private fun focusSectorName(): String =
		if (!galaxy.sectors.namesReady) "..." else galaxy.sectors.at(focus[0], focus[1], focus[2]).let { galaxy.sectors.name(it[0], it[1], it[2]) }

	// The sectors round the focus's: summarised off thread (their stars' count and youth from the density) when the focus
	// moves to another sector; empty ones left out.
	private fun refreshTiles() {
		tileWork?.takeIf { it.isDone }?.let { done ->
			tiles = done.getNow(emptyList())
			tileWork = null
			val n = tiles.sumOf { it.px.size }
			val x = DoubleArray(n); val y = DoubleArray(n); val z = DoubleArray(n); val c = IntArray(n)
			val owner = IntArray(n)
			var k = 0
			for ((t, tile) in tiles.withIndex()) for (i in tile.px.indices) { x[k] = tile.px[i]; y[k] = tile.py[i]; z[k] = tile.pz[i]; c[k] = tile.colour[i]; owner[k] = t; k++ }
			tilePoints = Layer(x, y, z, c, FloatArray(n) { 2.0f })
			tileOwner = owner
		}
		val at = galaxy.sectors.at(focus[0], focus[1], focus[2])
		if (tileWork != null || tilesAt?.contentEquals(at) == true) return
		tilesAt = at
		val t = years()
		tileWork = GalaxyWorld.async {
			val out = ArrayList<Tile>()
			val reach = TILE_REACH
			for (i in -reach..reach) for (j in -reach / 2..reach / 2) for (k in -reach..reach) {
				val sx = at[0] + i; val sy = at[1] + j; val sz = at[2] + k
				val (stars, young) = galaxy.sectors.summary(sx, sy, sz).let { it[0] to it[1] }
				if (stars < 0.5) continue
				val c = galaxy.sectors.centre(sx, sy, sz)
				// (Turned with the galaxy since time 0, at its own radius's rate.)
				val rho = sqrt(c[0] * c[0] + c[2] * c[2])
				val turn = galaxy.angularRate(rho) * t
				val ct = cos(turn); val st = sin(turn)
				// (Its points: about the square root of its stars a third, placed by its density (rejection).)
				val random = SeededRandom(Hash.of(galaxy.seed, 0x711EL, sx.toLong(), sy.toLong(), sz.toLong()))
				val count = (sqrt(stars) / 4.0).toInt().coerceIn(1, 32)
				val size = galaxy.sectors.size
				var most = 0.0
				for (i2 in 0 until 3) for (j2 in 0 until 3) for (k2 in 0 until 3) most = max(most, galaxy.density((sx + (i2 + 0.5) / 3) * size, (sy + (j2 + 0.5) / 3) * size, (sz + (k2 + 0.5) / 3) * size))
				val px = DoubleArray(count); val py = DoubleArray(count); val pz = DoubleArray(count); val colour = IntArray(count)
				val red = 1.0 - 0.4 * young; val green = 0.82 - 0.05 * young; val blue = 0.55 + 0.45 * young
				val rgb = ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
				for (n in 0 until count) {
					var x0 = 0.0; var y0 = 0.0; var z0 = 0.0
					for (tries in 0 until 32) {
						x0 = (sx + random.nextDouble()) * size; y0 = (sy + random.nextDouble()) * size; z0 = (sz + random.nextDouble()) * size
						if (random.nextDouble() * 1.5 * most <= galaxy.density(x0, y0, z0)) break
					}
					px[n] = x0 * ct - z0 * st; py[n] = y0; pz[n] = x0 * st + z0 * ct
					val a = random.range(0.15, 0.5)
					colour[n] = ((a * 255).toInt() shl 24) or rgb
				}
				out += Tile(intArrayOf(sx, sy, sz), galaxy.sectors.name(sx, sy, sz), c[0] * ct - c[2] * st, c[1], c[0] * st + c[2] * ct, px, py, pz, colour)
			}
			out
		}
	}

	private fun hoverTile(mouseX: Int, mouseY: Int): Tile? {
		var best = Double.MAX_VALUE
		var hovered: Tile? = null
		for (tile in tiles) {
			val (sx, sy) = project(tile.x, tile.y, tile.z) ?: continue
			// (Within its glow's size on screen.)
			val v = DoubleArray(3)
			if (!view(tile.x, tile.y, tile.z, v)) continue
			val radius = 0.5 * galaxy.sectors.size / (v[2] * 2.0 * tanHalf / height)
			val d = (sx - mouseX).pow(2) + (sy - mouseY).pow(2)
			if (d < radius * radius && d < best) { best = d; hovered = tile }
		}
		return hovered
	}

	/** Sector [sector]'s cube's edges, in [colour] (ARGB). */
	private fun outline(sector: IntArray, colour: Int) {
		val size = galaxy.sectors.size
		val corners = Array(8) { n ->
			doubleArrayOf((sector[0] + (n and 1)) * size, (sector[1] + ((n shr 1) and 1)) * size, (sector[2] + ((n shr 2) and 1)) * size)
		}
		val unit = (distance + 3.0 * galaxy.radius) / 9.0
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR)
		val v = DoubleArray(3)
		val w = DoubleArray(3)
		var any = false
		for (a in 0 until 8) for (bit in intArrayOf(1, 2, 4)) {
			val b = a or bit
			if (b == a) continue
			if (!view(corners[a][0], corners[a][1], corners[a][2], v) || !view(corners[b][0], corners[b][1], corners[b][2], w)) continue
			builder.addVertex((v[0] / unit).toFloat(), (v[1] / unit).toFloat(), (-v[2] / unit).toFloat()).setColor(colour)
			builder.addVertex((w[0] / unit).toFloat(), (w[1] / unit).toFloat(), (-w[2] / unit).toFloat()).setColor(colour)
			any = true
		}
		RenderSystem.setShader(GameRenderer::getPositionColorShader)
		builder.build()?.let { if (any) BufferUploader.drawWithShader(it) else it.close() }
		RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
	}

	// The stars round the focus: asked for off thread when the view has moved or zoomed enough.
	/** The sectors whose real stars are loaded ([shown]), as keys. */
	private var loaded: Set<List<Int>> = emptySet()
	private var loading: Set<List<Int>> = emptySet()
	private var loadedFor: List<Int>? = null
	/** Whether the focus's sector ([crowdedFor]) holds more stars than the map shows at once. */
	private var crowded = false
	private var crowdedFor: List<Int>? = null

	// The real stars of the focus's sector and its nearest neighbours, as many as the budget allows (their stars' count
	// from their density), loaded off thread when the focus moves to another sector: whole sectors, so a tile fills
	// with its stars as you zoom into it. Where the focus's own sector holds more than the budget (a big galaxy's core),
	// the cells nearest the focus instead, as many as it allows, again whenever the focus moves a few cells.
	private fun refreshStars(t: Double) {
		stars?.takeIf { it.isDone }?.let { shown = it.getNow(emptyList()); loaded = loading; stars = null }
		val sector = galaxy.sectors.at(focus[0], focus[1], focus[2]).toList()
		if (sector != crowdedFor) {
			crowdedFor = sector
			crowded = galaxy.sectors.summary(sector[0], sector[1], sector[2])[0] > MOST_STARS
		}
		val cell = IntArray(3) { floor(focus[it] / galaxy.cellSize).toInt() }
		val at = if (crowded) sector + cell.map { it.floorDiv(CELL_STEP) } else sector
		if (stars != null || at == loadedFor) return
		loadedFor = at
		val f = focus.copyOf()
		val dense = crowded
		stars = GalaxyWorld.async {
			val chosen = if (dense) nearestCells(cell) else nearestSectors(sector, f)
			tooMany = chosen.isEmpty()
			loading = if (dense) setOf(sector) else chosen.map { it.toList() }.toSet()
			val found = if (dense) chosen.flatMap { c -> galaxy.cell(c[0], c[1], c[2]) } else chosen.flatMap { s -> galaxy.sectors.stars(s[0], s[1], s[2]) }
			found.map { val p = galaxy.position(it, t); Placed(it, p[0], p[1], p[2]) }
		}
	}

	/** The focus's [sector] and its neighbours, nearest [f] first, while their stars fit the budget. */
	private fun nearestSectors(sector: List<Int>, f: DoubleArray): List<IntArray> {
		val size = galaxy.sectors.size
		val near = ArrayList<Pair<IntArray, Double>>()
		for (i in -1..1) for (j in -1..1) for (k in -1..1) {
			val s = intArrayOf(sector[0] + i, sector[1] + j, sector[2] + k)
			val c = galaxy.sectors.centre(s[0], s[1], s[2])
			near += s to ((c[0] - f[0]) * (c[0] - f[0]) + (c[1] - f[1]) * (c[1] - f[1]) + (c[2] - f[2]) * (c[2] - f[2])) / (size * size)
		}
		near.sortBy { it.second }
		val chosen = ArrayList<IntArray>()
		var budget = MOST_STARS
		for ((s, _) in near) {
			val expected = galaxy.sectors.summary(s[0], s[1], s[2])[0]
			if (expected > budget) break
			budget -= expected
			chosen += s
		}
		return chosen
	}

	/** The cells round [centre], shell by shell outwards, while their stars fit the budget. */
	private fun nearestCells(centre: IntArray): List<IntArray> {
		val chosen = ArrayList<IntArray>()
		var budget = MOST_STARS
		for (shell in 0..MOST_SHELLS) {
			val ring = ArrayList<IntArray>()
			for (i in -shell..shell) for (j in -shell..shell) for (k in -shell..shell) {
				if (maxOf(abs(i), abs(j), abs(k)) != shell) continue
				ring += intArrayOf(centre[0] + i, centre[1] + j, centre[2] + k)
			}
			// (A whole shell or none: the stars shown stay a cube round the focus.)
			val count = ring.sumOf { galaxy.cellCount(it[0], it[1], it[2]) }
			if (count > budget) break
			budget -= count
			chosen += ring
		}
		return chosen
	}

	private fun hover(mouseX: Int, mouseY: Int): Placed? {
		var best = 36.0
		var hovered: Placed? = null
		for (p in shown) {
			val (sx, sy) = project(p.x, p.y, p.z) ?: continue
			val d = (sx - mouseX).pow(2) + (sy - mouseY).pow(2)
			if (d < best) { best = d; hovered = p }
		}
		return hovered
	}

	private val described = HashMap<Long, List<Component>>()

	private fun tooltip(graphics: GuiGraphics, placed: Placed, mouseX: Int, mouseY: Int) {
		val star = placed.star
		val lines = described.getOrPut(star.id) {
			val system = galaxy.system(star)
			val worlds = system.planets.groupingBy { it.planetClass.letter }.eachCount().toSortedMap().entries
				.joinToString(" ") { "${it.key}${if (it.value > 1) "x${it.value}" else ""}" }
			val lines = ArrayList<Component>()
			lines += Component.literal(if (galaxy.sectors.namesReady) galaxy.fullName(star) else "...")
			lines += Component.literal("designation ${galaxy.designation.of(star.id)}")
			val kinds = listOf(Triple(star.kind, star.spectralClass, star.mass to star.temperature)) +
				star.companions.map { Triple(it.kind, it.spectralClass, it.mass to it.temperature) }
			for ((n, k) in kinds.withIndex()) {
				val label = if (kinds.size > 1) "${Greek.of(n)}: " else ""
				lines += Component.literal("$label${k.first.description}, class ${k.second.letter}, %.2f solar masses, %.0f K".format(k.third.first, k.third.second))
			}
			lines += Component.literal("${system.planets.size} planets${if (worlds.isNotEmpty()) " ($worlds)" else ""}, ${system.wormholes.size} wormholes")
			lines
		}
		graphics.renderComponentTooltip(font, lines + doomed().filter { it.star == star.id }.map { words(it).copy().withStyle(ChatFormatting.RED) }, mouseX, mouseY)
	}

	/** The stars about to die that are known, in the galaxy you're in. */
	private fun doomed(): List<Death> = if (galaxy !== GalaxyWorld.client) emptyList() else GalaxyWorld.doomed.mapNotNull { galaxy.deaths.of(it) }.filter { it.years > years() }

	private fun words(death: Death): Component = Component.translatable("map.astronautics.doomed", Doomed.words(Doomed.left(death, years())))

	/** Where you are in the galaxy (light years), or null if not in it (another galaxy's preview). */
	fun you(): DoubleArray? {
		val minecraft = minecraft ?: return null
		if (galaxy !== GalaxyWorld.client) return null
		val level = minecraft.level ?: return null
		val player = minecraft.player ?: return null
		return SpaceDimensions.lyAt(galaxy, level, player.position()) ?: galaxy.position(galaxy.home, years())
	}

	/** A ring of [radius] GUI pixels round ([x], [y]). */
	private fun ring(graphics: GuiGraphics, x: Double, y: Double, radius: Double, colour: Int) {
		val steps = 40
		for (k in 0 until steps) {
			val a = 2.0 * PI * k / steps
			val px = (x + radius * cos(a)).toInt()
			val py = (y + radius * sin(a)).toInt()
			graphics.fill(px, py, px + 1, py + 1, colour)
		}
	}

	private var pressX = 0.0
	private var pressY = 0.0

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		resultAt(mouseX, mouseY)?.let { flyTo(it); return true }
		if (super.mouseClicked(mouseX, mouseY, button)) return true
		search.isFocused = false
		pressX = mouseX
		pressY = mouseY
		return true
	}

	override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
		// (A click, not a drag, on a star: it becomes the focus.)
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && abs(mouseX - pressX) < 3 && abs(mouseY - pressY) < 3) {
			val star = if (starsShown() > 0.0) hover(mouseX.toInt(), mouseY.toInt()) else null
			if (star != null) { focus[0] = star.x; focus[1] = star.y; focus[2] = star.z; selected = star }
			else hoveredTile?.let { tile ->
				// (Into the sector: its middle, close enough for its stars.)
				focus[0] = tile.x; focus[1] = tile.y; focus[2] = tile.z
				distance = min(distance, 1.2 * galaxy.sectors.size)
			}
		}
		return super.mouseReleased(mouseX, mouseY, button)
	}

	override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			yaw -= dragX * 0.008
			pitch = (pitch + dragY * 0.008).coerceIn(-1.55, 1.55)
		} else {
			// (Panned in the view's plane: a pixel's worth of the view at the focus a pixel.)
			val k = distance * 2.0 * tanHalf / height
			for (i in 0..2) focus[i] += (-dragX * right[i] + dragY * up[i]) * k
		}
		return true
	}

	override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
		distance = (distance * 1.2.pow(-scrollY)).coerceIn(0.05, 6.0 * galaxy.radius)
		return true
	}

	override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
		// (Typing in the search box: its keys, not the map's.)
		if (search.isFocused) {
			if (keyCode == GLFW.GLFW_KEY_ENTER) { found.firstOrNull()?.let(::flyTo); return true }
			return super.keyPressed(keyCode, scanCode, modifiers)
		}
		when (keyCode) {
			GLFW.GLFW_KEY_H -> {
				val home = galaxy.position(galaxy.home, years())
				for (i in 0..2) focus[i] = home[i]
				distance = 40.0
			}
			GLFW.GLFW_KEY_T -> pitch = 1.55
			GLFW.GLFW_KEY_E -> pitch = 0.0
			else -> return super.keyPressed(keyCode, scanCode, modifiers)
		}
		return true
	}

	override fun removed() {
		val textures = Minecraft.getInstance().textureManager
		textures.release(glowId)
		textures.release(starId)
	}

	override fun isPauseScreen(): Boolean = false

	/** None: the map fills the screen itself (the menu background's blur, drawn in super.render, would blur the map). */
	override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {}

	/** (For tests: the camera set directly.) */
	fun look(focusX: Double, focusY: Double, focusZ: Double, distance: Double, pitch: Double, yaw: Double = this.yaw) {
		focus[0] = focusX; focus[1] = focusY; focus[2] = focusZ
		this.distance = distance; this.pitch = pitch; this.yaw = yaw
	}

	/** Where [star] is now (light years). */
	fun place(star: Star): DoubleArray = galaxy.position(star, years())

	/** Whether its focus is within [reach] light years of [at]. */
	fun looksAt(at: DoubleArray, reach: Double): Boolean =
		sqrt((focus[0] - at[0]).pow(2) + (focus[1] - at[1]).pow(2) + (focus[2] - at[2]).pow(2)) <= reach

	/** (For tests: a search typed.) */
	fun type(text: String) = search.setValue(text)

	/** (For tests: the search's results so far.) */
	val results: List<String> get() = found.map { it.label }

	/** How many real stars are shown now (tests), and whether the focus's sector had too many to show. */
	val starsShownCount: Int get() = shown.size
	val crowdedOut: Boolean get() = tooMany

	companion object {
		private const val FOV = 60.0 * PI / 180.0
		private const val POINTS = 60_000

		/** How much dust dims the points in it. */
		private const val DIMMED = 1.5

		/** Sectors each way round the focus's drawn as tiles (half that across the plane's normal). */
		private const val TILE_REACH = 12
		/** In a crowded sector, the stars round the focus are asked for again when it's moved this many cells. */
		private const val CELL_STEP = 4

		/** The most shells of cells round the focus (well past what the budget allows anywhere). */
		private const val MOST_SHELLS = 64

		/** The most stars asked for at once. */
		private const val MOST_STARS = 40_000.0
		private const val SEARCH_WIDTH = 180
		private const val RESULTS = 10
		/** A name search's reach round the focus (light years) and the most stars it reads. */
		private const val SEARCH_REACH = 500.0
		private const val SEARCH_STARS = 60_000.0

		/** Open the map (the next frame: a command's chat screen is still closing). */
		fun open() {
			val minecraft = Minecraft.getInstance()
			val galaxy = GalaxyWorld.client
			if (galaxy == null) {
				minecraft.player?.displayClientMessage(Component.translatable("screen.astronautics.galaxy_map.none"), false)
				return
			}
			minecraft.tell { minecraft.setScreen(GalaxyMapScreen(galaxy)) }
		}
	}
}
