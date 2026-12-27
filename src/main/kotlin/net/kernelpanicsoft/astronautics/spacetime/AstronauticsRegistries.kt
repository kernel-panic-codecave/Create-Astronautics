package net.kernelpanicsoft.astronautics.spacetime

import dev.architectury.registry.registries.DeferredRegister
import net.kernelpanicsoft.archie.registries.RegistrarHelper
import net.kernelpanicsoft.archie.registries.RegistryHelper
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.space.CelestialKind
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceKey
import net.kernelpanicsoft.astronautics.physics.compile.CompiledField
import net.kernelpanicsoft.astronautics.physics.compile.FieldCompiler
import net.kernelpanicsoft.astronautics.physics.field.CompactWarpBubble
import net.kernelpanicsoft.astronautics.physics.field.FieldType
import net.kernelpanicsoft.astronautics.physics.field.KerrHole
import net.kernelpanicsoft.astronautics.physics.field.KrasnikovSegment
import net.kernelpanicsoft.astronautics.physics.field.WarpBubble
import net.kernelpanicsoft.astronautics.physics.field.WarpTubeSegment
import net.kernelpanicsoft.astronautics.physics.field.WeakMass
import net.kernelpanicsoft.astronautics.physics.field.WormholeMouth
import net.kernelpanicsoft.astronautics.spacetime.BlackHoleKind
import net.kernelpanicsoft.astronautics.spacetime.KrasnikovKind
import net.kernelpanicsoft.astronautics.spacetime.MassKind
import net.kernelpanicsoft.astronautics.spacetime.SourceKind
import net.kernelpanicsoft.astronautics.spacetime.WarpBubbleKind
import net.kernelpanicsoft.astronautics.spacetime.WarpTubeKind
import net.kernelpanicsoft.astronautics.spacetime.WormholeMouthKind
import net.minecraft.resources.ResourceLocation
import java.util.concurrent.ConcurrentHashMap

/**
 * The mod's own registries: [FIELD_TYPES], the kinds of field source (any mod may add to it: a type's metric, as KMath
 * expressions, is all the physics and the lens need).
 */
object AstronauticsRegistries : RegistrarHelper(CreateAstronautics.MOD_ID) {
	/** The field types' registry's key: another mod adds a type with a DeferredRegister on it. */
	val FIELD_TYPE_KEY: ResourceKey<Registry<FieldType>> = ResourceKey.createRegistryKey(CreateAstronautics.id("field_type"))

	/** The kinds of field source ([FieldType]): their metrics, compiled for the physics and the lens ([CompiledFieldTypes]). */
	val FIELD_TYPES by registry<FieldType>("field_type")

	/** The source kinds' registry's key: another mod adds the kind that places its field type in the world. */
	val SOURCE_KIND_KEY: ResourceKey<Registry<SourceKind<*>>> = ResourceKey.createRegistryKey(CreateAstronautics.id("source_kind"))

	/** The kinds of field source in game terms ([SourceKind]): what their sources are to the game, beside [FIELD_TYPES]. */
	val SOURCE_KINDS by registry<SourceKind<*>>("source_kind")
}

/** This mod's own source kinds (spacetime: each in its source's file, BlackHole.kt, Mass.kt, WormholeMouth.kt, ...). */
object AstronauticsSourceKinds : RegistryHelper<SourceKind<*>>(DeferredRegister.create(CreateAstronautics.MOD_ID, AstronauticsRegistries.SOURCE_KIND_KEY)) {
	val BLACK_HOLE by register("black_hole") { BlackHoleKind }
	val MASS by register("mass") { MassKind }
	val WORMHOLE_MOUTH by register("wormhole_mouth") { WormholeMouthKind }
	val WARP_TUBE by register("warp_tube") { WarpTubeKind }
	val WARP_BUBBLE by register("warp_bubble") { WarpBubbleKind }
	val KRASNIKOV_TUBE by register("krasnikov_tube") { KrasnikovKind }
	val CELESTIAL_BODY by register("celestial_body") { CelestialKind }
}

/** This mod's own kinds of field source. */
object AstronauticsFieldTypes : RegistryHelper<FieldType>(DeferredRegister.create(CreateAstronautics.MOD_ID, AstronauticsRegistries.FIELD_TYPE_KEY)) {
	val KERR_HOLE by register("kerr_hole") { KerrHole }
	val WEAK_MASS by register("weak_mass") { WeakMass }
	val WORMHOLE_MOUTH by register("wormhole_mouth") { WormholeMouth }
	val WARP_TUBE by register("warp_tube") { WarpTubeSegment }
	val KRASNIKOV_TUBE by register("krasnikov_tube") { KrasnikovSegment }
	val WARP_BUBBLE by register("warp_bubble") { WarpBubble }
	val COMPACT_WARP_BUBBLE by register("compact_warp_bubble") { CompactWarpBubble }
}

/**
 * Every registered field type compiled (FieldCompiler), the first time it's asked for: the same compiled field for the
 * physics (its evaluate) and the lens (its GLSL).
 */
object CompiledFieldTypes {
	private val compiled = ConcurrentHashMap<FieldType, CompiledField>()

	/** [type] compiled. */
	fun of(type: FieldType): CompiledField = compiled.computeIfAbsent(type, FieldCompiler::compile)

	/** Every registered type's id and its compiled field, in id order. */
	fun all(): List<Pair<ResourceLocation, CompiledField>> =
		AstronauticsRegistries.FIELD_TYPES.entrySet().map { it.key.location() to of(it.value) }.sortedBy { it.first.toString() }
}
