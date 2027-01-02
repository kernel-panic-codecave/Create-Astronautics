package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.flight.FlightMeshes
import net.kernelpanicsoft.astronautics.client.flight.GravityLook
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.gravity.GravityGeneratorBlockEntity
import net.kernelpanicsoft.astronautics.content.gravity.GravitySetting
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.minecraft.client.CameraType
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.ModList
import org.joml.Quaterniond
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Gravity generators' look (GravityLook), and a player aboard a ship with its own gravity (ShipGravity), whichever way up that is. */
@Suppress("unused")
class GravityClientTest {
	private val under get() = if (ModList.get().isLoaded("iris")) "pack_" else ""

	@ClientGameTest
	fun ClientGameTestContext.gravityLook() {
		if (!ClientTestInput.selected("gravityLook")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode spectator @p")) command(setup)
			val standing = BlockPos(0, -58, 0)
			val hung = BlockPos(5, -57, 0)
			val aside = BlockPos(10, -58, 0)
			val weak = BlockPos(-5, -58, 0)
			val still = BlockPos(-10, -59, 0)
			val ups = mapOf(standing to Direction.UP, hung to Direction.DOWN, aside to Direction.EAST, weak to Direction.UP)
			onServer { server ->
				val level = server.overworld()
				fun put(at: BlockPos, up: Direction) = level.setBlock(at, AstronauticsBlocks.GRAVITY_GENERATOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, up), Block.UPDATE_ALL)
				for ((at, up) in ups) {
					level.setBlock(at.relative(up.opposite), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, up), Block.UPDATE_ALL)
					(level.getBlockEntity(at.relative(up.opposite)) as SmartBlockEntity).getBehaviour(ScrollValueBehaviour.TYPE)!!.setValue(32)
					put(at, up)
				}
				put(still, Direction.UP)
				(level.getBlockEntity(weak) as GravityGeneratorBlockEntity).setting[GravitySetting.STRENGTH] = 6
			}
			command("summon item_display 10 -58.5 40.5 {item:{id:\"astronautics:gravity_generator\",count:1},item_display:\"gui\",billboard:\"center\"}")
			if (under.isNotEmpty()) { PackSeen.reload(); waitTicks(60) }
			fun degrees(radians: Double) = radians * 180.0 / PI
			fun look(name: String, at: Vec3, x: Double, y: Double, z: Double) {
				command("tp @p ${at.x + x} ${at.y + y - 1.62} ${at.z + z} ${degrees(atan2(x, -z))} ${degrees(atan2(y, hypot(x, z)))}")
				waitTicks(15)
				takeScreenshot("gravity_$under$name")
			}
			waitTicks(40)
			settle()
			computeOnClient { minecraft ->
				val parts = GravityLook.parts(minecraft.level!!.getBlockEntity(standing) as GravityGeneratorBlockEntity)
				check(parts.size == 9 && parts.count { it.lit != null } == 2 && parts.all { it.mesh in FlightMeshes.meshes }) { "a generator's drawn of ${parts.map { it.mesh.path }}" }
			}
			look("still", Vec3.atCenterOf(still), 0.9, 0.7, 1.5)
			look("standing", Vec3.atCenterOf(standing), 0.9, 0.7, 1.5)
			look("standing_low", Vec3.atCenterOf(standing), -0.5, 0.1, 1.6)
			look("weak", Vec3.atCenterOf(weak), 0.9, 0.7, 1.5)
			look("hung", Vec3.atCenterOf(hung), 0.9, -0.4, 1.5)
			look("aside", Vec3.atCenterOf(aside), 0.9, 0.7, 1.5)
			look("item", Vec3(10.0, -58.5, 40.5), 0.0, 0.2, 1.4)
			command("time set midnight")
			waitTicks(30)
			look("night", Vec3.atCenterOf(standing), 0.9, 0.7, 1.5)
		}
	}

	@ClientGameTest
	fun ClientGameTestContext.gravityAboard() {
		if (!ClientTestInput.selected("gravityAboard")) return
		withTestWorld(sceneView = true) {
			val problems = ArrayList<String>()
			lateinit var ship: GravityShip
			val turn = Quaterniond().rotateYXZ(0.6, 0.4, 2.5)
			command("gamemode survival @p")
			command("effect give @p minecraft:resistance infinite 4 true")
			onServer { server ->
				val (_, level) = GravityShip.nowhere(server)
				val player = server.playerList.players.first()
				player.teleportTo(level, 2.5, 62.0, 2.5, setOf(), 0f, 0f)
				PlayerOrientation.reset(player, level.dimension())
				ship = GravityShip(level, BlockPos(0, 60, 0))
			}
			waitTicks(40)
			onServer { ship.aside.setting[GravitySetting.STRENGTH] = 0; ship.turn(turn) }
			waitTicks(5)
			// (Floating, upright by its level's axes, over the deck that's nearly upside down.)
			onServer { server ->
				val player = server.playerList.players.first()
				val at = ship.out(2.5, 3.5, 2.5)
				player.teleportTo(at.x, at.y - player.eyeHeight, at.z)
				val level = player.serverLevel()
				EntityType.PIG.create(level)!!.let { p -> val to = ship.out(6.0, 2.5, 6.5); p.moveTo(to.x, to.y - p.eyeHeight, to.z); level.addFreshEntity(p) }
			}
			for (i in 0 until 12) {
				onServer { server -> for (p in server.playerList.players.first().serverLevel().getEntities(EntityType.PIG) { true }) CreateAstronautics.LOGGER.info("Gravity aboard: pig at {} ({}) going {}, on ground {}", ship.aboard(p.eyePosition), p.position(), p.deltaMovement, p.onGround()) }
				waitTick()
			}
			if (under.isNotEmpty()) { PackSeen.reload(); waitTicks(60) }
			waitTicks(60)
			/** The player's feet, from the deck's corner as the server has it; how it's stood, and whether on ground. */
			data class Stood(val feet: Vec3, val up: Double, val ground: Boolean)
			fun stood(): Stood = computeOnClient { mc ->
				val player = mc.player!!
				val body = PlayerOrientation.toLevel(player, Vec3(0.0, 1.0, 0.0))
				val field = ShipGravity.at(player)
				Stood(ship.aboard(player.eyePosition.subtract(body.scale(player.eyeHeight.toDouble()))), field?.up?.let { body.x * it.x + body.y * it.y + body.z * it.z } ?: -2.0, player.onGround())
			}
			fun told(what: String): Stood = stood().also { CreateAstronautics.LOGGER.info("Gravity aboard: {}: {}", what, it) }
			/** Looks toward ([x], [y], [z]) aboard. */
			fun face(x: Double, y: Double, z: Double) = runOnClient { mc ->
				val player = mc.player!!
				val way = PlayerOrientation.toOwn(player, ship.out(x, y, z).subtract(player.eyePosition))
				player.yRot = (atan2(-way.x, way.z) * 180.0 / PI).toFloat(); player.yRotO = player.yRot
				player.xRot = (-atan2(way.y, hypot(way.x, way.z)) * 180.0 / PI).toFloat(); player.xRotO = player.xRot
			}
			fun hold(key: (Minecraft) -> KeyMapping, ticks: Int) {
				runOnClient { key(it).isDown = true }
				waitTicks(ticks)
				runOnClient { key(it).isDown = false }
			}
			fun fine(what: String, at: Stood, wanted: (Stood) -> Boolean = { true }) {
				if (abs(at.feet.y - 1.0) > 0.05 || at.up < 0.9999 || !at.ground || !wanted(at)) problems += "$what: $at"
			}
			fun pigs(what: String, pigs: List<Entity>) = CreateAstronautics.LOGGER.info("Gravity aboard: {} has pigs at {}", what, pigs.map { ship.aboard(it.eyePosition) })
			onServer { server -> pigs("the server", server.playerList.players.first().serverLevel().getEntities(EntityType.PIG) { true }) }
			runOnClient { mc -> pigs("the client", mc.level!!.entitiesForRendering().filter { it.type == EntityType.PIG }) }
			val landed = told("landed")
			fine("landed", landed)
			onServer { server ->
				val pig = server.playerList.players.first().serverLevel().getEntities(EntityType.PIG) { true }.single()
				val at = ship.aboard(pig.eyePosition)
				if (abs(at.y - 1.0 - pig.eyeHeight) > 0.05 || at.distanceTo(Vec3(6.0, 1.0 + pig.eyeHeight, 6.5)) > 0.5) problems += "the pig's at $at"
			}
			face(6.5, 1.5, 6.0)
			waitTicks(5)
			takeScreenshot("gravity_${under}first")
			face(landed.feet.x, 2.6, 7.0)
			hold({ it.options.keyUp }, 10)
			waitTicks(10)
			val walked = told("walked")
			fine("walked", walked) { it.feet.z - landed.feet.z in 1.2..4.0 && abs(it.feet.x - landed.feet.x) < 0.3 }
			hold({ it.options.keyUp }, 30)
			fine("walked into the wall", told("at the wall")) { it.feet.z in 7.5..7.75 }
			// (Jumped: as high as on Earth.)
			runOnClient { it.options.keyJump.isDown = true }
			waitTicks(2)
			runOnClient { it.options.keyJump.isDown = false }
			var high = 0.0
			for (i in 0 until 12) { high = maxOf(high, stood().feet.y - 1.0); waitTick() }
			waitTicks(10)
			CreateAstronautics.LOGGER.info("Gravity aboard: jumped {}", high)
			if (high !in 1.1..1.35) problems += "jumped $high"
			fine("jumped", told("jumped"))
			// (Crouched, to the north edge and no farther.)
			face(2.5, 2.3, -6.0)
			runOnClient { it.options.keyShift.isDown = true }
			waitTicks(10)
			fine("crouched", told("crouched"))
			takeScreenshot("gravity_${under}crouched")
			runOnClient { mc ->
				val player = mc.player!!
				fun north(by: Double) = ship.out(0.0, 0.0, -by).subtract(ship.out(0.0, 0.0, 0.0))
				CreateAstronautics.LOGGER.info("Gravity aboard: crouched, 2 north is {}, 12 north {} of it; fallen {}", ShipGravity.backOff(player, north(2.0))?.length(), ShipGravity.backOff(player, north(12.0))?.length(), player.fallDistance)
			}
			hold({ it.options.keyUp }, 160)
			waitTicks(5)
			fine("crouched at the edge", told("at the edge")) { it.feet.z in -0.4..0.1 }
			runOnClient { it.options.keyShift.isDown = false }
			waitTicks(10)
			fine("stood up", told("stood up"))
			runOnClient { it.options.setCameraType(CameraType.THIRD_PERSON_FRONT) }
			waitTicks(10)
			takeScreenshot("gravity_${under}third")
			runOnClient { it.options.setCameraType(CameraType.FIRST_PERSON) }
			// (The ship turned on, slowly: it's carried round with its deck.)
			face(4.5, 1.5, 4.5)
			hold({ it.options.keyUp }, 8)
			waitTicks(10)
			val before = told("before the ship's turned")
			for (i in 1..20) { onServer { ship.turn(Quaterniond(turn).rotateX(0.03 * i)) }; waitTick() }
			waitTicks(20)
			fine("turned with the ship", told("turned with it")) { it.feet.distanceTo(before.feet) < 0.1 }
			onServer { server -> server.playerList.players.first().let { it.setItemSlot(EquipmentSlot.HEAD, AllItems.GOGGLES.asStack()) } }
			face(4.5, 1.5, 4.5)
			waitTicks(15)
			takeScreenshot("gravity_${under}goggles")
			// (Off the edge, with a run: out of the field under its deck, and on as it was going.)
			face(4.5, 2.6, -20.0)
			hold({ it.options.keyUp }, 40)
			val up = computeOnClient { mc -> PlayerOrientation.toLevel(mc.player!!, Vec3(0.0, 1.0, 0.0)) }
			waitTicks(10)
			val (one, v) = computeOnClient { mc -> mc.player!!.position() to PlayerOrientation.velocity(mc.player!!) }
			waitTicks(20)
			val (two, kept) = computeOnClient { mc -> mc.player!!.position() to PlayerOrientation.toLevel(mc.player!!, Vec3(0.0, 1.0, 0.0)) }
			CreateAstronautics.LOGGER.info("Gravity aboard: stepped off, at {} going {}, then {}; its up {}, then {}", one, v, two, up, kept)
			if (computeOnClient { ShipGravity.holds(it.player!!) } || v.length() < 0.1 || two.subtract(one).let { it.normalize().distanceTo(v.normalize()) > 0.01 || it.length() / (20.0 * v.length()) !in 0.9..1.2 }) problems += "stepped off, going $v, it went ${two.subtract(one)} in 20 ticks"
			if (kept.distanceTo(up) > 1e-3) problems += "stepped off, its up went from $up to $kept"
			face(4.5, 1.0, 4.5)
			waitTicks(5)
			takeScreenshot("gravity_${under}adrift")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
