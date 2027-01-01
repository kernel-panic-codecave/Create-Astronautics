package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightPart
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ThrusterKind
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannel
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.content.flight.trip.Trips
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.ShipOwners
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Cruise
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Trajectory
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ships' flight computers at work, each tick: a ship's agree on its plan, as its panels do on its settings; and its next burn is
 * worked out ([BurnGuide]) for the navball to mark and, with the program in one and the panel's autopilot on, flown.
 *
 * A burn planned all at once takes a while, half of it before its moment and half after. As it begins, the orbit it's to end up on
 * is settled: from then on what's left is what turns how the ship's going, where it is, into how it'd go on that orbit; the ship's
 * nose held that way, the throttle eased off as it runs out.
 */
object FlightComputers {
	/** How long ahead of a burn's start it's turned to (seconds). */
	const val TURNS = 60.0

	/** As little left of a burn as this is done (blocks a second), and the throttle's let down over the last seconds of it. */
	private const val DONE = 0.05
	private const val EASED = 0.5

	/** How far off its way (cosine) its engines fire. */
	private const val ALIGNED = 0.9995
	private const val AWRY = 0.98

	/** The same as it's flown up or down, its way always turning a little. */
	private const val LEANT = 0.9

	/** How long after it should have ended a burn nobody's flying is given up (seconds). */
	private const val LATE = 120.0

	/** How far from a computer its plan's changed from (blocks): aboard. */
	private const val REACH = 128.0

	/** Hands on the yoke harder than this take it from the autopilot. */
	private const val TAKES = 0.3

	/** Where an autopilot's turning its ship: [nose] (its engines' push, the ship's own axes) to [way] (the level's); and what its antigravity drives are to hold it up by ([lift], the level's). */
	class Steering(val nose: Vector3d, val way: Vector3d, val tick: Long, val lift: Vector3d? = null)

	/** A ship's burn under way or worked out: which, the orbit it's to end on round [body], and the way it was last to push. */
	private class Running(val burn: Burn, val body: PlayBody, val target: Conic, val began: Boolean, val way: Vector3d, val until: Long)

	private val running = HashMap<UUID, Running>()
	private val guides = HashMap<UUID, BurnGuide>()
	private val steering = HashMap<UUID, Steering>()

	/** Ships whose autopilot flies their burns; and how long till each's next is to be turned to ([left]). */
	private val flown = HashSet<UUID>()
	private val lefts = HashMap<UUID, Double>()

	/** How [ship]'s next burn's to be flown (server). */
	fun guide(ship: UUID): BurnGuide? = guides[ship]

	/** Where [ship]'s autopilot's turning it, if it is (server, each physics step). */
	fun steering(ship: UUID, tick: Long): Steering? = steering[ship]?.takeIf { tick - it.tick <= 2 }

	/** [ship] turned so, for a tick or two (server: Trips). */
	fun turn(ship: UUID, steering: Steering) { this.steering[ship] = steering }

	/** Nothing planned any more for the ship of the computer at [pos]. */
	fun forget(level: ServerLevel, pos: BlockPos) {
		val computers = aboard(level, pos)
		val plan = agree(computers)
		if (!plan.empty) change(computers, plan.star, emptyList())
	}

	/** The computers aboard the ship at [pos] (either side), none on the ground. */
	fun aboard(level: Level, pos: BlockPos): List<FlightComputerBlockEntity> {
		val ship = PilotInput.shipAt(level, pos) ?: return emptyList()
		return of(level, ship)
	}

	fun of(level: Level, ship: UUID): List<FlightComputerBlockEntity> =
		Flight.loaded(level).filter { PilotInput.shipAt(level, it) == ship }.mapNotNull { level.getBlockEntity(it) as? FlightComputerBlockEntity }

	/** The one aboard the ship at [pos] with its plan and its guide, or null. */
	fun guiding(level: Level, pos: BlockPos): FlightComputerBlockEntity? = aboard(level, pos).maxByOrNull { it.plan.revision }

	/** The latest of [computers]' plans: the ship's. The others are brought up to it. */
	fun agree(computers: List<FlightComputerBlockEntity>): FlightPlan {
		val latest = computers.maxByOrNull { it.plan.revision }?.plan ?: return FlightPlan()
		for (computer in computers) if (computer.plan !== latest && !computer.plan.same(latest)) computer.adopt(latest)
		return latest
	}

	private fun change(computers: List<FlightComputerBlockEntity>, star: Long, burns: List<Burn>, goal: Goal? = null, before: Boolean = false) {
		val next = agree(computers).with(star, burns, goal, before)
		for (computer in computers) computer.adopt(next)
	}

	/** Whether [player]'s by enough to what's at [pos] to tell a computer there what to do. */
	fun reaches(player: ServerPlayer, pos: BlockPos): Boolean = !player.isSpectator && player.serverLevel().isLoaded(pos) &&
		Sable.HELPER.distanceSquaredWithSubLevels(player.serverLevel(), player.position(), Vec3.atCenterOf(pos)) <= REACH * REACH

	/** One of a plan's burns, sent. */
	@Serializable
	data class Sent(val time: Double, val prograde: Double, val normal: Double, val radial: Double)

	/** From a player aboard: the plan of the ship of the computer at [pos] is these [burns], in [star]'s system; its own time then [ahead] of everyone's; or, on the ground ([before]), their times are from when it's come up to orbit. */
	@Serializable
	data class Edit(val pos: Long, val star: Long, val burns: List<Sent>, val ahead: Double = 0.0, val before: Boolean = false) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = BlockPos.of(pos)
			val level = player.serverLevel()
			if (!reaches(player, at) || burns.size > FlightPlan.MOST) return
			if (burns.any { b -> listOf(b.time, b.prograde, b.normal, b.radial).any { !it.isFinite() } }) return
			if (before) return edit(level, at, star, burns.map { Burn(it.time, it.prograde, it.normal, it.radial) }, true)
			// (By its ship's time as it was as they were made; as it's to be by when they're flown.)
			val frame = LocalFrames.frame(level.server, level.dimension())
			val late = if (ahead.isFinite() && (frame == null || frame.settling || frame.ahead == 0.0 && frame.gain == 0.0)) ahead else 0.0
			edit(level, at, star, burns.map { Burn(it.time - late, it.prograde, it.normal, it.radial) })
		}
	}

	/** The plan of the ship of the computer at [pos] is [burns] now, in [star]'s system; for after it's gone up, if it's [before] that (it's on its way up already, or not). */
	fun edit(level: ServerLevel, pos: BlockPos, star: Long, burns: List<Burn>, before: Boolean = false) {
		val computers = aboard(level, pos).ifEmpty { return }
		change(computers, star, burns, if (before) agree(computers).takeIf { it.before }?.goal else null, before)
	}

	/** From a player aboard: the ship of the computer at [pos] is to go to a circle [radius] from the middle of the body at [body] in [star]'s system, to the ground there at [land], or to [ship] (neither: nowhere any more); or only up to orbit, for the burns that are planned ([up]). */
	@Serializable
	data class Go(val pos: Long, val star: Long, val body: String?, val radius: Double, @Serializable(with = UuidSerializer::class) val ship: UUID? = null, val land: List<Double>? = null, val up: Boolean = false) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = BlockPos.of(pos)
			val level = player.serverLevel()
			if (!reaches(player, at) || !radius.isFinite()) return
			// (Only to one they may know of: ShipOwners.)
			if (ship != null && !ShipOwners.shows(player, ship)) return
			val computers = aboard(level, at).ifEmpty { return }
			if (body == null && ship == null) return agree(computers).let {
				// (At warp, it's not to go on for ever.)
				if (it.goal?.warp == true) PilotInput.shipAt(level, at)?.let { id -> panel(level, id) }?.let { panel -> ShipPanels.set(level, panel, ControlChannels.THROTTLE.get(), 0f); ShipPanels.set(level, panel, ControlChannels.WARP.get(), 0f) }
				change(computers, star, if (it.before) it.burns else emptyList(), null, it.before)
			}
			(if (up) up(level, at) else if (ship != null) meet(level, at, ship) else go(level, at, star, body!!, radius, land?.takeIf { l -> l.size == 3 && l.all { it.isFinite() } }))?.let { player.displayClientMessage(it, true) }
		}
	}

	/** The ship of the computer at [pos] sent to a circle [radius] from the middle of [body] in [star]'s system, or down to the ground there at [land] (to be [beside] somebody), its autopilot on; what's against it, if anything. */
	fun go(level: ServerLevel, pos: BlockPos, star: Long, body: String, radius: Double, land: List<Double>? = null, beside: Goal.Beside? = null): Component? {
		val id = PilotInput.shipAt(level, pos) ?: return null
		val going = Voyages.motion(level.server, id, true)
		if (going?.star != star) return away(level, pos, star, body, radius, land, beside = beside)
		val to = going.play.body(body)?.takeIf { it.star < 0 } ?: return null
		val far = land?.let { l -> sqrt(l.sumOf { it * it }) }
		if (far != null && (far < 1e-9 || !Arrivals.ground(level, star, to))) return Component.translatable("message.astronautics.computer.no_landing")
		if (far != null && Arrivals.beside(level, id, going, land.map { it / far })) return Component.translatable("message.astronautics.computer.too_near")
		return send(level, pos, star, Goal(body, if (far != null) Voyages.low(to) else radius.coerceIn(Voyages.low(to), Voyages.far(to)), land = land?.map { it / far!! }, beside = beside), if (far != null || grounded(level)) Voyages.ARRIVALS else Voyages.takes(going.body, to))
	}

	/** The same, to another star's: at warp; [body] may be the star itself, or [ship] one there. */
	private fun away(level: ServerLevel, pos: BlockPos, star: Long, body: String, radius: Double, land: List<Double>? = null, ship: UUID? = null, beside: Goal.Beside? = null): Component? {
		val id = PilotInput.shipAt(level, pos) ?: return null
		val galaxy = GalaxyWorld.of(level.server)
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val to = play.body(body) ?: return null
		val far = Warps.far(level, Vec3.atCenterOf(pos).let { Sable.HELPER.projectOutOfSubLevel(level, it) }, star)?.takeIf { SpaceDimensions.isSpace(level) || grounded(level) }
			?: return Component.translatable("message.astronautics.computer.not_in_space")
		Warps.lacks(level, id, far, true)?.let { return it }
		val length = land?.let { l -> sqrt(l.sumOf { it * it }) }
		if (length != null && (length < 1e-9 || to.star >= 0 || !Arrivals.ground(level, star, to))) return Component.translatable("message.astronautics.computer.no_landing")
		return send(level, pos, star, Goal(body, if (length != null) Voyages.low(to) else Warps.circle(to, radius), ship = ship, land = land?.map { it / length!! }, beside = beside), if (length != null || grounded(level)) Voyages.ARRIVALS else Voyages.TRANSFERS, away = true)
	}

	/** The ship of the computer at [pos] sent up off the ground to orbit, there to fly what's planned. */
	fun up(level: ServerLevel, pos: BlockPos): Component? {
		val body = Voyages.motion(level.server, PilotInput.shipAt(level, pos) ?: return null, true)?.body?.takeIf { grounded(level) } ?: return null
		val plan = agree(aboard(level, pos).ifEmpty { return null }).takeIf { it.before } ?: return null
		return send(level, pos, plan.star, Goal(body.path, Voyages.low(body)), Voyages.ARRIVALS, plan.burns)
	}

	private fun grounded(level: ServerLevel) = PlanetGravity.of(level) != null

	/** The ship of the computer at [pos] sent to [other], to stop by it. */
	fun meet(level: ServerLevel, pos: BlockPos, other: UUID): Component? {
		val id = PilotInput.shipAt(level, pos)?.takeIf { it != other } ?: return null
		val there = Voyages.motion(level.server, other)?.takeIf { it.body.star < 0 } ?: return Component.translatable("message.astronautics.computer.gone")
		val going = Voyages.motion(level.server, id, true)
		if (going?.star != there.star) return Voyages.to(there, other).let { away(level, pos, there.star, it.body, it.radius, ship = other) }
		return send(level, pos, going.star, Voyages.to(there, other), if (grounded(level)) Voyages.ARRIVALS else Voyages.TRANSFERS)
	}

	private fun send(level: ServerLevel, pos: BlockPos, star: Long, goal: Goal, takes: Int, then: List<Burn>? = null, away: Boolean = false): Component? {
		val computers = aboard(level, pos).ifEmpty { return null }
		val id = PilotInput.shipAt(level, pos) ?: return null
		if (computers.maxOf { it.programs } < takes) return Component.translatable("message.astronautics.computer.needs", FlightComputerBlock.program(takes).description)
		Trips.stop(level, pos)
		// (Its engines switched to impulse, or its drive to warp, it's to go so; to another star, always at warp.)
		val panel = panel(level, id)
		val impulse = panel != null && ShipPanels.of(level, panel).on(ControlChannels.IMPULSE.get()) && Flight.loaded(level).any { PilotInput.shipAt(level, it) == id && (level.getBlockEntity(it) as? ThrusterBlockEntity)?.kind === ThrusterKind.IMPULSE }
		val warp = away || then == null && panel != null && ShipPanels.of(level, panel).on(ControlChannels.WARP.get()) && Warps.drive(level, id) != null
		if (panel == null && away) return Component.translatable("message.astronautics.computer.no_panel")
		change(computers, star, then ?: emptyList(), goal.copy(impulse = impulse && !warp, warp = warp), then != null)
		if (warp && panel != null) ShipPanels.set(level, panel, ControlChannels.THROTTLE.get(), 0f)
		Voyages.burnt(id)
		panel?.let { ShipPanels.set(level, it, ControlChannels.AUTOPILOT.get(), 1f) }
		return null
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
	}

	private fun tick(server: MinecraftServer) {
		val seen = HashSet<UUID>()
		val under = HashSet<UUID>()
		flown.clear()
		for (level in server.allLevels) {
			val loaded = Flight.loaded(level).ifEmpty { continue }
			val container = SubLevelContainer.getContainer(level) ?: continue
			val by = HashMap<ServerSubLevel, ArrayList<FlightComputerBlockEntity>>()
			for (pos in loaded) {
				val computer = level.getBlockEntity(pos) as? FlightComputerBlockEntity ?: continue
				val ship = if (container.inBounds(pos)) container.getPlot(ChunkPos(pos))?.subLevel as? ServerSubLevel else null
				if (ship == null || ship.isRemoved) computer.show(null) else by.getOrPut(ship) { ArrayList() } += computer
			}
			for ((ship, computers) in by) {
				seen += ship.uniqueId
				if (Trips.tick(level, ship, computers) { aboardTold(level, computers, it) }) under += ship.uniqueId
				val guide = work(level, ship, computers)
				if (guide == null) guides.remove(ship.uniqueId) else guides[ship.uniqueId] = guide
				if (guide == null) lefts.remove(ship.uniqueId) else lefts[ship.uniqueId] = if (guide.burning) 0.0 else guide.from - TURNS - SpaceClock.seconds(level)
				for (computer in computers) computer.show(guide)
				if (computers.any { it.flies } && !agree(computers).let { it.empty || it.before && it.goal == null } && panel(level, ship.uniqueId)?.let { ShipPanels.of(level, it).on(ControlChannels.AUTOPILOT.get()) } == true) under += ship.uniqueId
			}
		}
		running.keys.retainAll(seen); guides.keys.retainAll(seen); lefts.keys.retainAll(seen); steering.keys.retainAll(seen)
		Trips.forget()
		Voyages.forget(seen)
		Arrivals.forget(seen)
		Dashes.forget(seen)
		Warps.forget(seen)
		Unmanned.tick(server, under, seen)
	}

	/** [ship]'s next burn worked out, and flown if its autopilot's on. */
	private fun work(level: ServerLevel, ship: ServerSubLevel, computers: List<FlightComputerBlockEntity>): BurnGuide? {
		val id = ship.uniqueId
		var plan = agree(computers)
		if (plan.empty) return null.also { running.remove(id) }
		Errands.follow(level, ship, plan).let { if (it !== plan) { for (computer in computers) computer.adopt(it); plan = it } }
		val velocity = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d()) ?: return null
		val local = if (plan.goal != null || plan.before) Arrivals.local(level, Vector3d(ship.logicalPose().position()), velocity) else null
		val motion = local?.going ?: ShipMotion.of(level, ship, velocity)
		// (To another world at warp, or another star's, once it's in space: between them it's in no star's.)
		if (local == null && !Arrivals.rises(id) && plan.goal?.warp == true) {
			val warp = Warps.fly(level, ship, plan, motion) { aboardTold(level, computers, it) }
			running.remove(id)
			val guide = warp?.guide
			if (guide != null && warp.core != null) return guide.also { cruise(level, ship, computers, warp, guide) }
			// (There, by ordinary burns from here on; or not to be gone to so.)
			val to = plan.goal!!
			val there = motion != null && motion.star == plan.star && motion.play.body(to.body)?.let { it.star < 0 } == true
			if (warp != null && !there) aboardTold(level, computers, Component.translatable("message.astronautics.computer.arrived", motion?.play?.body(to.body)?.name ?: ""))
			plan = plan.with(plan.star, emptyList(), if (there) to.copy(warp = false) else null)
			for (computer in computers) computer.adopt(plan)
			steering.remove(id)
			panel(level, id)?.let { ShipPanels.set(level, it, ControlChannels.THROTTLE.get(), 0f); ShipPanels.set(level, it, ControlChannels.WARP.get(), 0f) }
			Voyages.burnt(id)
			return null
		}
		val going = motion ?: return null
		val now = going.t
		if (plan.before && local != null) Arrivals.waits(id, local)
		val parts = ShipParts()
		for (pos in Flight.loaded(level)) if (PilotInput.shipAt(level, pos) == id) (level.getBlockEntity(pos) as? FlightPart)?.addTo(parts)
		// (Its main engines all together: which way they push it, and how hard, in blocks a second a second.)
		val push = Vector3d()
		val air = if (local == null) 0.0 else DimensionPhysicsData.getAirPressure(level, ship.logicalPose().position())
		for (t in parts.thrusters) if (!t.rcs) push.fma(t.thrust * t.propulsion.efficiency(air), t.direction)
		val mass = ship.massTracker.takeIf { !it.isInvalid }?.mass ?: return null
		val pull = push.length() / mass
		// (To another world at impulse, once it's in space.)
		if (local == null && !Arrivals.rises(id) && plan.goal?.impulse == true) {
			val drive = Vector3d()
			val engines = parts.thrusters.filter { ImpulseDrive.runs(it.entity.thruster) }
			for (t in engines) drive.fma(t.thrust / mass, t.direction)
			val dash = Dashes.fly(level, ship, plan, going, ImpulseDrive.hardest(drive.length()), mass, engines.sumOf { it.entity.thruster.fuel }) { aboardTold(level, computers, it) }
			val guide = dash?.guide
			if (guide != null) {
				running.remove(id)
				fly(level, ship, computers, drive, drive.length(), guide, now, dash.push, true)
				return guide
			}
			// (There, or not to be gone to so: by ordinary burns from here on.)
			plan = plan.with(plan.star, emptyList(), plan.goal!!.copy(impulse = false))
			for (computer in computers) computer.adopt(plan)
			if (steering.remove(id) != null) panel(level, id)?.let { ShipPanels.set(level, it, ControlChannels.THROTTLE.get(), 0f); ShipPanels.set(level, it, ControlChannels.IMPULSE.get(), 0f) }
			Voyages.burnt(id)
			return null
		}
		// (Up from the ground, or down to it.)
		Arrivals.fly(level, ship, plan, going, local, pull, parts.antigravity.sumOf { it.lift } / mass) { aboardTold(level, computers, it) }?.let { flown ->
			if (flown.plan !== plan) for (computer in computers) computer.adopt(flown.plan)
			running.remove(id)
			val thrust = flown.thrust ?: return null.also { if (steering.remove(id) != null) panel(level, id)?.let { ShipPanels.set(level, it, ControlChannels.THROTTLE.get(), 0f) } }
			val guide = BurnGuide(Vector3d(thrust).normalize(), max(flown.speed, 0.0), flown.left, flown.from, now >= flown.from)
			if (local == null && !guide.burning) Voyages.waits(level, ship)
			fly(level, ship, computers, push, pull, guide, now, thrust.length(), lift = flown.lift)
			return guide
		}
		// (Up, it's at warp from here.)
		if (plan.goal?.warp == true) return null.also { running.remove(id) }
		if (plan.before) {
			// (Not up yet: what's planned waits. In orbit, it's to be flown as any plan is.)
			val set = (if (local == null) Arrivals.settled(id, going, plan.burns) else null) ?: return null.also { running.remove(id) }
			plan = plan.with(plan.star, set)
			for (computer in computers) computer.adopt(plan)
		}
		val next = Voyages.follow(level, ship, plan, going, pull, running[id]?.let { it.began && it.burn == plan.burns.firstOrNull() } == true) { aboardTold(level, computers, it) }
		if (next !== plan) { for (computer in computers) computer.adopt(next); plan = next }
		if (going.star != plan.star) return null
		val burn = plan.burns.firstOrNull() ?: return null.also { running.remove(id) }
		val size = burn.size * SphereFrames.SYSTEM_GRID
		val lasts = if (pull > 1e-9) size / pull else Double.POSITIVE_INFINITY
		val half = if (lasts.isFinite()) lasts / 2 else 0.0
		val from = burn.time - half

		var run = running[id]?.takeIf { it.burn == burn && (it.began || level.gameTime < it.until && now < from) }
		if (run == null) {
			// (Where the plan has it going, just after: the burn at its moment, or at once if that's past.)
			val planned = if (burn.time > now) burn else burn.copy(time = now)
			val path = Trajectory(going.play, going.body, going.r, going.v, now, listOf(planned), 0.takeIf { burn.time - now < 1.0 } ?: Trajectory.PATCHES)
			val n = path.arcs.indexOfFirst { it.end == Trajectory.End.BURN }
			// (It never gets there: into the ground, or gone.)
			if (n < 0) return null.also { running.remove(id) }
			val before = path.arcs[n]
			val after = path.arcs[n + 1]
			val was = DoubleArray(3).also { before.conic.at(planned.time, null, it) }
			val to = DoubleArray(3).also { after.conic.at(planned.time, null, it) }
			val way = Vector3d(to[0] - was[0], to[1] - was[1], to[2] - was[2])
			if (way.length() * SphereFrames.SYSTEM_GRID < DONE) {
				// (Nothing to it: while it's being planned, it waits; its moment come, it's done.)
				if (now >= burn.time) finish(level, computers, plan, id)
				return null
			}
			run = Running(burn, after.body, after.conic, now >= from, way.normalize(), level.gameTime + AGAIN)
			running[id] = run
		}
		if (!run.began) {
			val guide = BurnGuide(run.way, size, lasts, from, false)
			fly(level, ship, computers, push, pull, guide, now)
			return guide
		}

		// (What's left: how it'd go here on the orbit it's to end on, less how it goes. Out of that body's sphere, it's over.)
		if (run.body !== going.body) return null.also { finish(level, computers, plan, id) }
		val aim = DoubleArray(3).also { run.target.at(now, null, it) }
		val r = sqrt(going.r.sumOf { it * it })
		val speed = sqrt(max(run.body.gm * (2.0 / r - run.target.alpha), 0.0))
		val aimed = sqrt(aim.sumOf { it * it }).coerceAtLeast(1e-30)
		val rest = Vector3d(aim[0] / aimed * speed - going.v[0], aim[1] / aimed * speed - going.v[1], aim[2] / aimed * speed - going.v[2]).mul(SphereFrames.SYSTEM_GRID)
		val along = rest.dot(run.way)
		// (Near its end what's left turns every way: the way it was is kept to.)
		val way = if (rest.length() > max(FINE * size, 20 * DONE)) Vector3d(rest).normalize() else run.way
		if (along <= DONE || now > from + (if (lasts.isFinite()) lasts else 0.0) + LATE && throttle(level, parts) <= 0f) {
			finish(level, computers, plan, id)
			if (along <= DONE) aboardTold(level, computers, Component.translatable("message.astronautics.computer.burnt", "%.2f".format(abs(rest.length()))))
			return null
		}
		running[id] = Running(burn, run.body, run.target, true, way, run.until)
		val left = max(along, 0.0)
		val guide = BurnGuide(way, left, if (pull > 1e-9) left / pull else Double.POSITIVE_INFINITY, from, true)
		fly(level, ship, computers, push, pull, guide, now)
		return guide
	}

	private fun throttle(level: ServerLevel, parts: ShipParts): Float = parts.panels.firstOrNull()?.settings?.let { if (it.on(ControlChannels.ENGINES.get())) it[ControlChannels.THROTTLE.get()] else 0f } ?: 0f

	/** The first of [plan]'s burns done with; flown, the engines off. */
	private fun finish(level: ServerLevel, computers: List<FlightComputerBlockEntity>, plan: FlightPlan, ship: UUID) {
		running.remove(ship)
		if (steering.remove(ship) != null) panel(level, ship)?.let { ShipPanels.set(level, it, ControlChannels.THROTTLE.get(), 0f) }
		// (On its way somewhere, what's after it is found from where it's really come out.)
		change(computers, plan.star, plan.burns.drop(1), plan.goal)
		Voyages.burnt(ship)
	}

	private fun panel(level: ServerLevel, ship: UUID): BlockPos? = Flight.loaded(level).firstOrNull { PilotInput.shipAt(level, it) == ship && level.getBlockState(it).block === AstronauticsBlocks.CONTROL_PANEL.get() }

	/** [ship] turned to its burn and its engines run (to push just [thrust], if it's given, held up by [lift]; at [impulse]), if its autopilot's on and has the program for it. */
	private fun fly(level: ServerLevel, ship: ServerSubLevel, computers: List<FlightComputerBlockEntity>, push: Vector3d, pull: Double, guide: BurnGuide, now: Double, thrust: Double? = null, impulse: Boolean = false, lift: Vector3d? = null) {
		val id = ship.uniqueId
		val nose = Vector3d(push).normalize()
		val panel = steer(level, ship, computers, nose, guide, pull > 1e-9, now, lift?.takeIf { guide.burning }) ?: return
		val set = ShipPanels.of(level, panel)
		if (!guide.burning) return
		val off = ship.logicalPose().transformNormal(Vector3d(nose)).dot(guide.way)
		val throttle = ControlChannels.THROTTLE.get()
		val was = set[throttle]
		val to = if (impulse) (if (off < LEANT) 0.0 else ImpulseDrive.throttle(pull, thrust ?: 0.0)) else if (thrust != null) (if (off < LEANT) 0.0 else (thrust / pull).coerceIn(0.0, 1.0)) else if (off < AWRY || off < ALIGNED && was <= 0f) 0.0 else (guide.left / (pull * EASED)).coerceIn(LEAST, 1.0)
		if (!set.on(ControlChannels.ENGINES.get())) ShipPanels.set(level, panel, ControlChannels.ENGINES.get(), 1f)
		// (Any others of its burns are ones for thrusters.)
		if (set.on(ControlChannels.IMPULSE.get()) != impulse) ShipPanels.set(level, panel, ControlChannels.IMPULSE.get(), if (impulse) 1f else 0f)
		if (abs(to - was) > (if (impulse) 0.003 else 0.02) * to || to == 0.0) ShipPanels.set(level, panel, throttle, to.toFloat())
	}

	/** [ship]'s [nose] turned to its [guide]'s way, if its autopilot's on, has the program for it and is [able]: its panel, then; null if it's not to be, or a hand's taken it. */
	private fun steer(level: ServerLevel, ship: ServerSubLevel, computers: List<FlightComputerBlockEntity>, nose: Vector3d, guide: BurnGuide, able: Boolean, now: Double, lift: Vector3d? = null): BlockPos? {
		val id = ship.uniqueId
		val panel = panel(level, id) ?: return null
		val set = ShipPanels.of(level, panel)
		val channel = ControlChannels.AUTOPILOT.get()
		val flies = set.on(channel) && able && computers.any { it.flies }
		if (flies) flown += id
		if (!flies || now < guide.from - TURNS) {
			if (steering.remove(id) != null) ShipPanels.set(level, panel, ControlChannels.THROTTLE.get(), 0f)
			return null
		}
		val hands = Flight.controls(id, level.gameTime)
		if (hands.piloted && (hands.turn.length() > TAKES || hands.move.length() > TAKES)) {
			steering.remove(id)
			ShipPanels.set(level, panel, channel, 0f)
			ShipPanels.set(level, panel, ControlChannels.THROTTLE.get(), 0f)
			aboardTold(level, computers, Component.translatable("message.astronautics.computer.taken"))
			return null
		}
		steering[id] = Steering(nose, guide.way, level.gameTime, lift)
		return panel
	}

	/** [ship] turned to go as [warp] has it, and at warp once it is: no faster than leaves it time to stop there. */
	private fun cruise(level: ServerLevel, ship: ServerSubLevel, computers: List<FlightComputerBlockEntity>, warp: Warps.Flown, guide: BurnGuide) {
		val core = warp.core ?: return
		val panel = steer(level, ship, computers, warp.nose, guide, true, guide.from) ?: return
		val set = ShipPanels.of(level, panel)
		val off = ship.logicalPose().transformNormal(Vector3d(warp.nose)).dot(guide.way)
		val going = LocalFrames.frame(level.server, level.dimension())?.warp
		val fastest = Cruise.speed(warp.far)
		fun put(channel: ControlChannel, value: Float) { if (set[channel] != value) ShipPanels.set(level, panel, channel, value) }
		// (Turned aside, it's out of warp till it's round to it.)
		if (off < if (going == null) ALIGNED else AWRY) {
			if (going != null) WarpFlight.hold(ship, level, guide.way, 0.0, warp.past)
			put(ControlChannels.WARP.get(), 0f)
			put(ControlChannels.THROTTLE.get(), 0f)
			return
		}
		WarpFlight.hold(ship, level, guide.way, fastest, warp.past)
		put(ControlChannels.ENGINES.get(), 1f)
		put(ControlChannels.WARP.get(), 1f)
		// (As far up as it needs, by what it's going at: a little over, for how fast it goes is held to just that.)
		val wanted = min(WarpScale.factor(fastest / (SystemDimensions.LIGHT * (going?.medium ?: 1.0))) + OVER, Warps.top(core)) / core.maxWarp
		val throttle = ControlChannels.THROTTLE.get()
		if (abs(wanted - set[throttle]) > 0.02) ShipPanels.set(level, panel, throttle, wanted.coerceIn(0.02, 1.0).toFloat())
	}

	/** How much further up than it need be a warp drive's run (warp factors). */
	private const val OVER = 0.3

	/** Everyone near [computers] told. */
	private fun aboardTold(level: ServerLevel, computers: List<FlightComputerBlockEntity>, what: Component) {
		val at = Vec3.atCenterOf(computers[0].blockPos)
		for (player in level.players()) if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(), at) < NEAR * NEAR) player.displayClientMessage(what, true)
	}

	/** A burn to come is worked out again this often (ticks): what's done meanwhile changes it. */
	private const val AGAIN = 20L

	/** Less of it left than this, it keeps the way it was burning. */
	private const val FINE = 0.02

	/** The least throttle it's flown at. */
	private const val LEAST = 0.004
	private const val NEAR = 32.0

	/** How long (seconds, its own) till [ship]'s next burn's to be turned to, 0 or below past that and as it burns; null with none to come. */
	fun left(ship: UUID): Double? = lefts[ship]

	/** The same of whichever ship flown by its own autopilot comes to one first; null if none does. */
	fun left(): Double? = lefts.filterKeys { it in flown }.values.minOrNull()

	/** Whether any ship's own autopilot's turning or burning now. */
	fun flying(server: MinecraftServer): Boolean = steering.values.any { abs(server.overworld().gameTime - it.tick) <= 2 }

	/** Where each ship that's loaded and sent to another, or to a place for one, is to go. */
	fun sent(server: MinecraftServer): Map<UUID, UUID> = server.allLevels.flatMap { level -> Flight.loaded(level).mapNotNull { pos ->
		(level.getBlockEntity(pos) as? FlightComputerBlockEntity)?.plan?.goal?.ship?.let { to -> PilotInput.shipAt(level, pos)?.let { it to to } }
	} }.toMap()

	/** Whether [ship] in [level] has something planned. */
	fun planning(level: ServerLevel, ship: UUID): Boolean = of(level, ship).any { !it.plan.empty }
}
