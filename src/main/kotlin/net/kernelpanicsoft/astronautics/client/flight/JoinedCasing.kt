package net.kernelpanicsoft.astronautics.client.flight

import com.simibubi.create.foundation.block.connected.AllCTTypes
import com.simibubi.create.foundation.block.connected.CTType
import com.simibubi.create.foundation.block.connected.ConnectedTextureBehaviour.CTContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.core.Direction
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Inconel casing joined over a flight part's mesh, as blocks of it are over a wall: its frame runs round the whole of what's one surface, not round each block
 * of it. Each block face of it (a [SolidQuad.Cell]) has the tile of the sheet of joined textures that goes with those next to it: ones it shares an edge with, facing
 * near enough the same way.
 */
object JoinedCasing {
	val PLAIN = CreateAstronautics.id("block/inconel_casing")
	val JOINED = CreateAstronautics.id("block/inconel_casing_connected")

	/** Uv this near a block face's edge is on it; places this near each other are the same (blocks); and how far over an edge what's there is looked for. */
	private const val EDGE = 1e-3f
	private const val SAME = 2e-3f
	private const val OVER = 0.02f

	/** Facing this near the same way (cosine), one runs on into the other; and this near, they're flat. */
	private const val BENDS = 0.8f
	private const val FLAT = 0.99f

	private enum class Side { LEFT, RIGHT, UP, DOWN }

	/** An edge, and the way out over it from what it's the edge of, along that. */
	private class Rim(val from: Vector3f, val to: Vector3f, val out: Vector3f)

	/** The tile of each of [mesh]'s faces, that goes on past its main block on [joins]' sides (its model's): into the next one's. */
	fun tiles(mesh: SolidMesh, joins: Set<Direction>): List<SheetTile> = tiles(mesh, joins, emptyList(), AllCTTypes.OMNIDIRECTIONAL)

	/** The same, of a sheet laid out as [type], that goes on into what's [around] it too (faces in its frame): another block's casing, in a wall of it (JoinedStyle). */
	fun tiles(mesh: SolidMesh, around: List<SolidQuad>, type: CTType): List<SheetTile> = tiles(mesh, emptySet(), around, type)

	/** The tile of [type]'s sheet for a face joined all round. */
	fun whole(type: CTType): SheetTile {
		val context = CTContext()
		context.left = true; context.right = true; context.up = true; context.down = true
		context.topLeft = true; context.topRight = true; context.bottomLeft = true; context.bottomRight = true
		return of(type, context)
	}

	private fun of(type: CTType, context: CTContext): SheetTile = type.getTextureIndex(context).let { SheetTile(it % type.sheetSize, it / type.sheetSize) }

	private fun tiles(mesh: SolidMesh, joins: Set<Direction>, around: List<SolidQuad>, type: CTType): List<SheetTile> {
		val cells = mesh.quads.groupBy { it.cell ?: it }
		val tiles = cells.mapValues { (cell, quads) -> if (cell is SolidQuad.Cell) tile(mesh, cell, quads, joins, around, type) else SheetTile(0, 0) }
		return mesh.quads.map { tiles.getValue(it.cell ?: it) }
	}

	private fun tile(mesh: SolidMesh, cell: SolidQuad.Cell, quads: List<SolidQuad>, joins: Set<Direction>, around: List<SolidQuad>, type: CTType): SheetTile {
		val normal = quads[0].normal
		val others = mesh.quads.filter { it.cell != cell && it.normal.dot(normal) > BENDS }
		val beside = around.filter { it.normal.dot(normal) > BENDS }
		val rims = Side.entries.associateWith { side -> quads.flatMap { rims(it, side) } }
		val out = joins.filter { abs(it.step().dot(normal)) < 0.5f }
		// (Its edge on that side of its main block, that way out.)
		fun leaves(rim: Rim) = out.any { way -> listOf(rim.from, rim.to).all { abs(Vector3f(it).add(mesh.pivot).sub(0.5f, 0.5f, 0.5f).dot(way.step()) - 0.5f) < SAME } }
		val joined = Side.entries.filterTo(HashSet()) { side -> rims.getValue(side).any { rim -> leaves(rim) || others.any { runs(rim, it) } || beside.any { runs(rim, it) } } }
		// (Sides it goes on past into what's round it, not its own mesh.)
		val past = joined.filterTo(HashSet()) { side -> rims.getValue(side).none { rim -> others.any { runs(rim, it) } } }
		val (right, down) = cell.ways(normal)
		/** Whether there's any past the corner [across] and [along] ([Side]s both joined): what shows a notch there if not. */
		fun corner(across: Side, along: Side): Boolean {
			if (across !in joined || along !in joined) return false
			val u = if (across == Side.RIGHT) 1f else 0f
			val v = if (along == Side.DOWN) 1f else 0f
			val at = quads.firstNotNullOfOrNull { quad -> (0..3).firstOrNull { abs(quad.uvs[it * 2] - u) < EDGE && abs(quad.uvs[it * 2 + 1] - v) < EDGE }?.let { quad.corners[it] } } ?: return true
			if (across in past || along in past) {
				val over = Vector3f(at)
				for (side in listOf(across, along)) rims.getValue(side).firstOrNull()?.let { over.fma(OVER, it.out) }
				if (beside.isNotEmpty()) return (others + beside).any { it.normal.dot(normal) > FLAT && holds(it, over) }
			}
			if (cell.own || rims.getValue(across).any(::leaves) || rims.getValue(along).any(::leaves)) return true
			val beyond = Vector3f(at).fma(if (u > 0f) OVER else -OVER, right).fma(if (v > 0f) OVER else -OVER, down)
			return others.any { it.normal.dot(normal) > FLAT && holds(it, beyond) }
		}
		val context = CTContext()
		context.left = Side.LEFT in joined; context.right = Side.RIGHT in joined; context.up = Side.UP in joined; context.down = Side.DOWN in joined
		context.topLeft = corner(Side.LEFT, Side.UP); context.topRight = corner(Side.RIGHT, Side.UP)
		context.bottomLeft = corner(Side.LEFT, Side.DOWN); context.bottomRight = corner(Side.RIGHT, Side.DOWN)
		return of(type, context)
	}

	/** [quad]'s edges on [side] of its block face. */
	private fun rims(quad: SolidQuad, side: Side): List<Rim> = (0..3).mapNotNull { i ->
		val j = (i + 1) % 4
		fun on(k: Int) = when (side) {
			Side.LEFT -> quad.uvs[k * 2] < EDGE
			Side.RIGHT -> quad.uvs[k * 2] > 1f - EDGE
			Side.UP -> quad.uvs[k * 2 + 1] < EDGE
			Side.DOWN -> quad.uvs[k * 2 + 1] > 1f - EDGE
		}
		if (on(i) && on(j) && quad.corners[i].distance(quad.corners[j]) > SAME) Rim(quad.corners[i], quad.corners[j], out(quad, i, j)) else null
	}

	private fun out(quad: SolidQuad, i: Int, j: Int): Vector3f {
		val out = Vector3f(quad.corners[j]).sub(quad.corners[i]).cross(quad.normal).normalize()
		val middle = Vector3f().also { quad.corners.forEach(it::add) }.div(4f).sub(quad.corners[i])
		return if (middle.dot(out) > 0f) out.negate() else out
	}

	/** Whether [quad] has an edge along [rim], some of it at least. */
	private fun runs(rim: Rim, quad: SolidQuad): Boolean {
		val long = rim.from.distance(rim.to)
		val way = Vector3f(rim.to).sub(rim.from).div(long)
		val off = Vector3f()
		fun along(p: Vector3f): Float? = way.dot(off.set(p).sub(rim.from)).takeIf { off.fma(-it, way).length() < SAME }
		return (0..3).any { i ->
			val a = along(quad.corners[i]) ?: return@any false
			val b = along(quad.corners[(i + 1) % 4]) ?: return@any false
			min(max(a, b), long) - max(min(a, b), 0f) > 2f * SAME
		}
	}

	/** Whether [quad] faces [way]. */
	fun level(quad: SolidQuad, way: Vector3f): Boolean = quad.normal.dot(way) > FLAT

	/** Whether [p] is on [quad]. */
	fun holds(quad: SolidQuad, p: Vector3f): Boolean {
		if (abs(Vector3f(p).sub(quad.corners[0]).dot(quad.normal)) > SAME) return false
		val sides = (0..3).mapNotNull { i ->
			val a = quad.corners[i]
			val edge = Vector3f(quad.corners[(i + 1) % 4]).sub(a)
			if (edge.length() < SAME) null else edge.normalize().cross(Vector3f(p).sub(a)).dot(quad.normal)
		}
		return sides.all { it > -SAME } || sides.all { it < SAME }
	}
}
