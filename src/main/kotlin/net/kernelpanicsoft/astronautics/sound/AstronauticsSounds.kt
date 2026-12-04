package net.kernelpanicsoft.astronautics.sound

import dev.architectury.registry.registries.DeferredRegister
import net.kernelpanicsoft.archie.registries.RegistryHelper
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.core.registries.Registries
import net.minecraft.sounds.SoundEvent

/**
 * The mod's sounds (sounds.json). Its music (tools/music/compose.py makes it): [SPACE_MUSIC] in star systems and the
 * local frames in them, [DEEP_SPACE_MUSIC] between the stars, [WARP_MUSIC] at warp; each event one of its pieces,
 * picked as it starts. Its effects (tools/sfx/synth.py: synthesised): thrusters' and the warp drive's.
 */
object AstronauticsSounds : RegistryHelper<SoundEvent>(DeferredRegister.create(CreateAstronautics.MOD_ID, Registries.SOUND_EVENT)) {
	val SPACE_MUSIC = sound("music.space")
	val DEEP_SPACE_MUSIC = sound("music.deep_space")
	val WARP_MUSIC = sound("music.warp")

	/** Near something strange: a black hole, a neutron star, a wormhole (or in its throat). */
	val BLACK_HOLE_MUSIC = sound("music.anomaly.black_hole")
	val NEUTRON_STAR_MUSIC = sound("music.anomaly.neutron_star")
	val WORMHOLE_MUSIC = sound("music.anomaly.wormhole")

	/** A kind of thruster's sounds (tools/sfx/synth.py): lighting, firing (a loop), going out. */
	class Thruster(propulsion: String) {
		val start = sound("thruster.$propulsion.start")
		val loop = sound("thruster.$propulsion.loop")
		val stop = sound("thruster.$propulsion.stop")
	}

	val HYDROGEN_THRUSTER = Thruster("hydrogen")
	val ION_THRUSTER = Thruster("ion")
	val ATMOSPHERIC_THRUSTER = Thruster("atmospheric")

	/** The warp drive's: spooling up (its ten seconds), at warp (a loop), passing light speed, dropping out. */
	val WARP_SPOOL = sound("warp.spool")
	val WARP_LOOP = sound("warp.loop")
	val WARP_ENGAGE = sound("warp.engage")
	val WARP_DROP = sound("warp.drop")

	/** A propulsion's sounds (its id: Propulsion.id). */
	fun thruster(propulsion: String): Thruster = when (propulsion) {
		"ion" -> ION_THRUSTER
		"atmospheric" -> ATMOSPHERIC_THRUSTER
		else -> HYDROGEN_THRUSTER
	}

	private fun sound(id: String) = register(id) { SoundEvent.createVariableRangeEvent(CreateAstronautics.id(id)) }
}
