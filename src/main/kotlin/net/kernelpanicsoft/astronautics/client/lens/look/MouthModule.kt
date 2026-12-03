package net.kernelpanicsoft.astronautics.client.lens.look

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures
import net.kernelpanicsoft.astronautics.spacetime.WormholeMouth
import net.kernelpanicsoft.astronautics.spacetime.WormholeMouthKind

/** How far round a wormhole's mouth (in throats) its bending shows. */
private const val MOUTH_SEEN = 64.0

/**
 * A wormhole mouth (lens_modules/mouth.glsl). Seen through (one of the nearest few, with captures: LensCaptures'
 * views): an Ellis throat all the way out (physics-core Throat), light passing bent by its flare, light meeting its
 * sphere carried down the throat, through to what's round its twin or turned back out (an Einstein ring where it
 * winds round the throat). Not seen through: light bent round its throat, and through it Immersive Portals' far side
 * as drawn.
 *
 * Seen through, its light round it from the camera is exact, worked out once a frame in its [table] (an Ellis throat's
 * closed forms, kerr.glsl): where it goes, and the world it meets along its own path.
 *
 * Its record: centre (from the camera), throat radius b₀, tunnel length, mouth radius R, its view's slot (−1: not seen
 * through), its table's slot. Its prelude: light's whole sweep round a throat (LensCaptures.table), for light sent on
 * to it from elsewhere.
 */
object MouthModule : LensModule<WormholeMouth>(WormholeMouthKind) {
	override val solver = CreateAstronautics.id("mouth")

	/** Its light along its own path (lens_common/mouth.glsl): its table's and its pass's alike. */
	override val common = CreateAstronautics.id("mouth")

	/** Where a record's table slot is (after its view's). */
	private const val SLOT_AT = 7

	/**
	 * A seen-through mouth's light, worked out once a frame round it (lens_tables/mouth.glsl): 384 out from it by 128
	 * round, for as many as are seen through at once.
	 */
	override val table = LensTable(CreateAstronautics.id("mouth"), 384, 128, LensCaptures.MAX_VIEWS, SLOT_AT)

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
			.put(-1)
		return Shown(at.length(), tabled = view != null)
	}
}
