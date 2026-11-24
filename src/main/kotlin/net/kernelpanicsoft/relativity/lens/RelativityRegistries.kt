package net.kernelpanicsoft.relativity.lens

import dev.architectury.registry.registries.DeferredRegister
import net.kernelpanicsoft.archie.registries.RegistrarHelper
import net.kernelpanicsoft.archie.registries.RegistryHelper
import net.kernelpanicsoft.relativity.CreateRelativity
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceKey
import net.kernelpanicsoft.relativity.physics.compile.CompiledField
import net.kernelpanicsoft.relativity.physics.compile.FieldCompiler
import net.kernelpanicsoft.relativity.physics.field.FieldType

/**
 * The mod's own registries: [FIELD_TYPES], the kinds of field source (any mod may add to it: a type's metric, as KMath
 * expressions, is all the physics and the lens need), and [LENS_FIELD_TYPES], the lens's older GLSL-file types (going
 * as the lens moves onto [FIELD_TYPES]).
 */
object RelativityRegistries : RegistrarHelper(CreateRelativity.MOD_ID) {
	/** The field types' registry's key: another mod adds a type with a DeferredRegister on it. */
	val FIELD_TYPE_KEY: ResourceKey<Registry<FieldType>> = ResourceKey.createRegistryKey(CreateRelativity.id("field_type"))

	/** The kinds of field source ([FieldType]): their metrics, compiled for the physics and the lens ([CompiledFieldTypes]). */
	val FIELD_TYPES by registry<FieldType>("field_type")

	/** The lens's field source types' registry's key: another mod adds a type with a DeferredRegister on it. */
	val LENS_FIELD_TYPE_KEY: ResourceKey<Registry<LensFieldType>> = ResourceKey.createRegistryKey(CreateRelativity.id("lens_field_type"))

	/** The lens's field source types ([LensFieldType]). */
	val LENS_FIELD_TYPES by registry<LensFieldType>("lens_field_type")
}

/** This mod's own kinds of field source. */
object RelativityFieldTypes : RegistryHelper<FieldType>(DeferredRegister.create(CreateRelativity.MOD_ID, RelativityRegistries.FIELD_TYPE_KEY)) {
	val KERR_HOLE by register("kerr_hole") { net.kernelpanicsoft.relativity.physics.field.KerrHole }
	val WEAK_MASS by register("weak_mass") { net.kernelpanicsoft.relativity.physics.field.WeakMass }
	val WORMHOLE_MOUTH by register("wormhole_mouth") { net.kernelpanicsoft.relativity.physics.field.WormholeMouth }
	val WARP_TUBE by register("warp_tube") { net.kernelpanicsoft.relativity.physics.field.WarpTubeSegment }
	val KRASNIKOV_TUBE by register("krasnikov_tube") { net.kernelpanicsoft.relativity.physics.field.KrasnikovSegment }
	val WARP_BUBBLE by register("warp_bubble") { net.kernelpanicsoft.relativity.physics.field.WarpBubble }
	val COMPACT_WARP_BUBBLE by register("compact_warp_bubble") { net.kernelpanicsoft.relativity.physics.field.CompactWarpBubble }
}

/**
 * Every registered field type compiled (FieldCompiler), the first time it's asked for: the same compiled field for the
 * physics (its evaluate) and the lens (its GLSL).
 */
object CompiledFieldTypes {
	private val compiled = java.util.concurrent.ConcurrentHashMap<FieldType, CompiledField>()

	/** [type] compiled. */
	fun of(type: FieldType): CompiledField = compiled.computeIfAbsent(type, FieldCompiler::compile)

	/** Every registered type's id and its compiled field, in id order. */
	fun all(): List<Pair<net.minecraft.resources.ResourceLocation, CompiledField>> =
		RelativityRegistries.FIELD_TYPES.entrySet().map { it.key.location() to of(it.value) }.sortedBy { it.first.toString() }
}

/** This mod's own field source types (the lens's older GLSL-file types). */
object RelativityLensFields : RegistryHelper<LensFieldType>(DeferredRegister.create(CreateRelativity.MOD_ID, RelativityRegistries.LENS_FIELD_TYPE_KEY)) {
	val HOLE by register("hole") { HoleField }
	val MASS by register("mass") { MassField }
	val TUBE by register("tube") { TubeField }
	val WARP_TUBE by register("warp_tube") { WarpTubeField }
	val BUBBLE by register("bubble") { BubbleField }
	val WORMHOLE by register("wormhole") { WormholeField }
}
