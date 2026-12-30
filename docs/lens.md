# The lens

Status, 2026-12-02: **how spacetime's sources are drawn.** Each source's look is meant to be its exact solution
(tabulated per kind from physics-core); the built-in modules get there kind by kind. The earlier wavefront solver
(light marched through the whole field on the GPU) is gone; its history is in git.

Setting: `AstronauticsConfig.Client.Render.lensMode`: `OFF`; `REAL`, light as it really is; `STYLIZED` (default), that
and touches that aren't strictly real (warp walls' glow: `LensStylized` in the shader).

## Idea

Each kind of source has a module (`LensModule`): GLSL that answers, for one of its sources alone, what that source
makes of a pixel's line of sight, and the data it packs for each source. One Veil post pass over the finished frame
(`pinwheel/post/lens.json`, `lens.fsh`) runs every module's answer for every source in view, a few
formulas a pixel, so it runs on any GPU.

A module answers through a few calls (`lens_core.glsl`):

| call | meaning |
|---|---|
| `lensBend(ray, toward, angle, at)` | the line of sight turned by `angle` toward `toward`, as at `at` |
| `lensCapture(ray, at)` | light falls in `at` along it: black |
| `lensView(ray, colour, at)` | the source shows something else there (a mouth seen into) |
| `lensKeep(ray, at)` | left as the frame drew it (Immersive Portals' far side) |
| `lensEmit(ray, colour, cover, at)` | light in front (a disk), covering what's behind |
| `lensGlow(ray, colour)` | light added (a wall seen edge-on) |

The pass adds the turns as rotation vectors: exact for a source alone, and to first order where several overlap, as
weak fields add. It stops at the nearest capture, view or kept place; otherwise it follows the turned light, from where
the turns were taken (weighted by size), to what it meets: walked along the frame's own depth (marched, then halved in
on the crossing, as screen-space reflections are), and where it leaves the screen, along a capture of what's round a
source. Then the light in front, farthest first.

Light that meets what the frame shows before a source's nearest picks up only the share of its bend it has built up by
then (a mass's 1/r build-up, a wormhole flare's 1/h²), pivoted where half that share is built up: so there's no edge
where the frame crosses a source's nearest.

Each module's answers are to be its source's exact solution, alone (tabulated from physics-core per kind); the built-in
ones start from the closed forms below and move to exact tables kind by kind.

## Modules

A module is a `LensModule` registered with `LensModules` (a mod adds a kind's look this way; nothing in the pass is per
kind):

- `solver`: its GLSL file, `assets/<namespace>/lens_modules/<path>.glsl`, defining `void <path>_solve(int at, int
  globals, inout LensRay ray)`: `at` its source's record, `globals` its frame-wide data, both read with `lensData` and
  `lensVec3`. Kinds alike may share one (warp and Krasnikov tubes share `tube`).
- `pack(data, context, out)`: its source's record, or null if it isn't drawn (out of reach, too faint); with how far it
  is (the nearest `most` are drawn) and, optionally, where what's round it is worth capturing (light turned off the
  screen near it is read from there: a hole asks).
- `globals` and `packGlobals`: frame-wide floats (the hole's disk scheme and colours, the gas's clock).
- `prelude`: GLSL ahead of its solver (constant tables: the hole's bend, the throat's sweep).

The data is one float texture (`LensData`, 1024 a row): two floats a module (where its records' index is, how many),
each module's globals, then each module's index and records. The GLSL (Veil's `astronautics:lens_modules`,
served by `VeilGeneratedIncludeMixin`) is `lens_core` (included by it), every prelude and solver once, and
`lensSolveAll`, which runs them.

## Captures

`LensCaptures` keeps what's round the camera (taken again once it's moved a block), what's round the nearest two wormhole mouths in view (and round each one's twin, in any loaded
level) and round the nearest black hole: six 90° faces, colour and depth, drawn by Immersive Portals
(`GuiPortalRendering`) from the source's centre, two faces a frame each, copied into an atlas (3 × 2 faces). A face's
side is the window's lesser side, so captures are as sharp as the frame. Light turned off the screen is read from the capture nearest where it was turned: near the camera, the camera's
own. Depth lets light from anywhere near a capture's centre find what it meets (parallax), not only light from the
centre; sky is looked up by direction. A hole in the ground is
captured from the first open block above it.

While the lens draws a mouth from outside, Immersive Portals leaves that portal out of the frame
(`WormholePortal.isVisible`), so the frame holds what's behind it; from inside the mouth, Immersive Portals' own view.

## From in a throat

A wormhole's throat is its own dimension (`throat/Throats`, laid out by `ThroatSpace`: two square planes, mouth A's
and B's, the throat's length apart; a place across them a direction round the throat by the octahedral map). There,
nothing past what's in the throat itself is drawn by the frame: every sky pixel is the light from round the mouths
(`throatLook`). Its line of sight's part across the planes is sin α, its angle from the throat's axis; it heads toward
B if it's going up, toward A if down. `LensCaptures.throatTable` (64 depths l by 128 values of sin α, `Throat.trace`
from l toward B; light toward A is the same turned end for end) says where it ends, through or turned back, and how
far it sweeps round the throat. It comes out along the camera's direction round the throat (`ThroatSpace.frame`) swept
that far toward where the line of sight leads across, out of B as it is and out of A turned end for end (as
`ThroatSpace.leave` carries things), read from that mouth's capture. Looking up the throat shows what's round B,
down it what's round A, and across it light wound round the throat many times, toward a horizon where it circles
for ever. The server keeps both mouths' surroundings loaded for a player in a throat (`Throats.watch`), and the
throat has no edge portals: the lens is its view.

## The built-in modules

| Kind | Look |
|---|---|
| Black hole | Shadow: Bardeen's Kerr edge (`physics-core` `KerrShadow`), 32 radii round its centre; light's impact parameter a static camera's, b = r sin ψ / √(1 − 2M/r) (so the shadow's as seen from where you are). Turn: Schwarzschild's, exactly, from the camera to far off (`SchwarzschildView`: the whole sweep, less the camera's part when heading in, less a straight line's), for a spinning hole at the impact parameter shifted by how far that side's Kerr edge is from Schwarzschild's (fully by the edge, fading as (b_c / b)² away from it, as spin's part of the bend does), its straight line taken at the shifted impact parameter too. From tables: the bend far off to far off and where light turns, constants; the camera's part, a 96 × 96 texture; within 5·10⁻⁴ rad of the exact everywhere, from 4M out (`SchwarzschildViewTest`, against the orbit stepped). Disk: the line before the bend meets the near side, the line after it the far side (the hat over the top, the image under the bottom, the photon ring). Thin-disk temperatures (`ThinDisk.flux`), Keplerian Doppler and gravitational shift, beaming g⁴; schemes realistic, movie, custom. Inner edge the ISCO, outer 4 ISCO and at least 15 M. |
| Mass | Weak bending 4M/b, softened, either sign. |
| Black hole, far off | Light passing it wider than 200 M (Kerr's sums run past a float's digits there), and all of it past 5000 horizons: 4M/b (1 + 15π M/16 b). Out in space (`SkyLenses`) one's put no farther than 100,000 blocks off and shrunk alike, so the numbers stay small; its disk a point of light from some 300 horizons, its jets thin cones (`lens_common/beam`). |
| Neutron star | (`compact`) Light bent by Schwarzschild's round it, its surface met along the bent line, so more than half of it's seen; its hot poles, a pulsar's beams, a magnetar's loops and flare. |
| In a natural wormhole's throat | As in a placed one's (below), but where the camera is comes from the frame's way through (`space/Passage`), and what's round the ends from two empty frames by them. |
| Wormhole mouth, seen through | An Ellis throat all the way out (`physics-core` `Throat`): light's whole sweep Ψ(h) tabled (`LensCaptures.table`, out to 32 throats; π + π/(4x²) past that), plus the tunnel's own in closed form. Passing outside the mouth's sphere R, bent by Ψ − π at its nearest; meeting the sphere, carried straight in, round the centre by Ψ − 2 asin(h/R), straight out: so the bend matches at the sphere, no edge. Through (h < b₀): out of the twin's opposite side, read from the twin's capture. Turned back: out of this mouth, read from the frame where that shows, else this mouth's capture. |
| Wormhole mouth, not seen through | (Beyond the nearest two.) Ellis bending (π/2)((1 − a²/b²)^-½ − 1), held under 3π/4; inside the pass radius, Immersive Portals' far side as drawn. |
| Tear (the End's) | (`rift`) A solid, craggy ball with branches every way, in flat facets, kept as a solid texture of how far inside it each place round it is (`physics-core` `Rift`), and what's seen in at its faces followed, pixel by pixel, through its jagged throat (`RiftThroat`, `RiftFall`: the shape blurred is a second solid texture, its knots uniforms), a 36th of its reach a step, back onto the sheet each and its way tipped over with it (as if it had met the one fold in the step where it did), to whichever end it comes out of (that end's capture). From in the throat that's the whole view (`InThroat` 2, `LensCaptures.riftView`), as it is from the moment the camera's in at a face, before the server's moved it. Light along its outline as it's seen from where the eye is, and nowhere else (a line of sight's nearest it ever comes to its face, in or out), so from every side it's a crack, another from each. It's laid over all that's bent: never bent itself, nor seen through the throat. Light passing by is drawn in to its nearest face step by step along its bent way, as by a mass spread all through it, so what's straight behind it is seen in an Einstein ring that follows its outline, and the sky over again inside that (the lens on). Tendrils of purple light wave out of it, by its outline and never across it, their joints worked out each frame (`RiftModule.Tendril`), light running out along them. It's solved in a stage of its own ahead of the pass (`LensModule.apart`, `lens_apart.fsh`), which takes up its answer: following light that far in among all the other modules cost over ten times as much. So light another source has sent on (out of a mouth) doesn't see it. Drawn with the lens off too. |
| Warp bubble | Ray–ellipsoid in its unit-sphere frame: wall glow growing to its outline and fading past it, blue ahead and red behind by its speed, a slight bend inside. |
| Warp / Krasnikov tube | Each stretch a capsule: the same wall glow (cyan, violet), a slight bend. |

## Code

| file | role |
|---|---|
| `client/lens/look/LensModule.kt` | `LensModule` (a kind's module), `LensModules` (the registry, the data, the GLSL), `LensContext`, `LensPacker` |
| `client/lens/look/HoleModules.kt`, `MouthModule.kt`, `WarpModules.kt` | the built-in modules |
| `lens_modules/*.glsl` | their solvers: `hole`, `compact`, `mass`, `mouth`, `bubble`, `tube` |
| `client/lens/look/Lens.kt` | the pipeline on and off; the data, captures and throat view uploaded each frame |
| `client/lens/capture/LensCaptures.kt` | the captures round mouths and the nearest hole; the throat's light table |
| `mixin/client/CaptureProjectionMixin`, `CaptureCameraMixin` | a capture's square 90° projection; the camera put back after each |
| `pinwheel/shaders/include/lens_core.glsl` | what modules use: the frame, captures, shares, frame and capture traces, `LensRay` and its calls |
| `pinwheel/shaders/program/lens.fsh` | the pass: the modules' answers added up; the view from in a throat |
| `gametest/LensClientTest.kt` | `lensHoles` (shadow, Kerr asymmetry, disk), `lensSources` (mouths seen through, close mouths, bubble, tube), `lensFollowsMovement` (the lens stays put while the camera moves) |
| `gametest/ThroatClientTest.kt` | `throughTheThroat` (a player through), `seamlessCrossing`, `inThroatView` (up the throat the Nether round B, down it what's round A), `captureFaces` (each face where the lens reads it) |

## Notes

- Veil re-prints shaders, and its printer drops the semicolon after a lone `i--;` or `i++;` (in a `for` header they're
  fine): write `i -= 1;`. It also puts every include ahead of the shader's body, whatever the order they're written in,
  and an include's own includes ahead of it: so `lens_modules` includes `lens_core`, not the pass. And it flattens bare
  `{ }` blocks: names declared in two of them in one function collide.
- Veil's shader preprocessor mangles ternaries with parentheses in them (`(a > b ? x : y)`): the driver then reports a
  relational on a non-scalar. Write such choices as `if`s; the shader has none. Check offline with glslangValidator (a
  stand-in `VeilCamera` block in front of the file); it checks the file as written, not as Veil hands it on.
- Veil 4.3.2's `ShaderUniformImpl.setVectors` has its change test backwards: it uploads only when some vector is
  unchanged, so when all of them change (every source's position while the camera moves) nothing is sent.
  `Lens.setVec4s` calls it twice; every vec4 array uniform goes through it.
- Immersive Portals renders each capture face at the window's size whatever its target, and leaves the game's camera
  at the capture's place: faces are blitted down into their tiles, and `CaptureCameraMixin` puts the camera back.
- Limits: it's screen space plus captures from each source's centre, so what's hidden from both (behind a pillar beside
  a mouth, say) can't be shown. Light turned more than 0.3 rad is no longer held to what the frame shows along its
  first line.
