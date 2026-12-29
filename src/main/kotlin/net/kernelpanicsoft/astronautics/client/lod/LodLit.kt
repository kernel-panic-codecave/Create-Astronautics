package net.kernelpanicsoft.astronautics.client.lod

import net.minecraft.world.level.block.state.BlockState

/**
 * What draws the far ground in place of our own colouring of it (a shader pack: PackFar): its own programs, made of our vertex
 * shader and its own code for what's in a pixel, drawn where it wants them.
 */
interface LodLit {
	/** Its program for a pass, in use, drawing where it's to: its GL id. */
	fun begin(translucent: Boolean): Int

	/** Its opaque pass's program, in use, drawing only depth, into the game's own: for what's among what the game draws. */
	fun depths(): Int

	/** Drawing where the game was again. */
	fun end()

	/** Blending as it has it for what's translucent; then as the game had it. */
	fun blend()
	fun blended()

	/** [draw] (what's translucent) kept till its time: after its own passes over what's opaque. */
	fun later(draw: () -> Unit)

	/** The number it knows block [state] by (0: none), and what that's by: another, once they're others. */
	fun number(state: BlockState): Int
	val numbers: Any?

	companion object {
		/** Whose it is now, if anyone's: asked each time the ground's drawn. */
		@Volatile
		var now: () -> LodLit? = { null }
	}
}
