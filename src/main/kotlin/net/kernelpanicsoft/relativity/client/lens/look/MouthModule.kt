package net.kernelpanicsoft.relativity.client.lens.look

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.lens.capture.LensCaptures
import net.kernelpanicsoft.relativity.spacetime.WormholeMouth
import net.kernelpanicsoft.relativity.spacetime.WormholeMouthKind

/** How far round a wormhole's mouth (in throats) its bending shows. */
private const val MOUTH_SEEN = 64.0

/**
 * A wormhole mouth (lens_modules/mouth.glsl). Seen through (one of the nearest few, with captures: LensCaptures'
 * views): an Ellis throat all the way out (physics-core Throat), light passing bent by its flare, light meeting its
 * sphere carried down the throat, through to what's round its twin or turned back out (an Einstein ring where it
 * winds round the throat). Not seen through: light bent round its throat, and through it Immersive Portals' far side
 * as drawn.
 *
 * Its record: centre (from the camera), throat radius b₀, tunnel length, mouth radius R, its view's slot (−1: not seen
 * through). Its prelude: light's whole sweep round a throat (LensCaptures.table).
 */
object MouthModule : LensModule<WormholeMouth>(WormholeMouthKind) {
	override val solver = CreateRelativity.id("mouth")

	override val prelude: String by lazy {
		val table = LensCaptures.table.joinToString(", ") { "%.7e".format(it) }
		"#define THROAT_TABLE ${LensCaptures.TABLE}\nconst float THROAT_REACH = ${LensCaptures.REACH};\n" +
			"const float THROAT_SWEEP[${2 * LensCaptures.TABLE}] = float[${2 * LensCaptures.TABLE}]($table);\n"
	}

	override fun pack(data: WormholeMouth, context: LensContext, out: LensPacker): Shown? {
		val at = context.relative(data.center)
		if (at.length() > context.reach + MOUTH_SEEN * data.throat) return null
		val world = at.add(context.camera)
		val slot = context.views.indexOfFirst { it.near.originPos.distanceToSqr(world) < 1e-4 }
		val view = context.views.getOrNull(slot)
		out.put(at).put(data.throat).put(view?.near?.tunnel ?: 0.0).put(view?.near?.mouthRadius ?: data.throat).put(slot)
		return Shown(at.length())
	}
}
