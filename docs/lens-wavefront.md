# Gravitational lensing: state of the work (on hold)

Status, 2026-11-25: **on hold.** It is hard to test on the dev laptop (Iris Xe) and other features come first. This
document records what was built, how it works, what we measured, and how to pick it up again.

Nothing here draws the lensed world yet. What exists is the GPU machinery that, given a camera and the field's
sources, answers "from which launch directions does light reach this world point?" for many points, quickly, and
keeps the answers frame to frame. The renderer that uses those answers (moving vertices to their images, drawing the
extra images) has not been written for v2.

## Contents

1. Goal and rules
2. History: what was tried and why it was dropped
3. The field: sources, kinds and the field compiler
4. The wavefront: build, crossings, judge
5. The index and the search (probe)
6. Coherence: the polish
7. Propagation and the background search (unfinished)
8. Camera motion without a rebuild (experiments that failed)
9. Performance
10. Testing and debugging
11. Settings
12. How to proceed
13. Files

## 1. Goal and rules

Lensing should look right around black holes, wormholes and warp fields, with every image order the eye would see,
by moving geometry (vertices) rather than post-processing pixels. The rules we settled on:

- **Vertex first.** All geometry images come from vertices (with tessellation where light bends strongly). The post
  pass draws only the sky and the shadow, never geometry.
- **March all the way.** Light is integrated through the real metric (the field compiler's Hamiltonian), with no
  closed-form approximations and no special cases per source type.
- **One description of each field** drives light, the lens and (planned) entity physics.
- **No time travel.** No closed timelike curves anywhere.
- **Looks right over exact.** Judge by on-screen pixel error against the CPU truth (`LightTruth`), not by purity.
- **Performance target** (changed 2026-11-25): full quality near holes is aimed at a desktop GPU. The Iris Xe may
  fall back to a degraded mode (rebuild every few frames). Costs that don't scale with hardware must still be fixed.

## 2. History

| Approach | Outcome |
|---|---|
| v1 vertex lens (per-source modules, Kerr renderer, polygon mapping, tables) | Removed. Restore point: commit `a7541d3`, tag `kerr-renderer`; byte copies in `archive/lens-v1/` (gitignored). Consult it for how v1 hooked vanilla, Sodium, Flywheel and Iris. |
| v2 cube table + inverse (`LensTable`, `table.comp`) | Works (0.02 px median, about 170 ms build), but the lookup (inverse map) was costly and fragile. Still in the tree; meant to be replaced by the wavefront. |
| Eikonal (2D, then 3D camera-centred) | 2D refined to sub-pixel. 3D parked: error builds shell by shell (5–8 px). Tests: `EikonalPrototypeTest`, `EikonalPrimaries3DTest`. |
| Wavefront construction (CPU, then GPU) | The current approach. CPU prototype `WavefrontPrototypeTest`; GPU `LensWavefront`. |

## 3. The field

### Sources and kinds

`spacetime/FieldSource.kt`: a source is `FieldSource<D>(kind: SourceKind<D>, data: D)`. A `SourceKind` knows how to
turn its data into field-type instances (`instances(data, SourceFrame)`), its strength at a point, its centre, region
and outline (for debug drawing), and whether it pushes matter. Kinds are registered in `relativity:source_kind`
(`RelativityRegistries.SOURCE_KINDS`, `RelativitySourceKinds`) beside `relativity:field_type`.

The kinds are in `spacetime/`, each in its source's file (`BlackHole.kt`, `Mass.kt`, `WormholeMouth.kt`, `WarpTube.kt`,
`WarpBubble.kt`, `KrasnikovTube.kt`): `BlackHoleKind`, `MassKind`, `WormholeMouthKind`, `WarpTubeKind`,
`WarpBubbleKind` and `KrasnikovKind`. Each data class has `.source()`, and `List<FieldSource<*>>.ofKind(kind)` filters
by kind. **A new kind of source is a FieldType plus a registered SourceKind. Never add a `when` over kinds**; that
isn't extensible.

### The field compiler (physics-core `compile/`)

Each `FieldType` has a metric written as KMath expressions. `FieldCompiler.compile` builds one `ExpressionGraph`
(hash-consed, so shared subexpressions are shared nodes) and derives:

- `program`: δH(x, p) = ½(δg^tt − 2δg^ti p_i + δg^ij p_i p_j) and its gradient (reverse mode, `gradient`).
- `hessianProgram`: the 6×6 second derivatives (reverse over reverse). It carries the Jacobi fields.
- `directionalProgram` (new): the Hessian applied to two directions (forward mode over the gradient,
  `ExpressionGraph.tangent`). It is exact (`FieldCompilerTest.directionalMatchesTheHessian`), but not faster in
  practice; see section 9.
- `captureProgram` and `doomedProgram`: the capture surface, and where light heading in is lost.

`FieldGlsl` turns a list of compiled kinds into one GLSL include. It provides `relativityFieldH`,
`relativityFieldHessian`, `relativityFieldDirectional`, `relativityFieldNearest`, `relativityFieldCaptured`,
`relativityFieldDoomed` and the winding helpers. Sources are packed into an SSBO: per kind a start and a count, then
each source's centre, group and parameters. Superposed kinds add; union kinds take each group's strongest.
`GeneratedFields` (client) uploads the sources and holds the include. The physics-core test
`writesTheIncludeForOfflineChecks` writes `physics-core/build/generated-fields.glsl` for offline shader checks.

For Kerr, the operation counts are: H and gradient 274, full Hessian 1561 (symmetric half only: 1366), directional
with two directions 1040.

### The march (`shaders/lens/march.glsl`)

Light is followed back from the camera. With H̃(x, q) = H(x, −q): dx/dl = −∂H/∂p and dq/dl = −∂H/∂x at p = −q.
`lensMarchStart` finds q for a unit direction from H and ∂H/∂p at p = 0 and at the unit p's. `lensMarchStep` is
adaptive Dormand–Prince 5(4) with the error measured on x. It leaves the rate at the step's end in
`lensMarchEndRate`, which gives the heading without another field evaluation. There are also variants with the
stages in a loop and a Bogacki–Shampine 3(2); both measured slower (section 9).

## 4. The wavefront

`client/lens/LensWavefront.kt`, shaders `wavefront*.{glsl,comp}`.

### Launch tree

The sky round the camera is six cube faces in world axes (rotation-free: turning the camera never rebuilds). Each face
is a quadtree of launch cells in units of `UNIT = 4096` per face side. The base level is 3 (8×8 a face); the deepest
is 8, and the edge or ring depth 9.

Each build is a sequence of waves, one per level:

1. `wavefront_need.comp`: every cell of the wave inserts the launch keys of its corners, edge midpoints and centre
   into the ray hash. New keys get a ray slot and go on the trace list.
2. `wavefront_trace.comp`: marches each listed ray exactly, records its crossings, and carries its Jacobi fields.
3. `wavefront_judge.comp`: decides for each cell whether it's a leaf or splits into four for the next wave.

### Rays and crossings

Each ray is marched from the camera (`WaveOrigin`, 0 for a full build) until one of these happens: it leaves past
the reach heading out; it's captured (a horizon, non-finite values, or one block past where it's doomed: `pastDoom`);
it winds past `orders`·π round a source (default 3: orders 0–2 are kept); or it runs out of steps.

It carries **Jacobi fields by launch**, its derivatives along the cell's a and b axes. Their starts come from central
differences of `lensMarchStart`. They're carried with Heun, using one Hessian per step at the step's end. The next
step's first stage (k1) is kept, not the three Hessian matrices, to save registers. Camera Jacobi fields (derivatives
by the camera's position, three more columns) exist but are compiled out by default (`WAVE_CAMERA_FIELDS`).

**Crossings:** 32 log-spaced spheres round the camera, from `NEAR = 0.5` to the reach. On each step that crosses a
sphere, the crossing is placed on the step's cubic (its ends and headings) by Newton. A ray has at most 63 crossings;
its last slot holds the place it was marched from.

Each crossing is 11 words:

- its direction (octahedral, 2 floats);
- its derivatives by a and b (half floats, in the tangent basis);
- meta: sphere (bits 0–5), way out or in (bit 6), order from winding (bits 8–9), ordinal (bits 12–17);
- its heading (snorm octahedral);
- its camera derivative (3×3 halves; zero when compiled out).

The ray's head holds its key, crossing count, end (bit 0 captured; the high 16 bits its strength as a half float) and
winding.

### Judge rules (all source-agnostic)

A cell splits if any of these holds:

- **Hermite misfit:** the misfit of the cubic Hermite patch (built from the corners' crossings and derivatives) at the
  cell centre and edge midpoints exceeds `tolerancePx`, measured through the cell's Jacobian. This is matched per
  crossing on sphere and way only (`WAVE_MATCH = 0x7F`), nearest in sequence.
- **Pinch:** a caustic pinch (Jacobian stretch > 50) is skipped, except for light winding past π.
- **Ring:** winding > π deepens the cell to the edge depth.
- **Capture:** the corners disagree about capture, or the 12 lattice neighbours' capture disagrees.
- A divergence rule exists but is off.

## 5. The index and the search

### Index (`wavefront_index.comp`, `wavefront_lookup.glsl`)

One invocation per leaf and corner-00 crossing. Each piece of light between two consecutive spheres (all four
corners must have the crossing) becomes a row in the piece table (`wavePieces`). It's then listed in a multi-level
bucket hash keyed by (grid level ≤ 9, face, u, v, sphere interval). The grid level is chosen from the piece's spread,
so fine and coarse pieces each take a handful of buckets.

Each entry carries a cap: its centre (oct snorm16) and its radius as a chord, not a cosine. The cosine of a fine cap
rounds to 1 in floats. The footprint comes from 27 points per piece: corners, edge midpoints and centre on both
spheres and halfway between, grown by the patch bulge and the curve. Pieces spread over half a face count as torn
and are dropped. Each piece reserves its entries with one atomicAdd.

### Probe (`wavefront_probe.comp`): the full search

For a world point: its sphere interval and direction, then every bucket level from 9 down to 0. For each entry:

1. the cap test;
2. the quad the corners' light makes at the point's distance;
3. a 2D inversion on the patch for a start;
4. 3D Newton on the light between the spheres (`waveSolveBetween`, with up to 8 hops into neighbouring leaves).

Up to 8 images per point, merged within `same` radians. The output per point is a header (count) and the images
(launch, order + 4·way), then the tracks (leaf, uv, t, crossing), then the turns. The probe is slow, about
65–380 µs a point. It always runs in budgeted chunks, because one dispatch would exceed the driver's limit.

Accuracy, lone hole, 70.7k points on true light paths:

| | median | 99% | no image within 20 px |
|---|---|---|---|
| order 0 | 0.086 px | 0.85 px | ~900 |
| order 1 | 0.033 px | 0.84 px | ~5.5k of 14.4k: the probe misses many order-1 images, mostly at the shadow edge |

## 6. Coherence: the polish (`wavefront_polish.comp`)

Per frame, each point's images are re-solved from last frame's, with no search. Starting points:

| `WavePolishCarry` | start |
|---|---|
| 1 | the deflection carried over the camera's move |
| 0 | a launch given by the caller |
| 2 | the image's cached track (same build only) |

With **prediction**, each image stores its turn: its deflection now minus then, with w the point's direction move.
The next start adds turn × (move now / move then), which also handles the camera stopping.

The polish runs in **three stages**, so the few failures don't hold up the many successes (a SIMD group waits on its
slowest lane):

1. Every image is tried in its own leaf only. Failures are listed.
2. One invocation per (failure, neighbouring leaf in rings of 8 at one and two cell widths), nearest kept by atomicMin.
3. The best is solved again and written.

**Slots are stable:** an image keeps its slot from frame to frame (a renderer can follow it), a lost one leaves a hole
(w = −1), and holes close at the next frame.

Result: 35 ms a frame for 70k points and 210k images on the Iris Xe (about 160 ns an image), 1.0 leaf and 2.2 Newton
steps per image. With a rebuild every frame and polish alone, 94% of the search's images are kept after 8 frames.

## 7. Propagation and the background search (unfinished)

The full search is far too slow to run as a background trickle. **Propagation** is stage 3 of the polish
(`WavePolishStage 3`, enabled by passing `neighbours` to `polish`). For each point, a neighbour's image with an order
and way the point has fewer of is tried from the neighbour's deflection carried over (and/or its launch,
`propagateStarts`), solved in that leaf, and added if new. Images within `same`, or of the same label within
`sameLabel`, count as one. Neighbours are 8 per point, stored after the points in the points buffer (the 16
storage-block limit).

Findings so far:

- With propagation, a moving camera keeps 221k images at frame 8 against a fresh search's 224k (98.7%; 94% without).
- Duplicates were the trap: demagnified images near the ring have launches several px apart that all pass the point,
  so a 2 px merge let counts run away (394k). Merging same-label images within 0.02 rad fixes the counts, but
  recovery after knocking out 30% of the images became poor.
- It's costly: 70–250 ms, mostly candidates tried and rejected.
- **Open question:** how many of the extra images were real. A hit-rate metric against each test point's true launch
  (`hits` in `LensWavefrontTest`) was written but not yet run. Run it first.

## 8. Camera motion without a rebuild (failed experiments)

These are kept in code behind settings, not used.

- **Camera derivatives** (`WAVE_CAMERA_FIELDS`, `WaveCameraShift`): crossings are corrected to the moved camera to
  first order, then slid exactly onto the new sphere. Accurate (0.02–0.24 px) except for light within about 6 blocks
  of the hole beyond it (photon-orbit light, 50–500 px). Polishing on a kept build is not good enough there.
- **Partial re-march** (`update`, `wavefront_stale.comp`): re-march rays whose strength × drift is large. Nearly all
  rays near the hole are stale, so it's no better than a rebuild.
- **Rolling rebuild** (`roll`): a quarter of the rays re-marched each frame. The 90th percentile degrades to
  60–100 px over 8 frames.
- **Retrace with the tree kept** (`retrace`): fine, but costs as much as a build.

Conclusion: rebuild every frame (or every few frames on weak GPUs) and polish.

## 9. Performance (Iris Xe, lone hole, 70k points)

Default settings: tolerance 1 px, edge depth 9, step tolerance 1e-3, 32 spheres.

| stage | time | notes |
|---|---|---|
| build | 85–110 ms (~37–40k rays) | Whole dispatches. Each early wave costs about 10 ms at least: each march step is expensive (the longest march is only ~54 steps). |
| index | 20–30 ms | |
| polish | ~35 ms | without propagation |
| frame | ~145–160 ms (6–7 fps) | |

On a desktop GPU about 15× faster, a frame would be roughly 10–15 ms. That is an estimate; it has not been measured.

What helped:

- Whole dispatches instead of budgeted chunks: each chunk waited on its slowest invocation, 3–6×.
- Step tolerance 2e-4 → 1e-3, with the same accuracy.
- Index fixes: corner-00 invocations only, faces collected before projecting (was 27×27), one atomic per piece.
- Polish prediction and stages: 470 → 35 ms.
- Compiling the camera fields out: 32.8k → 24.4k trace instructions.

What didn't help:

- 16 spheres: 20% faster, 5× more points over 1 px.
- Base level 5.
- Winding cap.
- The directional Hessian.
- Looped and lower-order integrators.

**The limit is register spilling, not arithmetic.** By operation count the build would take about 5 ms.
`INTEL_DEBUG=cs` shows the trace at 546:996 spills:fills at SIMD8 (128 registers). Without crossing detection it's 68
spills; without the Jacobi carry, 78: the two together overflow. The polish (1750 spills) and the probe (677) spill
too. Desktop GPUs have about twice the registers per thread, so it should hurt them less. Moving crossing detection to
its own pass needs about 17 words per crossing step stored (about 350 MB at 82k rays), so that wasn't done.

## 10. Testing and debugging

- **The client gametest `lensWavefront`** (`gametest/LensWavefrontTest.kt`). Scenes are a lone hole and spin 0.9;
  `-Drelativity.gate=lone_hole` picks one. It builds, scores the probe against `LightTruth` per order, then runs the
  coherence sections. `-Drelativity.waveFramesOnly=1` runs only the per-frame rebuild + polish loop, the knock-out
  propagation test, and the A/B timings.
- **Run** through the client gametest runner with test names as arguments (not gradle flags). Run one client at a
  time; check for a live client first.
- **Offline shader check:** glslangValidator on the constants, `physics-core/build/generated-fields.glsl`,
  `march.glsl`, `wavefront.glsl`, (for index, probe and polish) `wavefront_lookup.glsl`, then the `.comp`. Mesa
  rejects reserved words that glslang accepts (`packed`, `sample`, `patch`, …).
- **A/B within one run:** `-Drelativity.waveAB=name=value` (orders, stepTolerance, chunked, hessian). Interleaved
  builds; this machine's heat swings timings ±40% from run to run.
- **Per-pass times:** `-Drelativity.waveProfile` waits after each pass. GPU timestamp queries are useless on this
  Mesa.
- **Register reports:** run with `INTEL_DEBUG=cs`; the compiler's stats land in the runner's stderr. Shader order:
  need, trace, judge, index, probe, polish, stale. `-Drelativity.waveSpillProbe` adds trace variants with parts cut
  out (`WAVE_CUT` 1 crossings, 2 Jacobi, 3 windings).
- **Desktop lag:** whole dispatches can lag the desktop on the Iris Xe; `-Drelativity.waveChunked=true` brings back
  the budgeted chunks.
- **Clocks:** the laptop's EC sometimes asserts PROCHOT (400 MHz). Check clocks before trusting timings.

## 11. Settings (system properties, `LensWavefront`)

| property | default | meaning |
|---|---|---|
| `relativity.waveTolerance` | 1.0 | judge tolerance, px |
| `relativity.waveEdge` | 9 | edge or ring depth |
| `relativity.waveDeepest` | 8 | deepest level otherwise |
| `relativity.waveBase` | 3 | first level |
| `relativity.waveSpheres` | 32 | crossing spheres (≤ 63) |
| `relativity.waveStepTolerance` | 1e-3 | march error tolerance |
| `relativity.waveOrders` | 3 | winding cap, half turns |
| `relativity.waveRays` | 81920 | ray pool |
| `relativity.waveChunked` | false | budgeted chunks |
| `relativity.waveCameraFields` | false | camera Jacobi fields (compiled in) |
| `relativity.waveDirectional` | false | directional-Hessian carry (compiled in) |
| `relativity.waveIntegrator` | 0 | 0 DP45, 1 DP45 looped, 2 BS32 (compiled in) |
| `relativity.wavePolishRing` | 16 | neighbour leaves for failed images |
| `relativity.wavePredict` | true | deflection prediction |
| `relativity.wavePropagate` | 2 | propagation starts: 0 deflection, 1 launch, 2 both |
| `relativity.wavePropagateNeighbours` | 8 | neighbours tried |
| `relativity.waveSameLabel` | 0.02 | radians: same-label images merged in propagation |

## 12. How to proceed

When lensing resumes, roughly in this order:

1. **Settle propagation** with the hit-rate metric (section 7). Decide the merge rule and the cost budget, possibly
   propagating a rotating fraction of points per frame. Add a trickle of the full search for points with no
   neighbours (new geometry).
2. **Spin 0.9** has not been re-run since crossings and the polish; check the pool and accuracy there.
3. **Replace `LensTable`** with the wavefront. Remove `LensTable.kt`, `table.comp` and `LensTableTest`; ask about a
   restore commit first.
4. **Drawing:** a per-vertex image cache fed by the polish (stable slots), vertices moved to image 0, extra images as
   copies, GPU tessellation where light bends, post pass for sky and shadow. Hooks into vanilla, Sodium, Flywheel and
   Iris: see v1 at `a7541d3`.
5. **Register pressure**, if a desktop GPU still struggles: a separate crossing pass with compact storage, or fewer
   live values in the polish solve.
6. **Measure on a desktop GPU** (a tester), log stage times, and confirm the 15× estimate.
7. Later: DH/Voxy compatibility, the merger teaser, entity physics on the compiled fields (planned separately).

## 13. Files

| file | role |
|---|---|
| `src/main/kotlin/.../client/lens/LensWavefront.kt` | build, index, probe, polish, roll/update/retrace, settings |
| `src/main/resources/.../shaders/lens/march.glsl` | the march, integrators |
| `wavefront.glsl` | buffers, keys, hash, crossings, patches |
| `wavefront_need.comp`, `wavefront_trace.comp`, `wavefront_judge.comp` | the build's waves |
| `wavefront_index.comp`, `wavefront_lookup.glsl` | the index, the solve between spheres |
| `wavefront_probe.comp`, `wavefront_polish.comp`, `wavefront_stale.comp` | search, polish and propagation, staleness |
| `src/main/kotlin/.../gametest/LensWavefrontTest.kt` | the client gametest |
| `physics-core/.../compile/` | field compiler (ExpressionGraph, FieldCompiler, FieldGlsl, Program) |
| `physics-core/src/test/.../WavefrontPrototypeTest.kt`, `Eikonal*Test.kt` | CPU prototypes |
| `src/main/kotlin/.../spacetime/FieldSource.kt`, the source files beside it | sources and kinds |
| `client/lens/LensTable.kt`, `shaders/lens/table.comp` | the older cube table (to be replaced) |
