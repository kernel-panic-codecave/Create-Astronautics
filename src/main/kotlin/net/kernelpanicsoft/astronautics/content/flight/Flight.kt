package net.kernelpanicsoft.astronautics.content.flight

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import org.joml.Vector3d
import org.joml.Vector3f
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * How a thruster pushes: how hard for its size against an ion thruster ([thrustFactor]: Space Engineers' balance,
 * hydrogen 3, atmospheric 2), and how well where it is: its share of its full thrust in air of [pressure] (Sable's: 1 at
 * sea level in the Overworld, 0 in vacuum). Thrust burns nothing.
 */
class Propulsion(val id: String, val thrustFactor: Double, val look: ThrusterLook, private val efficiencyAt: (Double) -> Double) {
	fun efficiency(pressure: Double): Double = efficiencyAt(pressure.coerceAtLeast(0.0)).coerceIn(0.0, 1.0)

	companion object {
		/** Ion: electricity and a cheap gas (nitrogen: its plasma glows violet-pink); at its best in vacuum, a fifth of that in thick air. Its nozzle stays cool (no glow: only its plasma shines). */
		val ION = Propulsion("ion", 1.0, ThrusterLook(Vector3f(0.72f, 0.38f, 1.0f), Vector3f(0.95f, 0.82f, 1.0f), 1.2f, 0f, glow = 0f)) { p ->
			1.0 - 0.8 * minOf(1.0, p)
		}

		/** Hydrogen: burns hydrogen and oxygen mixed (HHO); the same everywhere. */
		val HYDROGEN = Propulsion("hydrogen", 3.0, ThrusterLook(Vector3f(1.0f, 0.5f, 0.18f), Vector3f(1.0f, 0.9f, 0.7f), 1.0f, 1f)) { 1.0 }

		/** Atmospheric: electricity alone, pushing air; only in air (nothing in vacuum). */
		val ATMOSPHERIC = Propulsion("atmospheric", 2.0, ThrusterLook(Vector3f(0.5f, 0.55f, 0.6f), Vector3f(0.8f, 0.85f, 0.9f), 0.25f, 0f, glow = 0f)) { p ->
			minOf(1.0, p)
		}

		/** Cold gas (RCS jets): the same everywhere. */
		val COLD_GAS = Propulsion("cold_gas", 1.0, ThrusterLook(Vector3f(0.7f, 0.75f, 0.8f), Vector3f(0.9f, 0.9f, 0.95f), 0.3f, 0f)) { 1.0 }
	}
}

/**
 * How a propulsion's thrusters' effects look (Flare's: FlareThrusterAssets): the [flame]'s outer and [core] colours, its [brightness] at full throttle, how strongly it shows shock diamonds ([diamonds]), and
 * how hot its nozzle glows when it's run hard ([glow]: none for a turbine).
 */
class ThrusterLook(val flame: Vector3f, val core: Vector3f, val brightness: Float, val diamonds: Float, val glow: Float = 1f)

/**
 * A kind of thruster: its [propulsion], the spaces it fills ([footprint]), how hard it pushes at full throttle in the
 * best conditions ([thrust], from the config by its size), whether it's an attitude jet ([rcs]: fired for turning as
 * well as moving), and the [model] it and its Flare effect are drawn from (src/main/models/flare/thruster_obj.py). Its
 * nozzle tilts up to [gimbal] degrees to steer (Gimbals; 0: fixed). Its
 * [nozzles]: the ways they point on a block facing up (one along its facing; an RCS block's four, round it). A new kind is
 * another instance.
 */
class ThrusterKind(val id: String, val propulsion: Propulsion, val footprint: Footprint, val rcs: Boolean, val model: String,
	val nozzles: List<Direction> = listOf(Direction.UP), val gimbal: Double = 0.0, private val thrustOf: () -> Double) {
	val thrust: Double get() = thrustOf() * propulsion.thrustFactor

	companion object {

		/** Every kind, for their effects and renderers. */
		val ALL: List<ThrusterKind> get() = listOf(ION, HYDROGEN, ATMOSPHERIC, LARGE_ION, LARGE_HYDROGEN, LARGE_ATMOSPHERIC, RCS)

		/** A rocket's bell and a turbine's jet pipe tilt; an ion engine's grid is fixed. */
		private const val GIMBAL = 5.0
		private val small = { AstronauticsConfig.Server.Flight.smallThrust }
		private val large = { AstronauticsConfig.Server.Flight.largeThrust }
		val ION = ThrusterKind("ion_thruster", Propulsion.ION, Footprint.PAIR, false, "thruster_ion_small", thrustOf = small)
		val HYDROGEN = ThrusterKind("hydrogen_thruster", Propulsion.HYDROGEN, Footprint.PAIR, false, "thruster_hydrogen_small", gimbal = GIMBAL, thrustOf = small)
		val ATMOSPHERIC = ThrusterKind("atmospheric_thruster", Propulsion.ATMOSPHERIC, Footprint.SOLID_PAIR, false, "thruster_atmospheric_small", gimbal = GIMBAL, thrustOf = small)
		val LARGE_ION = ThrusterKind("large_ion_thruster", Propulsion.ION, Footprint.CUBE, false, "thruster_ion_large", thrustOf = large)
		val LARGE_HYDROGEN = ThrusterKind("large_hydrogen_thruster", Propulsion.HYDROGEN, Footprint.CUBE, false, "thruster_hydrogen_large", gimbal = GIMBAL, thrustOf = large)
		val LARGE_ATMOSPHERIC = ThrusterKind("large_atmospheric_thruster", Propulsion.ATMOSPHERIC, Footprint.CUBE, false, "thruster_atmospheric_large", gimbal = GIMBAL, thrustOf = large)
		val RCS = ThrusterKind("rcs_jet", Propulsion.COLD_GAS, Footprint.SINGLE, true, "thruster_rcs", listOf(Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH)) { AstronauticsConfig.Server.Flight.rcsThrust }
	}
}

/**
 * A thruster aboard a ship: its nozzle ([entity]: an RCS block's four are a thruster each), centre (plot) and push
 * direction in the ship's frame, axis and sign, thrust.
 */
class ShipThruster(val entity: ThrusterNozzle, val at: Vector3d, val direction: Vector3d, val axis: Int, val sign: Int, var thrust: Double, val rcs: Boolean,
	val propulsion: Propulsion)

/** A ship's flight parts, as each adds itself ([FlightPartBlockEntity.addTo]). */
class ShipParts {
	val thrusters = ArrayList<ShipThruster>()
	val gyroscopes = ArrayList<GyroscopeBlockEntity>()
	var cockpits = 0
}

/**
 * Ships' flight parts and controls. Every loaded thruster, gyroscope and cockpit, by level (a ship's are found among
 * them by its plot: FlightPhysics); and each ship's controls, set by its pilot ([PilotInput]) and read each physics step.
 */
object Flight {
	private val loaded = WeakHashMap<Level, MutableSet<BlockPos>>()

	@Synchronized
	fun loaded(level: Level): List<BlockPos> = loaded[level]?.toList() ?: emptyList()

	@Synchronized
	internal fun load(level: Level, pos: BlockPos) {
		loaded.getOrPut(level) { HashSet() } += pos.immutable()
	}

	@Synchronized
	internal fun unload(level: Level, pos: BlockPos) {
		loaded[level]?.remove(pos)
	}

	/**
	 * A ship's controls, in its own frame (its plot's axes): [move] each axis −1..1 (thrust that way), [turn] about each
	 * axis −1..1 (turn that way at up to the turn rate), [dampeners] (cancel drift and gravity on axes without input, on
	 * the RCS jets), [sas] (hold its heading about axes without turning input: KSP's stability assist). [tick] when last
	 * set.
	 */
	class Controls(val move: Vector3d, val turn: Vector3d, val dampeners: Boolean, val tick: Long, val piloted: Boolean = true, val sas: Boolean = true)

	private val controls = ConcurrentHashMap<UUID, Controls>()

	/** Ship [ship]'s controls now: its pilot's, or (no input for a moment) still, its dampeners and SAS as they were left. */
	fun controls(ship: UUID, tick: Long): Controls? {
		val c = controls[ship] ?: return null
		if (tick - c.tick > STALE_TICKS) return Controls(Vector3d(), Vector3d(), c.dampeners, c.tick, piloted = false, sas = c.sas)
		return c
	}

	fun setControls(ship: UUID, value: Controls) {
		controls[ship] = value
	}

	/** Ticks without input after which a ship's controls go neutral (its pilot gone). */
	private const val STALE_TICKS = 10L
}
