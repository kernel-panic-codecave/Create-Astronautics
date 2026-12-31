package net.kernelpanicsoft.astronautics.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.ThrusterKind
import net.minecraft.data.CachedOutput
import net.minecraft.data.DataProvider
import net.minecraft.data.PackOutput
import org.joml.Vector3f
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Flight parts' Veil Flare effects (their solid parts are FlightLooks', drawn as blocks: Flywheel or their renderers),
 * sized from their low-poly OBJ shells (assets/astronautics/flare/obj/<model>/<part>, made by
 * the generators in src/main/models/flare; ThrusterShells loads them at run time as the templates' shells):
 * - a template per kind of thruster, `flare/templates/thruster/<kind>`: a hydrogen
 *   bell's heat glow, an ion engine's emitter, its flame (outer, core, shock diamonds, at the nozzle's exit, as long and
 *   bright as its throttle), coloured by its propulsion's look;
 * - a cockpit's, `flare/templates/cockpit/<model>`: its holograms (CockpitEffect's values), a canopy's glass and lights;
 * - the render types and shader programs they draw with (the GLSL is by hand: pinwheel/shaders/program/flare).
 *
 * The effects' controllers come from their hosts (ThrusterEffect, CockpitEffect): throttle, heat, light, flame
 * (length), gimbal pitch and yaw (degrees), flame_x/y/z (where the gimbal moves the flame's base, for each block it's out from the pivot); the holograms'.
 */
internal class FlareThrusterAssets(private val output: PackOutput) : DataProvider {
	/**
	 * A model's part: its pivot (its `# pivot` line: blocks, from the main block's corner), its top over that, height, and radius about
	 * the nozzle axis at its bottom and top (blocks).
	 */
	private class Part(val pivot: Vector3f, val top: Float, val height: Float, val bottomRadius: Float, val topRadius: Float)

	private val sources: Path = output.outputFolder.resolveSibling("resources").resolve("assets").resolve(CreateAstronautics.MOD_ID).resolve("flare").resolve("obj")
	private val assets: Path = output.outputFolder.resolve("assets").resolve(CreateAstronautics.MOD_ID)

	override fun run(cache: CachedOutput): CompletableFuture<*> {
		val writes = ArrayList<CompletableFuture<*>>()
		fun save(json: JsonElement, path: String) {
			writes += DataProvider.saveStable(cache, json, assets.resolve(path))
		}
		val parts = sources.listDirectoryEntries().filter { it.isDirectory() }.associate { dir ->
			dir.name to dir.listDirectoryEntries("*.obj").associate { it.nameWithoutExtension to part(it) }
		}
		for (model in listOf("control_seat", "cockpit")) save(cockpit(model, parts.getValue(model)), "flare/templates/$COCKPITS/$model.json")
		for (kind in ThrusterKind.ALL) {
			save(template(kind, parts.getValue(kind.model), parts.getValue(FLAME_MODEL)), "flare/templates/thruster/${kind.id}.json")
		}
		for ((name, layers) in renderTypes()) save(layers, "pinwheel/rendertypes/flare/$name.json")
		for (name in renderTypes().keys) {
			save(JsonObject().apply {
				addProperty("vertex", "${CreateAstronautics.MOD_ID}:flare/$name")
				addProperty("fragment", "${CreateAstronautics.MOD_ID}:flare/$name")
			}, "pinwheel/shaders/program/flare/$name.json")
		}
		return CompletableFuture.allOf(*writes.toTypedArray())
	}

	override fun getName(): String = "Thruster Flare effects"

	/** An OBJ part's pivot and size (see [Part]); its vertices in its own frame (about its pivot). */
	private fun part(file: Path): Part {
		val lines = file.readLines()
		val pivot = lines.firstOrNull { it.startsWith("# pivot") }?.split(Regex("\\s+"))?.drop(2)?.map { it.toFloat() }
			?.let { Vector3f(it[0], it[1], it[2]) } ?: error("$file has no # pivot line")
		val vertices = lines.filter { it.startsWith("v ") }.map { line -> line.split(Regex("\\s+")).drop(1).map { it.toFloat() } }
		val bottom = vertices.minOf { it[1] }
		val top = vertices.maxOf { it[1] }
		fun radiusAt(y: Float) = vertices.filter { abs(it[1] - y) < 1e-3f }.maxOfOrNull { hypot(it[0], it[2]) } ?: 0f
		return Part(pivot, top, top - bottom, radiusAt(bottom), radiusAt(top))
	}

	/**
	 * A cockpit's effect from its [model]'s parts ([name] its OBJ folder): its casing (chair, console; a cockpit's hull), its stick and throttle (turned and pushed by the
	 * pilot's controls), its holograms (horizon, bars, status: CockpitEffect's values), a pod's canopy and lights.
	 */
	private fun cockpit(name: String, model: Map<String, Part>): JsonObject {
		val parts = model
		val lit = listOf(floatModifier("light", "light", "Light", 0f, 1f))
		val layers = JsonArray()
		val holoInputs = listOf("pitch" to "Pitch", "roll" to "Roll", "heading" to "Heading", "move_x" to "MoveX", "move_y" to "MoveY",
			"move_z" to "MoveZ", "speed" to "Speed", "dampeners" to "Dampeners", "power" to "Power")
		fun holo(display: Float) = JsonObject().apply {
			addProperty("class", "holo")
			addProperty("renderType", "${CreateAstronautics.MOD_ID}:flare/$HOLO_RENDER")
			add("properties", JsonObject().apply {
				add("Display", floatProperty(display))
				add("HoloColor", vec3Property(HOLO_COLOR))
				for ((_, uniform) in holoInputs) add(uniform, floatProperty(0f))
			})
		}
		val holoModifiers = holoInputs.map { (controller, uniform) -> floatModifier(controller, controller, uniform, -360f, 360f) }
		for ((index, panel) in listOf("holo_horizon", "holo_bars", "holo_status").withIndex()) {
			layers.add(layer(panel, shell(name, panel), model.getValue(panel).pivot, Vector3f(1f), holo(index.toFloat()), holoModifiers))
		}
		parts[CANOPY]?.let { canopy ->
			layers.add(layer(CANOPY, shell(name, CANOPY), canopy.pivot, Vector3f(1f), JsonObject().apply {
				addProperty("class", "glass")
				addProperty("renderType", "${CreateAstronautics.MOD_ID}:flare/$GLASS_RENDER")
				add("properties", JsonObject().apply {
					add("GlassColor", vec3Property(Vector3f(0.6f, 0.8f, 0.9f)))
					add("Light", floatProperty(1f))
				})
			}, lit))
		}
		parts[LIGHTS]?.let { lights ->
			layers.add(layer(LIGHTS, shell(name, LIGHTS), lights.pivot, Vector3f(1f), holo(3f), holoModifiers))
		}
		return JsonObject().apply { add("layers", layers) }
	}

	/** [kind]'s effect: its casing, nozzle and flame layers (see the class's). */
	private fun template(kind: ThrusterKind, parts: Map<String, Part>, flame: Map<String, Part>): JsonObject {
		val look = kind.propulsion.look
		// (One of several nozzles: a shell for its size alone, upright, about the middle they point out from.)
		val nozzle = parts[JET] ?: parts.getValue(NOZZLE)
		val outer = flame.getValue(OUTER)
		val layers = JsonArray()
		val pivot = nozzle.pivot
		val gimbal = listOf(
			vec3Modifier("gimbal_pitch", "gimbal_pitch", "model::rotation", "add", 0, -45f, 45f),
			vec3Modifier("gimbal_yaw", "gimbal_yaw", "model::rotation", "add", 2, -45f, 45f),
		)
		// (Its bell's heat, as hot as it's run: a glow just outside the solid bell and one just inside it, shells of their
		// own, so both its faces glow and neither fights the metal.)
		if (look.glow > 0f) for (name in listOf(HEAT, "${HEAT}_inner")) {
			val bell = parts[name] ?: continue
			layers.add(layer(name, shell(kind.model, name), bell.pivot, Vector3f(1f), JsonObject().apply {
				addProperty("class", "heat")
				addProperty("renderType", "${CreateAstronautics.MOD_ID}:flare/$HEAT_RENDER")
				add("properties", JsonObject().apply {
					add("Heat", floatProperty(0f))
					// (A vec3, its third unused: Veil 4.3.2's vec2 property wants three numbers.)
					add("NozzleSpan", vec3Property(Vector3f(0f, bell.height, 0f)))
				})
			}, gimbal + floatModifier("heat", "heat", "Heat", 0f, 1f, look.glow)))
		}
		// (An ion engine's grid face: its plasma glowing as bright as it runs.)
		parts[EMITTER]?.let { emitter ->
			layers.add(layer(EMITTER, shell(kind.model, EMITTER), emitter.pivot, Vector3f(1f), JsonObject().apply {
				addProperty("class", "flame")
				addProperty("renderType", "${CreateAstronautics.MOD_ID}:flare/$FLAME_RENDER")
				add("properties", JsonObject().apply {
					add("FlameColor", vec3Property(look.core))
					add("Throttle", floatProperty(0f))
					add("FlameSpan", floatProperty(1f))
					add("Diamonds", floatProperty(0f))
					add("Brightness", floatProperty(look.brightness * 1.5f))
				})
			}, gimbal + floatModifier("throttle", "throttle", "Throttle", 0f, 1f)))
		}
		// (The flame: scaled to the nozzle's exit, at it; its length and the gimbal's move of its base from the host.)
		val scale = nozzle.topRadius / outer.bottomRadius * 0.9f
		// (Outer column, core, and the shock diamonds where its look has them, brighter the more.)
		val plume = listOf(Triple(OUTER, look.flame, look.brightness), Triple(CORE, look.core, look.brightness * 1.4f)) +
			(if (look.diamonds > 0f) listOf(Triple(DIAMONDS, look.core, look.brightness * 1.8f * look.diamonds)) else emptyList())
		for ((index, way) in kind.nozzles.withIndex()) for ((part, colour, brightness) in plume) {
			val exit = Vector3f(way.step()).mul(nozzle.top).add(pivot)
			// (Its turn from up, degrees.)
			val turn = Vector3f(90f * way.stepZ, 0f, -90f * way.stepX)
			val throttle = if (kind.nozzles.size > 1) "throttle_$index" else "throttle"
			val modifiers = gimbal + listOf(
				vec3Modifier("flame_x", "flame_x", "model::position", "add", 0, -1f, 1f, nozzle.height),
				vec3Modifier("flame_y", "flame_y", "model::position", "add", 1, -1f, 1f, nozzle.height),
				vec3Modifier("flame_z", "flame_z", "model::position", "add", 2, -1f, 1f, nozzle.height),
				vec3Curves("flame_length", throttle, "model::scale", "multiply", listOf(0.7f to 1f, 0f to 1f, 0.7f to 1f)),
				floatModifier("throttle", throttle, "Throttle", 0f, 1f),
			)
			layers.add(layer(if (index == 0) "flame_$part" else "flame_${part}_$index", shell(FLAME_MODEL, part), exit, Vector3f(scale), JsonObject().apply {
				addProperty("class", "flame")
				addProperty("renderType", "${CreateAstronautics.MOD_ID}:flare/$FLAME_RENDER")
				add("properties", JsonObject().apply {
					add("FlameColor", vec3Property(colour))
					add("Throttle", floatProperty(0f))
					add("FlameSpan", floatProperty(flame.getValue(part).height))
					// (The diamonds are geometry now: the shader's own bands off.)
					add("Diamonds", floatProperty(0f))
					add("Brightness", floatProperty(brightness))
				})
			}, modifiers, turn))
		}
		return JsonObject().apply { add("layers", layers) }
	}

	private fun shell(model: String, part: String) = "${CreateAstronautics.MOD_ID}:$model/$part"

	private fun layer(name: String, shell: String, position: Vector3f, scale: Vector3f, material: JsonObject, modifiers: List<JsonObject>, turn: Vector3f = Vector3f()) = JsonObject().apply {
		addProperty("name", name)
		add("model", JsonObject().apply {
			addProperty("path", shell)
			add("positionOffset", vec3(position))
			add("rotationOffset", vec3(turn))
			add("scaleOffset", vec3(scale))
			add("materials", JsonArray().apply { add(material) })
		})
		add("modifiers", JsonArray().apply { modifiers.forEach(::add) })
	}

	private fun renderTypes(): Map<String, JsonObject> = mapOf(
		HEAT_RENDER to renderType(HEAT_RENDER, blend = "additive"),
		FLAME_RENDER to renderType(FLAME_RENDER, blend = "additive"),
		HOLO_RENDER to renderType(HOLO_RENDER, blend = "translucent"),
		GLASS_RENDER to renderType(GLASS_RENDER, blend = "translucent"),
	)

	/** A render type drawing with its own program: opaque ([blend] null: depth written) or blended (none written). */
	private fun renderType(name: String, blend: String?) = JsonObject().apply {
		addProperty("format", "BLOCK")
		addProperty("mode", "QUADS")
		addProperty("bufferSize", "TRANSIENT")
		addProperty("sort", false)
		addProperty("affectsCrumbling", false)
		addProperty("outline", false)
		add("layers", JsonArray().apply {
			add(JsonObject().apply { addProperty("type", "veil:shader"); addProperty("name", "${CreateAstronautics.MOD_ID}:flare/$name") })
			add(JsonObject().apply { addProperty("type", "minecraft:depth_test"); addProperty("mode", "lequal") })
			if (blend != null) {
				add(JsonObject().apply { addProperty("type", "minecraft:transparency"); addProperty("mode", blend) })
				add(JsonObject().apply { addProperty("type", "minecraft:cull"); addProperty("face", "none") })
				add(JsonObject().apply { addProperty("type", "minecraft:write_mask"); addProperty("color", true); addProperty("depth", false) })
			} else {
				add(JsonObject().apply { addProperty("type", "minecraft:cull"); addProperty("face", "none") })
				add(JsonObject().apply { addProperty("type", "minecraft:write_mask"); addProperty("color", true); addProperty("depth", true) })
			}
		})
	}

	private fun vec3(v: Vector3f) = JsonArray().apply { add(v.x); add(v.y); add(v.z) }

	private fun floatProperty(value: Float) = JsonObject().apply { addProperty("type", "float"); addProperty("value", value) }

	private fun vec3Property(value: Vector3f) = JsonObject().apply { addProperty("type", "vec3"); add("value", vec3(value)) }

	private fun curve(t0: Float, v0: Float, t1: Float, v1: Float) = JsonArray().apply {
		add(JsonObject().apply { addProperty("time", t0); addProperty("value", v0); addProperty("easing", "linear") })
		add(JsonObject().apply { addProperty("time", t1); addProperty("value", v1); addProperty("easing", "linear") })
	}

	/** A float modifier: the controller over [from]..[to] mapped onto 0..[gain] of it (as it is, at gain 1). */
	private fun floatModifier(name: String, controller: String, property: String, from: Float, to: Float, gain: Float = 1f) = JsonObject().apply {
		addProperty("type", "veil:float")
		addProperty("name", name)
		addProperty("controller", controller)
		addProperty("property", property)
		addProperty("mode", "replace")
		add("curve", curve(from, from * gain, to, to * gain))
	}

	/** A vec3 modifier moving one [component] by the controller ([gain] times it, over [from]..[to]); the others by nothing. */
	private fun vec3Modifier(name: String, controller: String, property: String, mode: String, component: Int, from: Float, to: Float, gain: Float = 1f) = JsonObject().apply {
		addProperty("type", "veil:vec3")
		addProperty("name", name)
		addProperty("controller", controller)
		addProperty("property", property)
		addProperty("mode", mode)
		add("curves", JsonArray().apply { for (i in 0..2) add(if (i == component) curve(from, from * gain, to, to * gain) else curve(from, 0f, to, 0f)) })
	}

	/** A vec3 modifier, each component from its own (value at 0, value at 1) line over the controller's 0..1. */
	private fun vec3Curves(name: String, controller: String, property: String, mode: String, lines: List<Pair<Float, Float>>) = JsonObject().apply {
		addProperty("type", "veil:vec3")
		addProperty("name", name)
		addProperty("controller", controller)
		addProperty("property", property)
		addProperty("mode", mode)
		add("curves", JsonArray().apply { for ((at0, at1) in lines) add(curve(0f, at0, 1f, max(at1, 0f))) })
	}

	private companion object {
		const val FLAME_MODEL = "thruster_flame"
		const val HEAT = "heat"
		const val NOZZLE = "nozzle"
		const val JET = "jet"
		const val OUTER = "outer"
		const val CORE = "core"
		const val CANOPY = "canopy"
		const val LIGHTS = "lights"
		const val DIAMONDS = "diamonds"
		const val EMITTER = "emitter"
		const val HEAT_RENDER = "thruster_heat"
		const val HOLO_RENDER = "holo"
		const val GLASS_RENDER = "cockpit_glass"
		const val COCKPITS = "cockpit"
		val HOLO_COLOR = Vector3f(0.35f, 0.85f, 1.0f)
		const val FLAME_RENDER = "thruster_flame"
	}
}
