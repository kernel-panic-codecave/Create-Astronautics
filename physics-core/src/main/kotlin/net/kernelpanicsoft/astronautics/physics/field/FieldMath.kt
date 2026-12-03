package net.kernelpanicsoft.astronautics.physics.field

import net.kernelpanicsoft.astronautics.physics.field.FieldType.Companion.X
import net.kernelpanicsoft.astronautics.physics.field.FieldType.Companion.Y
import net.kernelpanicsoft.astronautics.physics.field.FieldType.Companion.Z
import space.kscience.kmath.expressions.MST
import space.kscience.kmath.expressions.MstExtendedField
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

// What the built-in field types (MassFields, WormholeField, TubeFields, BubbleFields: each its metric as KMath
// expressions) build their metrics from: vectors are lists of three expressions, and these are their arithmetic.

internal typealias V = List<MST>

private val M = MstExtendedField

@OptIn(ExperimentalContracts::class)
internal inline fun <reified R> mst(function: MstExtendedField.() -> R): R {
	contract {
		callsInPlace(function, InvocationKind.EXACTLY_ONCE)
	}
	return with(M) { function() }
}

internal fun vec(p: FieldParameter): V = p.symbols
internal val POSITION: V = listOf(X, Y, Z)
internal fun dot(a: V, b: V): MST = with(M) { a[0] * b[0] + a[1] * b[1] + a[2] * b[2] }
internal fun scale(a: V, s: MST): V = with(M) { a.map { it * s } }
internal fun plus(a: V, b: V): V = with(M) { listOf(a[0] + b[0], a[1] + b[1], a[2] + b[2]) }
internal fun minus(a: V, b: V): V = with(M) { listOf(a[0] - b[0], a[1] - b[1], a[2] - b[2]) }
internal fun tanh(x: MST): MST = MST.Unary("tanh", x)
internal fun clamp01(x: MST): MST = MST.Unary("clamp01", x)
internal fun num(v: Double): MST = M.number(v)

/** δg^ij from a symmetric product a ⊗ a scaled by [s] (xx, xy, xz, yy, yz, zz). */
internal fun outer(a: V, s: MST): List<MST> = mst { listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1, 1 to 2, 2 to 2).map { (i, j) -> s * a[i] * a[j] } }

/** A wall's profile on a distance d from the middle: 1 well inside [radius], 0 well outside, [sigma] its sharpness. */
internal fun wall(d: MST, radius: MST, sigma: MST): MST = mst {
	(tanh(sigma * (d + radius)) - tanh(sigma * (d - radius))) / (num(2.0) * tanh(sigma * radius))
}
