package net.kernelpanicsoft.astronautics.sable

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.Gimbals
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.minecraft.world.level.ChunkPos
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Ships flown from a cockpit, each physics substep, the way Space Engineers' ships fly:
 *
 * - Thrusters fire by which way they push: along each of the ship's axes, the force the controls want (full thrust where
 *   there's input, shared by the thrusters pushing that way; with the dampeners on and no input, what cancels the
 *   ship's drift and holds it against gravity, as far as the RCS jets alone can: a fine hold, for docking and landing).
 *   Dampeners are off to start: flight's Newton's, KSP's. Each pushes at its own block, so thrust off the centre of mass turns the
 *   ship.
 * - Gyroscopes turn it toward the turn the controls want (or hold its heading, SAS on), cancelling the thrusters'
 *   own torque, with up to their torque together; RCS jets add what they can't.
 *
 * A ship with no cockpit, or whose controls are neutral with the dampeners off, coasts.
 */
object FlightPhysics {
	private val DEBUG = System.getProperty("astronautics.flightDebug") != null

	/**
	 * What each ship's dampeners hold it to, in the world's frame: how far it's moved ([offset], blocks) and turned
	 * ([turned], a rotation vector, radians) since they took hold on each axis. Pulled back to nothing, it stays put as
	 * if resting on a block, whatever steady push it isn't told about (off-centre thrust, a tilt, the air).
	 */
	private class Hold(var tick: Long) {
		val offset = Vector3d()
		val turned = Vector3d()
	}

	private val holds = HashMap<UUID, Hold>()

	/** The most the dampeners pull a ship back: blocks, and radians. */
	private const val MAX_HOLD_OFFSET = 2.0
	private const val MAX_HOLD_TURN = 0.3

	/** A hold not used this long (ticks) is dropped: its ship gone or no longer flown. */
	private const val FORGET_TICKS = 40L

	fun onPrePhysicsTick(event: ForgeSablePrePhysicsTickEvent) {
		val system = event.physicsSystem
		val level = system.level
		val container = SubLevelContainer.getContainer(level) ?: return
		val parts = Flight.loaded(level)
		if (parts.isEmpty()) return
		// (Each ship's parts: those in its plot.)
		val ships = HashMap<ServerSubLevel, ShipParts>()
		for (pos in parts) {
			if (!container.inBounds(pos)) continue
			val ship = container.getPlot(ChunkPos(pos))?.subLevel as? ServerSubLevel ?: continue
			if (ship.isRemoved) continue
			val part = level.getBlockEntity(pos) as? FlightPartBlockEntity ?: continue
			part.addTo(ships.getOrPut(ship) { ShipParts() })
		}
		val dt = event.timeStep
		holds.values.removeIf { level.gameTime - it.tick > FORGET_TICKS }
		for ((subLevel, parts) in ships) fly(subLevel, parts, level.gameTime, dt, system)
	}

	private fun fly(subLevel: ServerSubLevel, ship: ShipParts, tick: Long, dt: Double, system: SubLevelPhysicsSystem) {
		val idle = { ship.thrusters.forEach { it.entity.fire(0.0) }; ship.gyroscopes.forEach { it.drive(0f) } }
		if (ship.cockpits == 0) return idle()
		val controls = Flight.controls(subLevel.uniqueId, tick) ?: return idle()
		val massData = subLevel.massTracker
		if (massData.isInvalid) return idle()
		val com = massData.centerOfMass ?: return idle()
		val mass = massData.mass
		val pose = subLevel.logicalPose()
		val handle = system.getPhysicsHandle(subLevel)
		// The ship's motion and gravity, in its own frame.
		val velocity = pose.transformNormalInverse(handle.getLinearVelocity(Vector3d()))
		val spin = pose.transformNormalInverse(handle.getAngularVelocity(Vector3d()))
		val worldCom = pose.transformPosition(Vector3d(com))
		val gravity = pose.transformNormalInverse(DimensionPhysicsData.getGravity(subLevel.level, worldCom, Vector3d()))
		val flight = AstronauticsConfig.Server.Flight
		// (Each thruster's thrust where it is: its propulsion's share in the air there.)
		val place = Vector3d()
		for (t in ship.thrusters) t.thrust *= t.propulsion.efficiency(DimensionPhysicsData.getAirPressure(subLevel.level, pose.transformPosition(place.set(t.at))))

		// What's held to: moved since the dampeners took hold and turned since SAS did, let go along what the pilot moves
		// or turns.
		val hold = holds.getOrPut(subLevel.uniqueId) { Hold(tick) }.also { it.tick = tick }
		// (Held only while piloted: an empty ship hovers, but is anyone's to move or turn: a wand, a crane.)
		if (!controls.dampeners || !controls.piloted) hold.offset.zero()
		if (!controls.sas || !controls.piloted) hold.turned.zero()
		hold.offset.add(handle.getLinearVelocity(Vector3d()).mul(dt))
		hold.turned.add(handle.getAngularVelocity(Vector3d()).mul(dt))
		val offset = pose.transformNormalInverse(Vector3d(hold.offset))
		val turned = pose.transformNormalInverse(Vector3d(hold.turned))
		for (axis in 0..2) {
			if (abs(controls.move[axis]) > 1e-3) offset.setComponent(axis, 0.0)
			if (abs(controls.turn[axis]) > 1e-3) turned.setComponent(axis, 0.0)
		}
		// (Dragged further than this, it holds where it's been left rather than snapping all the way back.)
		if (offset.length() > MAX_HOLD_OFFSET) offset.normalize(MAX_HOLD_OFFSET)
		if (turned.length() > MAX_HOLD_TURN) turned.normalize(MAX_HOLD_TURN)
		val tau = flight.dampenerTime

		// Thrust: the force wanted along each axis, shared by the thrusters pushing that way: all of them for the pilot's
		// input; the RCS jets alone for the dampeners (a fine hold, for docking and landing: a ship's main thrust is the
		// pilot's, and flight's otherwise Newton's, coasting on its orbit).
		val capacity = Array(3) { DoubleArray(2) } // [axis][0 negative, 1 positive]
		val rcsCapacity = Array(3) { DoubleArray(2) }
		for (t in ship.thrusters) {
			capacity[t.axis][if (t.sign > 0) 1 else 0] += t.thrust
			if (t.rcs) rcsCapacity[t.axis][if (t.sign > 0) 1 else 0] += t.thrust
		}
		val throttle = DoubleArray(ship.thrusters.size)
		val wanted = DoubleArray(3)
		val held = BooleanArray(3)
		for (axis in 0..2) {
			val input = controls.move[axis]
			wanted[axis] = if (abs(input) > 1e-3) {
				input * capacity[axis][if (input > 0) 1 else 0]
			} else if (controls.dampeners) {
				held[axis] = true
				// (Back to where it took hold, critically damped over the dampener time; gravity held, as far as the RCS
				// jets can.)
				val pull = -2.0 * velocity[axis] / tau - offset[axis] / (tau * tau)
				// (No winding up past what it can push back: the hold slides along instead.)
				val most = rcsCapacity[axis][if (pull > 0) 1 else 0] / mass
				if (abs(pull) > most + abs(gravity[axis])) offset.setComponent(axis, offset[axis] * (most + abs(gravity[axis])) / abs(pull))
				mass * (-2.0 * velocity[axis] / tau - offset[axis] / (tau * tau) - gravity[axis])
			} else 0.0
		}
		for ((i, t) in ship.thrusters.withIndex()) {
			if (held[t.axis] && !t.rcs) continue
			val f = wanted[t.axis] * t.sign
			val cap = (if (held[t.axis]) rcsCapacity else capacity)[t.axis][if (t.sign > 0) 1 else 0]
			throttle[i] = if (f > 0.0 && cap > 0.0) min(1.0, f / cap) else 0.0
		}

		pose.transformNormal(hold.offset.set(offset))
		pose.transformNormal(hold.turned.set(turned))

		// Turning: toward the controls' turn, or still; the thrusters' own torque cancelled.
		val inertia = massData.inertiaTensor
		val turning = controls.turn.lengthSquared() > 1e-6
		val torque = Vector3d()
		if (turning || controls.sas) {
			val target = Vector3d(controls.turn).mul(flight.turnRate)
			val turnTime = max(tau * 0.5, 0.05)
			val error = Vector3d(target).sub(spin).mul(2.0 / turnTime)
			// (And back to its heading, on axes it isn't turned about.)
			if (controls.sas) error.sub(Vector3d(turned).div(turnTime * turnTime))
			inertia.transform(error, torque)
			// (Less what the thrusters' pushes off the centre of mass already give.)
			val arm = Vector3d()
			val force = Vector3d()
			for ((i, t) in ship.thrusters.withIndex()) {
				if (throttle[i] <= 0.0) continue
				arm.set(t.at).sub(com)
				force.set(t.direction).mul(t.thrust * throttle[i])
				torque.sub(arm.cross(force))
			}
		}
		// (Its engines first, firing: they tilt their nozzles.)
		Gimbals.steer(ship.thrusters, throttle, com, torque)
		// (The gyroscopes give what they can; the RCS jets fire for the rest, each by how well it turns the ship that way.)
		val gyroLimit = ship.gyroscopes.size * flight.gyroTorque
		val gyro = Vector3d(torque)
		if (gyro.length() > gyroLimit) gyro.normalize(gyroLimit)
		val rest = Vector3d(torque).sub(gyro)
		if (rest.lengthSquared() > 1e-9) {
			val arm = Vector3d()
			val lever = Vector3d()
			val restLength = rest.length()
			for ((i, t) in ship.thrusters.withIndex()) {
				if (!t.rcs) continue
				arm.set(t.at).sub(com)
				arm.cross(Vector3d(t.direction).mul(t.thrust), lever)
				val along = lever.dot(rest) / restLength
				if (along > 0.0) throttle[i] = max(throttle[i], min(1.0, along / lever.length() * min(1.0, restLength / (lever.length() + 1e-9))))
			}
		}

		// Applied: each thruster's push at its block, the gyroscopes' torque.
		val forces = subLevel.getOrCreateQueuedForceGroup(AstronauticsForceGroups.THRUST.get())
		for ((i, t) in ship.thrusters.withIndex()) {
			t.entity.fire(throttle[i])
			if (throttle[i] <= 0.0) continue
			forces.applyAndRecordPointForce(t.at, Vector3d(t.direction).mul(t.thrust * throttle[i] * dt))
		}
		if (DEBUG && tick % 10 == 0L) CreateAstronautics.LOGGER.info("Flight {}: v {} spin {} g {}; wanted {}; throttles {}; torque {} gyro {} (limit {}); inertia {}",
			subLevel.uniqueId, velocity, spin, gravity, wanted.toList(), throttle.toList(), torque, gyro, gyroLimit, inertia)
		// (Each gyroscope shows its share: how hard, and which way, by the torque's sum of parts.)
		val effort = if (gyroLimit > 0.0) (gyro.length() / gyroLimit).toFloat() * (if (gyro.x + gyro.y + gyro.z < 0.0) -1f else 1f) else 0f
		for (g in ship.gyroscopes) g.drive(effort)
		if (gyro.lengthSquared() > 0.0) forces.forceTotal.applyTorqueImpulse(gyro.mul(dt))
		// (Awake while it pushes: Sable wakes a body only when its forces change, and a held thrust doesn't.)
		if (throttle.any { it > 0.0 } || gyro.lengthSquared() > 0.0) handle?.applyLinearAndAngularImpulse(Vector3d(), Vector3d(), true)
	}
}
