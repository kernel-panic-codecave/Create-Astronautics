package net.kernelpanicsoft.relativity.spacetime

import dev.architectury.registry.registries.DeferredRegister
import net.kernelpanicsoft.archie.registries.RegistrarHelper
import net.kernelpanicsoft.archie.registries.RegistryHelper
import net.kernelpanicsoft.relativity.CreateRelativity
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceKey
import net.kernelpanicsoft.relativity.physics.compile.CompiledField
import net.kernelpanicsoft.relativity.physics.compile.FieldCompiler
import net.kernelpanicsoft.relativity.physics.field.CompactWarpBubble
import net.kernelpanicsoft.relativity.physics.field.FieldType
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.KrasnikovSegment
import net.kernelpanicsoft.relativity.physics.field.WarpBubble
import net.kernelpanicsoft.relativity.physics.field.WarpTubeSegment
import net.kernelpanicsoft.relativity.physics.field.WeakMass
import net.kernelpanicsoft.relativity.physics.field.WormholeMouth
import net.kernelpanicsoft.relativity.spacetime.BlackHoleKind
import net.kernelpanicsoft.relativity.spacetime.KrasnikovKind
import net.kernelpanicsoft.relativity.spacetime.MassKind
import net.kernelpanicsoft.relativity.spacetime.SourceKind
import net.kernelpanicsoft.relativity.spacetime.WarpBubbleKind
import net.kernelpanicsoft.relativity.spacetime.WarpTubeKind
import net.kernelpanicsoft.relativity.spacetime.WormholeMouthKind
import java.util.concurrent.ConcurrentHashMap

/**
 * The mod's own registries: [FIELD_TYPES], the kinds of field source (any mod may add to it: a type's metric, as KMath
 * expressions, is all the physics and the lens need).
 */
object RelativityRegistries : RegistrarHelper(CreateRelativity.MOD_ID) {
	/** The field types' registry's key: another mod adds a type with a DeferredRegister on it. */
	val FIELD_TYPE_KEY: ResourceKey<Registry<FieldType>> = ResourceKey.createRegistryKey(CreateRelativity.id("field_type"))

	/** The kinds of field source ([FieldType]): their metrics, compiled for the physics and the lens ([CompiledFieldTypes]). */
	val FIELD_TYPES by registry<FieldType>("field_type")

	/** The source kinds' registry's key: another mod adds the kind that places its field type in the world. */
	val SOURCE_KIND_KEY: ResourceKey<Registry<SourceKind<*>>> = ResourceKey.createRegistryKey(CreateRelativity.id("source_kind"))

	/** The kinds of field source in game terms ([SourceKind]): what their sources are to the game, beside [FIELD_TYPES]. */
	val SOURCE_KINDS by registry<SourceKind<*>>("source_kind")
}

/** This mod's own source kinds (spacetime: each in its source's file, BlackHole.kt, Mass.kt, WormholeMouth.kt, ...). */
object RelativitySourceKinds : RegistryHelper<SourceKind<*>>(DeferredRegister.create(CreateRelativity.MOD_ID, RelativityRegistries.SOURCE_KIND_KEY)) {
	val BLACK_HOLE by register("black_hole") { BlackHoleKind }
	val MASS by register("mass") { MassKind }
	val WORMHOLE_MOUTH by register("wormhole_mouth") { WormholeMouthKind }
	val WARP_TUBE by register("warp_tube") { WarpTubeKind }
	val WARP_BUBBLE by register("warp_bubble") { WarpBubbleKind }
	val KRASNIKOV_TUBE by register("krasnikov_tube") { KrasnikovKind }
	val CELESTIAL_BODY by register("celestial_body") { net.kernelpanicsoft.relativity.space.CelestialKind }
}

/** This mod's own kinds of field source. */
object RelativityFieldTypes : RegistryHelper<FieldType>(DeferredRegister.create(CreateRelativity.MOD_ID, RelativityRegistries.FIELD_TYPE_KEY)) {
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
	fun all(): List<Pair<net.minecraft.resources.ResourceLocation, CompiledField>> =
		RelativityRegistries.FIELD_TYPES.entrySet().map { it.key.location() to of(it.value) }.sortedBy { it.first.toString() }
}
