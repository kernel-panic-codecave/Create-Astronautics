package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import net.kernelpanicsoft.astronautics.client.pack.PackSun
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.ShaderInstance
import org.joml.Vector3f
import kotlin.math.max

/**
 * What's in space lit by its star without a shader pack (docs/space.md: ships' light): ships' blocks face by face, as each
 * is turned to it (their shader's: SunnyShipsMixin), our flight parts so too (SolidParts), and all else (machines, chests,
 * beings) evenly, by the lightmap. Nothing throws a shadow but planets and moons. There's no skylight in space, so the
 * lightmap's rows for it are free: [SHADE] and [SUN] are given to what's lit face by face.
 */
object SpaceLight {
	/** The lightmap's row of lamps' light and a giant's air's, none of the star's; and the row of the star's or the air's alone. */
	const val SHADE = 8
	const val SUN = 4

	/** The least light on what's turned from the star, for it to be made out at all. */
	const val FAINT = 0.07f

	/** The star's light on what's lit evenly, whichever way it's turned. */
	private const val EVEN = 0.6f

	/** The star's light where the camera is (red, green, blue), as far as a giant's air and planets let it by; null where it's not ours to light: out of space, or under a shader pack. */
	fun star(): Vector3f? {
		if (SurfaceSky.packed() || !PackSun.inSpace()) return null
		val lit = PackSun.lit().toFloat()
		val straight = Giants.within?.straight ?: return Vector3f(lit)
		return Vector3f(straight[0].toFloat(), straight[1].toFloat(), straight[2].toFloat()).mul(lit)
	}

	/** Lights [colour], the lightmap's for lamps' light [block] and skylight [sky]. */
	fun lightmap(level: ClientLevel, block: Int, sky: Int, colour: Vector3f) {
		val star = star()
		if (star != null) when (sky) {
			0 -> colour.max(star.mul(EVEN))
			SUN -> colour.set(star)
			SHADE -> {
				// (As the game has lamps' light, without what little skylight this row has.)
				val lamp = (LightTexture.getBrightness(level.dimensionType(), block) * 1.5f).coerceAtMost(1f)
				colour.set(lamp, lamp * ((lamp * 0.6f + 0.4f) * 0.6f + 0.4f), lamp * (lamp * lamp * 0.6f + 0.4f))
			}
		}
		val air = Giants.within ?: return
		colour.max(Vector3f(air.colour[0].toFloat(), air.colour[1].toFloat(), air.colour[2].toFloat()).mul(air.about.toFloat()))
	}

	/** Tells ships' [shader] of the star, for the blocks it's about to draw, or (not [ship]) that they're none of ours. */
	@JvmStatic
	fun ships(shader: ShaderInstance, ship: Boolean, upload: Boolean) {
		val way = shader.getUniform("AstroShipSun") ?: return
		val light = shader.getUniform("AstroShipLight") ?: return
		val star = if (ship) star() else null
		val to = PackSun.way()
		if (star == null || to == null) way.set(0f, 0f, 0f, 0f) else {
			way.set(to.x, to.y, to.z, 1f)
			light.set(star.x, star.y, star.z, FAINT)
		}
		if (upload) { way.upload(); light.upload() }
	}

	/** Has beings, chests and the like shaded from the star's side. */
	@JvmStatic
	fun beings() {
		if (star() == null) return
		val to = PackSun.way() ?: return
		RenderSystem.setShaderLights(to, to)
	}

	/** How bright a face facing [n] (the level's axes) is by the star alone, [to] it: for the lightmap's row [SUN]. */
	fun facing(n: Vector3f, to: Vector3f): Float = max(n.dot(to), FAINT)

	/** The lightmap's place for lamps' light [block] in row [row], packed as a vertex has it: its middle, clear of the rows beside it. */
	fun packed(block: Int, row: Int): Int = (block * 16) or ((row * 16 + 8) shl 16)
}
