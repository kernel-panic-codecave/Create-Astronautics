package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import org.joml.Vector3d

/**
 * Where something in space is and how it's going: in [star]'s system [play], round [body] (whose sphere it's in), at [r] from
 * its middle going [v] (the system's blocks, a second) at play time [t].
 */
class ShipMotion(val star: Long, val play: PlaySystem, val body: PlayBody, val r: DoubleArray, val v: DoubleArray, val t: Double) {
	companion object {
		/** How long either side of now a level's own motion is taken over (seconds). */
		private const val STEP = 0.5

		/** What's at [at] in [level] (its blocks; its sea at [sea]), going [own] there (blocks a second), at [t]; null if that's not in space. */
		fun of(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, level: ResourceKey<Level>, sea: Int, at: Vector3d, own: Vector3d, t: Double): ShipMotion? {
			// (Where it'd be a moment either side, its level going as that does; and how it goes in that.)
			// (Run fast, it's going no faster for that: as it'd go from here at its own pace.)
			fun place(then: Double) = Elsewhere.of(galaxy, { frames(it)?.still(t) }, level, sea, at, then)
			val now = place(t) ?: return null
			val before = place(t - STEP)?.at ?: return null
			val after = place(t + STEP)?.at ?: return null
			val play = SystemDimensions.play(galaxy.system(galaxy.star(now.star) ?: return null))
			val body = play.dominant(now.at, t)
			val c = Array(3) { n -> DoubleArray(3).also { play.position(body, t + (n - 1) * STEP, it) } }
			return ShipMotion(now.star, play, body, DoubleArray(3) { now.at[it] - c[1][it] },
				DoubleArray(3) { ((after[it] - c[2][it]) - (before[it] - c[0][it])) / (2 * STEP) + own[it] / SphereFrames.SYSTEM_GRID }, t)
		}

		/** [ship]'s in [level], going [velocity] in it (blocks a second), now. */
		fun of(level: ServerLevel, ship: ServerSubLevel, velocity: Vector3d): ShipMotion? {
			if (!SpaceDimensions.isSpace(level)) return null
			val server = level.server
			return of(GalaxyWorld.of(server), { key -> LocalFrames.frame(server, key) }, level.dimension(), level.seaLevel, Vector3d(ship.logicalPose().position()), velocity, LocalFrames.now(server))
		}
	}
}
