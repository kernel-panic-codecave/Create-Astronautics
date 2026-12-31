package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.client.flight.FlightClient
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlot
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.CameraType
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.neoforged.bus.api.EventPriority
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import org.apache.logging.log4j.Level as LogLevel
import org.apache.logging.log4j.core.config.Configurator
import org.joml.Quaterniond
import org.joml.Vector3d
import org.lwjgl.opengl.GL11
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** A pilot stays in their seat as their ship goes through a planet's boundary (SurfaceCrossing). */
@Suppress("unused")
class SeatCrossingClientTest {
	/**
	 * A player in a seat on a ship (a floor of iron) in a frame over Earth's shell, carried in through it at a block a tick,
	 * then flown back up out of the overworld: sat in it all the way, on the server and on their client, each time. In one of
	 * Create's seats, and in a helm seat with the panel ahead of it in their hands: they still have its yoke each time.
	 */
	@ClientGameTest
	fun ClientGameTestContext.seatedAcrossTheShell() {
		if (!ClientTestInput.selected("seatedAcrossTheShell")) return
		// (What the portals' mod says of the riders it carries, in debug.log.)
		for (name in listOf("IPShipRiderCarry", "IPShipCreateCompat", "IPSableBridge"))
			Configurator.setLevel("qouteall.imm_ptl.core.compat.sable_integration.$name", LogLevel.DEBUG)
		val problems = ArrayList<String>()
		val wrong = ConcurrentHashMap.newKeySet<String>()
		computeOnClient { watchState(wrong) }
		withTestWorld {
			command("gamemode creative @a")
			val seats = listOf("Create's seat" to AllBlocks.SEATS.get(DyeColor.RED).get().defaultBlockState(),
				"helm seat" to AstronauticsBlocks.HELM_SEAT.get().defaultBlockState())
			for ((name, seat) in seats) {
				onServer { server -> board(server, seat) }
				waitTicks(40)
				onServer { server ->
					val player = server.playerList.players.first()
					val level = player.serverLevel()
					val at = seatIn(level, LocalFrames.ships(level).single(), seat)
					SeatBlock.sitDown(level, at, player)
					if (seat.block === AstronauticsBlocks.HELM_SEAT.get()) Helm.take(player, at.north())
				}
				waitTicks(5)
				val flies = seat.block === AstronauticsBlocks.HELM_SEAT.get()
				if (flies && !hands(this)) problems += "$name: hasn't the yoke"
				if (!seated(this)) { problems += "$name: never sat in it (${where(this)})"; continue }
				val down = lookAside()
				if (!crosses(this, "$name, down", problems, down) { it == Level.OVERWORLD }) continue
				pictures("${name.filter(Char::isLetter)}_down")
				if (flies && !hands(this)) problems += "$name, down: the yoke's lost"
				// (Back up: put just under the plane, and pushed through it.)
				val back = lookAside()
				onServer { server ->
					val level = server.overworld()
					LocalFrames.ships(level).firstOrNull()?.let { ship ->
						val at = ship.logicalPose().position()
						RigidBodyHandle.of(ship)?.teleport(Vector3d(at.x(), SurfaceCrossing.top(level) - 8.0, at.z()), Quaterniond(ship.logicalPose().orientation()))
					}
				}
				var up = false
				for (k in 0 until 60) {
					onServer { server ->
						val level = server.overworld()
						LocalFrames.ships(level).firstOrNull()?.let { RigidBodyHandle.of(it) }?.let { h ->
							h.addLinearAndAngularVelocity(Vector3d(0.0, 150.0, 0.0).sub(h.getLinearVelocity(Vector3d())), Vector3d())
						}
					}
					waitTicks(5)
					var left = false
					onServer { server -> left = LocalFrames.ships(server.overworld()).isEmpty() }
					if (left) { up = true; break }
				}
				if (!up) problems += "$name: its ship never went up"
				else {
					crosses(this, "$name, up", problems, back) { it != Level.OVERWORLD }
					if (flies && !hands(this)) problems += "$name, up: the yoke's lost"
				}
				onServer { server ->
					server.playerList.players.first().stopRiding()
					for (level in server.allLevels.toList()) for (ship in LocalFrames.ships(level))
						SubLevelContainer.getContainer(level)?.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
				}
				waitTicks(20)
			}
			command("gamemode spectator @a")
		}
		if (wrong.isNotEmpty()) problems += "the sky leaves culling or depth off in $wrong"
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** A ship with [seat] on it in a new frame 500 over Earth's shell, going in at a block a tick, the player by it. */
	private fun board(server: MinecraftServer, seat: BlockState) {
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
		val map = SphereFrames.mapKey(galaxy.home.id, earth.path)
		val grid = Grid.scale(galaxy, map)
		val shell = SphereFrames.shell(server, galaxy.home.id, earth)!!
		val (_, level) = LocalFrames.make(server, map, doubleArrayOf((shell + 500.0) / grid, 0.0, 0.0), doubleArrayOf(-20.0 / grid, 0.0, 0.0))
		for (x in -2..2) for (z in -2..2) level.setChunkForced(x, z, true)
		val player = server.playerList.players.first()
		player.teleportTo(level, 0.5, 2.0, 0.5, setOf(), 0f, 0f)
		PlayerOrientation.reset(player, level.dimension())
		val all = ArrayList<BlockPos>()
		for (dx in -2..2) for (dz in -2..2) BlockPos(dx, -1, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL); all += it }
		level.setBlock(BlockPos.ZERO, seat, Block.UPDATE_ALL)
		all += BlockPos.ZERO
		// (A helm seat has its panel ahead, and a yoke on it.)
		if (seat.block === AstronauticsBlocks.HELM_SEAT.get()) {
			val ahead = BlockPos.ZERO.north()
			level.setBlock(ahead, AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState(), Block.UPDATE_ALL)
			(level.getBlockEntity(ahead) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_LEFT, ControlModules.YOKE.get()))
			all += ahead
		}
		val min = BlockPos(all.minOf { it.x }, all.minOf { it.y }, all.minOf { it.z })
		val max = BlockPos(all.maxOf { it.x }, all.maxOf { it.y }, all.maxOf { it.z })
		SubLevelAssemblyHelper.assembleBlocks(level, BlockPos(0, -1, 0), all, BoundingBox3i(min, max))
	}

	/** Where [seat]'s block is in [ship]'s plot. */
	private fun seatIn(level: ServerLevel, ship: ServerSubLevel, seat: BlockState): BlockPos {
		val box = ship.plot.boundingBox
		return BlockPos.betweenClosed(BlockPos(box.minX(), box.minY(), box.minZ()), BlockPos(box.maxX(), box.maxY(), box.maxZ()))
			.first { level.getBlockState(it).`is`(seat.block) }.immutable()
	}

	/** From now on, each level where the sky's stage leaves GL so that blocks after it are drawn wrong (faces not culled, or no depth written) put in [wrong]. */
	private fun watchState(wrong: MutableSet<String>) {
		NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderLevelStageEvent::class.java) { event ->
			if (event.stage != RenderLevelStageEvent.Stage.AFTER_SKY) return@addListener
			if (!GL11.glIsEnabled(GL11.GL_CULL_FACE) || !GL11.glIsEnabled(GL11.GL_DEPTH_TEST) || !GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK))
				wrong += Minecraft.getInstance().level!!.dimension().location().toString()
		}
	}

	/** The ship from its seat, and from behind and before it, as [name]. */
	private fun ClientGameTestContext.pictures(name: String) {
		for (view in CameraType.entries) {
			computeOnClient { it.options.cameraType = view }
			waitTicks(3)
			takeScreenshot("seat_${name}_${view.name.lowercase()}")
		}
		computeOnClient { it.options.cameraType = CameraType.FIRST_PERSON }
	}

	private companion object {
		/** The most ticks the client may take to be told of the seat (it's told of nothing there before the ship's chunks have come). */
		const val MOST_OFF = 20

		/** How the player looks, aboard, in degrees. */
		const val YAW = 37f
		const val PITCH = -12f
	}

	/** The player's look turned aside in their seat; what it is a moment on (a pilot's is held ahead: FlightClient). */
	private fun ClientGameTestContext.lookAside(): Pair<Float, Float> {
		computeOnClient { it.player!!.yRot = YAW; it.player!!.xRot = PITCH }
		waitTicks(2)
		return computeOnClient { it.player!!.yRot to it.player!!.xRot }
	}

	/** Whether the player has a yoke, on the server and on their client, where there's one. */
	private fun ClientGameTestContext.hands(world: TestSingleplayerContext): Boolean {
		var there = false
		world.onServer { server -> there = server.playerList.players.first().let { p -> Helm.held(p)?.let { (p.level().getBlockEntity(it) as? ControlPanelBlockEntity)?.flies } == true } }
		return there && computeOnClient { mc -> FlightClient.helm?.let { mc.level!!.getBlockEntity(it) is ControlPanelBlockEntity } == true }
	}

	/** Where the player is, and what they're riding, on the server and on their client. */
	private fun ClientGameTestContext.where(world: TestSingleplayerContext): String {
		var there = ""
		world.onServer { server -> server.playerList.players.first().let { there = "${it.level().dimension().location()} on ${it.vehicle?.let { v -> "${v.type.descriptionId} in ${v.level().dimension().location()}" }}" } }
		return "server: $there; client: " + computeOnClient { mc -> "${mc.level!!.dimension().location()} on ${mc.player!!.vehicle?.type?.descriptionId}" }
	}

	private fun ClientGameTestContext.seated(world: TestSingleplayerContext): Boolean {
		var there = false
		world.onServer { server -> there = server.playerList.players.first().vehicle != null }
		return there && computeOnClient { it.player!!.vehicle != null }
	}

	/** Watched till the client's in a level [arrives] says, and five seconds on: each change logged; still seated at the end, or a problem named [what]. */
	private fun ClientGameTestContext.crosses(world: TestSingleplayerContext, what: String, problems: MutableList<String>, look: Pair<Float, Float>, arrives: (ResourceKey<Level>) -> Boolean): Boolean {
		var turned = 0f
		var last = ""
		var since = -1
		var off = 0
		var offThere = 0
		for (tick in 0 until 1200) {
			val now = where(world)
			if (now != last) CreateAstronautics.LOGGER.info("Seat crossing ({}), tick {}: {}", what, tick, now)
			last = now
			if (since < 0 && computeOnClient { arrives(it.level!!.dimension()) }) since = tick
			world.onServer { server -> if (server.playerList.players.first().vehicle == null) offThere++ }
			if (!seated(world)) off++
			else {
				val by = computeOnClient { maxOf(abs(Mth.wrapDegrees(it.player!!.yRot - look.first)), abs(it.player!!.xRot - look.second)) }
				if (by > turned + 0.5f) CreateAstronautics.LOGGER.info("Seat crossing ({}), tick {}: look {} degrees off", what, tick, by)
				turned = maxOf(turned, by)
			}
			if (since >= 0 && tick - since >= 100) break
			waitTick()
		}
		val still = seated(world)
		CreateAstronautics.LOGGER.info("Seat crossing ({}): {}, {} ticks out of it on the way", what, if (still) "still seated" else "OUT OF THE SEAT", off)
		if (since < 0) problems += "$what: never arrived ($last)" else if (!still) problems += "$what: out of the seat ($last)"
		else if (off > MOST_OFF) problems += "$what: $off ticks out of the seat on the way"
		if (offThere > 0) problems += "$what: $offThere ticks out of the seat on the server"
		if (turned > 1f) problems += "$what: their look aboard turned by $turned degrees"
		return since >= 0
	}
}
