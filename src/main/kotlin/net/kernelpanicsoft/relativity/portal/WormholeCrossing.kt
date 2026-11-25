package net.kernelpanicsoft.relativity.portal

import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import java.util.function.DoubleSupplier

/**
 * Where things come out of a wormhole (WormholePortal for players, Wormholes.pass for anything else): its map from one
 * mouth to the other. Apart from the portal class, so it can be reached without loading Immersive Portals' portals.
 */
object WormholeCrossing {
	/**
	 * Where a centre at [centre], just inside the [passing radius][SpherePortalShape.passRadius] R of a mouth at [a]
	 * with throat [throat] (at r from it in direction n), comes out of its twin at [b]: B − (2R − r)·n, as far outside
	 * the twin's passing radius as it had got inside this one's. A function of the point alone (client and server
	 * agree); along n a shift, so what went in heading straight in is moved without a bend.
	 */
	@JvmStatic
	fun exit(a: Vec3, b: Vec3, throat: Double, centre: Vec3): Vec3 {
		val offset = centre.subtract(a)
		val r = offset.length()
		val n = if (r > 1e-9) offset.scale(1.0 / r) else Vec3(0.0, 1.0, 0.0)
		return b.subtract(n.scale(2.0 * SpherePortalShape.passRadius(2.0 * throat) - r))
	}

	/**
	 * [velocity] of something going in with its centre at [centre] (mouth at [a], throat [throat]) as it comes out
	 * ([exit]): its way kept, its radial part rescaled for the radial stretch g_rr = 1 / (1 − b²/r²) where it went in
	 * and where it comes out (the same proper speed, a different coordinate speed: by the throat the stretch is large
	 * and things crawl in coordinates, and what's gone a step deeper in than it comes out was slower).
	 */
	@JvmStatic
	fun exitVelocity(a: Vec3, throat: Double, centre: Vec3, velocity: Vec3): Vec3 {
		val offset = centre.subtract(a)
		val r = offset.length()
		if (r < 1e-9) return velocity
		val n = offset.scale(1.0 / r)
		val out = 2.0 * SpherePortalShape.passRadius(2.0 * throat) - r
		fun grr(at: Double) = 1.0 / maxOf(1.0 - throat * throat / (at * at), 1e-6)
		val scale = kotlin.math.sqrt(grr(maxOf(r, throat * 1.001)) / grr(out))
		return velocity.add(n.scale(velocity.dot(n) * (scale - 1.0)))
	}

	/** How far [entity]'s eye is above its centre. */
	@JvmStatic
	fun eyeOffset(entity: Entity): Double = entity.eyeHeight - entity.bbHeight / 2.0

	/** [eyeOffset] of the client's own player (set by the client; 0 elsewhere). */
	@JvmField
	var localPlayerEyeOffset: DoubleSupplier = DoubleSupplier { 0.0 }
}
