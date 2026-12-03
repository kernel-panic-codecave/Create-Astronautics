package net.kernelpanicsoft.astronautics.client.grid

import net.kernelpanicsoft.astronautics.client.pick.BentPick
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.SourceKind
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc

/**
 * The frame F3 + Z's grid ([SpacetimeGrid]) is drawn in: the player's own, or a source's rest frame once it's clicked
 * (left click while the grid shows: picked along the bent sight line, as you see it; a block in the way picks the block
 * instead). Clicking the source again, or hiding the grid, goes back to the player. A source is followed from tick to
 * tick by its kind and where it was (sources carry no lasting identity), its velocity taken from how far it moved.
 */
object GridFrame {
	/** The selected source's kind and where it is now; null: the player's frame. */
	private var kind: SourceKind<*>? = null
	private var at: Vector3d? = null

	/** Its velocity (blocks per second, smoothed over a few ticks). */
	private val velocity = Vector3d()

	/** How far a source may move in a tick and still be taken for the same one (blocks). */
	private const val FOLLOW = 4.0

	/** How far along the sight line a source can be clicked (blocks). */
	private const val REACH = 128.0

	/** Whether the grid's in a source's frame. */
	val inSource: Boolean get() = kind != null

	/** Back to the player's frame. */
	fun reset() {
		kind = null
		at = null
		velocity.set(0.0)
	}

	/** Where [source] is, as a point (its kind's centre: a tube's, the middle of its spine). */
	fun centreOf(source: FieldSource<*>): Vector3d = Vector3d(source.centre())

	/** The selected source this tick: the nearest of its kind to where it was, within [FOLLOW]. */
	private fun find(level: Level): FieldSource<*>? {
		val kind = kind ?: return null
		val at = at ?: return null
		return SpacetimeField.sources(level).filter { it.kind === kind }
			.minByOrNull { centreOf(it).distance(at) }
			?.takeIf { centreOf(it).distance(at) <= FOLLOW }
	}

	/** Each tick (the grid's): the selected source followed, its velocity updated; lost, back to the player. */
	fun tick(level: Level) {
		if (kind == null) return
		val source = find(level) ?: return reset()
		val now = centreOf(source)
		val moved = Vector3d(now).sub(at).mul(20.0)
		velocity.mul(0.6).add(moved.mul(0.4))
		at = now
	}

	/** Where the frame's origin is now (the selected source's centre), or null in the player's frame. */
	fun origin(): Vector3dc? = at

	/** The observer's velocity (blocks per second, game axes): the player's, or the selected source's. */
	fun observerVelocity(player: Player): Vector3d =
		if (kind != null) Vector3d(velocity) else Vector3d(player.deltaMovement.x, player.deltaMovement.y, player.deltaMovement.z).mul(20.0)

	/** The frame's name for the debug screen. */
	fun describe(): String {
		val kind = kind ?: return "player"
		val p = at ?: return "player"
		val name = kind.name
		val c = AstronauticsConfig.speedOfLight(Minecraft.getInstance().level?.dimension() ?: Level.OVERWORLD)
		return "%s at %.1f %.1f %.1f, moving %.3f c".format(name, p.x, p.y, p.z, velocity.length() / c)
	}

	/** Whether [p] is within what's clicked of [source] (its kind's: a hole's shadow, a mass's core, inside a wall). */
	private fun hits(source: FieldSource<*>, p: Vector3d): Boolean = source.contains(p)

	/**
	 * A left click while the grid shows: the first source along the bent sight line, before any block, becomes the
	 * frame (or, if it's the frame already, back to the player). True if a source was clicked (the click is then the
	 * grid's, not an attack).
	 */
	fun click(): Boolean {
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level ?: return false
		val player = minecraft.player ?: return false
		val eye = player.getEyePosition(minecraft.timer.getGameTimeDeltaPartialTick(true))
		val view = player.getViewVector(minecraft.timer.getGameTimeDeltaPartialTick(true))
		val path = BentPick.path(level, eye, view, REACH) ?: listOf(eye, eye.add(view.scale(REACH)))
		val sources = SpacetimeField.sources(level)
		if (sources.isEmpty()) return false
		for (i in 1 until path.size) {
			val a = path[i - 1]
			val b = path[i]
			// (A block first: it's the block that's clicked.)
			val block = level.clip(ClipContext(a, b, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
			val end = if (block.type == HitResult.Type.BLOCK) block.location else b
			val steps = maxOf(1, (a.distanceTo(end) / 0.25).toInt())
			for (s in 1..steps) {
				val q = a.lerp(end, s.toDouble() / steps)
				val p = Vector3d(q.x, q.y, q.z)
				val hit = sources.firstOrNull { hits(it, p) } ?: continue
				val same = kind === hit.kind && at?.let { centreOf(hit).distance(it) <= FOLLOW } == true
				if (same) reset() else select(hit)
				return true
			}
			if (block.type == HitResult.Type.BLOCK) return false
		}
		return false
	}

	private fun select(source: FieldSource<*>) {
		kind = source.kind
		at = centreOf(source)
		velocity.set(0.0)
	}

	@Suppress("unused")
	private fun Vec3.toJoml() = Vector3d(x, y, z)
}
