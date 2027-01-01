package net.kernelpanicsoft.astronautics.sable

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.Antigravity
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.FlightMarks
import net.kernelpanicsoft.astronautics.content.flight.Gimbals
import net.kernelpanicsoft.astronautics.content.flight.FlightPart
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.minecraft.world.level.ChunkPos
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ships flown from their control panels, each physics substep, as KSP's are, by how the panels are set (ShipSettings) and what
 * whoever has the yoke is doing (Flight.Controls):
 *
 * - The main engines push along their own nozzles only, all of them, as far as the throttle's set, whether anyone's there or
 *   not. Each pushes at its own block, so thrust off the centre of mass turns the ship.
 * - RCS jets, when they're on, move the ship along its axes as its pilot wants. With the dampeners on they hold it still where
 *   it is on the axes nobody's moving it along: what cancels its drift and gravity, as far as they can (a fine hold, for
 *   docking and landing). Dampeners are off to start: flight's Newton's.
 * - Gyroscopes turn it toward the turn its pilot wants (or hold its heading, SAS on), cancelling the thrusters'
 *   own torque, with up to their torque together; RCS jets in use add what they can't. SAS may hold its nose to one of the
 *   navball's marks instead (FlightMarks): turned there and kept there as it moves, but while its pilot turns it away.
 *
 * - Antigravity drives, when they're on, carry its weight where there's any, and its pilot's up and down raise and lower it (Antigravity).
 *
 * - Impulse engines switched to impulse push the space round the ship instead of it (ImpulseDrive).
 *
 * A flight computer flying its plan (FlightComputers) turns it to its burns before anything SAS is set to.
 *
 * A ship with no control panel coasts.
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

		/** The way of the mark it's held to (the level's axes), as it was worked out this tick. */
		private var aimed = Long.MIN_VALUE
		private var mark: FlightMark? = null
		private var way: Vector3d? = null

		fun aim(mark: FlightMark, tick: Long, marks: () -> List<Pair<FlightMark, Vector3d>>): Vector3d? {
			if (aimed != tick || this.mark != mark) { aimed = tick; this.mark = mark; way = marks().firstOrNull { it.first == mark }?.second }
			return way
		}

		/** What it takes besides its weight to hang still (an acceleration, up): what's not its weight has it creep off otherwise. */
		private var trim = 0.0

		/** That, [rising] so for [dt] and brought to rest in [time] seconds; none, [free] to rise and sink. */
		fun trimmed(rising: Double, time: Double, dt: Double, free: Boolean): Double {
			if (free) trim = 0.0 else if (abs(rising) < SETTLING) trim = (trim - rising * dt / (4.0 * time * time)).coerceIn(-MOST_TRIM, MOST_TRIM)
			return trim
		}

		private val last = Vector3d()
		private val sampled = Vector3d()
		private val slip = Vector3d()
		private var since = Long.MIN_VALUE
		private var took = 0.0

		/**
		 * How much faster (blocks a second) it really got on, over the last tick, than the speeds it was asked for in it say, now going [velocity] from [at]: pulled and pushed
		 * in each step, it goes on through it faster than it began, and one held still by those alone would creep off. None when it's been put elsewhere.
		 */
		fun slips(tick: Long, at: Vector3dc, velocity: Vector3dc, dt: Double): Vector3d {
			if (since != tick) {
				if (since == tick - 1 && took > 0.0) slip.set(at).sub(last).sub(sampled).div(took) else slip.zero()
				if (slip.length() > MOST_SLIP) slip.zero()
				last.set(at); sampled.zero(); took = 0.0; since = tick
			}
			sampled.fma(dt, velocity)
			took += dt
			return slip
		}
	}

	private val holds = HashMap<UUID, Hold>()

	/** The most the dampeners pull a ship back: blocks, and radians. */
	private const val MAX_HOLD_OFFSET = 2.0
	private const val MAX_HOLD_TURN = 0.3

	/** A spin less than this (radians a second) isn't one. */
	private const val STILL = 2e-3

	/** Its nose this near a mark (radians) is on it. */
	private const val ON_MARK = 5e-3

	/** A hold not used this long (ticks) is dropped: its ship gone or no longer flown. */
	private const val FORGET_TICKS = 40L

	/** More than this ([Hold.slips]) isn't from its steps. */
	private const val MOST_SLIP = 1.0

	/** Rising or sinking slower than this, a ship hung on its drives is trimmed to hang still, by this at most ([Hold.trimmed]). */
	private const val SETTLING = 0.5
	private const val MOST_TRIM = 0.5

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
			val part = level.getBlockEntity(pos) as? FlightPart ?: continue
			part.addTo(ships.getOrPut(ship) { ShipParts() })
		}
		val dt = event.timeStep
		holds.values.removeIf { level.gameTime - it.tick > FORGET_TICKS }
		for ((subLevel, parts) in ships) fly(subLevel, parts, level.gameTime, dt, system)
	}

	private fun fly(subLevel: ServerSubLevel, ship: ShipParts, tick: Long, dt: Double, system: SubLevelPhysicsSystem) {
		val idle = { ship.thrusters.forEach { it.entity.fire(0.0) }; ship.gyroscopes.forEach { it.drive() }; ship.antigravity.forEach { it.carry(0.0) } }
		if (ship.panels.isEmpty()) return idle()
		val set = ShipPanels.agree(ship.panels)
		val controls = Flight.controls(subLevel.uniqueId, tick)
		val rcs = set.on(ControlChannels.RCS.get())
		val dampeners = set.on(ControlChannels.DAMPENERS.get())
		// (Its computer turning it to a burn comes before what SAS is set to.)
		val guided = FlightComputers.steering(subLevel.uniqueId, tick)
		val sas = guided != null || set.on(ControlChannels.SAS.get())
		val main = if (set.on(ControlChannels.ENGINES.get())) set[ControlChannels.THROTTLE.get()].toDouble() else 0.0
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

		// (At impulse its impulse engines push its frame, not it (ImpulseDrive), and its others are off.)
		val impulse = set.on(ControlChannels.IMPULSE.get()) && !set.on(ControlChannels.WARP.get()) && ImpulseDrive.may(subLevel.level)
		if (impulse) {
			val drive = Vector3d()
			val engines = ArrayList<ThrusterBlockEntity>()
			for (t in ship.thrusters) if (!t.rcs) {
				if (ImpulseDrive.runs(t.entity.thruster)) { drive.fma(t.thrust / mass, t.direction); engines += t.entity.thruster }
				t.thrust = 0.0
			}
			if (engines.isEmpty() && main > 0.0) ImpulseDrive.dry(subLevel, subLevel.level)
			ImpulseDrive.push(subLevel, subLevel.level, pose.transformNormal(drive), main, engines, mass)
		}

		// (At warp its drives carry its frame, as far up as the throttle: WarpFlight; its engines are off.)
		val warp = set.on(ControlChannels.WARP.get())
		if (warp) {
			ShipWarp.ask(subLevel, main)
			for (t in ship.thrusters) if (!t.rcs) t.thrust = 0.0
		} else ShipWarp.ask(subLevel, 0.0)

		// What's held to: moved since the dampeners took hold and turned since SAS did, let go along what the pilot moves
		// or turns.
		val hold = holds.getOrPut(subLevel.uniqueId) { Hold(tick) }.also { it.tick = tick }
		// (Held only while piloted: an empty ship hovers, but is anyone's to move or turn: a wand, a crane.)
		if (!dampeners || !controls.piloted) hold.offset.zero()
		if (!sas || !controls.piloted) hold.turned.zero()
		hold.offset.add(handle.getLinearVelocity(Vector3d()).mul(dt))
		hold.turned.add(handle.getAngularVelocity(Vector3d()).mul(dt))
		val slip = pose.transformNormalInverse(Vector3d(hold.slips(tick, pose.position(), handle.getLinearVelocity(Vector3d()), dt)))
		val offset = pose.transformNormalInverse(Vector3d(hold.offset))
		val turned = pose.transformNormalInverse(Vector3d(hold.turned))
		// (Where the main engines push, or its pilot moves it by its jets, the dampeners leave it be.)
		val pushed = Vector3d()
		if (main > 0.0) for (t in ship.thrusters) if (!t.rcs) pushed.fma(t.thrust * main, t.direction)
		// (Its antigravity drives: what its computer has them carry, or, switched on, its weight.)
		val lifts = ship.antigravity.sumOf { it.lift } / mass
		val carried = Vector3d()
		val climbing = Vector3d()
		if (lifts > 0.0) {
			val pulled = gravity.length()
			if (guided != null) guided.lift?.let { pose.transformNormalInverse(carried.set(it)) }
			else if (set.on(ControlChannels.ANTIGRAVITY.get()) && pulled > 1e-6) {
				val up = Vector3d(gravity).div(-pulled)
				val wanted = controls.move.dot(up)
				if (abs(wanted) > 1e-3) climbing.set(up)
				val rising = velocity.dot(up) + slip.dot(up)
				val driven = abs(pushed.dot(up)) > 1e-3 * mass
				val trim = hold.trimmed(rising, flight.dampenerTime, dt, driven || abs(wanted) > 1e-3)
				carried.set(up).mul(Antigravity.carries(pulled + trim, rising, wanted * Antigravity.CLIMBS, driven, flight.dampenerTime, lifts))
			}
			if (carried.length() > lifts) carried.normalize(lifts)
			gravity.add(carried)
		}
		for (drive in ship.antigravity) drive.carry(if (lifts > 0.0) carried.length() / lifts else 0.0)
		val moved = BooleanArray(3) { rcs && abs(controls.move[it]) > 1e-3 }
		val held = BooleanArray(3) { dampeners && !moved[it] && abs(pushed[it]) < 1e-3 * mass && abs(climbing[it]) < 0.5 }
		for (axis in 0..2) {
			if (!held[axis]) offset.setComponent(axis, 0.0)
			if (abs(controls.turn[axis]) > 1e-3) turned.setComponent(axis, 0.0)
		}
		// (Dragged further than this, it holds where it's been left rather than snapping all the way back.)
		if (offset.length() > MAX_HOLD_OFFSET) offset.normalize(MAX_HOLD_OFFSET)
		if (turned.length() > MAX_HOLD_TURN) turned.normalize(MAX_HOLD_TURN)
		val tau = flight.dampenerTime

		// The RCS jets: the force wanted along each axis, shared by those pushing that way.
		val capacity = Array(3) { DoubleArray(2) } // [axis][0 negative, 1 positive]
		for (t in ship.thrusters) if (t.rcs) capacity[t.axis][if (t.sign > 0) 1 else 0] += t.thrust
		val throttle = DoubleArray(ship.thrusters.size)
		val wanted = DoubleArray(3)
		for (axis in 0..2) {
			val input = controls.move[axis]
			wanted[axis] = if (moved[axis]) {
				input * capacity[axis][if (input > 0) 1 else 0]
			} else if (held[axis]) {
				// (Back to where it took hold, critically damped over the dampener time; gravity held, as far as the RCS
				// jets can.)
				val pull = -2.0 * velocity[axis] / tau - offset[axis] / (tau * tau)
				// (No winding up past what it can push back: the hold slides along instead.)
				val most = capacity[axis][if (pull > 0) 1 else 0] / mass
				if (abs(pull) > most + abs(gravity[axis])) offset.setComponent(axis, offset[axis] * (most + abs(gravity[axis])) / abs(pull))
				mass * (-2.0 * velocity[axis] / tau - offset[axis] / (tau * tau) - gravity[axis])
			} else 0.0
		}
		for ((i, t) in ship.thrusters.withIndex()) {
			if (!t.rcs) { throttle[i] = if (warp || impulse && !ImpulseDrive.runs(t.entity.thruster)) 0.0 else main; continue }
			val f = wanted[t.axis] * t.sign
			val cap = capacity[t.axis][if (t.sign > 0) 1 else 0]
			throttle[i] = if (f > 0.0 && cap > 0.0) min(1.0, f / cap) else 0.0
		}

		pose.transformNormal(hold.offset.set(offset))
		pose.transformNormal(hold.turned.set(turned))

		// Turning: toward the controls' turn, or still; the thrusters' own torque cancelled.
		val inertia = massData.inertiaTensor
		val turning = controls.turn.lengthSquared() > 1e-6
		val torque = Vector3d()
		val gyroLimit = ship.gyroscopes.size * flight.gyroTorque
		val turnTime = max(tau * 0.5, 0.05)
		// (The turn that brings its nose to the mark it's held to, about both; its pilot's own turn of it, but for a roll, comes first.)
		val nose = guided?.nose ?: ship.panels.minWith(compareBy({ !it.flies }, { it.blockPos })).let { ControlPanelBlock.forward(it.blockState) }.let { Vector3d(it.stepX.toDouble(), 0.0, it.stepZ.toDouble()) }
		val steered = Vector3d(controls.turn).fma(-controls.turn.dot(nose), nose).lengthSquared() > 1e-6
		val mark = if (guided == null && sas && !steered && !TimeWarp.frozen(subLevel.level)) FlightMark.of(set[ControlChannels.SAS_MODE.get()]) else null
		val way = guided?.let { pose.transformNormalInverse(Vector3d(it.way)) } ?: mark?.let { hold.aim(it, tick) { FlightMarks.of(subLevel.level, subLevel, handle.getLinearVelocity(Vector3d())) } }?.let { pose.transformNormalInverse(Vector3d(it)) }
		val toMark = Vector3d()
		var off = 0.0
		if (way != null) {
			val about = Vector3d(nose).cross(way)
			off = atan2(about.length(), nose.dot(way))
			// (Right behind it: over the top, as well as any.)
			if (about.length() < 1e-6) about.set(if (abs(nose.y) < 0.9) Vector3d(-nose.z, 0.0, nose.x).normalize() else Vector3d(1.0, 0.0, 0.0)) else about.normalize()
			// (No faster than it can stop from.)
			val slows = if (gyroLimit > 0.0) gyroLimit / max(about.dot(inertia.transform(Vector3d(about))), 1e-9) else flight.turnRate
			toMark.set(about).mul(minOf(flight.turnRate, off * 0.5 / turnTime, 0.7 * sqrt(2.0 * slows * off)))
			hold.turned.zero(); turned.zero()
		}
		// (Nobody aboard, and it's at rest: let it sleep.)
		val still = !controls.piloted && main <= 0.0 && !dampeners && spin.length() < STILL && off < ON_MARK
		if (turning || sas && !still) {
			val target = Vector3d(controls.turn).mul(flight.turnRate).add(toMark)
			val error = Vector3d(target).sub(spin).mul(2.0 / turnTime)
			// (And back to its heading, on axes it isn't turned about.)
			if (sas) error.sub(Vector3d(turned).div(turnTime * turnTime))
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
		val gyro = Vector3d(torque)
		if (gyro.length() > gyroLimit) gyro.normalize(gyroLimit)
		val rest = Vector3d(torque).sub(gyro)
		if (rest.lengthSquared() > 1e-9 && (rcs || dampeners)) {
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
		if (carried.lengthSquared() > 0.0) forces.applyAndRecordPointForce(com, Vector3d(carried).mul(mass * dt))
		if (DEBUG && tick % 10 == 0L) CreateAstronautics.LOGGER.info("Flight {}: v {} spin {} g {}; wanted {}; throttles {}; torque {} gyro {} (limit {}); inertia {}",
			subLevel.uniqueId, velocity, spin, gravity, wanted.toList(), throttle.toList(), torque, gyro, gyroLimit, inertia)
		// (Each gyroscope shows its share about each axis: its wheels spin by it.)
		val share = if (gyroLimit > 0.0) 1.0 / gyroLimit else 0.0
		for (g in ship.gyroscopes) g.drive((gyro.x * share).toFloat(), (gyro.y * share).toFloat(), (gyro.z * share).toFloat())
		if (gyro.lengthSquared() > 0.0) forces.forceTotal.applyTorqueImpulse(gyro.mul(dt))
		// (Awake while it pushes: Sable wakes a body only when its forces change, and a held thrust doesn't.)
		if (throttle.any { it > 0.0 } || gyro.lengthSquared() > 0.0 || carried.lengthSquared() > 0.0) handle?.applyLinearAndAngularImpulse(Vector3d(), Vector3d(), true)
	}
}
