package net.kernelpanicsoft.astronautics.client.ponder

import net.createmod.ponder.api.PonderPalette
import net.createmod.ponder.api.element.ElementLink
import net.createmod.ponder.api.element.EntityElement
import net.createmod.ponder.api.scene.SceneBuilder
import net.createmod.ponder.api.scene.SceneBuildingUtil
import net.createmod.ponder.foundation.PonderScene
import net.createmod.ponder.foundation.instruction.PonderInstruction
import net.createmod.ponder.foundation.instruction.TickingInstruction
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/**
 * The black hole's Ponder scenes (AstronauticsPonderPlugin): gravity and the horizon, feeding and growth, spin and frame
 * dragging, time and tides. Things move as the game's physics moves them (PonderOrbits); the hole is a BlackHoleElement.
 * The text here is the English the datagen writes into the language file (AstronauticsDatagen).
 */
object BlackHoleScenes {
	/** The hole's centre in every scene: over the middle of the 9 x 9 plate. */
	private val CENTRE = Vec3(4.5, 3.5, 4.5)

	/** Shows the plate and adds a hole of [rs] and [spin] at [CENTRE]; returns it. */
	private fun SceneBuilder.begin(id: String, title: String, rs: Double, spin: Double = 0.0): BlackHoleElement {
		title(id, title)
		configureBasePlate(0, 0, 9)
		showBasePlate()
		idle(10)
		val hole = BlackHoleElement(CENTRE, rs, spin)
		addInstruction(PonderInstruction.simple { scene ->
			// (As it starts, each replay: a scene may change it as it runs.)
			hole.rs = rs
			hole.spin = spin
			scene.addElement(hole)
			hole.isVisible = true
			hole.forceApplyFade(1f)
		})
		idle(10)
		return hole
	}

	/**
	 * An item [stack] let go at [start] (from the hole) with [velocity] (units of c), moved along its free fall each tick
	 * for up to [ticks] (removed where it crosses the horizon); the scene waits for it unless not [wait].
	 */
	private fun SceneBuilder.fall(hole: BlackHoleElement, stack: ItemStack, start: Vec3, velocity: Vec3, ticks: Int, wait: Boolean = true) {
		val path = PonderOrbits.path(hole.rs, hole.spin, start, velocity, ticks)
		val link: ElementLink<EntityElement> = world().createItemEntity(CENTRE.add(path.first()), Vec3.ZERO, stack)
		world().modifyEntity(link) { it.isNoGravity = true; it.noPhysics = true }
		addInstruction(Follow(link, path.map { CENTRE.add(it) }))
		if (wait) idle(path.size + 2)
	}

	/** Moves an entity along [points], one a tick, and removes it after the last (it crossed the horizon or stopped). */
	private class Follow(val link: ElementLink<EntityElement>, val points: List<Vec3>) : TickingInstruction(false, points.size + 1) {
		override fun tick(scene: PonderScene) {
			super.tick(scene)
			val step = points.size - remainingTicks
			val element = scene.resolve(link) ?: return
			element.ifPresent { entity: Entity ->
				if (step < points.size) {
					val p = points[step]
					// (From the last point, so it moves smoothly between ticks.)
					val q = points[maxOf(step - 1, 0)]
					entity.setPos(p.x, p.y, p.z)
					entity.xo = q.x
					entity.yo = q.y
					entity.zo = q.z
					entity.deltaMovement = Vec3.ZERO
				} else {
					entity.discard()
				}
			}
		}
	}

	private fun SceneBuilder.say(at: Vec3?, ticks: Int, text: String, colour: PonderPalette? = null) {
		val builder = overlay().showText(ticks).text(text).placeNearTarget().attachKeyFrame()
		if (at != null) builder.pointAt(at)
		if (colour != null) builder.colored(colour)
		idle(ticks + 10)
	}

	fun gravity(scene: SceneBuilder, util: SceneBuildingUtil) {
		val hole = scene.begin("black_hole_gravity", "Gravity and the Event Horizon", rs = 1.0)
		scene.say(CENTRE, 70, "A black hole is a place where spacetime curves so far that nothing which falls inside its event horizon ever comes back out")
		scene.fall(hole, ItemStack(Items.COBBLESTONE), Vec3(3.5, 0.0, 0.0), Vec3.ZERO, 200)
		scene.say(CENTRE, 60, "Let go anywhere near it, things fall in. Past the horizon they are gone")
		val r = 3.0 * hole.rs
		scene.fall(hole, ItemStack(Items.IRON_INGOT), Vec3(r, 0.0, 0.0), Vec3(0.0, 0.0, PonderOrbits.circularSpeed(hole.rs, r)), 160, wait = false)
		scene.say(CENTRE.add(r, 0.0, 0.0), 80, "Moving sideways fast enough, they orbit instead. The blue ring is the innermost stable orbit (3 r_s): closer in, no orbit lasts", PonderPalette.BLUE)
		scene.say(CENTRE.add(1.5 * hole.rs, 0.0, 0.0), 80, "The yellow ring is the photon sphere (1.5 r_s), where even light can orbit. The dark disk you see round a hole is its shadow: light from behind that came too close", PonderPalette.OUTPUT)
	}

	fun feeding(scene: SceneBuilder, util: SceneBuildingUtil) {
		val hole = scene.begin("black_hole_feeding", "Feeding and Growth", rs = 0.6)
		scene.say(CENTRE, 60, "Everything a black hole swallows adds to its mass, and its horizon grows with it")
		for (k in 0 until 3) {
			scene.fall(hole, ItemStack(Items.IRON_BLOCK), Vec3(3.0, 0.5 * (k - 1), 0.8), Vec3(0.0, 0.0, -0.05), 120)
			scene.addInstruction(PonderInstruction.simple { hole.rs += 0.25 })
			scene.idle(10)
		}
		scene.say(CENTRE, 80, "Matter falling in fast heats up in a glowing accretion disk; the light it gives off pushes back on what's still falling (radiation pressure)")
		scene.say(CENTRE, 70, "Left alone, a small hole slowly evaporates instead, losing mass to Hawking radiation")
	}

	fun spin(scene: SceneBuilder, util: SceneBuildingUtil) {
		val hole = scene.begin("black_hole_spin", "Spin and Frame Dragging", rs = 1.4, spin = 0.9)
		scene.say(CENTRE, 70, "A spinning black hole drags spacetime round with it: frame dragging")
		scene.fall(hole, ItemStack(Items.COBBLESTONE), Vec3(3.5, 0.0, 0.0), Vec3.ZERO, 220)
		scene.say(CENTRE, 70, "Something dropped straight in is swept round as it falls")
		scene.say(CENTRE.add(1.4, 0.0, 0.0), 80, "Inside the ergosphere (red) space itself moves faster than light: nothing can stay still there, though it can still escape", PonderPalette.RED)
		scene.say(CENTRE, 80, "Deep inside, a spinning hole has a second, inner horizon. Whatever reaches it meets everything that fell in after it, piled up, and is destroyed", PonderPalette.RED)
	}

	fun timeAndTides(scene: SceneBuilder, util: SceneBuildingUtil) {
		val hole = scene.begin("black_hole_time_tides", "Time and Tides", rs = 1.0)
		for ((r, colour) in listOf(4.0 to PonderPalette.GREEN, 1.5 to PonderPalette.RED)) {
			val rate = sqrt(1.0 - hole.rs / r)
			scene.say(CENTRE.add(r, 0.0, 0.0), 60, "%.1f r_s from the centre, a clock at rest ticks %.2f times as fast as one far away".format(r / hole.rs, rate), colour)
		}
		scene.say(CENTRE, 70, "At the horizon, seen from far off, time stops: what falls in seems to freeze and fade there")
		scene.fall(hole, ItemStack(Items.CHAIN), Vec3(3.5, 0.0, 0.0), Vec3.ZERO, 200)
		scene.say(CENTRE, 80, "Gravity pulls harder on the near end of something falling than on its far end. Close to a small hole that difference stretches it apart: spaghettification")
	}
}
