package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import org.joml.Vector3dc
import net.kernelpanicsoft.astronautics.client.grid.SpacetimeDebugRenderer

/**
 * Something that curves spacetime in a level, in game terms (block coordinates, game axes): its [kind] (a registered
 * [SourceKind]: a black hole, a mass, a warp bubble or tube, a Krasnikov tube, a wormhole mouth, or any a mod adds) and
 * its [data] (the kind's own description of it: [BlackHole], [Mass], ...). Everything about it is its kind's: how it
 * enters the field (its registered field types' instances), its pull's reach, its bounds, its outline. Black holes come
 * from their entities ([SpacetimeField.blackHoles]); everything else from [SpacetimeField.addProvider] (gravity
 * generators, warp drives, tests); [SpacetimeField.sources] gives both. Every system that asks [SpacetimeField] sees
 * them: free fall, clocks, the lens.
 */
class FieldSource<D : Any>(val kind: SourceKind<D>, val data: D) {
	/** Roughly how strongly it pulls at [position] (geometric: c² times this is blocks/s²), for leaving out faint ones. */
	fun strengthAt(position: Vector3dc): Double = kind.strengthAt(data, position)

	/** Whether its field isn't evaluated at [position]: where it diverges (a hole's singularity). False for most. */
	fun excludes(position: Vector3dc): Boolean = kind.excludes(data, position)

	/** Its registered field types' sources, placed and turned by [frame]. */
	fun instances(frame: SourceFrame): List<SourceInstance> = kind.instances(data, frame)

	/** Where it is, as a point (a tube's: the middle of its spine). */
	fun centre(): Vector3dc = kind.centre(data)

	/** Whether [position] is within what's clicked of it (a hole's shadow, a mass's core, a throat, inside a wall). */
	fun contains(position: Vector3dc): Boolean = kind.contains(data, position)

	/** The box round it a spacetime grid covers. */
	fun region(): AABB = kind.region(data)

	/** Its debug outline. */
	fun outline(): List<SourceOutline> = kind.outline(data)

	override fun equals(other: Any?): Boolean = other is FieldSource<*> && other.kind === kind && other.data == data
	override fun hashCode(): Int = 31 * kind.hashCode() + data.hashCode()
	override fun toString(): String = "${kind.name} $data"

	/** Supplies a level's sources each time they're asked for (cheap: called per query). */
	fun interface Provider {
		fun sources(level: Level): List<FieldSource<*>>
	}
}

/**
 * A kind of field source, in game terms: what its sources ([D]: their own description) are to the game. Registered
 * (AstronauticsRegistries.SOURCE_KINDS) beside the field types it places, so a mod that adds a field type adds the kind
 * that puts it in the world: nothing else in the game names kinds.
 */
interface SourceKind<D : Any> {
	/** Its name, for people (the debug screen). */
	val name: String

	/** Its registered field types' sources for [data], placed and turned by [frame]. */
	fun instances(data: D, frame: SourceFrame): List<SourceInstance>

	/** Roughly how strongly it pulls at [position] (geometric), for leaving out faint ones. */
	fun strengthAt(data: D, position: Vector3dc): Double

	/**
	 * Whether it's felt wherever it is, however faint (a star or planet: its pull, faint far out, is what holds things
	 * in orbit), not left out with the faint ones.
	 */
	val alwaysFelt: Boolean get() = false

	/** Whether its field isn't evaluated at [position] (where it diverges). */
	fun excludes(data: D, position: Vector3dc): Boolean = false

	/** Where it is, as a point. */
	fun centre(data: D): Vector3dc

	/** Whether [position] is within what's clicked of it. */
	fun contains(data: D, position: Vector3dc): Boolean

	/** The box round it a spacetime grid covers. */
	fun region(data: D): AABB

	/** Its debug outline. */
	fun outline(data: D): List<SourceOutline>

	/**
	 * Whether it pushes space along (a warp field): matter at rest in a push faster than light rides it, on the push's
	 * own clock (SpacetimeField.properTimeRate).
	 */
	val pushes: Boolean get() = false

	/** [data] as one of its sources. */
	fun of(data: D): FieldSource<D> = FieldSource(this, data)
}

/**
 * Where sources are placed for a computation: a point p at [place](p), a direction d along [turn](d) (the lens's view
 * space, the physics' own axes); [group] a fresh union group's number each call (a tube's segments share one).
 */
class SourceFrame(val place: (Vector3dc) -> DoubleArray, val turn: (Vector3dc) -> DoubleArray) {
	private var groups = 0

	fun group(): Int {
		groups += 1
		return groups
	}
}

/** A debug outline's shapes (SpacetimeDebugRenderer draws them), in game coordinates. */
sealed interface SourceOutline {
	val rgb: Int

	/** Three great circles round [centre] of [radius]; with [cross], short axis lines through it too. */
	data class Sphere(val centre: Vector3dc, val radius: Double, override val rgb: Int, val cross: Boolean = false) : SourceOutline

	/** A wall with semi-axis vectors [axes] round [centre], and an arrow along [direction] the way [speed] pushes. */
	data class Wall(val centre: Vector3dc, val axes: List<Vector3dc>, val direction: Vector3dc, val speed: Double, override val rgb: Int) : SourceOutline

	/** A tube of [radius] round the polyline [spine], chevrons the way it's fast ([sign] 1: from the first point on). */
	data class Tube(val spine: List<Vector3dc>, val radius: Double, val sign: Int, override val rgb: Int) : SourceOutline

	/** A black hole (drawn as holes are). */
	data class Hole(val hole: BlackHole) : SourceOutline {
		override val rgb: Int get() = 0
	}
}

/** The sources of [kind] among these, as their data. */
@Suppress("UNCHECKED_CAST")
fun <D : Any> List<FieldSource<*>>.ofKind(kind: SourceKind<D>): List<D> = mapNotNull { if (it.kind === kind) it.data as D else null }
