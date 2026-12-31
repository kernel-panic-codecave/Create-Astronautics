package net.kernelpanicsoft.astronautics.content.flight

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.server.level.ServerLevel
import org.joml.Vector3d

/** A way that matters to how a ship's going, as the navball marks it (in its [colour]) and SAS holds to it. */
enum class FlightMark(val colour: Int) {
	PROGRADE(0xFFD8F03C.toInt()), RETROGRADE(0xFFD8F03C.toInt()), NORMAL(0xFFE070F0.toInt()), ANTINORMAL(0xFFE070F0.toInt()),
	RADIAL_OUT(0xFF50E0F0.toInt()), RADIAL_IN(0xFF50E0F0.toInt()),

	/** The way to burn, for the plan's next burn (FlightComputers): only where there is one. */
	BURN(0xFF5C8CFF.toInt());

	/** SAS set to hold it (ControlChannels.SAS_MODE: 0 its heading). */
	val mode: Int get() = ordinal + 1

	companion object {
		/** The one SAS set to [mode] holds, or null for its heading. */
		fun of(mode: Float): FlightMark? = entries.getOrNull(mode.toInt() - 1)
	}
}

/** Where the marks are: the same for the navball (on the client) as for what holds a ship to one (on the server). */
object FlightMarks {
	/** Slower than this (blocks a second) isn't going anywhere. */
	private const val SLOWEST = 0.5

	/** Each mark's way, [sky] being up and [velocity] how it's going (blocks a second); none for one that's standing. */
	fun of(sky: Vector3d, velocity: Vector3d?): List<Pair<FlightMark, Vector3d>> {
		val v = velocity?.takeIf { it.length() > SLOWEST } ?: return emptyList()
		val prograde = Vector3d(v).normalize()
		val normal = Vector3d(sky).cross(prograde)
		if (normal.length() < 1e-3) return listOf(FlightMark.PROGRADE to prograde, FlightMark.RETROGRADE to Vector3d(prograde).negate())
		normal.normalize()
		val radial = Vector3d(prograde).cross(normal).normalize()
		if (radial.dot(sky) < 0.0) radial.negate()
		return listOf(FlightMark.NORMAL to normal, FlightMark.ANTINORMAL to Vector3d(normal).negate(), FlightMark.RADIAL_OUT to radial,
			FlightMark.RADIAL_IN to Vector3d(radial).negate(), FlightMark.RETROGRADE to Vector3d(prograde).negate(), FlightMark.PROGRADE to prograde)
	}

	/** [ship]'s, going [velocity] in [level] (its axes): in space against the body whose sphere it's in, on a planet against the ground. */
	fun of(level: ServerLevel, ship: ServerSubLevel, velocity: Vector3d): List<Pair<FlightMark, Vector3d>> {
		if (!SpaceDimensions.isSpace(level)) return of(Vector3d(0.0, 1.0, 0.0), velocity)
		val going = ShipMotion.of(level, ship, velocity) ?: return emptyList()
		fun way(a: DoubleArray) = Vector3d(a[0], a[1], a[2])
		val burn = FlightComputers.guide(ship.uniqueId)?.way?.let { listOf(FlightMark.BURN to Vector3d(it)) }.orEmpty()
		return of(way(going.r).normalize(), way(going.v).mul(SphereFrames.SYSTEM_GRID)) + burn
	}
}
