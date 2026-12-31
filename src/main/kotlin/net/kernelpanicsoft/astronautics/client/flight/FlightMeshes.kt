package net.kernelpanicsoft.astronautics.client.flight

import net.minecraft.core.Direction
import kotlin.math.roundToInt
import java.util.concurrent.ConcurrentHashMap
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimplePreparableReloadListener
import net.minecraft.util.profiling.ProfilerFiller
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * A face of a flight part's solid mesh: four corners (a triangle's last twice) in its part's own frame, its flat
 * [normal], and uv (0..1) across the block face it's on: one texture a block face ([cell]: which, the same for all its pieces).
 */
class SolidQuad(val corners: List<Vector3f>, val uvs: FloatArray, val normal: Vector3f, val cell: Cell? = null) {
	/** The [u]th block face across and [v]th down of the plane [off] along [facing] (thousandths; [back]: its other side), or of polygon [of] with its [own] uv. */
	data class Cell(val u: Int, val v: Int, val facing: List<Int>, val off: Int, val back: Boolean, val own: Boolean, val of: Int) {
		/** The ways u and v run on a face that's cut on the block grid, along it, facing [normal]. */
		fun ways(normal: Vector3f): Pair<Vector3f, Vector3f> {
			val x = abs(normal.x); val y = abs(normal.y); val z = abs(normal.z)
			val flat = y >= x && y >= z
			val ways = (if (flat || z > x) Vector3f(1f, 0f, 0f) else Vector3f(0f, 0f, 1f)) to if (flat) Vector3f(0f, 0f, 1f) else Vector3f(0f, -1f, 0f)
			for (way in ways.toList()) way.fma(-way.dot(normal), normal).normalize()
			return ways
		}
	}
}

/** A flight part's solid mesh: its [pivot] (blocks, from its main block's corner) and its faces about it. */
class SolidMesh(val pivot: Vector3f, val quads: List<SolidQuad>) {
	private val joined = ConcurrentHashMap<Set<Direction>, List<SheetTile>>()

	/** The tile of joined casing each face has ([JoinedCasing]), running on past its block on [joins]' sides. */
	fun joined(joins: Set<Direction>): List<SheetTile> = joined.computeIfAbsent(joins) { JoinedCasing.tiles(this, it) }
}

/**
 * Flight parts' solid meshes (metal, drawn as blocks are: FlightPartVisual on Flywheel, SolidParts else) from the same
 * low-poly OBJ files as their Flare shells (`flare/obj/<model>/<part>`, each with its `# pivot`). Each face cut on the
 * block grid, in the plane it mostly faces, its pieces given uv across their block face, so a texture (the metal, or a
 * block a part's styled as: Copycat) tiles once a block face and lines up with blocks round it; and given a back, so a
 * surface shows from either side. A file may say otherwise, on lines of its own: "# from x y z", its texture from that place on
 * the block, not its pivot (something small, fitted anywhere: from the texture's middle); "# uv", its faces have their own uv, uncut
 * (a navball's sphere, in its own picture); "# uv own", those with a `vt` have their own (in textures: cut where one ends and the next
 * begins); "# closed", its faces all face out: no backs.
 */
object FlightMeshes : SimplePreparableReloadListener<Map<ResourceLocation, SolidMesh>>() {
	@Volatile
	var meshes: Map<ResourceLocation, SolidMesh> = emptyMap()
		private set

	private const val ROOT = "flare/obj"
	private const val EPSILON = 1e-5f

	override fun prepare(resources: ResourceManager, profiler: ProfilerFiller): Map<ResourceLocation, SolidMesh> {
		val result = HashMap<ResourceLocation, SolidMesh>()
		for ((location, resource) in resources.listResources(ROOT) { it.path.endsWith(".obj") }) {
			val id = ResourceLocation.fromNamespaceAndPath(location.namespace, location.path.removePrefix("$ROOT/").removeSuffix(".obj"))
			try {
				result[id] = resource.openAsReader().use { mesh(it.readLines()) }
			} catch (e: Exception) {
				CreateAstronautics.LOGGER.error("Couldn't read flight part mesh {}", location, e)
			}
		}
		return result
	}

	override fun apply(prepared: Map<ResourceLocation, SolidMesh>, resources: ResourceManager, profiler: ProfilerFiller) {
		meshes = prepared
		FlightPartVisual.forget()
		JoinedStyle.forget()
	}

	private fun mesh(lines: List<String>): SolidMesh {
		fun place(name: String) = lines.firstOrNull { it.startsWith("# $name ") }?.trim()?.split(Regex("\\s+"))?.drop(2)?.map { it.toFloat() }?.let { Vector3f(it[0], it[1], it[2]) }
		val pivot = place("pivot") ?: Vector3f()
		val from = place("from") ?: pivot
		val own = lines.any { it.trim() == "# uv" }
		val ownUv = lines.any { it.trim() == "# uv own" }
		val closed = lines.any { it.trim() == "# closed" }
		val positions = ArrayList<Vector3f>()
		val textured = ArrayList<Pair<Float, Float>>()
		val quads = ArrayList<SolidQuad>()
		for (line in lines) {
			val parts = line.trim().split(Regex("\\s+"))
			when (parts[0]) {
				"v" -> positions += Vector3f(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat())
				"vt" -> textured += parts[1].toFloat() to parts[2].toFloat()
				"f" -> {
					fun <T> List<T>.at(index: Int): T = this[if (index < 0) size + index else index - 1]
					val polygon = parts.drop(1).map { positions.at(it.substringBefore('/').toInt()) }
					val uv = if ((own || ownUv) && '/' in parts[1]) parts.drop(1).map { textured.at(it.split('/')[1].toInt()) } else null
					if (own) whole(polygon.zip(uv!!), quads) else cut(polygon, uv, from, !closed, quads)
				}
			}
		}
		return SolidMesh(pivot, quads)
	}

	/** A quad as it is, with its own uv. */
	private fun whole(corners: List<Pair<Vector3f, Pair<Float, Float>>>, out: MutableList<SolidQuad>) {
		val (a, b, c, d) = corners.map { it.first }
		val normal = Vector3f(c).sub(a).cross(Vector3f(d).sub(b))
		if (normal.lengthSquared() < EPSILON * EPSILON) return
		out += SolidQuad(corners.map { Vector3f(it.first) }, FloatArray(8) { k -> corners[k / 2].second.let { (u, v) -> if (k % 2 == 0) u else v } }, normal.normalize())
	}

	/**
	 * Cuts [polygon] (its part's frame) on the block grid ([pivot] takes it to its main block's), or where its [own] uv's
	 * textures meet, adding the pieces, and their [backs].
	 */
	private fun cut(polygon: List<Vector3f>, own: List<Pair<Float, Float>>?, pivot: Vector3f, backs: Boolean, out: MutableList<SolidQuad>) {
		val normal = Vector3f()
		for (i in polygon.indices) {
			val a = polygon[i]
			val b = polygon[(i + 1) % polygon.size]
			normal.add((a.y - b.y) * (a.z + b.z), (a.z - b.z) * (a.x + b.x), (a.x - b.x) * (a.y + b.y))
		}
		if (normal.lengthSquared() < EPSILON * EPSILON) return
		normal.normalize()
		// (The plane it's cut in, as uv: across the way it mostly faces; v down a side, as block textures run.)
		val ax = abs(normal.x)
		val ay = abs(normal.y)
		val az = abs(normal.z)
		val plane: (Vector3f) -> Pair<Float, Float> = when {
			ay >= ax && ay >= az -> { p -> (p.x + pivot.x) to (p.z + pivot.z) }
			ax >= az -> { p -> (p.z + pivot.z) to -(p.y + pivot.y) }
			else -> { p -> (p.x + pivot.x) to -(p.y + pivot.y) }
		}
		val flat = own ?: polygon.map(plane)
		val facing = listOf(normal.x, normal.y, normal.z).map { (it * 1000).roundToInt() }
		val off = (normal.dot(polygon[0]) * 1000).roundToInt()
		val polygons = out.size
		fun cell(u: Int, v: Int, back: Boolean) = SolidQuad.Cell(u, v, facing, off, back, own != null, if (own != null) polygons else 0)
		val u0 = floor(flat.minOf { it.first }).toInt()
		val u1 = ceil(flat.maxOf { it.first }).toInt()
		val v0 = floor(flat.minOf { it.second }).toInt()
		val v1 = ceil(flat.maxOf { it.second }).toInt()
		for (cu in u0 until u1) for (cv in v0 until v1) {
			// (Clipped to this cell: its four sides in turn.)
			var piece = polygon.mapIndexed { i, p -> Corner(p, flat[i]) }
			piece = clip(piece) { it.u - cu }
			piece = clip(piece) { cu + 1 - it.u }
			piece = clip(piece) { it.v - cv }
			piece = clip(piece) { cv + 1 - it.v }
			if (piece.size < 3) continue
			// (Four corners at a time; a triangle's last twice.)
			for (k in 1 until piece.size - 1 step 2) {
				val tri = listOf(piece[0], piece[k], piece[k + 1], piece[minOf(k + 2, piece.size - 1)])
				val uvs = FloatArray(8)
				for ((i, c) in tri.withIndex()) {
					uvs[i * 2] = (c.u - cu).coerceIn(0f, 1f)
					uvs[i * 2 + 1] = (c.v - cv).coerceIn(0f, 1f)
				}
				out += SolidQuad(tri.map { Vector3f(it.position) }, uvs, normal, cell(cu, cv, false))
				if (!backs) continue
				// (And its back, facing the other way: the shells are surfaces, a bell's inside seen through its mouth, and
				// solid blocks cull back faces.)
				val back = intArrayOf(3, 2, 1, 0)
				out += SolidQuad(back.map { Vector3f(tri[it].position) }, FloatArray(8) { uvs[back[it / 2] * 2 + it % 2] }, Vector3f(normal).negate(), cell(cu, cv, true))
			}
		}
	}

	private class Corner(val position: Vector3f, val u: Float, val v: Float) {
		constructor(position: Vector3f, uv: Pair<Float, Float>) : this(position, uv.first, uv.second)
	}

	/** [polygon] clipped to where [inside] ≥ 0 (Sutherland–Hodgman), corners on the edge interpolated. */
	private fun clip(polygon: List<Corner>, inside: (Corner) -> Float): List<Corner> {
		val out = ArrayList<Corner>()
		for (i in polygon.indices) {
			val a = polygon[i]
			val b = polygon[(i + 1) % polygon.size]
			val da = inside(a)
			val db = inside(b)
			if (da >= -EPSILON) out += a
			if ((da > EPSILON && db < -EPSILON) || (da < -EPSILON && db > EPSILON)) {
				val t = da / (da - db)
				out += Corner(Vector3f(a.position).lerp(b.position, t), a.u + (b.u - a.u) * t, a.v + (b.v - a.v) * t)
			}
		}
		return out
	}
}
