package net.kernelpanicsoft.astronautics.gametest

import com.mojang.blaze3d.platform.NativeImage
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.look.Lens
import net.minecraft.client.Minecraft
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

/**
 * The lens (Lens) on a black hole in the daytime sky, ahead and a little below eye height (seen nearly
 * side-on, its spin axis up, from a little above its disk's plane), looked straight at: each a screenshot. Without the lens (bypassed) the screen's middle is sky; with it, the shadow there,
 * black. Fed, at night, its accretion disk shows, hot. Its shadow without spin is as wide left of the middle as right; with spin
 * 0.95 it's not (Kerr's: flattened on the side turning toward you).
 */
@Suppress("unused")
class LensClientTest {
	@ClientGameTest
	fun ClientGameTestContext.lensHoles() {
		if (!ClientTestInput.selected("lensHoles")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p")) command(setup)
			// (Ahead, north (−z), [BELOW] blocks below the eye, and looked at.)
			val hole = "0.5 ${-40.0 + 1.62 - BELOW} ${0.5 - DISTANCE}"
			command("tp @p 0.5 -40 0.5 facing $hole")
			fun create(spin: Double) {
				command("astronautics bh clear")
				command("astronautics bh create $hole $RADIUS $spin")
				waitTicks(20)
				settle()
			}
			create(0.0)
			runOnClient { Lens.bypass = true }
			waitTicks(5)
			val off = takeScreenshot("lens_off")
			runOnClient { Lens.bypass = false }
			waitTicks(5)
			val round = takeScreenshot("lens_hole")
			command("time set midnight")
			waitTicks(5)
			val unfed = takeScreenshot("lens_hole_night")
			command("astronautics bh feed ${100.0 * RADIUS}")
			waitTicks(20)
			val fed = takeScreenshot("lens_disk")
			command("time set noon")
			create(0.95)
			val kerr = takeScreenshot("lens_kerr")
			command("time set midnight")
			command("astronautics bh feed ${100.0 * RADIUS}")
			waitTicks(20)
			takeScreenshot("lens_kerr_disk")
			command("astronautics bh clear")

			val middleOff = middleBrightness(off)
			val middle = middleBrightness(round)
			val hotOff = fraction(unfed, ::hot)
			val hotFed = fraction(fed, ::hot)
			val roundSides = shadowSides(round)
			val kerrSides = shadowSides(kerr)
			CreateAstronautics.LOGGER.info("Lens: middle {} bypassed, {} lensed; hot {} unfed, {} fed; shadow left/right {} round, {} Kerr",
				middleOff, middle, hotOff, hotFed, roundSides, kerrSides)
			check(middleOff > 60.0) { "the sky behind the hole isn't there bypassed (middle $middleOff)" }
			check(middle < 12.0) { "no shadow in the middle (brightness $middle)" }
			check(hotFed > 0.002 && hotFed > 10.0 * hotOff) { "no disk fed (hot fraction $hotFed, unfed $hotOff)" }
			check(roundSides.first > 0 && abs(roundSides.first - roundSides.second) <= 0.05 * (roundSides.first + roundSides.second)) {
				"the round shadow's lopsided: $roundSides" }
			check(abs(kerrSides.first - kerrSides.second) > 0.08 * (kerrSides.first + kerrSides.second)) {
				"the spinning shadow isn't lopsided: $kerrSides" }
		}
	}

	/**
	 * The lens on the other kinds, each alone ahead in the daytime sky, a screenshot bypassed and one lensed: a
	 * wormhole mouth (into the Nether: seen through, its middle shows what's round the twin, red), a warp bubble (its wall
	 * glowing, what's through it bent), a Krasnikov tube (its walls glowing): each changes the frame round it.
	 */
	/**
	 * The lens stays put in the world while the player moves (not only once they stop): flying right past a wormhole
	 * mouth ahead (from left of it to well right), mid-flight it's drawn left of the middle, where it is. (Veil's vec4
	 * array uniforms went unsent while every value changed: Lens.setVec4s.) Where the mouth is: the sky it
	 * shows where the floor would be, along a row through its lower half.
	 */
	@ClientGameTest
	fun ClientGameTestContext.lensFollowsMovement() {
		if (!ClientTestInput.selected("lensFollowsMovement")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p -6 -40 0.5 180 0", "astronautics wormhole add 0.5 -38.4 -16 0.5 -38.4 -60 2")) command(setup)
			waitTicks(40)
			settle()
			var moving: Path? = null
			for (i in 0 until 24) {
				runOnClient { Minecraft.getInstance().player!!.setDeltaMovement(0.5, 0.0, 0.0) }
				waitTicks(1)
				if (i == 20) moving = takeScreenshot("motion_moving")
			}
			runOnClient { Minecraft.getInstance().player!!.setDeltaMovement(0.0, 0.0, 0.0) }
			command("astronautics wormhole clear")
			val at = image(moving!!).use { image ->
				val y = (image.height * 0.66).toInt()
				val sky = (0 until image.width).filter { x -> rgb(image, x, y).let { it[2] - it[0] > 40 && it[0] > 120 } }
				check(sky.isNotEmpty()) { "no mouth seen mid-flight" }
				sky.average() / image.width
			}
			CreateAstronautics.LOGGER.info("Lens in motion: the mouth mid-flight at {} across", at)
			check(at < 0.45) { "mid-flight, the mouth's drawn at ${"%.2f".format(at)} across, not left of the middle where it is" }
		}
	}

	@ClientGameTest
	fun ClientGameTestContext.lensSources() {
		if (!ClientTestInput.selected("lensSources")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p 0.5 -40 0.5 180 0")) command(setup)
			val changed = LinkedHashMap<String, Double>()
			val shots = HashMap<String, Path>()
			fun shoot(name: String, place: String, clear: String) {
				command(place)
				waitTicks(20)
				settle()
				runOnClient { Lens.bypass = true }
				waitTicks(5)
				val off = takeScreenshot("lens_${name}_off")
				runOnClient { Lens.bypass = false }
				waitTicks(5)
				val on = takeScreenshot("lens_$name")
				shots[name] = on
				if (name == "wormhole") {
					// (From aside, what's near through and round the mouth has shifted: seen from where it leaves the mouth.)
					command("tp @p 2 -40 0.5 180 0")
					waitTicks(10)
					takeScreenshot("stylized_wormhole_aside")
					command("tp @p 0.5 -40 0.5 180 0")
					waitTicks(5)
				}
				command(clear)
				waitTicks(5)
				changed[name] = changedFraction(off, on)
			}
			// (Room round the Nether mouth: at y 64 it's in netherrack, where a capture's camera, in a block, sees nothing.)
			for (setup in listOf("execute in minecraft:the_nether run forceload add -16 -16 16 16",
				"execute in minecraft:the_nether run fill -7 57 -7 8 72 8 minecraft:air")) command(setup)
			waitTicks(20)
			shoot("wormhole", "astronautics wormhole connect minecraft:overworld 0.5 -38.4 -16 minecraft:the_nether 0.5 64 0.5 2 0 16", "astronautics wormhole clear")
			// (Both mouths ahead, close: each seen through, no seam between them.)
			shoot("wormholes_close", "astronautics wormhole add -6 -38.4 -16 6 -38.4 -16 2", "astronautics wormhole clear")
			// (One behind the other, on the line of sight: the far one seen round the near one, lensed by it, not hidden.)
			shoot("wormholes_inline", "astronautics wormhole add 0.5 -38.4 -12 0.5 -38.4 -28 2", "astronautics wormhole clear")
			shoot("bubble", "astronautics bubble add -4 -41 -20 4 -35 -14 2", "astronautics bubble clear")
			shoot("tube", "astronautics tube add -20 -38.4 -12 20 -38.4 -12 2 3", "astronautics tube clear")
			// (From inside one, looking along it: light from round it bent in through its wall, not flat space.)
			shoot("tube_inside", "astronautics tube add 0.5 -38.4 12 0.5 -38.4 -40 2 4", "astronautics tube clear")
			val through = middleColour(shots.getValue("wormhole"))
			CreateAstronautics.LOGGER.info("Lens sources: changed fractions {}; through the wormhole's middle {}", changed, through.toList())
			for ((name, fraction) in changed) check(fraction > 0.003) { "$name changes nothing (${"%.4f".format(fraction)} of the frame)" }
			check(through[0] > 15.0 && through[0] > through[2] + 10.0) { "the wormhole's middle doesn't show the Nether: ${through.toList()}" }
		}
	}

	/** The fraction of pixels that differ between [a] and [b] by more than 24 in some channel. */
	private fun changedFraction(a: Path, b: Path): Double = image(a).use { x -> image(b).use { y ->
		var n = 0L
		for (j in 0 until minOf(x.height, y.height)) for (i in 0 until minOf(x.width, y.width)) {
			val p = rgb(x, i, j)
			val q = rgb(y, i, j)
			if ((0..2).any { abs(p[it] - q[it]) > 24 }) n++
		}
		n.toDouble() / (x.width.toLong() * x.height)
	} }

	private fun image(shot: Path): NativeImage = Files.newInputStream(shot).use { NativeImage.read(it) }

	private fun rgb(image: NativeImage, x: Int, y: Int): IntArray = image.getPixelRGBA(x, y).let { intArrayOf(it and 0xFF, it shr 8 and 0xFF, it shr 16 and 0xFF) }

	/** The mean colour (0-255 each) of the middle 2% of [shot] across. */
	private fun middleColour(shot: Path): DoubleArray = image(shot).use { image ->
		val half = maxOf(1, image.width / 100)
		val sum = DoubleArray(3)
		var n = 0
		for (y in image.height / 2 - half..image.height / 2 + half) for (x in image.width / 2 - half..image.width / 2 + half) {
			val p = rgb(image, x, y)
			for (c in 0..2) sum[c] += p[c].toDouble()
			n++
		}
		DoubleArray(3) { sum[it] / n }
	}

	/** The mean brightness (0-255) of the middle 2% of [shot] across. */
	private fun middleBrightness(shot: Path): Double = image(shot).use { image ->
		val half = maxOf(1, image.width / 100)
		var sum = 0.0
		var n = 0
		for (y in image.height / 2 - half..image.height / 2 + half) for (x in image.width / 2 - half..image.width / 2 + half) {
			sum += rgb(image, x, y).average()
			n++
		}
		sum / n
	}

	/** How many dark pixels run left and right from the middle of [shot] along its middle row. */
	private fun shadowSides(shot: Path): Pair<Int, Int> = image(shot).use { image ->
		val y = image.height / 2
		fun run(step: Int): Int {
			var x = image.width / 2
			var n = 0
			while (x in 0 until image.width && rgb(image, x, y).max() < 25) { x += step; n++ }
			return n
		}
		run(-1) to run(1)
	}

	/** A hot disk's colours: bright and warm (red over blue; the night's lensed floor is bluish). */
	private fun hot(r: Int, g: Int, b: Int): Boolean = r > 140 && r > b + 10

	private companion object {
		/** The hole's Schwarzschild radius and distance ahead (blocks). */
		const val RADIUS = 2.0
		const val DISTANCE = 24.0

		/** How far below the eye the hole is (blocks): its disk seen a little from above. */
		const val BELOW = 2.5
	}
}
