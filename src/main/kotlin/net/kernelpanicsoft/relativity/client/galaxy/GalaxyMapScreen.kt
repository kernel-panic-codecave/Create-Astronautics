package net.kernelpanicsoft.relativity.client.galaxy

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.blaze3d.vertex.VertexSorting
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.galaxy.GalaxyWorld
import net.kernelpanicsoft.relativity.physics.galaxy.Galaxy
import net.kernelpanicsoft.relativity.physics.galaxy.SeededRandom
import net.kernelpanicsoft.relativity.physics.galaxy.Star
import net.kernelpanicsoft.relativity.physics.galaxy.StarId
import net.kernelpanicsoft.relativity.physics.galaxy.StarSystem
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
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A debug map of the world's galaxy (the client's own copy, [GalaxyWorld.client]), in 3D: a camera orbiting a focus.
 * Far out, the galaxy as a cloud of glowing points drawn from its own density (each a great many stars), with nebulae
 * on its arms' crests and dust lanes in its plane; close in, its real stars round the focus at the galactic clock's
 * time, small glowing renders coloured by temperature and sized by brightness; hovering one names its system, clicking
 * it focuses it.
 *
 * Left drag orbits, right drag pans, scroll zooms toward the focus; H flies to home, T looks from above, E edge on. The
 * search box takes a star id, home, coordinates (light years) or part of a name (among the stars round the focus).
 */
class GalaxyMapScreen(private val galaxy: Galaxy) : Screen(Component.translatable("screen.create_relativity.galaxy_map")) {
	private val focus = DoubleArray(3)
	private var yaw = 0.3
	private var pitch = 0.6
	private var distance = 2.4 * galaxy.radius

	/** Sprites: positions (light years), colours (ARGB), sizes (light years, or GUI pixels if [screenSized]). */
	private class Layer(val x: DoubleArray, val y: DoubleArray, val z: DoubleArray, val colour: IntArray, val size: FloatArray, val screenSized: Boolean, val additive: Boolean)

	private var cloud: CompletableFuture<List<Layer>>? = null
	private var layers: List<Layer> = emptyList()

	private var stars: CompletableFuture<List<Placed>>? = null
	private var shown: List<Placed> = emptyList()
	private var shownAt = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN)
	private var tooMany = false

	/** A star and where it is now (light years). */
	private class Placed(val star: Star, val x: Double, val y: Double, val z: Double)

	/** A search result: what to call it, and where to fly (light years). */
	private class Found(val label: String, val x: Double, val y: Double, val z: Double, val near: Double)

	private lateinit var search: EditBox
	private var searching: CompletableFuture<List<Found>>? = null
	private var found: List<Found> = emptyList()
	private var searchedFor = ""

	private val glowId = CreateRelativity.id("galaxy_map/glow")
	private val starId = CreateRelativity.id("galaxy_map/star")

	override fun init() {
		if (layers.isEmpty() && cloud == null) cloud = GalaxyWorld.async { buildCloud() }
		val textures = Minecraft.getInstance().textureManager
		textures.register(glowId, DynamicTexture(sprite { r, _, _ -> exp(-r * r * 9.0) }))
		textures.register(starId, DynamicTexture(sprite { r, dx, dy ->
			// (A core, a halo, and thin spikes along the axes.)
			val spikes = exp(-abs(dx) * 60.0) * exp(-abs(dy) * 4.0) + exp(-abs(dy) * 60.0) * exp(-abs(dx) * 4.0)
			min(1.0, exp(-r * r * 60.0) + 0.35 * exp(-r * r * 10.0) + 0.5 * spikes)
		}))
		search = EditBox(font, width - SEARCH_WIDTH - 6, 6, SEARCH_WIDTH, 16, Component.translatable("screen.create_relativity.galaxy_map.search"))
		search.setHint(Component.translatable("screen.create_relativity.galaxy_map.search_hint"))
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

	/** The galaxy's impression: glowing points from its density, nebulae on young arms, dust in the plane. */
	private fun buildCloud(): List<Layer> {
		val r = galaxy.radius
		val random = SeededRandom(galaxy.seed xor 0x6A1AL)
		val out = DoubleArray(4)
		fun layer(count: Int, accept: (DoubleArray) -> Boolean, colour: (DoubleArray) -> Int, size: (DoubleArray) -> Float, screenSized: Boolean, additive: Boolean): Layer {
			val x = DoubleArray(count); val y = DoubleArray(count); val z = DoubleArray(count)
			val c = IntArray(count); val s = FloatArray(count)
			var n = 0
			var tries = 0
			while (n < count && tries < count * 40) {
				tries++
				galaxy.shape.sample(random, out)
				if (!accept(out)) continue
				x[n] = out[0] * r; y[n] = out[1] * r; z[n] = out[2] * r
				c[n] = colour(out); s[n] = size(out)
				n++
			}
			return Layer(x.copyOf(n), y.copyOf(n), z.copyOf(n), c.copyOf(n), s.copyOf(n), screenSized, additive)
		}
		fun argb(a: Double, red: Double, green: Double, blue: Double) =
			((a * 255).toInt().coerceIn(0, 255) shl 24) or ((red * 255).toInt().coerceIn(0, 255) shl 16) or
				((green * 255).toInt().coerceIn(0, 255) shl 8) or (blue * 255).toInt().coerceIn(0, 255)
		// (Old stars yellow-orange, young ones blue-white.)
		val glow = layer(POINTS, { true }, { p -> argb(0.30, 1.0 - 0.35 * p[3], 0.80 - 0.02 * p[3], 0.55 + 0.45 * p[3]) }, { 2.2f },
			screenSized = true, additive = true)
		// (Nebulae where stars are young: mostly emission, hydrogen's red-pink; some reflection, blue.)
		val nebulae = layer(NEBULAE, { p -> p[3] > 0.7 }, { if (random.chance(0.75)) argb(0.10, 1.0, 0.35, 0.55) else argb(0.08, 0.45, 0.6, 1.0) },
			{ (random.range(0.006, 0.02) * r).toFloat() }, screenSized = false, additive = true)
		// (Dust along the arms, in the plane: it dims what's behind it.)
		val dust = layer(DUST, { p -> p[3] > 0.45 && abs(p[1]) < 0.01 }, { argb(0.22, 0.05, 0.03, 0.02) },
			{ (random.range(0.008, 0.025) * r).toFloat() }, screenSized = false, additive = false)
		return listOf(glow, nebulae, dust)
	}

	private fun years(): Double = (minecraft?.level?.gameTime ?: 0L) * RelativityConfig.Server.Galaxy.yearsPerTick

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
		cloud?.takeIf { it.isDone }?.let { layers = it.getNow(emptyList()); cloud = null }
		searching?.takeIf { it.isDone }?.let { found = it.getNow(emptyList()); searching = null }
		val t = years()
		val nearStars = distance < STARS_WITHIN
		if (nearStars) refreshStars(t) else shown = emptyList()
		draw3d()
		val hovered = if (nearStars) hover(mouseX, mouseY) else null
		// Home.
		val home = galaxy.position(galaxy.home, t)
		project(home[0], home[1], home[2])?.let { (sx, sy) ->
			val hx = sx.toInt(); val hy = sy.toInt()
			graphics.fill(hx - 4, hy, hx + 5, hy + 1, 0xFFFFD040.toInt())
			graphics.fill(hx, hy - 4, hx + 1, hy + 5, 0xFFFFD040.toInt())
			graphics.drawString(font, "Sol", hx + 6, hy - 4, 0xFFFFD040.toInt())
		}
		val lines = listOf(
			"${galaxy.parameters.preset.id}, %.3g stars, radius %.0f ly".format(galaxy.parameters.stars, galaxy.radius),
			"focus (%.1f, %.1f, %.1f) ly, %.3g ly away".format(focus[0], focus[1], focus[2], distance),
			"galactic time %.4g years".format(t),
			if (!nearStars) "zoom in to see stars" else if (tooMany) "too many stars here: zoom in" else "${shown.size} stars shown",
			"left drag: orbit, right drag: pan, scroll: zoom, click a star: focus, H: home, T: above, E: edge on",
		)
		for ((n, line) in lines.withIndex()) graphics.drawString(font, line, 6, 6 + 10 * n, 0xFFC0C8D8.toInt())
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
			// (A designation, a full name ending in one, or a raw id: anywhere in the galaxy.)
			galaxy.lookup(query)?.takeIf { it.id != StarId.HOME }?.let { star(it, 20.0) }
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
		// (The far galaxy fades as its stars come in: each of its points is a great many stars.)
		val far = ((distance - 0.5 * STARS_WITHIN) / (2.0 * STARS_WITHIN)).coerceIn(0.0, 1.0)
		if (far > 0.0) for (layer in layers) {
			if (layer.additive) RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
			else RenderSystem.defaultBlendFunc()
			RenderSystem.setShaderTexture(0, glowId)
			sprites(layer.x.size, { layer.x[it] }, { layer.y[it] }, { layer.z[it] }, { layer.colour[it] }, { layer.size[it].toDouble() }, layer.screenSized, far)
		}
		if (shown.isNotEmpty()) {
			RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
			RenderSystem.setShaderTexture(0, starId)
			sprites(shown.size, { shown[it].x }, { shown[it].y }, { shown[it].z }, { starColour(shown[it].star) }, { starSize(shown[it].star) }, true, 1.0)
		}
		RenderSystem.defaultBlendFunc()
		RenderSystem.enableDepthTest()
		RenderSystem.enableCull()
		modelView.popMatrix()
		RenderSystem.applyModelViewMatrix()
		RenderSystem.restoreProjectionMatrix()
	}

	/**
	 * Camera-facing quads at each point (view space, scaled into the projection's 1e-3..10 depth range), [size] in light
	 * years or, [screenSized], in GUI pixels; alpha scaled by [fade].
	 */
	private fun sprites(count: Int, x: (Int) -> Double, y: (Int) -> Double, z: (Int) -> Double, colour: (Int) -> Int, size: (Int) -> Double, screenSized: Boolean, fade: Double) {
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
			val half = 0.5 * if (screenSized) size(i) * perPixel * v[2] else size(i)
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

	private fun starColour(star: Star): Int = if (star.temperature <= 0.0) 0xFF7030A0.toInt() else (0xE0 shl 24) or star.colour

	/** A star's render size in GUI pixels, by its brightness (log). */
	private fun starSize(star: Star): Double = (4.0 + 1.6 * ln(max(star.luminosity, 1e-4)) / ln(10.0)).coerceIn(2.0, 14.0)

	// The stars round the focus: asked for off thread when the view has moved or zoomed enough.
	private fun refreshStars(t: Double) {
		val density = galaxy.density(focus[0], focus[1], focus[2]).coerceAtLeast(1e-12)
		val wanted = 1.5 * distance
		val radius = min(wanted, cbrt(MOST_STARS / (density * 4.0 / 3.0 * PI)))
		tooMany = radius < wanted * 0.5
		val moved = shownAt[0].isNaN() || sqrt((focus[0] - shownAt[0]).pow(2) + (focus[1] - shownAt[1]).pow(2) + (focus[2] - shownAt[2]).pow(2)) > 0.25 * shownAt[3] ||
			radius > shownAt[3] * 1.3 || radius < shownAt[3] / 1.6
		if (moved && stars == null) {
			val at = focus.copyOf()
			shownAt = doubleArrayOf(at[0], at[1], at[2], radius)
			stars = GalaxyWorld.async { galaxy.near(at[0], at[1], at[2], radius, t).map { val p = galaxy.position(it, t); Placed(it, p[0], p[1], p[2]) } }
		}
		stars?.takeIf { it.isDone }?.let { shown = it.getNow(emptyList()); stars = null }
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
			listOf(
				Component.literal(galaxy.fullName(star)),
				Component.literal("${star.kind.description}, class ${star.spectralClass.letter}, %.2f solar masses, %.0f K".format(star.mass, star.temperature)),
				Component.literal("${system.planets.size} planets${if (worlds.isNotEmpty()) " ($worlds)" else ""}, ${system.wormholes.size} wormholes"),
			)
		}
		graphics.renderComponentTooltip(font, lines, mouseX, mouseY)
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
			hover(mouseX.toInt(), mouseY.toInt())?.let { focus[0] = it.x; focus[1] = it.y; focus[2] = it.z }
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

	/** (For tests: a search typed.) */
	fun type(text: String) = search.setValue(text)

	/** (For tests: the search's results so far.) */
	val results: List<String> get() = found.map { it.label }

	companion object {
		private const val FOV = 60.0 * PI / 180.0
		private const val POINTS = 120_000
		private const val NEBULAE = 1_500
		private const val DUST = 2_500
		/** Light years from the focus within which its real stars are drawn. */
		private const val STARS_WITHIN = 400.0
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
				minecraft.player?.displayClientMessage(Component.translatable("screen.create_relativity.galaxy_map.none"), false)
				return
			}
			minecraft.tell { minecraft.setScreen(GalaxyMapScreen(galaxy)) }
		}
	}
}
