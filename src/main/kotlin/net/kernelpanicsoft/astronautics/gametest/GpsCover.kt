package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.server.MinecraftServer
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.sqrt

/** GPS satellites for tests: as they'd be told of with nobody near, three of them high over a place, and no ships built for it. */
object GpsCover {
	/** Three over the place [way] out from the middle of [body] of the home system, set by [set]; what's to be [drop]ped after. */
	fun over(server: MinecraftServer, body: PlayBody, way: DoubleArray, set: (Satellites.Satellite) -> Unit): List<Pair<Long, UUID>> {
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.home.id
		val key = SphereFrames.mapKey(home, body.path)
		val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
		val now = LocalFrames.now(server)
		val out = DoubleArray(3).also { GlobeChart.toLevel(way, SphereFrames.spin(SystemDimensions.play(galaxy.system(galaxy.home)), body, now), it) }
		return (0..2).map { n ->
			val far = (3.0 + 0.3 * n) * body.radius
			val l = sqrt(out[0] * out[0] + out[2] * out[2])
			val fast = sqrt(body.gm / far)
			val (frame, level) = LocalFrames.make(server, key, DoubleArray(3) { out[it] * far * k }, doubleArrayOf(out[2] / l * fast * k, 0.0, -out[0] / l * fast * k))
			val ship = UUID.randomUUID()
			FarShips.data(server).known.getOrPut(level.dimension()) { FarShips.Ships(level.seaLevel) }.by[ship] = FarShips.Known(ship).also { it.at.set(Vector3d(0.0, 64.0, 0.0)); it.name = "GPS ${n + 1}" }
			val satellite = Satellites.Satellite(UUID.randomUUID()).also { it.kind = Satellites.Kind.GPS; it.ship = ship; it.over = Satellites.Planet(home, body.path); it.until = now }
			set(satellite)
			Satellites.data(server).satellites[satellite.id] = satellite
			frame.id to satellite.id
		}
	}

	fun drop(server: MinecraftServer, all: List<Pair<Long, UUID>>) {
		for ((frame, satellite) in all) { Satellites.data(server).satellites -= satellite; FarShips.data(server).known -= LocalFrames.key(frame); LocalFrames.remove(server, frame) }
	}
}
