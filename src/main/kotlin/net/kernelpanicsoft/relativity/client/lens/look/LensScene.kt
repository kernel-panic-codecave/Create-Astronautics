package net.kernelpanicsoft.relativity.client.lens.look

import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc
import net.kernelpanicsoft.relativity.spacetime.Mass

/**
 * What the stylized lens (StylizedLens, stylized_lens.fsh) draws this frame: the primitives the sources in view become
 * (each kind's [SourceLook] adds its own), relative to the [camera], in game axes. Each kind of primitive is drawn in
 * closed form, a few formulas a pixel, no marching:
 * - a [Hole]: its shadow (its edge round its centre, [Hole.shadow]), light bent round it (weakly far out, steeply near
 *   the edge), its photon ring and its accretion disk (seen straight, and bent over and under it);
 * - a [Mass]: light bent round it, either way (negative mass pushes light out);
 * - a [Mouth] (a wormhole's): light bent round its throat (the far side through it is Immersive Portals' to draw), so
 *   what's seen through it wraps into a ring round it;
 * - a [Bubble] (a warp bubble): its wall glowing where seen edge-on, blue ahead and red behind, by its speed, and what's
 *   seen through it a little bent;
 * - a [Segment] (a stretch of a warp or Krasnikov tube): its walls glowing where seen edge-on, what's seen through it a
 *   little bent.
 */
class LensScene(val camera: Vec3) {
	/**
	 * A black hole at [at] (from the camera) of mass [mass] (geometric, blocks: r_s / 2). Its shadow seen from the
	 * camera is [shadow]: the edge's distance from the centre (in [mass]es) in [SHADOW_BINS] equal angles from [alpha]
	 * toward [beta] (unit vectors across the screen: [alpha] across its spin axis, [beta] along it as seen). Its [disk], if
	 * it's feeding.
	 */
	class Hole(val at: Vector3dc, val mass: Double, val alpha: Vector3dc, val beta: Vector3dc, val shadow: FloatArray, val disk: Disk?)

	/**
	 * An accretion disk in the plane across its hole's spin axis (game up): from [inner] to [outer] (blocks from the
	 * hole), turning counter-clockwise seen from above if [sense] is 1, clockwise if −1; [brightness] its share of the
	 * Eddington rate; [temperatures] its temperature (of its hottest) at [DISK_SAMPLES] radii log-spaced from [inner] to
	 * [outer] (a thin disk's: ThinDisk.flux).
	 */
	class Disk(val inner: Double, val outer: Double, val sense: Float, val brightness: Float, val temperatures: FloatArray)

	/** A weak-field mass at [at] (from the camera) of [mass] (geometric, blocks; either sign), softened within [softening]. */
	class Mass(val at: Vector3dc, val mass: Double, val softening: Double)

	/** A wormhole's mouth at [at] (from the camera), its throat [throat] blocks round. */
	class Mouth(val at: Vector3dc, val throat: Double)

	/**
	 * A warp bubble round [at] (from the camera): its wall an ellipsoid of the three semi-axis vectors [axes] (game axes),
	 * moving along unit [direction] at [speed] times c.
	 */
	class Bubble(val at: Vector3dc, val axes: List<Vector3dc>, val direction: Vector3dc, val speed: Double)

	/**
	 * A stretch of a tube from [from] to [to] (from the camera), [radius] round: a warp tube's ([krasnikov] false) or a
	 * Krasnikov tube's, its [strength] its speed (times c) or warp factor.
	 */
	class Segment(val from: Vector3dc, val to: Vector3dc, val radius: Double, val krasnikov: Boolean, val strength: Double)

	val holes = ArrayList<Hole>()
	val masses = ArrayList<Mass>()
	val mouths = ArrayList<Mouth>()
	val bubbles = ArrayList<Bubble>()
	val segments = ArrayList<Segment>()

	/** Whether there's nothing to draw. */
	val isEmpty: Boolean get() = holes.isEmpty() && masses.isEmpty() && mouths.isEmpty() && bubbles.isEmpty() && segments.isEmpty()

	/** [position] (game, absolute) from the camera. */
	fun relative(position: Vector3dc): Vector3d = Vector3d(position.x() - camera.x, position.y() - camera.y, position.z() - camera.z)

	companion object {
		/** A shadow's edge: radii in this many equal angles (stylized_lens.fsh's SHADOW_BINS). */
		const val SHADOW_BINS = 32

		/** A disk's temperatures: this many radii (stylized_lens.fsh's DISK_SAMPLES). */
		const val DISK_SAMPLES = 16
	}
}
