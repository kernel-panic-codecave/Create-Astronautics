# The stylized lens

Status, 2026-12-01: **the default way spacetime's sources are drawn.** The real lens (the wavefront, `lens-wavefront.md`)
is the optional mode for strong GPUs; choosing it shows the stylized lens.

Setting: `RelativityConfig.Client.Render.lensMode`: `OFF`, `STYLIZED` (default), `REAL`.

## Idea

Every source kind has a look: closed-form shapes and bends, nothing marched. One Veil post pass over the finished frame
(`pinwheel/post/stylized_lens.json`, `stylized_lens.fsh`) draws them all, a few formulas a pixel, so it runs on any GPU.

Each pixel's light is a straight line from the eye (the camera, moved by view bobbing), bent once where it passes
nearest each source (thin-lens style), sources taken in the order the line meets them. Light that meets what the frame
shows before a source's nearest picks up only the share of its bend it has built up by then (a mass's 1/r build-up, a
wormhole flare's 1/h²), pivoted where half that share is built up: so there's no edge where the frame crosses a source's
nearest. Bent light is followed to what it meets: walked along the frame's own depth (marched, then halved in on the
crossing, as screen-space reflections are), and where it leaves the screen, along a capture of what's round the source.

## Captures

`LensCaptures` keeps what's round the nearest two wormhole mouths in view (and round each one's twin, in any loaded
level) and round the nearest black hole: six 90° faces, colour and depth, drawn by Immersive Portals
(`GuiPortalRendering`) from the source's centre, two faces a frame each, copied into an atlas (3 × 2 faces). A face's
side is the window's lesser side, so captures are as sharp as the frame. Depth lets light from anywhere near the source
find what it meets (parallax), not only light from the centre; sky is looked up by direction. A hole in the ground is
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

## Kinds and their looks

| Kind | Look |
|---|---|
| Black hole | Shadow: Bardeen's Kerr edge (`physics-core` `KerrShadow`), 32 radii round its centre. Bending: Schwarzschild's, exactly (`SchwarzschildDeflection`, a table plus the edge's −ln(1 − u) in closed form), at the impact parameter shifted by how far that side's Kerr edge is from Schwarzschild's: so it runs up without limit at each side's own edge and is 4M/b far out, smooth throughout. Disk: the line before the bend meets the near side, the line after it the far side (the hat over the top, the image under the bottom, the photon ring). Thin-disk temperatures (`ThinDisk.flux`), Keplerian Doppler and gravitational shift, beaming g⁴; schemes realistic, movie, custom. Inner edge the ISCO, outer 4 ISCO and at least 15 M. |
| Mass | Weak bending 4M/b, softened, either sign. |
| Wormhole mouth, seen through | An Ellis throat all the way out (`physics-core` `Throat`): light's whole sweep Ψ(h) tabled (`LensCaptures.table`, out to 32 throats; π + π/(4x²) past that), plus the tunnel's own in closed form. Passing outside the mouth's sphere R, bent by Ψ − π at its nearest; meeting the sphere, carried straight in, round the centre by Ψ − 2 asin(h/R), straight out: so the bend matches at the sphere, no edge. Through (h < b₀): out of the twin's opposite side, read from the twin's capture. Turned back: out of this mouth, read from the frame where that shows, else this mouth's capture. |
| Wormhole mouth, not seen through | (Beyond the nearest two.) Ellis bending (π/2)((1 − a²/b²)^-½ − 1), held under 3π/4; inside the pass radius, Immersive Portals' far side as drawn. |
| Warp bubble | Ray–ellipsoid in its unit-sphere frame: wall glow growing to its outline and fading past it, blue ahead and red behind by its speed, a slight bend inside. |
| Warp / Krasnikov tube | Each stretch a capsule: the same wall glow (cyan, violet), a slight bend. |

## Code

| file | role |
|---|---|
| `client/lens/look/SourceLooks.kt` | `SourceLook` (a kind's look) and its registry; a mod adds a kind's look here |
| `client/lens/look/LensScene.kt` | the primitives a frame's sources become: holes, masses, mouths, bubbles, tube segments |
| `client/lens/look/HoleLooks.kt`, `WarpLooks.kt` | the built-in looks |
| `client/lens/look/StylizedLens.kt` | the pipeline on and off, the scene and captures uploaded (nearest of each, `MAX_*`) |
| `client/lens/capture/LensCaptures.kt` | the captures round mouths and the nearest hole; the throat's light table |
| `mixin/client/CaptureProjectionMixin`, `CaptureCameraMixin` | a capture's square 90° projection; the camera put back after each |
| `pinwheel/shaders/program/stylized_lens.fsh` | the pass |
| `gametest/StylizedLensClientTest.kt` | `stylizedLens` (shadow, Kerr asymmetry, disk), `stylizedSources` (mouths seen through, close mouths, bubble, tube), `lensFollowsMovement` (the lens stays put while the camera moves) |
| `gametest/ThroatClientTest.kt` | `throughTheThroat` (a player through), `inThroatView` (up the throat the Nether round B, down it what's round A), `captureFaces` (each face where the lens reads it) |

## Notes

- Veil's shader preprocessor mangles ternaries with parentheses in them (`(a > b ? x : y)`): the driver then reports a
  relational on a non-scalar. Write such choices as `if`s; the shader has none. Check offline with glslangValidator (a
  stand-in `VeilCamera` block in front of the file); it checks the file as written, not as Veil hands it on.
- Veil 4.3.2's `ShaderUniformImpl.setVectors` has its change test backwards: it uploads only when some vector is
  unchanged, so when all of them change (every source's position while the camera moves) nothing is sent.
  `StylizedLens.setVec4s` calls it twice; every vec4 array uniform goes through it.
- Immersive Portals renders each capture face at the window's size whatever its target, and leaves the game's camera
  at the capture's place: faces are blitted down into their tiles, and `CaptureCameraMixin` puts the camera back.
- Limits: it's screen space plus captures from each source's centre, so what's hidden from both (behind a pillar beside
  a mouth, say) can't be shown. Light turned more than 0.3 rad is no longer held to what the frame shows along its
  first line.
