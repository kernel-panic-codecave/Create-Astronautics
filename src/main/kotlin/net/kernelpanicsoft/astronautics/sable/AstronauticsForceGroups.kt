package net.kernelpanicsoft.astronautics.sable

import dev.nyon.klf.MOD_BUS
import dev.ryanhcode.sable.api.physics.force.ForceGroup
import dev.ryanhcode.sable.api.physics.force.ForceGroups
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister

/**
 * Force groups shown in Sable's force debug view.
 *
 * Registered with a plain [DeferredRegister] rather than Veil's `RegistrationProvider`, which requires
 * an `FMLModContainer` and rejects KotlinLangForge's container. Sable creates the registry itself.
 */
object AstronauticsForceGroups {
	private val REGISTER: DeferredRegister<ForceGroup> = DeferredRegister.create(ForceGroups.REGISTRY_KEY, CreateAstronautics.MOD_ID)

	val SPACETIME_CURVATURE: DeferredHolder<ForceGroup, ForceGroup> = REGISTER.register("spacetime_curvature") { ->
		ForceGroup(
			Component.translatable("force_group.create_astronautics.spacetime_curvature"),
			Component.translatable("force_group.create_astronautics.spacetime_curvature.description"),
			0x2b1055,
			true,
		)
	}

	/** Ships' thrusters and gyroscopes (FlightPhysics). */
	val THRUST: DeferredHolder<ForceGroup, ForceGroup> = REGISTER.register("thrust") { ->
		ForceGroup(
			Component.translatable("force_group.create_astronautics.thrust"),
			Component.translatable("force_group.create_astronautics.thrust.description"),
			0xff8a2a,
			true,
		)
	}

	fun register() {
		REGISTER.register(MOD_BUS)
	}
}
