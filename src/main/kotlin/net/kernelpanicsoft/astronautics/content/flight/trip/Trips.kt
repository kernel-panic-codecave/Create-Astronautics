package net.kernelpanicsoft.astronautics.content.flight.trip

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightPart
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.content.flight.plan.Voyages
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/**
 * Short trips by land and air (docs/space.md: Cars and planes): a ship's computer takes it along a way found on its sender's map, on its wheels, or over the land to
 * a place, through the air; steering by whatever it's got ([Hands]: redstone links' signals, or its own engines). Its [Pilot] says what's to be done each tick.
 */
object Trips {
	/** One of a computer's trips under way: who steers it, and by what. */
	private class Under(val trip: Trip, val pilot: Pilot, val hands: Hands, val own: Boolean)

	private val under = HashMap<FlightComputerBlockEntity, Under>()

	/** From a player by it: the craft of the computer at [pos] is to go by [x], [z] to the last of those, [name]; or, with none, no more. */
	@Serializable
	data class Go(val pos: Long, val name: String, val x: List<Double>, val z: List<Double>) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = BlockPos.of(pos)
			val level = player.serverLevel()
			if (!FlightComputers.reaches(player, at) || x.size != z.size || x.size > Trip.MOST || (x + z).any { !it.isFinite() }) return
			if (x.isEmpty()) return stop(level, at)
			send(level, at, name.take(64), x.toDoubleArray(), z.toDoubleArray())?.let { player.displayClientMessage(it, true) }
		}
	}

	/** From a player by it: how the computer at [pos]'s craft goes now: [links] the ids of two items for each signal, "" for none. */
	@Serializable
	data class Set(val pos: Long, val craft: String, val speed: Int, val height: Int, val links: List<String>) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = BlockPos.of(pos)
			if (!FlightComputers.reaches(player, at) || links.size != 2 * Signal.entries.size) return
			val computer = player.serverLevel().getBlockEntity(at) as? FlightComputerBlockEntity ?: return
			fun item(id: String) = ResourceLocation.tryParse(id)?.takeIf { id.isNotEmpty() }?.let { ItemStack(BuiltInRegistries.ITEM.get(it)) } ?: ItemStack.EMPTY
			computer.signal(Signals(Craft.entries.firstOrNull { it.name == craft } ?: return, List(Signal.entries.size) { item(links[2 * it]) to item(links[2 * it + 1]) }, speed.coerceIn(0, Signals.FASTEST), height.coerceIn(Signals.HEIGHTS)))
		}
	}

	/** The craft of the computer at [pos] sent by [x], [z] to the last of them; what's against it, if anything. */
	fun send(level: ServerLevel, pos: BlockPos, name: String, x: DoubleArray, z: DoubleArray): Component? {
		val computer = level.getBlockEntity(pos) as? FlightComputerBlockEntity ?: return null
		val ship = Sable.HELPER.getContaining(computer) as? ServerSubLevel ?: return null
		if (!computer.flies) return Component.translatable("message.astronautics.computer.needs", FlightComputerBlock.program(Voyages.BURNS).description)
		val trip = Trip(name, computer.signals.craft.takeIf { it != Craft.ROCKET } ?: return null, x, z)
		if (trip.craft == Craft.CAR && !computer.signals.wired) return Component.translatable("message.astronautics.trip.unwired")
		if (trip.craft == Craft.PLANE && !computer.signals.wired) {
			val parts = parts(level, ship)
			if (parts.panels.isEmpty() || parts.gyroscopes.isEmpty() || parts.thrusters.none { !it.rcs }) return Component.translatable("message.astronautics.trip.unwired")
			ShipPanels.set(level, parts.panels[0].blockPos, ControlChannels.AUTOPILOT.get(), 1f)
		}
		stop(level, pos)
		FlightComputers.forget(level, pos)
		computer.go(trip)
		return null
	}

	/** The craft of the computer at [pos] goes no farther: whichever of its computers has it. */
	fun stop(level: ServerLevel, pos: BlockPos) { for (computer in FlightComputers.aboard(level, pos)) if (computer.trip != null) end(computer) }

	private fun end(computer: FlightComputerBlockEntity) {
		under.remove(computer)?.hands?.release()
		computer.go(null)
	}

	private fun parts(level: ServerLevel, ship: ServerSubLevel) = ShipParts().also { parts -> for (pos in Flight.loaded(level)) if (PilotInput.shipAt(level, pos) == ship.uniqueId) (level.getBlockEntity(pos) as? FlightPart)?.addTo(parts) }

	/** Those gone from the game let go of. */
	fun forget() {
		val gone = under.keys.filter { it.isRemoved || it.trip == null }
		for (computer in gone) under.remove(computer)?.hands?.release()
	}

	/** Each tick, of [ship]'s [computers]: taken on along its trip, if one has one; whether it's under way still. */
	fun tick(level: ServerLevel, ship: ServerSubLevel, computers: List<FlightComputerBlockEntity>, tell: (Component) -> Unit): Boolean {
		val computer = computers.firstOrNull { it.trip != null } ?: return false
		val trip = computer.trip!!
		val massData = ship.massTracker.takeIf { !it.isInvalid } ?: return true
		val handle = RigidBodyHandle.of(ship) ?: return true
		val pose = ship.logicalPose()
		val middle = pose.transformPosition(Vector3d(massData.centerOfMass ?: return true))
		val pull = DimensionPhysicsData.getGravity(level, middle, Vector3d()).length()
		val now = under[computer]?.takeIf { it.trip === trip } ?: begin(level, ship, computer, trip, massData.mass, middle, pull)?.also { under.put(computer, it)?.hands?.release() }
			?: return false.also { end(computer); tell(Component.translatable("message.astronautics.trip.unwired")) }
		// (Its own engines are its pilot's again as they switch the autopilot off, or take the yoke.)
		if (now.own) {
			val panel = parts(level, ship).panels.firstOrNull()
			val hands = Flight.controls(ship.uniqueId, level.gameTime)
			if (panel == null || !ShipPanels.of(level, panel.blockPos).on(ControlChannels.AUTOPILOT.get()) || hands.piloted && (hands.turn.length() > TAKES || hands.move.length() > TAKES)) {
				panel?.let { ShipPanels.set(level, it.blockPos, ControlChannels.AUTOPILOT.get(), 0f) }
				end(computer)
				tell(Component.translatable("message.astronautics.computer.taken"))
				return false
			}
		}
		// (Its front: its computer's back, for its screen's to whoever sits behind it; or the way its engines push.)
		val front = if (now.own) nose(parts(level, ship)) else computer.blockState.getValue(HorizontalDirectionalBlock.FACING).opposite.let { Vector3d(it.stepX.toDouble(), 0.0, it.stepZ.toDouble()) }
		val velocity = handle.getLinearVelocity(Vector3d())
		val box = ship.boundingBox()
		val going = Going(middle, velocity, pose.transformNormal(front), handle.getAngularVelocity(Vector3d()), pull, max(box.maxX() - box.minX(), box.maxZ() - box.minZ()))
		val was = trip.there
		val step = now.pilot.step(near(level, trip, going), going)
		step.held?.let(now.hands::hold)
		if (trip.there && !was) tell(Component.translatable("message.astronautics.trip.over", trip.name))
		if (trip.there != was || level.gameTime % SAVES == 0L) computer.setChanged()
		val over = step.over ?: return !trip.there
		end(computer)
		tell(Component.translatable("message.astronautics.trip.${over.name.lowercase()}", trip.name))
		return false
	}

	private fun nose(parts: ShipParts) = Vector3d().also { push -> for (t in parts.thrusters) if (!t.rcs) push.fma(t.thrust, t.direction) }.let { if (it.length() > 1e-9) it.normalize() else it.set(0.0, 0.0, -1.0) }

	private fun begin(level: ServerLevel, ship: ServerSubLevel, computer: FlightComputerBlockEntity, trip: Trip, mass: Double, at: Vector3d, pull: Double): Under? {
		val signals = computer.signals
		if (trip.craft == Craft.CAR) return if (signals.wired) Under(trip, Driving(signals.pace), computer.hands, false) else null
		val land = Land(level)
		if (signals.wired) return Under(trip, Flying(signals.pace, signals.height, land::highest), computer.hands, false)
		val parts = parts(level, ship)
		val panel = parts.panels.firstOrNull() ?: return null
		val air = DimensionPhysicsData.getAirPressure(level, at)
		val push = parts.thrusters.filter { !it.rcs }.sumOf { it.thrust * it.propulsion.efficiency(air) } / mass
		if (push <= 1e-6) return null
		val lifts = parts.antigravity.sumOf { it.lift } / mass
		val pilot = if (lifts > pull * 1.05) Hovering(signals.pace, signals.height, lifts, push, land::highest) else Flying(signals.pace, signals.height, land::highest)
		return Under(trip, pilot, OwnHands(level, ship.uniqueId, panel.blockPos, nose(parts)), true)
	}

	/** [trip]'s places moved to those nearest where it is now: round the edges of a planet's map they're folded. */
	private fun near(level: ServerLevel, trip: Trip, going: Going): Trip {
		val shape = PlanetGravity.of(level)?.shape ?: return trip
		val k = trip.at
		if (hypot(trip.x[k] - going.at.x, trip.z[k] - going.at.z) < shape.half) return trip
		for (i in 0 until trip.size) { val move = shape.near(trip.x[i], trip.z[i], going.at.x, going.at.z); val x = move.x(trip.x[i]); trip.z[i] = move.z(trip.z[i]); trip.x[i] = x }
		return trip
	}

	/** How high the land is where something's flying to, as the level's loaded, or as it'd be made there: looked at a place at a time, and kept. */
	private class Land(private val level: ServerLevel) {
		private val known = LinkedHashMap<Long, Int>()
		private var turn = 0

		/** The highest of it from ([x], [z]) on toward ([toX], [toZ]), as far as [AHEAD]. */
		fun highest(x: Double, z: Double, toX: Double, toZ: Double): Double {
			val far = hypot(toX - x, toZ - z)
			val ux = if (far > 1e-3) (toX - x) / far else 0.0; val uz = if (far > 1e-3) (toZ - z) / far else 0.0
			val n = (minOf(far, AHEAD) / CELL).toInt()
			/** The cell [d] on, [aside] cells to a side. */
			fun cell(d: Double, aside: Int) = floor((x + ux * d - uz * aside * CELL) / CELL).toInt() to floor((z + uz * d + ux * aside * CELL) / CELL).toInt()
			// (A few each tick: making one out takes a while.)
			repeat(SOME) { val k = turn++ % (3 * (n + 1)); val (i, j) = cell(CELL * (k / 3), k % 3 - 1); look(i, j) }
			cell(0.0, 0).let { (i, j) -> look(i, j) }
			var high = level.seaLevel
			for (k in 0..n) for (aside in -1..1) { val (i, j) = cell(CELL * k, aside); known[key(i, j)]?.let { high = max(high, it) } }
			return high.toDouble()
		}

		private fun key(i: Int, j: Int) = i.toLong() shl 32 or (j.toLong() and 0xFFFFFFFFL)

		private fun look(i: Int, j: Int) {
			if (known.containsKey(key(i, j))) return
			val x = (i * CELL + CELL / 2).toInt(); val z = (j * CELL + CELL / 2).toInt()
			known[key(i, j)] = if (level.hasChunk(x shr 4, z shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) else level.chunkSource.generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, level.chunkSource.randomState())
			if (known.size > KEPT) known.remove(known.keys.first())
		}

		private companion object {
			const val CELL = 16.0
			const val AHEAD = 480.0
			const val KEPT = 2048
			const val SOME = 4
		}
	}

	/** Hands on the yoke harder than this take it. */
	private const val TAKES = 0.3
	private const val SAVES = 100L
}
