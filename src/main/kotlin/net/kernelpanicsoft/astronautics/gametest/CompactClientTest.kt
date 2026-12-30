package net.kernelpanicsoft.astronautics.gametest

import com.mojang.blaze3d.platform.NativeImage
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.sqrt
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.look.Lens
import net.kernelpanicsoft.astronautics.client.lens.look.RiftModule
import net.kernelpanicsoft.astronautics.client.space.DebrisView
import net.kernelpanicsoft.astronautics.client.space.ShipLods
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.DebrisField
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.RiftPassage
import net.kernelpanicsoft.astronautics.space.Passage
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.ModList
import org.joml.Quaterniond
import org.joml.Vector3d

/** Dead stars' remnants from space (SkyLenses, Globes): a picture of each, far and near. */
@Suppress("unused")
class CompactClientTest {
	/** The player in orbit round [what], held where it is and looking at it. */
	private fun TestSingleplayerContext.standBy(client: ClientGameTestContext, what: String) {
		command("execute as @p at @p run astronautics space orbit $what")
		client.waitTicks(40)
		// (Held where it is: it'd be round the other side in seconds.)
		onServer { server ->
			val frame = LocalFrames.frames(server).last()
			val r = DoubleArray(3).also { frame.at(LocalFrames.now(server), it, null) }
			LocalFrames.hold(server, frame, r, DoubleArray(3))
			val star = SystemDimensions.starOf(frame.parent)!!
			CreateAstronautics.LOGGER.info("Compact: {} at {} in {} of star {}", what, r.map { it * SphereFrames.SYSTEM_GRID }, frame.parent.location(), star)
		}
		// (Back to looking at it: it's moved on.)
		onServer { server ->
			val frame = LocalFrames.frames(server).last()
			val r = DoubleArray(3).also { frame.at(LocalFrames.now(server), it, null) }
			server.playerList.players.first().lookAt(EntityAnchorArgument.Anchor.EYES,
				Vec3(-r[0], -r[1], -r[2]).normalize().scale(1000.0))
		}
	}

	/**
	 * The galaxy's core from ten and from thirty of its horizons, the nearest black hole, neutron star and white dwarf from
	 * where `space orbit` puts you and nearer: the core's shadow is black in the middle of the view, and not there with the
	 * lens left out; the black hole's and the neutron star's are drawn by the lens.
	 */
	@ClientGameTest
	fun ClientGameTestContext.compactBodies() {
		if (!ClientTestInput.selected("compactBodies")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			var last = ""
			fun shot(what: String, file: String, lensed: Boolean = true): Path {
				if (what != last) {
					standBy(this@compactBodies, what)
					waitTicks(60)
					last = what
				}
				runOnClient { Lens.bypass = !lensed }
				waitTicks(5)
				return takeScreenshot("compact_$file")
			}
			val core = shot("core", "a_core")
			check(computeOnClient { Lens.showing }) { "the core's not drawn by the lens" }
			val bare = shot("core", "b_core_bare", lensed = false)
			shot("core 15000000000", "c_core_far")
			shot("black_hole", "d_hole")
			check(computeOnClient { Lens.showing }) { "the black hole's not drawn by the lens" }
			shot("black_hole 60000", "e_hole_near")
			shot("neutron_star", "f_neutron")
			check(computeOnClient { Lens.showing }) { "the neutron star's not drawn by the lens" }
			shot("neutron_star 6000", "g_neutron_near")
			shot("white_dwarf", "h_dwarf")
			shot("white_dwarf 3000000000", "i_dwarf_far")
			shot("microquasar", "j_microquasar")
			shot("microquasar 100000", "k_microquasar_near")
			shot("pulsar", "l_pulsar")
			waitTicks(12)
			shot("pulsar", "m_pulsar_later")
			shot("millisecond_pulsar", "n_millisecond")
			shot("magnetar", "o_magnetar")
			// (Till it flares.)
			val magnetar = computeOnClient { mc ->
				val galaxy = GalaxyWorld.client!!
				CompactBody.of(galaxy, galaxy.star(SystemDimensions.starOf(LocalFrames.clientFrame(mc.level!!.dimension())!!.parent)!!)!!)
			}
			for (i in 0 until 1000) {
				if (computeOnClient { mc -> magnetar.flare(SpaceClock.seconds(mc.level!!, 0f)) } > 0.35) break
				waitTicks(1)
			}
			shot("magnetar", "p_magnetar_flare")
			CreateAstronautics.LOGGER.info("Compact: the core's middle {} lensed, {} not", middle(core), middle(bare))
			check(middle(core) < 12.0) { "no shadow at the core (${middle(core)})" }
		}
	}

	/** The nearest natural wormhole's mouth, from far off in its frame, nearer and right by it: drawn by the lens from all of them. */
	@ClientGameTest
	fun ClientGameTestContext.naturalWormhole() {
		if (!ClientTestInput.selected("naturalWormhole")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			for ((distance, name) in listOf(5000 to "a_far", 600 to "b_near", 160 to "c_by")) {
				command("execute as @p at @p run astronautics space orbit wormhole $distance")
				waitTicks(100)
				takeScreenshot("wormhole_$name")
				check(computeOnClient { mc -> Wormholes.mouths(mc.level!!).isNotEmpty() }) { "no mouth seen from $distance blocks" }
				check(computeOnClient { Lens.showing }) { "the mouth's not drawn by the lens from $distance blocks" }
			}
			// (Off into it: 160 blocks at 40 a second, then along it.)
			var from = ""
			onServer { server ->
				val player = server.playerList.players.first()
				from = LocalFrames.frame(server, player.level().dimension())!!.parent.location().toString()
				PlayerOrientation.turn(player, Quaterniond(), player.level().dimension(), player.position().normalize().scale(-2.0))
			}
			var inside = 0
			var out = ""
			for (i in 0 until 400) {
				waitTicks(1)
				val frame = computeOnClient { mc -> LocalFrames.clientFrame(mc.level!!.dimension()) }
				if (frame?.passage != null) {
					inside++
					if (inside == 1) takeScreenshot("wormhole_d_in")
					if (inside == 12) {
						takeScreenshot("wormhole_e_inside")
						check(computeOnClient { Lens.showing }) { "the throat's not drawn from in it" }
					}
				} else if (inside > 0) {
					out = frame?.parent?.location().toString()
					break
				}
			}
			takeScreenshot("wormhole_f_out")
			CreateAstronautics.LOGGER.info("Natural wormhole: {} ticks in its throat, from {} to {}", inside, from, out)
			check(inside > 0) { "never in the throat" }
			check(out != "" && out != from) { "out in $out, from $from" }
			waitTicks(60)
			takeScreenshot("wormhole_g_past")
			check(computeOnClient { mc -> Wormholes.mouths(mc.level!!).isNotEmpty() }) { "no mouth behind" }
		}
	}

	/** The tear to the End: from far off, near, aslant, from its side and below by the Sun's end, from the main island in the End, and gone through both ways, no tick of anything else between. */
	@ClientGameTest
	fun ClientGameTestContext.endRift() {
		if (!ClientTestInput.selected("endRift")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val pack = ModList.get().isLoaded("iris")
			val name = if (pack) "pack_rift" else "rift"
			if (pack) { PackSeen.reload(); waitTicks(60) }
			var rift: Rift? = null
			var c = DoubleArray(3)
			onServer { server -> GalaxyWorld.of(server).wormholes.let { rift = it.endRift; c = it.endPlace } }
			fun axis(v: DoubleArray) = Vector3d(v[0], v[1], v[2])
			val normal = axis(rift!!.normal)
			val across = axis(rift!!.across)
			/** How far out along its normal its face is, on the [way] (1 or -1) side. */
			fun face(way: Double) = rift!!.entered(doubleArrayOf(0.0, 0.0, 2.0 * way * rift!!.reach), DoubleArray(3))!![2]
			/** The player's eyes at [at] from [middle], where they are or in the End, looking at [to] from it. */
			fun look(at: Vector3d, to: Vector3d, middle: Vector3d, end: Boolean) = onServer { server ->
				val player = server.playerList.players.first()
				val level = if (end) "minecraft:the_end" else player.level().dimension().location().toString()
				val eye = Vector3d(at).add(middle).sub(0.0, player.eyeHeight.toDouble(), 0.0)
				val there = Vector3d(to).add(middle)
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
					"execute in $level run tp ${player.scoreboardName} ${eye.x} ${eye.y} ${eye.z} facing ${there.x} ${there.y} ${there.z}")
			}
			for ((distance, shot) in listOf(1500 to "a_far", 260 to "b_near")) {
				command("execute as @p at @p run astronautics space orbit end_wormhole $distance")
				// (However long the world's own making keeps it.)
				var waited = 0
				while (!computeOnClient { mc -> Lens.showing && Wormholes.mouths(mc.level!!).any { it.rift } }) {
					check(waited < 2400) { "the tear's not drawn from $distance blocks" }
					waitTicks(20)
					waited += 20
				}
				waitTicks(200)
				takeScreenshot("${name}_$shot")
			}
			val none = Vector3d()
			for ((at, shot) in listOf(Vector3d(normal).mul(120.0).fma(170.0, across) to "c_aslant", Vector3d(across).mul(230.0).add(0.0, 20.0, 0.0) to "d_side", Vector3d(0.0, -190.0, 0.0).fma(120.0, across) to "d_below", Vector3d(normal).mul(face(1.0) + 18.0) to "e_close")) {
				look(at, none, none, false)
				waitTicks(60)
				CreateAstronautics.LOGGER.info("Rift, {}: {} frames a second", shot, computeOnClient { mc -> mc.fps })
				takeScreenshot("${name}_$shot")
			}
			val middle = axis(c)
			val out = sqrt(c[0] * c[0] + c[2] * c[2])
			for ((at, shot) in listOf(Vector3d(-c[0] * (1.0 - 60.0 / out), 10.0, -c[2] * (1.0 - 60.0 / out)) to "f_island", Vector3d(normal).mul(200.0) to "g_void")) {
				look(at, none, middle, true)
				waitTicks(200)
				takeScreenshot("${name}_$shot")
				check(computeOnClient { mc -> Wormholes.mouths(mc.level!!).any { it.rift } }) { "no tear in the End, $shot" }
				check(computeOnClient { Lens.showing }) { "the End's tear's not drawn, $shot" }
			}
			// Through it, out of the End and back, straight at it where its throat leads through; shots just before, all along it, and just after. (Pushed off at three: the End's air slows it.)
			val throat = computeOnClient { GalaxyWorld.client!!.wormholes.endThroat }
			fun level(p: DoubleArray) = Vector3d().fma(p[0], across).fma(p[1], axis(rift!!.up)).fma(p[2], normal)
			fun way(atB: Boolean, through: Boolean): Pair<Vector3d, Vector3d> {
				fun out(x: Double, y: Double, side: Double): Pair<DoubleArray, Passage.Out>? {
					val hit = rift!!.entered(doubleArrayOf(x, y, side * 2.0 * rift!!.reach), doubleArrayOf(x, y, 0.0)) ?: return null
					val v = Vector3d(normal).mul(-side * 40.0)
					return RiftPassage.into(0L, throat, hit, atB, Vec3(v.x, v.y, v.z), Level.END, Level.END, 0.0).ahead(6.0)?.let { hit to it }
				}
				// (One that those beside it lead the same way as, all round: it's not gone in at to a hair.)
				for (side in listOf(1.0, -1.0)) for (y in -6..6) for (x in -3..3) {
					val beside = listOf(0.0 to 0.0, 1.0 to 0.0, -1.0 to 0.0, 0.0 to 1.0, 0.0 to -1.0).map { (dx, dy) -> out(2.0 * x + dx, 2.0 * y + dy, side) }
					if (beside.any { it == null || (it.second.atB != atB) != through }) continue
					return level(beside.first()!!.first) to Vector3d(normal).mul(-side)
				}
				error("no way ${if (through) "through" else "back"}")
			}
			fun passage() = computeOnClient { mc -> Passage.client(mc.level!!) as? RiftPassage }
			fun along(): Double = computeOnClient { mc -> (Passage.client(mc.level!!) as? RiftPassage)?.at(SpaceClock.seconds(mc.level!!, 0f))?.moved(Passage.of(mc.player!!.eyePosition))?.along ?: -1.0 }
			/** Up to its face from 13 blocks out and in, then as it goes, with shots on the way; the level it comes out in (a while later it may have fallen in at another of its cracks). */
			fun go(from: Boolean, way: Pair<Vector3d, Vector3d>, shot: String): ResourceKey<Level> {
				val middle = if (from) middle else none
				// (Upright first: turned about by the last way through, flying's own drag on up and down would bend its way in.)
				onServer { server -> server.playerList.players.first().let { PlayerOrientation.reset(it, it.level().dimension()) } }
				waitTicks(5)
				look(Vector3d(way.first).fma(-13.0, way.second), Vector3d(way.first).fma(50.0, way.second), middle, from)
				waitTicks(100)
				takeScreenshot("${name}_h_${shot}_before")
				check(passage() == null) { "taken in by being put by it, $shot" }
				onServer { server ->
					val player = server.playerList.players.first()
					PlayerOrientation.turn(player, Quaterniond(), player.level().dimension(), Vec3(way.second.x, way.second.y, way.second.z).scale(3.0))
				}
				var ticks = 0
				while (passage() == null) { check(++ticks < 100) { "never in, going $shot" }; waitTicks(1) }
				takeScreenshot("${name}_i_${shot}_in")
				check(computeOnClient { Lens.showing }) { "its throat's not drawn" }
				val places = StringBuilder()
				ticks = 0
				while (passage() != null) {
					check(++ticks < 600) { "never out, going $shot: $places" }
					if (ticks % 5 == 0) places.append(" %.2f (%d fps)".format(along(), computeOnClient { mc -> mc.fps }))
					if (ticks == 8 || ticks == 25) takeScreenshot("${name}_i_${shot}_inside_$ticks")
					waitTicks(1)
				}
				takeScreenshot("${name}_j_${shot}_out")
				val (there, at) = computeOnClient { mc -> mc.level!!.dimension() to mc.player!!.eyePosition }
				CreateAstronautics.LOGGER.info("Rift, {}: {} ticks in it, along{}, out in {} at {}", shot, ticks, places, there.location(), at)
				check(!computeOnClient { RiftModule.isThrough }) { "drawn as if just gone in, $shot" }
				waitTicks(100)
				takeScreenshot("${name}_k_${shot}_later")
				return there
			}
			val sun = go(true, way(true, true), "out")
			check(computeOnClient { LocalFrames.clientFrame(sun) }?.parent == SystemDimensions.key(StarId.HOME)) { "not out by the Sun" }
			check(go(false, way(false, true), "back") == Level.END) { "not back in the End" }
		}
	}

	/** Other worlds' tears to the End, each its own shape: from along its normal, and from its side. */
	@ClientGameTest
	fun ClientGameTestContext.riftSeeds() {
		if (!ClientTestInput.selected("riftSeeds")) return
		for (seed in 1..4) withTestWorld(seed = "$seed", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics space orbit end_wormhole 280")
			var waited = 0
			while (!computeOnClient { mc -> Lens.showing && Wormholes.mouths(mc.level!!).any { it.rift } }) {
				check(waited < 2400) { "the tear's not drawn, seed $seed" }
				waitTicks(20)
				waited += 20
			}
			waitTicks(100)
			takeScreenshot("rift_seed_${seed}_front")
			onServer { server ->
				val player = server.playerList.players.first()
				val at = Vector3d(GalaxyWorld.of(server).wormholes.endRift.across).mul(280.0).sub(0.0, player.eyeHeight.toDouble(), 0.0)
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
					"execute in ${player.level().dimension().location()} run tp ${player.scoreboardName} ${at.x} ${at.y} ${at.z} facing 0 0 0")
			}
			waitTicks(60)
			takeScreenshot("rift_seed_${seed}_side")
		}
	}

	/** The rocks round a natural wormhole's mouth: from above its ring, from in it with some of them ships, looking past them at the mouth; and round the End's. */
	@ClientGameTest
	fun ClientGameTestContext.debris() {
		if (!ClientTestInput.selected("debris")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			// (Under a pack too, with one: -PwithIris.)
			val pack = ModList.get().isLoaded("iris")
			val name = if (pack) "pack_debris" else "debris"
			if (pack) { PackSeen.reload(); waitTicks(60) }
			for (kind in listOf("wormhole", "end_wormhole")) {
				command("execute as @p at @p run astronautics space orbit $kind 600")
				waitTicks(200)
				var field: DebrisField? = null
				/** Puts the player at [at] in the ring's own axes (as it's now), looking at the ring's [to]. */
				fun look(at: Vector3d, to: Vector3d) {
					onServer { server ->
						val player = server.playerList.players.first()
						val mouth = LocalFrames.frame(server, player.level().dimension())!!.mouth!!
						field = Debris.of(GalaxyWorld.of(server), mouth)!!
						val turned = Debris.turned(field!!, player.level().gameTime.toDouble())
						val eye = turned.transform(Vector3d(at)).sub(0.0, player.eyeHeight.toDouble(), 0.0)
						val there = turned.transform(Vector3d(to))
						server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
							"execute in ${player.level().dimension().location()} run tp ${player.scoreboardName} ${eye.x} ${eye.y} ${eye.z} facing ${there.x} ${there.y} ${there.z}")
					}
				}
				onServer { server ->
					field = Debris.of(GalaxyWorld.of(server), LocalFrames.frame(server, server.playerList.players.first().level().dimension())!!.mouth!!)
				}
				val ring = field!!
				val axis = Vector3d(ring.axis)
				val side = Vector3d(axis).cross(0.0, 0.0, 1.0).normalize()
				look(Vector3d(axis).mul(0.7 * ring.outer).add(Vector3d(side).mul(0.9 * ring.outer)), Vector3d())
				waitTicks(100)
				takeScreenshot("${name}_${kind}_above")
				check(computeOnClient { mc -> DebrisView.drawn(mc.level!!) > 0 }) { "no rocks drawn" }
				// (By its biggest rock, from outside, the mouth past it.)
				val rock = ring.rocks.maxBy { it.radius }
				val at = Vector3d(rock.at)
				look(Vector3d(at).mul(1.0 + (rock.radius + 26.0) / at.length()).add(Vector3d(axis).mul(rock.radius + 6.0)), at)
				waitTicks(200)
				takeScreenshot("${name}_${kind}_by")
				// (Every frame of a while: all of them there, each as one thing or the other, and nothing made again.)
				val made = computeOnClient { ShipLods.made }
				val counts = HashSet<Int>()
				repeat(40) { waitTicks(1); counts += computeOnClient { mc -> DebrisView.drawn(mc.level!!) } }
				check(counts.size == 1 && computeOnClient { ShipLods.made } == made) { "flickering: $counts drawn, ${computeOnClient { ShipLods.made } - made} made again" }
				var live = 0
				onServer { server ->
					val mouth = LocalFrames.frame(server, server.playerList.players.first().level().dimension())!!.mouth!!
					live = Debris.kept(server, mouth)?.live?.size ?: 0
				}
				CreateAstronautics.LOGGER.info("Debris by a {}: {} rocks, {} of them ships, {} drawn", kind, ring.rocks.size, live, computeOnClient { mc -> DebrisView.drawn(mc.level!!) })
				check(live > 0) { "none of them ships from beside one" }
				check(computeOnClient { mc -> DebrisView.drawn(mc.level!!) } == ring.rocks.size - live) { "the ones that are ships still drawn" }
			}
			var c = DoubleArray(3)
			onServer { c = GalaxyWorld.of(it).wormholes.endPlace }
			val out = sqrt(c[0] * c[0] + c[2] * c[2])
			command("execute in minecraft:the_end run tp @p ${c[0] * (out - 330.0) / out} 150 ${c[2] * (out - 330.0) / out} facing ${c[0]} ${c[1]} ${c[2]}")
			waitTicks(300)
			takeScreenshot("${name}_the_end")
			check(computeOnClient { mc -> DebrisView.drawn(mc.level!!) > 0 }) { "no rocks drawn in the End" }
			// (By its biggest rock, from outside and above.)
			var live = 0
			onServer { server ->
				val field = GalaxyWorld.of(server).wormholes.toTheEnd.let { Debris.of(GalaxyWorld.of(server), LocalFrames.Mouth(it.id, StarId.END)) }!!
				val end = server.getLevel(Level.END)!!
				val rock = field.rocks.maxBy { it.radius }
				val at = Debris.turned(field, end.gameTime.toDouble()).transform(Vector3d(rock.at))
				val eye = Vector3d(at).mul(1.0 + (rock.radius + 26.0) / at.length()).add(c[0], c[1] + rock.radius + 6.0, c[2])
				at.add(c[0], c[1], c[2])
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "execute in minecraft:the_end run tp @a ${eye.x} ${eye.y} ${eye.z} facing ${at.x} ${at.y} ${at.z}")
			}
			waitTicks(300)
			takeScreenshot("${name}_the_end_by")
			onServer { server ->
				val mouth = LocalFrames.Mouth(GalaxyWorld.of(server).wormholes.toTheEnd.id, StarId.END)
				val kept = Debris.kept(server, mouth)
				live = kept?.live?.size ?: 0
				val off = kept?.live?.keys?.maxOfOrNull { Debris.strayed(server, mouth, it) ?: 0.0 }
				CreateAstronautics.LOGGER.info("Debris in the End: {} of them ships, {} off its rail by itself, at most {} blocks off", live, kept?.live?.values?.count { it.loose }, off)
				check(kept?.live?.values?.none { it.loose } == true && kept.away.isEmpty()) { "rocks off their rails in the End" }
				check(off == null || off < 0.2) { "$off off its rail in the End" }
			}
			check(live > 0) { "none of them ships in the End" }
		}
	}

	/** Under a shader pack (-PwithIris): the core, a hole, a neutron star and a pulsar drawn by the lens, and a natural wormhole's mouth. */
	@ClientGameTest
	fun ClientGameTestContext.compactPack() {
		if (!ClientTestInput.selected("compactPack") || !ModList.get().isLoaded("iris")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			PackSeen.reload()
			waitTicks(60)
			val problems = ArrayList<String>()
			for ((what, name) in listOf("core" to "a_core", "black_hole 60000" to "b_hole", "neutron_star 6000" to "c_neutron", "microquasar 100000" to "d_microquasar",
				"pulsar" to "e_pulsar", "white_dwarf" to "f_dwarf", "wormhole 300" to "g_wormhole")) {
				// (By a mouth you go with it, and look at it, as it is.)
				if (what.startsWith("wormhole")) command("execute as @p at @p run astronautics space orbit $what") else standBy(this@compactPack, what)
				// (Its star's sky made, and the other side's of a wormhole.)
				waitTicks(100)
				if (!computeOnClient { PackSeen.inUse() }) problems += "$what: no pack in use"
				if (what != "white_dwarf" && !computeOnClient { Lens.showing }) problems += "$what: not drawn by the lens"
				takeScreenshot("pack_$name")
			}
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/** The galaxy's core from the system nearest it, its own star behind you: the lens draws it, a ring round a point of light; and without the lens a point in the sky. */
	@ClientGameTest
	fun ClientGameTestContext.coreFromNearby() {
		if (!ClientTestInput.selected("coreFromNearby")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			onServer { server ->
				val galaxy = GalaxyWorld.of(server)
				fun away(star: Star) = galaxy.position(star, 0.0).let { p -> sqrt(p.sumOf { it * it }) }
				val star = generateSequence(1.0) { it * 2.0 }.take(6).map { galaxy.near(0.0, 0.0, 0.0, it, 0.0).filter { s -> s.id != StarId.CORE } }
					.first { it.isNotEmpty() }.minBy(::away)
				val distance = away(star)
				val out = galaxy.position(star, 0.0).map { it / distance }
				// (Ten times as far as the Earth from the Sun, on the core's side.)
				val r = DoubleArray(3) { -out[it] * 10.0 * Grid.AU / SphereFrames.SYSTEM_GRID }
				val (frame, level) = LocalFrames.make(server, SystemDimensions.key(star.id), r, DoubleArray(3))
				LocalFrames.hold(server, frame, r, DoubleArray(3))
				val player = server.playerList.players.first()
				player.teleportTo(level, 0.0, 0.0, 0.0, setOf(), 0f, 0f)
				PlayerOrientation.reset(player, level.dimension())
				player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3(-out[0], -out[1], -out[2]).scale(1000.0))
				CreateAstronautics.LOGGER.info("Compact: {} light years from the core, a {} of {} suns, its ring {} radians", distance,
					CompactBody.of(galaxy, galaxy.coreStar).sort, galaxy.core.mass, sqrt(2.0 * galaxy.core.schwarzschildRadius / distance))
			}
			waitTicks(100)
			check(computeOnClient { Lens.showing }) { "the core's not drawn by the lens from the nearest system" }
			takeScreenshot("core_nearby_a")
			val fov = computeOnClient { it.options.fov().get() }
			runOnClient { it.options.fov().set(30) }
			waitTicks(20)
			takeScreenshot("core_nearby_b_zoomed")
			runOnClient { Lens.bypass = true }
			waitTicks(5)
			takeScreenshot("core_nearby_c_bare")
			runOnClient {
				Lens.bypass = false
				it.options.fov().set(fov)
			}
		}
	}

	/** How bright the middle fiftieth of [image] is, 0 to 255. */
	private fun middle(file: Path): Double = Files.newInputStream(file).use { NativeImage.read(it) }.use { image ->
		var sum = 0.0
		var n = 0
		val h = image.height / 100
		for (y in image.height / 2 - h..image.height / 2 + h) for (x in image.width / 2 - h..image.width / 2 + h) {
			val c = image.getPixelRGBA(x, y)
			sum += ((c and 0xFF) + ((c shr 8) and 0xFF) + ((c shr 16) and 0xFF)) / 3.0
			n++
		}
		sum / n
	}
}
