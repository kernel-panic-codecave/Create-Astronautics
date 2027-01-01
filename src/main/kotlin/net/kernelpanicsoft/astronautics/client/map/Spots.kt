package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import kotlin.math.hypot

/**
 * The places known on the ground of the world a system's [view] looks at: the player's waypoints there, and the people and ships GPS tells of, marked on its
 * globe; one clicked is where a ship's to be landed ([PlanView]).
 */
class Spots(private val view: SystemView) {
	/** One: its name, the [way] to it out of its world's middle, turning with that; whose place it is, if it's somebody's ([who]). */
	class Spot(val key: Any, val name: Component, val colour: Int, val way: DoubleArray, val who: Guide.Shown?)

	private var body: PlayBody? = null
	private var all: List<Spot> = emptyList()
	private var looked = 0L
	private var chosen: Any? = null

	/** Waypoints of a level the player's not in, as they're kept. */
	private var kept: Pair<ResourceKey<Level>, Waypoints>? = null

	/** The one that's picked, on what's looked at. */
	val picked: Spot? get() = if (view.focus === body) all.firstOrNull { it.key == chosen } else null

	private fun find() {
		if (view.focus === body && Util.getMillis() - looked < LOOKS) return
		looked = Util.getMillis()
		if (view.focus !== body) chosen = null
		body = view.focus
		all = emptyList()
		val level = Minecraft.getInstance().level ?: return
		val galaxy = GalaxyWorld.client ?: return
		val star = view.play.system.star.id
		val path = view.focus.body?.path ?: return
		fun on(key: ResourceKey<Level>) = PlanetSurfaces.bodyOf(galaxy, key)?.let { (s, b) -> s == star && b.path == path } == true
		val key = MapClient.here?.dimension?.takeIf(::on) ?: LodTiles.clientSurface(star, path)?.let { ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(it.dimension)) } ?: return
		val waypoints = MapClient.here?.takeIf { it.dimension == key }?.waypoints ?: (kept?.takeIf { it.first == key } ?: (key to Waypoints(GroundMap.folder(level, key))).also { kept = it }).second
		all = waypoints.all.filter { it.shown }.mapNotNull { w -> Sending.way(key, w.x + 0.5, w.z + 0.5)?.let { Spot(w, Component.literal(w.name), w.colour, it.third, null) } } +
			Guide.on(key.location().toString()).mapNotNull { s -> Sending.way(key, s.at.x, s.at.z)?.let { Spot(s.id, s.name, s.colour, it.third, s) } }
	}

	private fun place(spot: Spot, at: DoubleArray): Boolean {
		val body = view.focus
		GlobeChart.toLevel(spot.way, SphereFrames.spin(view.play, body, view.now), at)
		val p = DoubleArray(3) { view.place(body)[it] + at[it] * body.radius * 1.001 }
		return view.screen(p, at) && !view.hidden(p)
	}

	private fun shows() = view.focus.star < 0 && view.distance < NEAR * view.focus.radius

	/** Marked, each named where there's room ([claim]). */
	fun draw(graphics: GuiGraphics, claim: (String, Double, Double) -> Boolean) {
		if (!shows()) return
		find()
		val scale = MapLook.scale()
		val at = DoubleArray(3)
		for (spot in all.sortedBy { it.key != chosen }) {
			if (!place(spot, at)) continue
			val picked = spot.key == chosen
			val named = claim(spot.name.string, at[0], at[1] + 8 * scale) || picked
			MapLook.scaled(graphics, at[0], at[1], scale) {
				if (spot.who != null) Guide.mark(graphics, spot.who) else MapLook.diamond(graphics, 0, 0, spot.colour, 3)
				if (named) MapLook.strip(graphics, 0, 8, spot.name, if (picked) 0xFFB84D else 0xFFFFFF)
			}
		}
	}

	/** The one at ([px], [py]) picked, or let go of; whether there's any. */
	fun pick(px: Double, py: Double): Boolean {
		if (!shows()) return false
		val at = DoubleArray(3)
		val it = all.filter { spot -> place(spot, at) && hypot(at[0] - px, at[1] - py) <= 7 * MapLook.scale() }.minByOrNull { spot -> place(spot, at); hypot(at[0] - px, at[1] - py) }
		chosen = it?.key?.takeIf { key -> key != chosen }
		return it != null
	}

	/** Where the one named [name] is on the screen (tests). */
	fun shown(name: String): Pair<Double, Double>? = all.firstOrNull { it.name.string == name }?.let { spot -> DoubleArray(3).let { at -> if (place(spot, at)) at[0] to at[1] else null } }

	private companion object {
		const val LOOKS = 500L
		/** From no farther off than this (radii) are they marked. */
		const val NEAR = 14.0
	}
}
