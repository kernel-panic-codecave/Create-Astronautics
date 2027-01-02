# Space: scales, frames and motion (design)

How a star system is laid out for play, how ships move through it, and the constraints that decided it. Draft for
review: numbers are defaults, tunable in config, and checked by tests once built.

## Constraints

- **Speeds.** Mach 1 is 64 blocks/s (what the physics step follows smoothly); light is 256 times that, 16 384
  blocks/s. Flight in air is subsonic to a few Mach; orbits should be faster than flight in air; relativity is for warp.
- **Cells.** A system's boundary is an unscaled sphere in its star's cell, so a system fits inside its cell.
- **One scale.** Handovers between dimensions are unscaled (a block is a block, a second a second, either side):
  Immersive Portals' scaled portals don't carry ships, and big ratios leak buffers.
- **30 million blocks.** The world border, and the server's clamp on player movement (±3·10⁷), bound a dimension. A
  system fits within it round its star.
- **Physics precision.** Sable's Rapier (and IP: Aeronautics') is 32-bit, and worse than its precision suggests: far
  from a dimension's origin a ship stops moving at all, its velocity there but its position frozen (measured: 20
  blocks/s stops between 500 000 and 550 000 blocks out, 1 block/s by 250 000). Sable only ever runs near an origin.

## The system's scale

**Real proportions** (built; the compressed layout below it is kept for the record). Everything physical's in true-size
frames (Frames), so a system's own level is only a map: data, its grid as coarse as wanted, and nothing's compressed. What's seen of it is drawn at its true direction and size (Globes: in scaled space), wherever the map's.

| Quantity | Rule | Earth / Sol |
|---|---|---|
| Grid | A system's map: 250 000 true blocks a block, the same for every system; a map's data, so a wide system's numbers are only bigger (none compressed) | Earth's globe ~10 blocks across, 1 AU ~120 000 |
| Distances, radii, masses | True | 1 AU 1.5·10¹¹ m; Earth's radius its surface's width over 2π (1 273 000) |
| Low orbit, ground | Earth's surface gravity real, 9.81 (the rule its pull's set by, its surface's size the game's): low orbit √(g R); others as their true masses and radii; Earth's ground 250 blocks a second at its equator (its day) | Earth ~3 500; Moon ~750 |
| Planets round their star | As real against low orbit (Earth's 3.8 times) | Earth ~3 800 true blocks a second |
| Spheres of influence | Laplace's, true: where one outgrows the ±14·10⁶ room at true size, a body's own map (a coarse grid) out to it, holding its moons'; a giant's always a map | Earth's 145 radii (a map 13 true blocks a block), the Moon (60 out) inside |
| Near a planet | A true-size sphere round a body with ground (none round a giant: low orbit there's flown in frames), its whole sphere of influence if that fits; else out to 12·10⁶ (some 9 Earth radii), drawn in short of any moon's orbit it would cut: the moons wholly inside it in it (crossed by sphere edges, both grids 1), the rest in the map | Earth's out to ~9 radii |
| Light | Real in space (3·10⁸ true blocks a second); impulse a share of it | 1 AU at a quarter of light: ~33 minutes; at 0.9, ~9 |

A frame crosses each boundary (cell ↔ system, system ↔ sphere of influence, a sphere's map ↔ its true-size near
sphere) by its grids' ratio and its body's motion: true size either side of each, nothing scaled but the maps' numbers.

**Procedural systems** follow the same rules; a survey test (ProceduralPlacesGameTest) lays out a few hundred round home
and checks every body's places. What the generator makes is held to what's real: a moon too near its planet (its own
sphere of influence under three of its radii: tides would tear it apart, and there'd be no orbiting it) is put out just
far enough, those after it going on out from there; and a moon's kept only inside half its planet's sphere of
influence (farther, it'd be the star's). Every draw's made in the same order whatever's kept, so the rest of a system
is the same either way.

**Cells** (between the stars) are one map for the whole galaxy at true scale: a cell's block is however many metres the
galaxy's layout gives (some 10¹⁰), the same in every cell, so their faces meet; a system's boundary is its true size in
it, often a few blocks: reached at warp.

The compressed layout (built, to be replaced):

One physical scale for a whole system, compressed KSP's way. Real ratios are kept where they can be, bent where the
30 million won't take them.

| Quantity | Rule | Earth / Sol |
|---|---|---|
| Distance | 200 000 blocks per AU within 1 AU; beyond, compressed (a power law, a^p) so the system (its boundary 1.5 times its farthest orbit) fits its cell: a system's boundary is an unscaled sphere in its star's cell, whose faces are ~2.3·10⁶ blocks out (fewer where stars are crowded) | 1 AU = 200 000; in a 2·10⁶ room (p ≈ 0.49, the Kuiper belt the farthest): Jupiter ~445 000, Neptune ~1 040 000 |
| Planet radius | Proportional to the true radius, Earth's 1 500 blocks | Earth 1 500; Jupiter ~16 800 |
| Surface gravity | Proportional to the true one, Earth's 32 blocks/s² (vanilla) | Earth 32 |
| Planet pull | GM = g R² (so in proportion to its true mass), at most a twentieth of its star's | Earth 7.2·10⁷ blocks³/s² |
| Low orbit | √(g R) | Earth ~220 blocks/s (Mach 3.4), a lap in ~43 s |
| Star pull | From its planets' orbital speed: at 1 AU twice Earth's low orbit's (GM = 4 g R per AU, per sun of mass) | Sun GM ≈ 3.8·10¹⁰; Earth ~440 blocks/s (Mach 7), a year in ~48 minutes |
| Star radius | Kept well outside its horizon (r_s = 2GM/c²): 20 r_s at least, inside its innermost orbit | Sun r_s ≈ 290 blocks; its globe ~5 700 |
| Sphere of influence | Laplace's, a (m/M)^⅖, at the play masses (a planet's at least 10 globes, a moon's 2: heavier where needed) | Earth ~16 000 blocks (11 radii) |
| Moons | In their true order and spacing (by log distance), from 3 globes out to half their planet's sphere of influence | Moon (409 blocks) at ~6 000 blocks (4 Earth radii; true: 60), a month in ~6 minutes |

The ladder this gives: flight in air subsonic to Mach 3; low orbit Mach 2–4; interplanetary orbits Mach 2–11
(compressed outer orbits are slower); light Mach 256. Planets are several hundred times heavier against their star than
real (Earth's sphere of influence has to hold a moon outside a 1 500-block globe), which only the rails' own Kepler
orbits don't feel: bodies don't pull on each other, they ride their orbits round their parents. Orbits' periods follow
from the scale (no separate clock): set by Earth's globe, its surface gravity and the distance scale.

**Relativity in a system.** At 1 AU the Sun's potential is about (v/c)², 7·10⁻⁴: orbits precess a little (Mercury's
visibly over many laps), clocks near the Sun run slow by 1 part in 20 at its surface. Real, and a light touch.

## The view across the planet ↔ space boundary

What's across a planet's boundary is seen through it: from the ground, space and what's in orbit; from orbit, the ground
under you; and crossed through it where the portal can carry what crosses (what you see is what you cross). Two portals:
- **The ceiling:** one rectangular portal over the whole surface (its 2:1 rectangle) at the top plane's height, facing
  down, meeting the edge portals (which reach up to it: the surface wraps right up to the plane).
- **The shell:** a sphere portal round the globe in its sphere of influence (SpherePortalShape, seen from outside).
- **Mapped by where you are:** a plane can't be mapped rigidly onto a sphere, but each client draws only its own view,
  so each portal's transform is set for the viewer, each frame, by the chart under the camera (GlobeChart: started at
  the true place, carried as it moves, so the map's poles are never near; the one Globes draws by): the tangent
  mapping there (the plane's east, north and up to the shell's; the camera's place to the shell's over it). At the
  true size the plane and the shell agree to a fraction of a block across a render distance; past it, fog, then the
  globe and its LOD. The server's chunk loading for each player through them asks the same, per player.
- **To go (spheres are maps: Frames):** the ceiling's view into a sphere level gives way to stand-ins of the frames
  over it, and its loader with it; sphere edges' portals go (frames change maps instead).
- **Built (SurfacePortals), view only so far: the ceiling.** Fused (drawn over the day's sky), aimed each frame and
  tick on a client, and for each player as the server works out what to send it (ChunkVisibilityMixin), which also
  sends what's across near the boundary out to the player's load distance (space: nothing to make). Known gap: things
  in a sphere of influence aren't sent to a player seeing them through it (its chunks are).
- **From orbit, the ground's LOD only.** No view through the shell: the planet turns under a sphere (Earth's equator
  250 blocks a second), so the ground under anything there slides by faster than it can be made, and loading it
  (Immersive Portals' through a portal, or ours) swamped the server. A sphere's ground is its globe's, and its LOD
  tiles' (phase 5), made from the surface's own generator; the real chunks start at the shell, the landing place
  warmed ahead. (A shell's view for what's near it, ships under the plane, may come back: only for one going with the
  ground.)
- **Crossing through them:** a player's crossing is its client's (Immersive Portals decides it there, by the transform
  it draws with: the chart under its camera), checked by the server against its own chart for that player
  (SurfaceCrossing keeps them); a loose thing's the server's, the portal answering for its own chart. What a portal
  can't carry is added at the crossing (Immersive Portals' teleport event): the ground's motion (spin), the frame's.
  Ships still cross by their own patches (invisible, where the portal shows across): Aeronautics' straddling takes one
  fixed transform a crossing.
- **A sphere of influence's edge** (built: SphereEdges) is a pair of scaled sphere portals (its two grids' ratio, 849 : 1
  round Earth) moving with its body, set each tick on the server and each client alike from the rails: Immersive
  Portals carries what crosses (a player by its client, a loose thing on the server), its place and velocity scaled
  (true units), uncapped, its body's own velocity taken off going in and put back going out (SphereEdgePortal, along
  the level's axes, whatever a player's frame). A ship's moved in one step by Aeronautics' own move
  (IPSableBridge.moveThroughPortal: its riders, glue and contraptions with it), its velocity carried the same way and
  its path ahead loaded; Aeronautics' straddling never takes a scaled portal. Made as anything nears the edge, either
  side. Not drawn yet: the globes show what's across.
- **Space draws no terrain:** nothing's placed in space (ships are Sable's, drawn from their plots), so a space level's
  view area makes no chunk sections (SpaceViewAreaMixin): a view into space through a scaled portal costs nothing for
  its camera moving there a ratio's times faster. And space has no air (SpaceGravityMixin): no drag on ships, thrust
  its vacuum's.

## Grids: one physics in true units

Every level is a grid over the same world: its **scale** is how many true blocks (metres) one of its blocks spans. A
planet's surface and a rocky body's sphere of influence are 1 (true size: the crossing between them scales nothing); a
star system's is one value for the whole system (its compression, some 850); a gas giant's sphere is coarser (its
true size won't fit the room); space between the stars coarser still. Grid.scale(level) says which.
- **True units underneath:** a speed is true blocks a second whatever grid it's measured in (a ship going 1 000 in
  Earth's sphere goes some 1.2 of the system's blocks a second: the same speed, a coarser grid), so a ship leaving a
  planet is in a solar orbit beside it. The constants are true: light's and sound's speeds, thrust, the gravity rules;
  a level's own are the true ones over its scale (a thruster's push in the system's grid, its acceleration over its
  scale: a rocket's Δv the same in any grid).
- **Boundaries convert through it:** position, velocity and acceleration by the two grids' ratio, and the frame's own
  motion where it moves (a planet's along its orbit, out of its sphere).
- **Nested spheres of influence:** a body's sphere is inside its parent's (a moon's in its planet's, a planet's in its
  system), each its own grid: a full-size moon round a gas giant has a true-size sphere (its surface's crossing 1:1)
  inside the giant's coarse one, which is inside the system: patched conics, KSP's, level by level.
- **Sizes from the true ones:** a body's globe in a coarser grid is its true radius over that grid's scale; a sphere's
  at most some 12 000 000 true blocks across (the room), a planet that would reach farther with a smaller sphere (its
  moons packed closer), a body too big for its true size at scale 1 a coarser sphere.
- **Shown in true units:** speeds in metres a second and as a share of light's, heights in metres, whatever grid.

## Frames: where the physics happens

Everything in space is on Kepler rails, KSP's way: a body's or ship's orbit round whatever's sphere of influence it's in
(patched conics), kept in 64 bits, its place at any time in closed form. Sable only runs near a dimension's origin, so
ships are simulated in **local frames**:

- **A frame is a small dimension at true size (grid 1) centred on a group of ships and players,** falling freely on its
  own orbit through its system (or cell): the rails. Inside it Sable runs as on the ground, at full precision: flying,
  collisions, docking (a station is just a ship). Gravity mostly cancels (the frame falls with them); what's left, the
  tide GM·r/a³ across it, the field supplies.
- **Everything physical's at true size, always.** Nothing's ever in a system's own level: a ship or a player there would
  be its grid's scale too big (a 500-block capital ship 1 500 km long, longer than Earth's globe there), and shrinking a
  ship (Pym) past a block breaks it. A capital ship comes into Earth's orbit 500 blocks long beside a planet 1 270 000
  in radius.
- **Thrust moves the universe, not the ship** (Farnsworth's engines): a ship stays near its frame's origin; once it's
  far from it the frame's recentred under it (a shift, its orbit taking the difference, the ships' places relative to
  each other unchanged), so what moves is the frame's orbit, everything else drawn from it.
- **Frames merge** when they come within a few thousand blocks of each other (beyond render distance: whatever you can
  see up close is in your frame), and **split** when their ships drift apart.
- **With no player near, a ship needs no frame:** it's its orbit, data, loaded into a frame when someone comes near.
- **A body's sphere of influence is a map, not a level** (decided; replacing the true-size sphere levels): its
  origin on its body, its pull, its reach, the moons in it, like a system's or a cell's map. The only real levels are
  **surfaces and frames**. Anything over a planet's shell, hovering, climbing or in low orbit, is in a frame falling
  through its body's map, recentred as it goes: nothing physical ever crosses a level's chunks at the ground's 250 or
  low orbit's 3 500 blocks a second (which no chunk making keeps up with: a player over the shell in a sphere level
  waited for chunks, and chunks begun and dropped under a sliding view were left part-made, blocking the world from
  closing). Crossing into or out of a sphere of influence is the frame's orbit changing its map (reparented: its place
  and velocity, the body's added or taken off), nothing in it moving. A system's boundary's done the same way,
  however far out it is.
- **The shell is crossed between a surface and a frame:** up through the ceiling into a frame (one near, or a new one)
  over the place left, going as the ground went; down, a frame under the shell lands what's in it on the surface
  (BoundaryPatches for a ship straddling it as it lands).
- **Others** (in other frames) are drawn as stand-ins: points far off, at scale near, as globes are; never through a
  portal. From the ground the same: the ceiling shows the sky and the frames over it as stand-ins, nothing loaded
  across it.

The system's own dimension is a map: it holds the bodies' rails (and frames'), what the sky and globes are drawn from;
nothing physical's ever in it. Its grid's free (1 AU some 1 000 Earth radii, Neptune's orbit in its room).
Bodies pull only within their sphere of influence (the scale's spheres are sized for that); GR's 1 + 6Φ on orbits comes
back as their periapses' precession (Schwarzschild's closed form), clocks keep the field's.

## Relativity in frames

A frame falling freely is a local inertial frame (the equivalence principle): inside it physics is plain (Newton's,
Sable's), gravity gone; what's relativistic is between frames, in their orbits, in true units, where light's real.
- **A clock each, exact:** a frame's proper time runs √(1 − v²/c² − 2Φ/c²) of its map's, its speed and the potential
  where it is from its orbit in closed form: dilation over a long coast or an impulse leg integrated exactly, not tick
  by tick. All aboard keep its time (the clocks: ProperTimeHolder, ReferenceFrame).
- **Speeds added as they are:** a ship's thrust taken into its frame's orbit at a recentre goes in by relativistic
  addition, so nothing passes light; inside a frame speeds stay small.
- **Others seen as they were:** another frame's ships, drawn as stand-ins, where their light left them (LightDelay),
  aberrated, Doppler-shifted, contracted if they're fast.
- **Warp a frame's too:** its bubble's inside plain, the frame what goes past light, its clock the metric's.
At a light of 3·10⁸: orbits (a few thousand a second) are 10⁻⁵ of it, dilation a part in 10¹⁰; impulse at a quarter,
γ ≈ 1.03 (3% slow aboard: minutes over hours); at 0.9, 2.3.

## Motion: three regimes

1. **In a frame, near things:** Sable / Rapier, more substeps when something's fast (the configured substeps stay the
   nominal step that sets the speeds). In air (a planet's frame, low) drag and lift come in here.
2. **Coasting:** the orbit, exact; no frame needed with nobody near; time warp possible. Under thrust, back in a frame.
3. **Near c:** warp, reached only through (2). A bubble barely turns (only small corrections), so its path is solved
   in closed form: a straight line or gentle curve, bent by the pilot's small inputs and the field it crosses, the ship
   carried along it, not stepped by Sable; handed back to (2) when it drops out of warp. Time dilation and the
   relativistic look come from the field and the ship's velocity.

## Planets' surfaces

A planet with a surface has a level of its own (PLAN §9b): a map of all its globe (GuyouMap: "A world's ground as Guyou's
projection of its globe", below), twice as wide as high, its width in proportion to the planet's true circumference,
Earth's 8 million blocks (Mars ~4 240 000, the Moon ~2 160 000, small moons far less): far more than a player
crosses on foot, and small enough that going elsewhere pays. It isn't the globe at the same scale (Earth's globe is
~9 400 blocks round, ~850 times smaller): the globe is that ground, sampled from its generator (heights, biomes,
colours), each place on it where it truly is.

Between them, a handover at the lowest stable orbit (the planet ↔ space boundary, below): climbing past it puts you
in a frame over the globe at the matching latitude and longitude (the surface's x, z over its width), going as you
went (the ground's turning added); coming down past it puts you over the matching spot of the surface.

**Far terrain (LOD)** (built in part: the far heightfield). What's past the loaded chunks is drawn from the planet's
own generator, never generated as chunks, as voxels like the near world's blocks, laid on the sphere as the globes chart
it round the camera (so it's the flat level near you, the true sphere far off, and the globe from orbit is where it was
as you cross the boundary):
- **Far: a heightfield in voxels** (built: LodTiles, LodTerrain): tiles of columns, a cell a block at the finest level
  and doubling each up, out to the horizon; each column flat-topped at its ground's top (or its fluid's), walls down to
  its lower neighbours, one colour (its biome's) lit by facing as blocks are.
- **Near: voxel sections, Voxy's way** (built in part: VoxelLod; our own code): 32³ voxels a section over five levels
  (a voxel 1 to 16 blocks), each its block, biome and light, a coarser one the most opaque of its eight (Voxy's mip);
  taken from real chunks as they're seen (builds show; built), filled where none's been from the generator (its
  density's shape, a block by biome and depth; to build); greedy-meshed (built, map colours for now), textured from the
  blocks' own models (to build).
- **Kept our own way** (built: lod/ LodFormat, LodMapper, LodStore): voxels laid out as Voxy's are (a long each:
  light, biome, block state), so its renderer's design and shader packs' expectations carry over, with the low bits
  ours (a top voxel's fill height, in 32nds, and flags: for tops at their true heights); sections named as Voxy names
  them (level, y, z, x), written with a header of our own (magic, format version, name, child mask) before the voxel
  table and indices, zstd-compressed; the id table as gzipped NBT. In LMDB (LWJGL's, bundled): a world's
  `data/astronautics/lod/<dimension>/`, or for a server's, `.astronautics/lod/<server>/<dimension>/` in the game's folder
  (a cache: emptied if the server's world is replaced, by its seed); a store of a newer format is left be.
- **Voxels all the way out: distant generation** (to build): the voxel sections, not the heightfield, out to the
  horizon: where nothing's been seen, sections made from the planet's generator (its density's shape, blocks by biome
  and depth; surface features as the generator places them where cheap), on the server, sent as the far tiles are now,
  kept on the client in the same store. Past level 4 (a voxel 16 blocks, a section 512) more levels up as the reach
  needs (a voxel 32, 64, … blocks), named the same way (the level's four bits allow 15). The heightfield tiles stand in
  only till the voxels have come.
- **What's hollow under it** (built: FarCaves): the mouths of caves, ravines, sinkholes and caverns, in the top 48 blocks of
  ground at the two finest levels (blocks and 2 blocks a cell); solid past those. Worked out without making a chunk, from the
  generator's own density at its lattice's corners, its carvers run through nothing, and the land's caverns: the same
  as chunks have (its test: none missed, about 1% more). Only what's open to the air or to a tile beside it is sent, lit by the sky straight down and
  a level less for each block aside. None under water, and no water in them.
- **What stands on it** (built: FarFeatures): trees, boulders, reefs, icebergs, as the generator's own features (any
  pack's) make them. The two finest levels have each where it'll be: a chunk's features run by their own code, in the
  game's order and from its seeds, over a stand-in of the ground (no caves, no neighbours' features, nothing done to the
  real level). Coarser, a cell's drawn at random from the columns a few of its biome's chunks came to, so it's as wooded,
  as high and of the same trees; past voxels of 8 blocks only its colour. Snow and ice by the biome's own cold. Small
  plants are left out. Structures are still to come. Under some worldgen packs the sampled ground is a block or two off
  the real one.
- **Water seen through** (built): what's translucent (water, ice, stained glass) is in a pass of its own after all that's
  opaque: its depth first, then blended where it's nearest, so no order's needed among sections the GPU chose. One layer
  shows: glass far off over water hides that water. A sea's floor is meshed and lit by its depth, falling at most 3
  blocks a block (cave mouths under it left no holes); a fluid's surface is at
  one height at every level.
- **Drawn Voxy's way** (to build): our renderer remade on its design (its node tree walked from level 4 down by child
  masks, its geometry, culling and draw path), written from a description, not its code; our vertex stage keeps the
  sphere's mapping.
- **The globe from the same voxels** (built: VoxelLod.globe, Globes): from orbit, the planet drawn from these sections'
  coarser levels laid on the sphere, by the same tree and shaders as the ground's own view: the globe's camera is a
  surface camera at its chart's place, as high over the sea as it is over the globe, turned by the chart's east, north
  and up. So the hand-over at the boundary is the same voxels either side, at the same detail. The tree's roots go three
  levels coarser than the ground needs, to have the whole planet in few sections from far off. Ground is asked of the
  server from space too (LodTiles answers for the planets of a player's own system, from their plans, without making
  their levels). Lit by its own star's place over each spot, which the ground's far view turns to with height, so the
  two agree at the boundary. Till its sections cover it, the painted map stands just under them, and it's what's drawn
  from too far for voxels (in its class's one colour till the map's come: no made-up continents). What's been seen is
  kept only to level 4 (voxels of 16 blocks), so builds don't show from orbit yet.
- **Without it** (the client's `farTerrain` setting off): no voxels are asked for, made or drawn, on the ground or from
  space, and globes are the painted heightmap ones.
- **Shader packs: Voxy's contract** (built: PackFar, LodLit): a pack's `voxy.json` and its `voxy_opaque`/`voxy_translucent`
  fragment code, compiled with our vertex shader (the sphere's mapping stays ours), its `VOXY` define, `vx*` uniforms
  and depth samplers, through Iris (packs that support Voxy on 1.21.1, Complementary among them, work unchanged);
  Distant Horizons' (`dh_terrain`...) maybe later. Our own shader without a pack.
  What the renderer keeps ready for it: opaque and translucent drawn by separate calls (LodTree.draw, drawTranslucent)
  and programs, so a pack's passes can come between them and each take its own code, and the opaque depth copied there;
  in the fragment shader, what a quad is (its texel, tint, face, light, block) apart from how it's lit, the part a pack
  replaces. With a pack, water's drawn later in the frame and from both sides: its quads don't all turn as the game's do.
- **A normal map for the voxels** (the user's; built: LodMesher.Mesh.lie, voxels.fsh): each piece of far ground's lie in a
  buffer of its own on the GPU (LodGpu), in place of the few bits its tops had: how steeply it rises east and south where each four of its
  columns meet, from the heights it already has, its neighbours' at its edges, and smoothly from each to the next at every pixel, so
  no seam between pieces of one level. As steep as it is: how much steeper it's lit stays the camera's height's (voxels.vsh). Two
  by two a voxel, from finer samples, not built: heights are 64 of a tile's 108 ms, so four times as many would make far ground load 2.8 times slower. For packs that light by a normal map, the
  patch below turns it into one as they read them (labPBR's).
- **Shader packs: slope lighting** (to finish with the contract; the user asked whether the Sun's way is enough: it isn't). A
  pack lights by the Sun's way against which way a face faces, and Voxy's contract tells it only which of six (a top's straight up):
  so level ground is lit rightly by our Sun, but far slopes flat. The patch gives it our ground's lie in the face's place (the
  voxels' normal map, above, turned to the view), as steep as we'd light it from that high up, and the world's own shadow's edge, so
  there's one slope for both. Low down none: the pack's own light and shadows on real blocks. Painted globes are ours (globe.fsh),
  lit as without one. Whether a pack's shadow map reaches so far, and what it does past its edge: to look at.
- **Shader packs: where the Sun is** (built: PackSun, by the patcher; read in Iris 1.8.14's and Complementary's code). Iris has only the game's time of day and the pack's own tilt (`sunPathRotation`) to place the Sun by: a circle
  from east to west. So its answers are ours instead wherever we've a sky: the way to the star from the camera, in the
  level's axes, for `sunPosition`, `moonPosition` and `shadowLightPosition` (CelestialUniforms), and the same for the
  shadow map's own view (ShadowMatrices), or the shadows wouldn't fall away from the light. On the ground too: the real
  Sun's height by latitude, which the time of day alone hasn't got.
  - A pack that works the Sun out for itself from the time (Complementary's GetSunVector) takes `sunPosition` by a patch.
  - In space there's no night and no up: the light's always the star's, its colour noon's (by the time of day it would
    go red, or be swapped for the Moon's). Complementary fades its light and shadows out as the Sun crosses the horizon, by how
    far it is from the game's up, which in space is nearly always square to it: its patch has it always full day there
    (AstroDay), and what's in shade lit as faintly as on a world with no air, there being no skylight to go by. In a planet's shadow it's put out by a uniform of ours the patch uses (astroStraight; `PackSun.lit`, by where the camera is).
  - **Without a pack** (SpaceLight) ships in space are lit so too, simply: each block face by how it's turned to the star, faint
    where it's turned away, lamps' light added; flight parts the same; chests, beings and machines evenly, by the lightmap (chests
    and beings shaded from the star's side). Nothing throws a shadow but planets and moons, so the star's light gets inside ships.
  - Star's colour and strength the same way, by patch; without one, the pack's own daylight, from the right side.
  - Each view its own: a portal's other side has another Sun, so it's asked for by the level being drawn, not once a frame.
- **Ships' stand-ins the same way** (built: ShipLods, FarShips, FarShipView): a ship too far off for Sable to send (320 blocks), or in
  another level of the same star's system (another frame, a planet's ground), its own little voxel world: its blocks in sections, five
  levels coarser and coarser by its size on the screen, meshed and lit as the terrain's, through the same shaders (a pack's too); taken
  again as it changes. Coarsened alike from every side (ShipVoxels), not as the ground is, which is seen from above.
  - **Where it is** (Elsewhere): its place in its own level, carried out by the rails to the star's system and into yours. The server
    sends each level's ships with the orbit that level's on, so a frame put elsewhere makes none of them jump.
  - Too small for a shape, it's a point of its star's light; behind a planet, or from the ground in its shadow, not there.
  - The list's kept with the world, blocks and all, so they're seen after a restart without their chunks being loaded.
  - Rocks too (the user's): an asteroid's a ship, its stand-in made from its seed instead of taken from its blocks. Those by wormholes'
    mouths are (DebrisView).
  - Not shown: what's drawn by code of its own (moving Create parts, chests). Where a ship is, not where its light left it.
- **With Voxy installed, Voxy's:** we defer to it and reuse it where it is: its near sections (from loaded chunks) and
  its own Iris hookup stand in for ours; ours (or handed to it, if its internals allow) where it has nothing (never
  seen, past its reach), with the planet's curve and the boundary's hand-over ours.
  - **Through IP:A's Voxy support**: IP:A (bundled) already gives each dimension its own Voxy renderer (one per level
    renderer it makes) and draws them in portal views (a viewport each, stencilled, Iris pipelines per dimension); we
    ride that: a level's Voxy renderer drawn under our own transform (a viewport of our own, as IP:A's portals have),
    our generated sections handed to its engine through Voxy's own way in (its section ingest), gated as IP:A gates
    (mod loaded, at mixin time). The sphere's curve isn't a matrix: Voxy's vertex stage patched for it (later).

**Day and night are local:** each place on the surface has its own hour, the same Sun the globe and orbit show (Day and
night by place, below).

**Worldgen, compatible with terrain mods** (PlanetNoise; Terralith: data only, the overworld's noise settings, density
functions and biome placement; Tectonic: its own density functions and noise router): neither the overworld's settings nor
its functions are replaced. A planet's noise state keeps the pack's own, its noises tagged with the planet, and what's
sampled of them is redirected where the game samples it (mixins in mixin.world):
- **The wrap: every noise goes round the planet** (WholeNoise): each octave has a whole number of its cells from edge to
  edge, its lattice laid to be on itself where the ground meets itself (its north and south edges turned half round), so
  what's at an edge is what's over it, nothing blended; what lays out the land is sampled on the globe itself. The octaves,
  seeds and scales are the game's; fitting moves a scale by at most half a cell over the whole planet, next to nothing
  but for the few widest octaves.
- **Biomes in two scales** (picked by eye from globes' maps): broad climates some 200 000 blocks across, seen from space,
  and in them biomes three times the game's, the hills, valleys and rivers in them the game's own size (a planet
  too small to hold those has them faster); weighted by latitude in the climate sampler itself, a level's and each
  chunk's. A biome that doesn't suit a region's a journey off, so /locate biome looks five times as far.
- **Landforms in three sizes** (erosion and ridges; picked by the user from maps): the game's own hills, valleys and rivers
  near, at the game's size and near its strength; ranges and plains ten to twenty thousand blocks across, which gather them;
  and the planet's lands over all (0.8, 0.9 and 0.4 of the same noise, at three scales: PlanetNoise.ranges). What moves the
  game's noises about is moved to their scale too, as many blocks as the game's, not hundreds of times as many (which had the
  ground rough all over). Worlds and planets made before (Regions, no Ranges) keep theirs: two sizes, the near one as wide as
  their biomes.
- **Continents to the planet's size**, sea between them: how far the continents' noise is from zero, either way, is how
  far inland, so every line where it's zero is a sea (Tectonic's idea; about two thirds ocean), its own scale's detail
  added for coasts and islands. What a pack makes of its continents (Terralith) it makes of these, as wide as vanilla's;
  one that mirrors them itself (Tectonic: told by its making the same of a value and its negative) keeps its own, at the
  planet's size. A style's shift for vanilla's continents is for whichever noise is a pack's (mirrored ones moved to or
  from zero). Which noises are continents, which landforms, and which the rest of the climate, are noise
  tags (`astronautics:continents`, `astronautics:landforms`, `astronautics:climate`): a pack adds its own.
- A planet saved before these keeps the continents, landforms, scale and edges it was made with (the overworld's and
  nether's are told by `data/astronautics_wraps.txt`); its new chunks have the latitudes.
- **Spawn on land** (PlanetSpawn): the game looks within 2 048 blocks of the map's middle, often all sea here; if there's
  no open land there, the nearest is found, out over the whole planet, short of the cold latitudes. Strongholds are still
  round the map's middle, however far that is from it (to do: round the spawn).

Structures aren't periodic (their own placement grid): turned away near the seam; features (trees, ores) differ either
side, harmlessly. Game tests hold the ground, water and biomes to matching across the seam, the chunks' biomes to the
level's, and the ground to its continents; run with those packs in by `./gradlew runGametest -PwithTectonic`,
`-PwithTerralith` or both. A pack's own function that samples a noise itself has to be redirected too, as Tectonic's is
(ConfigNoiseMixin); a mod that compiles density functions to code of its own (C2ME can) would go round the redirects
(not tested).

**Classes, as data:** what kinds of planet there are, `data/<pack>/astronautics/planet_class/<id>.json` (`PlanetClass`,
`PlanetClassFiles`): what's true of a class whoever looks at it. Its `letter`; where it's `found` (any of a list: the `build`
of the body, the `temperature` of its ground, a zone's name (`scorching`, `hot`, `habitable`, `cold`, `frozen`) or kelvins, its
`mass` and its `water`, each over a `min` and up to a `max`); of the classes a body fits, the highest `priority`'s, and of those
as high, one by `weight` and the body's own hash, so a pack's class can share a zone with one of the game's, or take it; its
air's `pressure` and `gases`, and its `hazards` (told, not yet felt); and the temperatures `usual` for it. What it's called is the
language's (`planet_class.<pack>.<id>`, and `.description`). Adding one to a world that's there changes which class its planets
are. How a class's worlds look is all their style's:

**Styles, as data:** each kind of planet's surface is a style,
`data/<pack>/astronautics/planet_style/<id>.json`: the classes it's for, the world whose generator it takes (the
overworld's, or the nether's, as a `LevelStem` key), and — to restyle that world — ordered rules from biome tags (so a
biome mod's deserts, badlands or ice become the planet's own), the default biome, the fluid that fills its seas (air for
none), and each biome's top, under and deep layers (a block, or `strata`); its `colour` from afar, how its `air` looks (`haze`,
`colour`, `dust`), and its rock in the Realistic world type (`strata`: `Geology`). A style with a generator and nothing else is
that world as it is: the mod's gaia style (class M, Gaia) takes the overworld, its hell style (class Y, demon) the
nether — among the home system's worlds, Vulkan, a scorched super-Earth inside Mercury's orbit, is its own (class Y).
Every class Y world has Vulkan's surface over the nether's caves (`Vulkan`): an obsidian crust, and on it the overworld's hills round
a lava sea, open to the sky, with no bedrock roof; its globe and far terrain are made from the same.
The restyling styles the mod ships are generated from `PlanetStyleProvider`'s DSL over the overworld: rust worlds (class
K), hot worlds (class H), marginal worlds (class L: steppe, tundra and scrub, sparse grass and dead bushes, grey seas;
nothing woody), glacial worlds (class P: ice sheets, frozen seas with shelves and icebergs, ice-spike fields) and
greenhouse worlds (class N: basalt plains with lava lakes, tuff tesserae, dry basins, ochre dust) and planetoids (class
D: airless calcite highlands and basalt maria under a black sky, its land raised so few basins, pocked with craters).
A style's `craters` (Craters) lay a field of impact craters on its ground: each a bowl, a raised rim and ejecta thinning
to three radii, in sizes a third apart (each nine times as many), placed by hashed cells that fold with the planet's
ground, so seamless (the biggest one by one on its globe). They're laid on the terrain as a height per column, the terrain's height gradients (its depth, its
slides) read with the ground raised by it there: its noise, caches and interpolation untouched; the climate's depth
too, so a crater's floor is still the surface to its biomes. Ocean
worlds (class O) are the overworld as it is, sunk: a style may shift any climate noise (`shifts`, by noise key), which
the terrain, biomes and globe all follow, and class O's lowers continentalness (kept within ±1, so never vanilla's
mushroom islands) and raises temperature: islands and warm seas, about a fifth of it land. A style's biomes may
carry vanilla features, listed in an order some vanilla biome has them in, so the features' order stays consistent. A pack adds or
changes a style without code. Styles are a datapack registry, synced to clients, and a generator names its style by key,
so both sides make the same surface. The overworld's own biomes take over from a style's where vanilla's cave biomes
begin (some 25 blocks below the climate's surface), so its caves and ores stay; but no lush or dripstone
caves on a world with no water (the Moon, Mars, Venus: the biomes tagged `wet_caves`), where it's what the overworld would have there in
drier air, or nearer a coast.

**Going round:** a planet's level goes round at its ground's edges: six Immersive Portals global portals (StitchedSquare,
GLOBE), from the bottom of the level to its top, each showing what's over it and carrying through it what crosses,
players and all, as if nothing were there: off the east edge in at the west; over the north one, or the south, back in
by the same edge, turned half round (each half of it leading to the other).
The far side's chunks load through them as far off as chunks do anywhere (EdgePortalLoadingMixin).
A planet's world border is its own (PlanetSurfaces.border), two chunks past its long edges (a backstop, should
anything not be carried round), not the overworld's as other levels' are, and it's the one sent to players there
(vanilla sends the overworld's whatever the level). Its edges are on chunk borders (the square on the 16-block grid,
whole aquifer cells round). Earth's surface is 8 000 000 blocks round (GlobeMaps.EARTH_SIDE) by 4 000 000 pole to
pole: its edges ±4 000 000 and ±2 000 000 out, within vanilla's ±30 000 000. (It was 1 000 000, as far as Sable moved
a ship precisely with single-precision physics; the bundled double-precision Rapier lifts that.) Vulkan's is an eighth
of Earth's across, the nether's coordinate scale, so as both go round, nether portals near one's seam lead near the
other's. The overworld and the nether go round as planets' levels do; but in a world generated before the
mod was added they stay the game's own flat ground, no planet's (PlanetSurfaces.ownWraps: kept with the world).
A player's ticking area goes round too (PlanetWrapTickets): near an edge, the same area (its simulation distance) is
held round the player's ghosts, over that edge, so the far side's ground ticks as the player's
own does: what's there moves, and what crosses near a player comes into ticking ground. (With no player near, nothing
holds the far side.)
Sable ships cross too (Immersive Portals' ships through portals, which counts global portals): checked every few ticks,
so a fast ship's middle may be a few blocks past the edge, over the unwrapped ground there, before it's moved.
They're made with the level (PlanetSurfaces.edges) and kept with its portals. Something carried into a chunk that isn't
loaded is lost (Immersive Portals' crossing); a player near an edge has the far side loaded through it, so in play only
what crosses with no player near (a force-loaded machine on a seam) would be.

### The planet ↔ space boundary (built: crossing on foot, loose things and ships, at the plane; to move up)

Two levels joined by a map: a planet's surface and the frames over it (Frames), things carried across by our own code
(SurfaceCrossing), ships moved whole with their riders, the far side loaded ahead.

**To build: the boundary at the lowest stable orbit** (decided). Everything under orbit happens on the surface level:
launch, ascent, flight, entry, landing; air (drag, heating, lift), wind and weather with the ground under them. Only
above the air, where it no longer matters, is anything in a frame. So:
- **The plane goes up** from 384 to the planet's orbit boundary over its sea (its shell as far over its globe). Things
  and ships fly far over the build height (nothing's built there; the level needn't be taller).
- **Orbit in a flat level:** the surface is flat, so its gravity there is the planet's less the curvature's v²/r, v
  the speed round the planet's centre (the ground's turning added): the speed that holds you up there is orbital
  speed, and crossing at the boundary you're already in orbit.
- **No chunks raced:** over a height (a kilometre or two) a player loads no chunks round it; the ground's drawn as LOD
  (the tile pyramid), and the globe higher up, curved as the chart under the camera has it.
- **The sky** redone with the atmosphere's rendering: the real space view behind the air, which thins with height (The
  sky, below).
- **Clouds** our own at every height, with a shader pack or none (Clouds, below).
- **How high:** scaled with the planet (decided): its lowest stable orbit as Earth's against its radius, some 2.5 %
  (Earth's ~32 000 blocks over its sea here); later from each body's own atmosphere. Complementary's the first pack
  patched.

The plane at 384 as built:

- **The two sides.** On the surface: a plane at y 384 (64 over the build height; higher over a taller level's), in the
  empty sky (nothing's built up there; things fly there as anywhere), the sky fading on the way up: day's blue over
  the clouds darkening to space's black by the plane, where space's own sky takes over. In space: a shell round the
  planet's globe in its sphere of influence, as high over it as the plane over the surface's sea (Earth's: 321 blocks
  over its globe, whose radius is its surface's width over 2π, at its true size): a height's the same either side,
  the globe the sea.
- **The night sky is space's.** At night (and through the fade by day) a planet's sky is the galaxy's own sky as it's
  seen from there: the real stars, the system's star and planets and moons where they are (SpaceSky), not vanilla's.
- **Crossing.** Up through the plane is out through the shell; in through the shell is down through the plane.
- **The map.** The ground's a map of the whole globe, so the place under a thing is simply where it truly is (physics-core
  GlobeChart over a GuyouMap; right-handed, the planet turning east), the same for whatever's there and however it came: the
  client draws the globe by it, and the server brings down by it what crosses, with nothing to keep in step. Height above the plane
  is height above the shell, one for one. Directions map through the shell's local east, north and up there: velocity
  and facing kept, a 220 blocks/s orbit 220 blocks/s either side. Position scales (Earth's 1 000 000-block square onto
  a 9 800-block shell, about 100 to 1); speed and size don't.
- **Ships.** As a ship nears either side, a patch pair (BoundaryPatches' mechanism, generalised): on the shell, a
  square of flat portal tangent to it under the ship; on the plane, its pair, flat, at the mapped point (by that
  ship's chart), turned so the shell's east, north and up are the plane's +x, −z and +y. Both unscaled (the 100 : 1 is
  in where the pair stands, never in the portal's transform): Aeronautics carries ships through scale-1 flat portals
  only, and Immersive Portals' big scale ratios leak render buffers (tried and dropped: a scaled patch, so the surface
  would show through at the globe's scale). At a ship's size the shell is flat to within L²/8r (a 50-block hull: 0.2
  of a block at Earth's shell).
- **The shell's the atmosphere's edge.** A surface level is flat, with level gravity: it can't hold an orbit (sideways
  at orbital speed there is only flying far before falling). So orbits must clear the shell; one dipping below it is
  reentry: it comes down on the surface and stays down unless it climbs out again.
- **Ships crossing at an angle, or grazing.** A ship's patch goes at its predicted crossing point (followed along its
  velocity to the shell), long along its path: at a shallow angle the shell's crossed far ahead of the point under
  it, and a flat patch sags under the sphere away from its middle (128 blocks out, 5 blocks at Earth's shell), so it's
  crossed a little low, the pair's transform rigid either way. A ship within a tick's travel of the shell has patches
  kept ahead along its path; one found below the shell with none gets one at once, ahead of it.
- **The ground turns.** The globe spins and the surface level doesn't: what crosses keeps its velocity relative to
  the ground under it (the planet's spin's ω × r taken off going down, put back going up), so a thing at rest over a
  place lands at rest on it, and one at rest in the sphere lands moving west (8 blocks/s at Earth's equator).
- **No patch for players (tried, dropped).** A patch under a player near the shell, to see the real surface through:
  with it, Immersive Portals' chunk loading for the view left the sphere's chunks half generated and the level could
  never close (its generation references never let go). A player crosses by our own code, and sees the surface from
  orbit as levels of detail on the globe.
- **Everything else** (players on foot, loose things) crosses by our own code with the same map (SurfaceCrossing,
  built): each thing in a sphere comes down at the true place under it; the far side warmed ahead; arriving 2 blocks past the other
  side so nothing flickers back. Up from a surface, it comes out over the place's own latitude and longitude. On Earth
  the plane is the overworld's (y 312): anything going up past it goes to space.
- **The poles and the edges.** A pole's half way along the north edge, or the south, a place like any other: the ground goes
  on over the edge (its portals), and the shell has neither.
- **Needs first:**
  1. A planet's sphere of influence as a frame anchored on its body (SphereFrames, built): `sphere/<star>/<path>`, its
     origin the body's centre on its rails (place and velocity), the body and its moons pulling in it, the star's pull
     gone (it falls with the planet). Its globe's at the origin. The shell is in that frame.
  2. A body's spin on the server (PlaySystem.day and spin, built): the same day both sides, Earth's an overworld day.
  3. BoundaryPatches generalised from "the same place in the other level" (a system's edge) to "the boundary's map
     of this place" (a point and a turn), the system's edge its identity case.
- **Seen across.** From the surface's top, the sky (the atmosphere thinning to black, the star, the other planets);
  from space, the globe (its map, and the atmosphere's shell round it), and under the camera the surface itself in
  levels of detail drawn on the globe (not a portal: a scaled view would leak Immersive Portals' render buffers, and a
  portal's transform is rigid). A clipmap: the globe's map its coarsest level, finer rings round the chart's place
  under the camera sampled from the surface's generator off thread (as the maps are), down to chunks as it descends,
  each vertex carried onto the sphere by the chart (exact: no sag, no seam with the globe). Later, the finest rings
  from the server's real chunks where it has them (what's been built). Sources behind one interface (a level's LOD
  heights and colours over an area), each optional: Distant Horizons, Voxy (on NeoForge through Roxy), and our own
  sampling of the generator when neither's there. To find out first: whether each gives a level's LOD data while the
  player's in another (the surface seen from its sphere of influence).
- **Foveated** (as VR draws where the eye looks finest, the rest coarser): its rings refined as far as each piece's
  error on screen warrants, and further where the camera looks; toward the edge of the view and behind it, a level or
  two coarser, made finer over a few frames as the view turns there. Most of a globe seen from low is its horizon,
  foreshortened: what's spared there is most of it. (Built: the order tiles are made in, the nearest and the most looked at
  first, the coarse before the fine, told to the server again as the view moves: LodGenerated.rank; from space, what looks coarsest first, so a globe's edges aren't left till last. As fine all the way to
  the horizon from orbit was tried, and let go: more to make and to draw than it's worth. To
  build: the levels themselves coarser toward the view's edge.)
- **Chunks by heading.** Coming down, real chunks are made first where it'll come down (warmed, built) and ahead along
  its path and where it looks (the client tells the server its view's direction now and then; else its heading), the
  rest LOD till it's near: generation's spent where it'll be seen up close, never on ground sliding past.

Day and night by place (built: SpaceClock, LocalTime, SleepWarp). A planet's surface is its whole globe, so half of it's in
daylight while the other half's in the dark: its time of day is each place's, not its level's. **The day is the
planet's own turn** (decided: Earth's some nine hours, its ground 250 blocks a second at its equator; the game's 20
minutes would have it turn past orbital speed, the Sun moved apart from it would have ground and orbit disagree): the
star's true way against the place's own up, so noon sweeps round westward, the Sun's lower toward the poles, and the
terminator seen from orbit is where dusk is below. A world whose overworld doesn't go round keeps the game's day.
- **One clock** for all that's in space (SpaceClock): the game's time and what's been warped past it, kept with the
  world, clients told; planets' turning, moons, orbits on rails, the weather. Blocks and creatures keep the game's.
- **Asked of the place that asks** (LocalTime): whatever's ticking (a creature, a machine, a block, a chunk, its
  spawning) is told its own place's time where it asks its level's, another mod's too; a ship's blocks by where the
  ship is; a client's sky by its camera. So mobs spawn, the undead burn, daylight detectors read and villagers keep
  their day by the local hour. Phantoms by each player's own night.
- **Sleeping warps time,** not jumps it: with enough in bed (playersSleepingPercentage) the clock runs some 1 000 times
  as fast, eased in and out, and stops at the first sleeper's morning. One may lie down at any hour while another
  sleeps, so two on opposite sides of a planet help each other through their nights in turn. It ends early if a sleeper's
  hurt or gets up, or before a coasting ship meets an air or crosses a sphere's edge. Where the night's too long, or
  never ends (below), a bed gives its rest and sets the spawn, and nothing's warped.
  **At any hour** (the user's, days being 9 hours): by day, with nobody's night to sleep through, it runs to nightfall there.
- **/time** turns the planet on to that hour where it's asked; a new world starts in its spawn's morning.
- **Tidal locking:** a body near enough what it goes round keeps one face to it, by one rule from masses, distance, age
  and how stretched its orbit is, for the home system and made ones alike. The Moon (Earth all but still in its sky,
  never seen from its far side; a day some 12 real days), giants' near moons, Vulkan, and planets close to small red
  stars: a day side, a night side, a lasting dusk between. A stretched orbit holds one at three turns in two orbits
  instead (Mercury: a day some 78 real days). Venus's own: slow, backwards.

Weather by region (Weather, WeatherField). One field per planet, the one truth both sides read: noise over the globe
itself, a pure function of the planet's seed and the space clock, so the server, its clients, the ground and orbit have
the same unsent. Wide systems, some hundreds of thousands of blocks across and lasting a day, and in them showers of
tens of thousands, that pass over a place in a quarter of an hour; carried west by the tropics' and the poles' winds
and east by those between; the tropics and the middle latitudes wet, the belts between them dry. As often as the
game's: rain a sixth of the time, a tenth of that thunder.
- **It rains** (or snows, by biome) only under cloud, and whatever asks the level is told its own place's (as with the
  time: fires, cauldrons, lightning, mobs, farmland); a client, its camera's (the sky darkening, the sound, and a shader
  pack's rain, which reads them), fading as it climbs out of the weather. How much cloud there is, the clouds take from it.
- **Its character** is its planet's style's (`weather`: the share of the time it rains, of that it storms, how much of
  the sky is cloud): Earth's and ocean worlds' as here, a marginal one's sparse, a glacial one's snow, Mars's and
  deserts' only thin cloud, a greenhouse's overcast without rain, an airless one's none.
- **/weather** still sets the whole planet's (the one it's run on), over the field, for its time; with doWeatherCycle off
  the weather stands still. A storm by day is dark enough to sleep, and slept through (the space clock run on) to its end.
- To come: dust storms, where it's dry and there's air; the biome's own say in how wet a place is.

The sky (SurfaceSky, SpaceAir; Atmosphere). The game's skybox is gone: on a surface the sky is the space view itself,
behind the air. One sky from the ground to orbit, so nothing changes at the crossing. Under a shader pack, still the
pack's own; and none in the Nether, under its ceiling.
- **Behind,** what's really there: SpaceSky's stars and the galaxy's band, the star, moons and planets as their globes
  where they are and in their phases, turned with the ground. So from the Moon the Earth's there with its own lands and
  night side, some four times as wide as the Moon from Earth. The Sun and Moon round, as they are (square ones
  thought of and dropped).
- **In front,** the air: the star's light scattered by it (Rayleigh's, its blue days and red dusks; Mie's for dust and
  haze, as Mars's), from the star's height over the place, its density falling with height (the planet's pressure and
  scale height, as flight has them). Stars are outshone by day, not hidden; an airless world has them always. The same
  sum from orbit is the globe's bright rim, the haze over its ground and its soft terminator (air.fsh, a pixel at a
  time). From the ground, reckoned ahead into a small table as the star moves.
- **The biome's sky tint** over it: how its sky colour differs from the plains', blended between biomes, fading out with
  height, so other mods' biome skies still show.
- **One light** for all of it: the fog, the ground far off and the clouds take theirs from this sky, or the horizon has
  a seam.

Winds (built: WindField). A weather simulation that can be asked for any moment by itself, so nothing's kept, sent or caught
up on after sleep or time's warp: the trades, the jets in waves and the polar winds, with lows and highs that come, are
carried along and go, turning as they do in their half of the globe. Air's followed back along them (two goings round of it,
one fading as the other comes) to where it had its cloud from, so that's wound into the lows and drawn out along the jets; air
come toward a pole has risen and clouds over, what's from there has sunk and is dry: fronts. The same angles round a small
world as a large one. Still to use: the wind at a place, for sails,
windmills and flight.
- **The clouds' own drift** (built: CloudDrift): each place's small clouds go with its wind (the low ones at 0.4 of it, the middle
  0.7, the high all), for an hour's round, another's forming as it thins, so they change as they go and aren't drawn out into
  streaks. A layer's cells all slide together by the wind over the camera, and which are cloud is asked again each minute.

Clouds (from the ground and from space, built; the rest to build). The game's are replaced altogether, by our own, drawn by us so that they can be seen from orbit too:
the weather's field on the surface, on the climb and as a shell round the globe, the same clouds from either side.
- **Layers and kinds,** their thickness real: low (fog, flat grey sheets, fair-weather heaps), middle (ripples, grey
  veils), high (wisps of ice), and storms rising through all of them, spreading at the top.
- **Their shadows on the ground** (built: CloudShade), under a shader pack patched for them only: without one the game's
  light is the sky's and the lamps' in one, and caves would darken too. How much of its star's light each layer lets
  through is drawn to a picture over the sea round the camera, which the pack's sunlight is taken by, near ground and far.
- **From space** (built: CloudShell): each layer a shell round the globe with its real bottom and top, the same cells and
  weather as its ground has. The low one's followed through cell by cell where storms stand in it; elsewhere they're all
  thinner than a cell's wide, and met as they lie. From far off, how much cloud there is. In the player's style, as from the ground.
- **Three styles,** a client's choice, all drawing the same clouds: **vanilla** (the game's flat blocks, in layers, taller
  where it's thicker; the default, and cheapest), **stylized** (the same blocks, taller, their edges and corners rounded, softly lit, after the manner of
  Complementary's, our own work) and **realistic** (fine wisps, light scattered through). The last two at a reduced
  resolution, with a quality setting.
- **With a shader pack:** its own clouds are turned off, by setting its option as Iris loads it (the player's saved
  settings left alone; Iris has no way to tell a pack there are none), and ours take its light and fog near the ground
  through its gbuffers_clouds. Their shape, place and reach are never the pack's; from orbit they're ours alone.
  Complementary's set to its "Vanilla" clouds: at any other setting its gbuffers_clouds draws nothing.
- **The patcher** (built: PackPatches): edits a pack's GLSL in memory as Iris loads it, its files untouched. Each patch is data, in any
  mod's or resource pack's assets (`assets/<namespace>/shader_patches/<name>/`): a `patch.json` that says which pack it's for (a
  file, and what's in it), what to find and what to put in its place, and the code it puts there beside it. Iris loads its pack
  before the game has its resource packs, so the mods' own are read out of their files first, and the pack's loaded again if a
  resource pack's patch differs. Each edit has to match just as often as it says (or, marked `maybe`, not at all: what only some versions have), or the patch is left out whole and that's logged;
  one that won't compile, the pack's loaded without it. Complementary's is built (made for r5.9.3; r5.10.1's Reimagined and Unbound run with it too).
- **Which packs are to have patches** (the user's wish: the ten most downloaded of Modrinth and of CurseForge, looked up on 27 December 2026; fourteen
  between them). Only Complementary's for now, Reimagined and Unbound (one patch); **the others later**, in this order: Rethinking Voxels (made from Complementary);
  BSL; Solas; MakeUp Ultra Fast; Photon; Bliss; Sildur's Vibrant; Mellow; Super Duper Vanilla; Insanity and Pastel; Hysteria. All but Bliss,
  Rethinking Voxels, Insanity, Pastel and Hysteria have Voxy's programs, so take our far ground; those five need another way to
  it. Only short anchors of a pack's code go in our data, whatever its licence.
- **Our sky in a pack** (built: PackSky; Complementary's sky.glsl): what's beyond the air (stars, Sun, moons, planets) drawn to a
  picture of its own, and the air as its table, for the pack's sky, haze and reflections; no air, and it's black, with no haze or shafts of
  light, and a white Sun. The pack's own last step to the screen is undone for it, so it's the sky there is without one. Rain's the pack's own.
  Haze is the planet's own: as thick as its air is there, thinner the higher you are (in place of the pack's, made for a world that ends at its render distance).
  Dust (Mars's) scatters each colour its own way, so it's tan by day and pale about a low Sun; how bright a day is follows the star's light at that orbit.
  The pack's fading toward caves is off where there's no air: it takes space for a deep one.

**Giants drawn as thick air** (the user's idea; built: Giant, Giants, giant.fsh): no painted ball, but air marched through
down to where nothing's seen through it: haze, three decks of cloud (the highest open over the belts, so the darker ones
under them show), and murk. Bands by latitude blow past each other at their own speeds, curling where they meet, with an oval
storm or two. How the winds have curled the clouds is worked out once, off thread, to one picture of the whole giant
(2 048 by 1 024, half a second), which the winds then carry round in two rounds, one coming as the other goes; close to,
finer noise is added to it. One shader from far off, over the clouds and among them, so nothing changes on the way in; its
steps are longer the smaller it's seen, so there's no separate far picture; low over it, where all's soft, it's drawn at
half the size. What they're made of comes of the seed and how warm their star keeps them: ammonia's tan, white and rust (paler and hazier the colder, as Saturn), water's white clouds, clear deep blue, nearly
black and glowing dully, clouds of rock; ice giants pale cyan to deep blue. Heights go by scale heights, as many blocks for
its radius as a planet's (Jupiter's some 19 000), from where it's one atmosphere: its globe's radius.

**Their styles, as data** (built: GiantStyle, GiantStyleFiles): `data/<pack>/astronautics/giant_style/<id>.json`, for the `classes`
and where they're `found` (build, and equilibrium temperature: they've no ground), several that fit one sharing by `weight`.
What `colour` each of its `gases` is, in the `high` clouds, `belts`, `deep` ones and `haze`; what gas makes each of those four, how
deep, and which are `stirred` in, how much; how `clear` the gas between is; `bands` (how wide, how blended at their edges, how open),
`winds`, `turbulence` (curl, shear, how rough, how fine) and `storms`. Amounts may go up with cold (`cools`) and by each giant's own
seed. Which gases there are and how much is the class's: a gas with a `share` counts by how much of it the class has over that, so
a class with more methane is bluer. The looks above are the game's: jovian, watery, cloudless, alkaline, rock_clouds, uranian and
neptunian, each number of them as it was before they were data.

**Diving in** (built: GiantAir): gas and ice giants have no level: a dive stays in a frame falling through the giant's map.
- **Pressure** goes up by e each scale height down; thrusters go by it as on a planet.
- **Drag** goes by the square of the speed against the air, which turns with the giant. What all in a frame feel alike slows the
  frame's own fall, so an entry at orbit's speed doesn't fling anybody about their ship; only what one ship feels otherwise is a
  force on it. Wings and balloons don't know of it yet (they go by the frame, not the air): with the aerodynamics (order 10).
- **Sight** closes in with depth: some 200 blocks round Jupiter at 100 atmospheres. By day all in the air is lit by it (its
  colour there, dark by some three scale heights down) and it hides the stars. A patched shader pack
  lights them so too, softly from all round, its star's own light and the shadows it throws fading with depth.
- **Crushing** (the user's choice): past 100 atmospheres (the config's; some 87 000 blocks under Jupiter's one atmosphere), ships lose
  blocks from the outside in, and whoever's there is hurt, faster the deeper. One number for all ships till **hull integrity**
  (the user's, for later: impulse and warp craft above all, which needn't be built like rockets): GiantAir.bears is
  where a ship's own goes.

Asteroids have no level either: each is a Sable body, a lump of rock from a few blocks across to a small moon's size, so
a full one is landed on, walked about and drilled like any ship, and a small one is grappled and towed. A system's belts
are populations of them in its space, not a dimension of their own; the same body carries across into a frame with the
ships near it. A belt's rocks are mostly numbers:
- **Belts are fields of rocks** (built: `BeltFields`, `Belts`): a million of them to a belt, 1,000 to 2,000 blocks from their middles to their
  edges, hundreds of thousands of blocks of nothing between. Each on a Kepler orbit of its own, all from the seed; a thousand lanes across the belt, a thousand
  slots to a lane, so those near a place are found without looking at the rest. None where a planet goes through.
- **A field** (`DebrisField.heap`): some 500 rocks, thickest in the middle, three to six there 40 to 70 blocks across. Stone with one kind of ore to a rock,
  or ice in an outer belt. A frame that comes within 16,384 blocks of one stays by it, as by a wormhole's mouth, its rocks at rest there.
- **Bodies only near players:** within 80 blocks a rock's a Sable ship on a rail (the biggest take some 0.7 s to make); beyond, drawn from its seed as far
  ships are. One mined, pushed or built on is a ship of its own for good, out of the seed's set (`Debris`, as round a wormhole's mouth, below).
- **From afar** (`BeltView`): the nearest fields a glint each, all of a belt together a very faint band (belt.fsh).
- `/astronautics space orbit belt [which] [distance]` goes to one.

**Giants' rings** (built: `Rings`, `RingRocks`, `PlanetRings`, `RingView`): bands and gaps from the seed, flat, tilted together with the giant's cloud bands
(a planet with ground isn't tilted). Saturn's bright; Jupiter's, Uranus's and Neptune's faint and thin; elsewhere about one giant in three has bright ones.
- **From afar** a disc (ring.fsh), lit from over or under as real ones are: thick bands dark from their unlit side. The giant's shadow lies on them and theirs on it.
- **In among them** (`Rails.OfRings`) rocks, snowy or of stone, as many as the band's deep, in lanes 48 blocks wide, each going round at its own orbit's speed: neighbours slide
  past each other by about a hundredth of a block a second. A rock's a ship only for someone who nearly keeps pace with it. The disc thins away near the camera, where the rocks are.
- `/astronautics space orbit rings [planet]` goes in among them, moving as they do.

## Compact bodies

White dwarfs, neutron stars and black holes keep their real compactness, not the square-root rule (built: PlaySystem,
CompactBody). By the game's own pull and light's real speed a horizon's 2GM/c² is some 120 blocks a sun: a star's hole one
to a few thousand blocks across, a neutron star 2.7 of its horizons, some 450; a white dwarf about Earth's size, its
bending of light under a pixel anywhere, so it's drawn as a star is, with a point's glare from far off.

- **The galaxy's core** is a system of its own (Galaxy.coreStar), empty but for its hole, 4.3
  million suns in a full Milky Way, heavier the bigger the galaxy and its bulge (1.6 million in one of a million stars), never under
  a million: some 200 million blocks to its horizon there, where the tide on a ship is a small fraction of what tears it. Its disk is faint. Of the stars' holes, one in four
  has a disk (CompactBody.FED).
- **Seen:** by the lens as it is (SkyLenses): each hole or neutron star handed to it from the system's map, brought near and
  shrunk alike, whenever its ring of bent light's a pixel or more. A neutron star has a module of its own (CompactModule):
  light bent round it, its surface seen part way round its far side, its magnetic poles hot, its glare pulsing as they turn.
  A stellar disk's gas really turns thousands of times a second: shown slower. Planets nearer than the hole aren't kept out
  of its bending: near enough for a ring to show, there are none.
- **Sorts** (RemnantSort), from the star's seed, far commoner than real ones, which are so for only a few million years: of
  black holes, one in ten a *microquasar*, jets out of it both ways; of neutron stars, nearly half *pulsars*, beams from their
  magnetic poles sweeping round in one to four seconds; those with a companion often spun up, *millisecond pulsars*, their
  beams a steady blur (nothing flickers); about one in eight a *magnetar*, slow, violet, its field's loops seen, flaring
  every 45 s or so: within 20 million blocks a flare burns whoever has nothing between them and it. One galaxy in eight has
  a *quasar* for its core, a bright point in every sky in it. `galaxy system` and `near` name them.
- **The core from other systems:** the lens draws it from wherever its ring's a pixel or more (within some one to four light years, by its mass: the nearest few systems), its disk a point of light, an active one's jets a tenth of a light year long
  seen from ten; from farther it's a point in the sky, a quiet one's a star's.
- **Met:** a frame falls by it as by any star, its pull not felt; its tide is (CompactStars), stretching beings and tearing
  ships as a small hole's does, and what reaches the horizon, or a neutron star's surface, is gone. A creative player isn't.
- **`/astronautics space orbit core|black_hole|neutron_star|white_dwarf|microquasar|pulsar|millisecond_pulsar|magnetar [distance]`** puts you round one.
- **Still to do:** orbits by relativity near the core (frames fall on Newton's conics: no plunge inside three horizons, no
  precession) and clocks slowed there; tides pulling loose things and ships apart from each other across a frame.

## Natural wormholes

Pairs of stars joined, from the seed (physics-core `Wormholes`: a chance of one for each 32-cell sector, some 50 light years
across), shown on the galaxy's map. Each end (NaturalWormholes) goes round its star on a circle in a gap between the planets'
orbits, clear of all of them; its throat's 16 to 40 blocks, its mouth two and a half times that.

- **A join in the maps, no level of its own.** Out in space only frames are real, and where one is is only which map it falls
  through. A wormhole's a map too (`wormhole/<link>`, a key): going through one, a frame goes from one star's map into the
  throat's and out into the other's, ship and crew where they were in it, nothing carried between levels.
- **Come up to:** a frame within 16,384 blocks of a mouth stays by it, the mouth at its origin; past 24,576 it falls on its
  own again. What's seen through it, and round the ends from in it, is from two empty frames, one by each mouth
  (`NaturalWormholes.Made`), there while something's within 2 million blocks of either. The lens draws it from all over a
  frame by it; from farther, it's a glint in the sky.
- **Gone through:** what reaches the mouth's sphere takes the frame in, with what's within the mouth's radius of it; the rest
  stays, in another frame by the mouth. In the throat (`Passage`) the frame falls on its geodesic (physics-core `ThroatFall`),
  worked out by both sides from where it began; thrust moves things in it as in any frame. Past either end it's by that
  mouth, turned to its star's axes. A ship goes through if it's no bigger than the mouth's sphere.
- **Rocks round each mouth** (built: physics-core `DebrisField`, `Debris`, `DebrisView`): a flat ring from 1.6 to 6 of the mouth's radii,
  rock near a star and ice far out, turning slowly as one. Each a Sable ship on a rail, as asteroids are (above): from the
  seed and only drawn, till someone's within 80 blocks; let go past 120. Hit hard it leaves its rail; mined, built on or 8 blocks
  from it, it's a ship of its own for good. In the End they're of its stone, which floats there (Sable's floating materials).
- **Not there yet:** ships and beings by the other mouth aren't seen through it (only its sky and what's in the empty
  frame), and two frames in one throat don't see each other.
- **The home system's own** (`Wormholes.toTheEnd`): one always there, past the last planet (some 1.4 times as far out as it, in the
  Kuiper belt), to the End, some 200 blocks over the first of its outer islands with room for a ship to come down on (the user's: over the void, a ship without
  antigravity would only fall into it), found as the End's own gateways find where they lead (Rifts.place), a small island made if there's none. **A tear, not a wormhole** (`Rift`, `space/Rifts`):
  a solid shape in flat facets some 240 blocks across: a craggy ball some 80 to 110 across, as wide from every side (the user's: a large ship's to go through), and crooked branches out of it evenly every way (the user's: not flat). Its seed makes all of it, its proportions too, so no two are alike; it glows only along its outline, a different crack from every side (the user's).
  Inside its faces is a **jagged throat** (the user's; `physics-core` `RiftThroat`): where a wormhole's is a sphere at every place along it, this one's cross-section
  is the tear's own shape at one end and the same turned through its middle at the other, each worn into the other on the way, narrowing, bulging and
  shoved aside at eight uneven knots. It's a sheet in four dimensions, and what falls through it, light too, goes straight along it (`RiftFall`).
  What's square in at one side heads out at the opposite side of the other end, still going the way it was and turned half round about it, as through any wormhole; what's
  aslant goes round it on the way, and may come back out of the end it went in at. Where you'll come out is what you see straight ahead. It works as a wormhole's
  throat does (`RiftPassage`): what goes in goes in a frame, ship and crew in it, that falls along it, and can turn back in it. In the End, where there are no
  frames, it's put in one as it goes in and put in the End as it comes out. A ship goes
  with all aboard it as they see it go, if it fits; one that doesn't flies on by. What's seen in it (the
  lens's `rift` module) is what light through the throat comes to; light by it is strongly bent, what's behind it seen in Einstein rings of its own outline, but it pulls nothing. Purple tendrils wave out of it (the user's); they're only light. In the End it's seen from the main island. A way there with no
  stronghold, and home from it.
- **Strongholds' portals** (`EndPortals`; the config's End Portals) don't lead to the End then, but onto a world of some star's, by the
  portal: one that can be lived on if that star has any, on dry ground, one way. Or they never open, or lead to the End as the game has it.
- **`/astronautics space orbit wormhole [distance]`** puts you by the nearest between stars, `rift` by the home system's, the rift to the End.

## Gas and dust

A galaxy's gas and the dust in it (built: physics-core `GalaxyShape.gas` and `births`, `GalaxyVolume`; `GalaxyGas`, galaxy.glsl). All
of it from the galaxy's design and seed, so a galaxy's own, and the same on every client.
- **Where it is:** in disks, a sheet thinner than their stars', reaching farther out; thickest in dark lanes down the arms' inner
  edges, with feathers off them where the arms' spurs leave; little between the arms. A ring's and an irregular's clumps have their own; disks
  without arms little, bulges, bars and ellipticals none. The model's smooth; its clouds (billows, sheets and threads) are drawn from noise.
- **Dust dims and reddens** what's behind it: dark rifts through the galaxy's band, its core mostly hidden (an active one's own light too), black lanes on the map: as in real
  photos of the Milky Way (the user's). None's drawn right by the eye. The single stars within 30 light years aren't dimmed.
  Where there's much light all round, by the core, the whole sky's shown darker, as to an eye used to it (`GalaxyVolume.light`).
- **Gas is lit where stars are born** (the arms' knots): hydrogen's red, green-blue where it's hottest, blue where it's dust
  lit by them. Each is some hundredth of the galaxy's radius across, so a few light years in a small galaxy.
- **One look at it for all:** a shader goes along each line of sight through a picture of the galaxy's shape (made once, off thread, in
  some seconds). The sky's a picture of six faces, made a piece a frame, again as you move, each new one faded in over the last; the faint
  countless stars are points in it, so dust hides them too. It's in every sky there is: space's, a planet's by night, through wormholes,
  under a shader pack. The map's the same from outside, or from in it close to.

## Stars' lives

Approved by the user 2026-12-30, with pictures: https://claude.ai/artifact/1F2iCF1eVU3wEaeXWMzfx6. The Sun never changes.

**Stages** (built: physics-core `Stellar.evolve`), by a star's birth mass and age: newborn, in its disk (3 million years at most); its main
sequence, slowly brighter; its last tenth: a red giant (under 8 suns; the Sun out to Earth's orbit), a red supergiant (8 to 25; one of 15 suns
to 4 AU), or a Wolf-Rayet star (over 25: its own light's stripped it to its hot inside); then a white dwarf, neutron star or black hole.
- **Ages go by place** (built: `Stellar.age`): where stars are being born (`GalaxyShape.births`, the arms' glowing knots) many are a few
  million years old, so blue and heavy ones are there; bulges and bars have had none new for over half the galaxy's life.
- **Planets have been through what their star has** (built: `StarHistory`): laid out by the light it was born with; swallowed as it swells;
  bare cinders where it's been over 900 K; seas boiled away; twice as far out round a white dwarf, by the mass it's lost. A newborn's are
  half made, molten. A star that's exploded keeps none: the few round neutron stars and black holes are rock that fell back.

**Supernovae** (all built). By the real odds a galaxy of a million stars has one each 630 000 hours of play, so they're made common, as pulsars are:
about one each 40 hours somewhere in the galaxy, or the real odds if those are more often (a full Milky Way's: 3 hours). A config setting (`supernovaHours`, kept with a new world's galaxy), 0 for none.
- **The calendar** (built: `Deaths`): time cut into slots, back and ahead, each with one death from the galaxy's seed: when, where (by `births`), which sort.
  Nothing's searched for, so the galaxy's size costs nothing, and all agree. Those past are the clouds to visit (some 250, up to 30 000 years old),
  those ahead the doomed stars. One in four's a white dwarf that's taken too much from its companion: nothing's left, the companion's flung off.
  It dies on the galactic clock (the game's time, never back; time warp doesn't hurry it). Its star's one the galaxy has anyway, changed.
- **Their clouds** (built: `Novas`, nova.fsh): some thousand years of what the star was made of, red and blue, then a thin torn front of teal and red, faded at
  30 000 years; a lighter star's shell, teal in orange, 20 000. In a galaxy smaller than the Milky Way they're smaller (by the root of its size), and
  supernovae are kept 3% of its radius apart, or they'd fill its arms and wash out the sky. Far ones are part of the sky's picture, near ones drawn live at half size; all on the map.
- **Light's own time** (built: `SpaceSky`): seen N years later N light years off, 20 minutes of play a year. Glaring for some five minutes (a real one's 100
  days), gone in about an hour. Outrun it by warp, and it's seen again. As bright as some 5 full moons
  100 light years off: seen by day too, and by night it lights the ground (not yet under a shader pack, which lights its own nights).
- **Its planets** (built: physics-core `Wreck`; of 15 suns): a flash that takes the air off the day side, then the blast, 34 seconds an AU (slowed
  60 times). Within 4 AU they're swallowed before; to 14 AU rock's broken up into a belt of debris, flung out; to 100 AU molten: class E, seas of
  lava and glowing slag under an open sky, seen glowing by night and from space; past that scorched, bare of air and ice (class D). Giants
  lose up to a tenth. Nothing holds them then: they go on straight, rogue worlds.
- **What's been built there is destroyed,** for good (the user's yes), never unwarned (`Supernovae`). A struck world's dimension is deleted, and it's a
  new one under a new path ("3" is "3w"): no ruins are kept, not even far out (the user's word, 2026-12-31).
- **Dying of it** (`Supernovae.Ending`, `NovaFlash`): it shakes from 40 seconds before, embers from 12, a wall of fire comes over the horizon from 6, in the
  last 5 the ground's torn up and players thrown; then white, then black. Its own death messages, by how. Totems don't help; creative and
  spectators are spared. Whoever left the game there dies of it as they come back. A dimension with someone dead in it is only removed once they've respawned.
- **Warnings** (`Doomed`): a doomed star's known to all once a player's been in its system; they're told in chat, and all are at 10 hours, an hour, 10 minutes and one. The
  galaxy's map rings it in red, that and its system's map count down; there, the screen does for the last 10 minutes, and till the blast comes.
- **Neighbours** within 25 light years (`Doomed.radiation`): from when its light comes, an hour of radiation under open sky (1 to 5 damage each 4 seconds, by
  how near); any roof keeps it off, and nothing on the ground's touched.

**Order,** pictures from the game after each: (1) stages, ages by place, planets by history (built); (2) each stage's look, near and in the sky, plain and
under a pack; (3) clouds and shells left by the dead, in the sky, near and on the map (built); (4) the calendar, and light's own time (built); (5) the explosion from
inside its system, and its planets (built); (6) warnings, and radiation nearby (built).

## Sound

Sound travels at the dimension's Mach 1: heard distance ÷ a late, from where it was made; Doppler-shifted; silent
ahead of a supersonic source, a boom as its cone passes; nothing in vacuum but through what you're touching.

## Dampeners and orbital mechanics

Flight is Newton's to start, KSP's: thrust changes velocity, nothing slows it, gravity pulls, and a ship coasts on its
orbit, patched conics (spheres of influence, built: SphereFrames; exact Kepler rails for bodies, built: PlayOrbit). On
that, KSP's tools: ships far from players coasting on rails (as LocalFrames moves a frame along its orbit) and so time
warp, attitude hold by gyroscopes alone (prograde, retrograde, normal, radial, a target: SAS), and the flight computer's
orbit display and maneuver nodes (below).

Dampeners (built: FlightPhysics) are off to start, and fire the RCS jets alone: a fine hold, for docking and landing,
not a way to fly (a ship's main thrust is its pilot's; a heavy ship won't hover on its RCS). They hold a ship still
against a reference: the dimension's own frame now; near a planet, its turning ground (ω × r, blended away with height
over the shell's first few thousand blocks, so hovering over the shell is hovering over one place, and crossing it
jolts nothing); and a target, a station or another ship (relative dampeners: the nearest within docking range, or one
picked from the control panel), held still against it: both in the same fall, only their relative motion and drift taken
out, so a ship eases onto a station's pad as onto ground.

## Ships: engines, RCS and reaction wheels (to rework from Space Engineers' way)

Built now (FlightPhysics, Flight): Space Engineers' ships, thrusters on every face, the movement keys firing whichever
push that way. For KSP's flight, by roles:
- **Space Casing** (the user's; its name may change): rockets' own casing, beside Create's andesite, brass, copper and
  train ones: a block with connected textures, a rocket's hull and tanks one smooth skin, and what its parts are made
  from (engines, RCS jets, gyroscopes, decouplers, clamps, control panels), their own metal its look (now a plain tinted
  one; still styled as another block by Copycat). As Create's casings: laid by its sheet or alloy on a block in the
  world, and shafts, cogs and pipes encased in it. To settle: what it's made of; whether it's lighter than the others,
  stands re-entry's heat, or holds air in.
- **Inconel** (the user's; built: `AstronauticsBlocks`, `tools/inconel_textures.py`): the alloy the flight parts are made of, in brass's place in
  their look. 3 nickel, 1 chromium and 1 iron in a superheated mixer make 5; pressed into sheets; on industrial iron, its casing (dark plate framed
  in it, faces joined). Nickel's an ore, in the overworld as much as Create's zinc and on planets by how rich each is in it: it has to be had before
  any flight. Chromium's crushed out of scorchia, in the nether and on volcanic ground. The parts' own recipes (the user's yes): a crafting table's
  for the small ones, Create's mechanical crafters for a large engine, of four small ones; only Create's and vanilla's things beside inconel, as
  Aeronautics may be missing. Warp cores and coils, maglev and Krasnikov tracks: to do.
- **Hull shapes** (the user's): rockets are cylinders that come to a point, so copycat blocks that make many-sided bodies,
  taking on any full block's look (Space Casing's to start; Copycat has the taking on and giving back).
  - **What they have to make:** a body's walls round it, eight sides (45°) and sixteen (22.5° between, slopes of one in two);
    a **nose cone**, and tapers from one width to another (stages, fairings, boat tails), those same sides leaning in over a
    few heights, gentle or blunt, to a tip; fins, thin and swept. Solid, or a panel's thickness to be hollow inside.
  - **Mostly freeform angles** (the user's): the sides above are what's ready made, not all there is. A face is to lean whichever way and
    however much its builder likes, each corner of a piece moved by itself, so that ships can be sleek for the air's sake or any
    shape that looks good: swept and curved wings, lifting bodies, blended noses, not cylinders only.
    Its corners are points put on a frame, plates stretched between them; **locked to 16x** (the user's): the points on sixteenths of a
    block, the plates' textures at 16 pixels a block however they lean. Lift and drag go by the shape so made. Pictures first.
  - **Hull panels are copycats** (the user's), taking on any block's look and about any tessellated shape, and cheap enough to be
    **decorative blocks** in ordinary builds too. For that (to check): baked into their chunk's mesh as other blocks are, nothing
    drawn each frame; a block's shape kept once for all that share it. By Archie's own baked models (the user's; Archie's in use
    already, these not yet): a `DataModel`, its quads made from what its block entity, a `ModelDataSource`, hands it (its corners and the
    block it's as), put in by `ModelBakeEvents`, and `ArchieModels.refresh` when that changes.
  - **How:** rather than a block for each angle, one whose corners are moved in by steps, its faces the planes between them;
    common ones ready made. And a tool that lays a whole ring, cone or taper of them: how wide, how many sides, how tall.
  - **For the air's sake** each piece knows its true faces (which way, how big), not its cube's: what drag, lift and entry's
    heat go by, only those open to the flow counted, so a pointed nose is worth building. Aerodynamics (step 10) needs these first.
  - **Windows of any shape** (the user's) in the same panels: a panel may be glass, whole or framed, its corners as free as a hull's,
    so canopies, portholes and long bridge windows follow the hull's curve. Air-tight as the rest. To check: glass sorted with other
    see-through blocks, and under shader packs.
    Windows cost **hull integrity**, bulkheads and ribbing give it back (the user's): the bigger the span of glass with nothing behind
    it, the weaker. It could be what sets each ship's own crush limit in a giant's air (one number for all ships till then).
  - **Control surfaces** (the user's): ailerons, elevators, rudders and flaps, hinged on a wing's back edge and shaped as hulls are,
    turned a few degrees either way; what they push goes by the air's thickness and the speed through it, so they do nothing in space.
    Copycats too, as the hull panels. These and the controller wait for aerodynamics (step 10).
  - **A flight controller for planes** (the user's): the yoke's turn shared out among whatever surfaces a ship has, by where each is
    and which way it turns the ship; it damps pitch, roll and yaw, trims for level flight, and holds heading, height and speed.
    SAS and the flight computer's steering go through it too: surfaces in thick air, gyroscopes, gimbals and jets out of it.
  - To check: collision (the game's shapes are boxes, a slope steps of them; what Sable's takes for a ship's); a smooth
    skin's textures over slanting faces; whether to work with Create: Copycats+'s shapes when it's installed.
- **Engines** (the main thrusters) push only along their nozzles, on a **throttle**: a lever, set and left (up and down,
  full, cut), not held keys. **Gimbals** (built: Gimbals): hydrogen and atmospheric engines tilt their nozzles up to 5° while
  firing, to turn the ship before its gyroscopes and RCS are asked for the rest; an ion engine's grid is fixed. By kind: **atmospheric**
  (air-breathing: efficient, its thrust falling away as the air thins, none above it), **hydrogen** (a chemical rocket:
  anywhere, strong, thirsty), **ion** (electric: a whisper of thrust, very efficient, vacuum only).
- **RCS jets** translate the ship (their own keys, toggled, as KSP's), hold it for the dampeners (built), and help it turn.
  An RCS block is a hub on the hull with four small nozzles along it, each firing alone (the user's: as real ones are): none
  pushes straight off or into the hull, so a ship needs them on its top or bottom as well as its sides.
- **Their look** (the user's choice, built: ThrusterLook, thruster_obj.py): machinery in the open on a plate of inconel
  casing, in copper and iron, the nozzles inconel. A casing or any
  full block used on an engine closes it, its machinery in a casing of that block (Copycat; sneak with an empty hand to open it).
- **Gyroscopes** are reaction wheels: turning, and holding an attitude (SAS: prograde, retrograde, normal, radial, a
  target).
  - **Their look** (the user's pick of three; built), "Reaction Wheel" in game: a full block of inconel casing (or styled as
    another block, by Copycat), a round window in each face and an inconel flywheel in each window, those either side on one
    shaft: a pair for each axis. Each pair idles, and speeds up with the turn it's giving about its axis, the other way
    round from it. The same from every side, so it has no facing. Its item's the same model, its wheels still.
- **SAS** (built; on to start): the gyroscopes, and the RCS jets for what they can't, hold the ship's heading about
  axes the pilot isn't turning; apart from the dampeners (off to start: holding still where it is). What keeps a
  rocket pointing up through its ascent (engines' gimbals help keep it there under thrust).
- **The controls' rework: modular control panels, based on Loconautics'** (in the cockpit's place; built with the flight
  computer, step 9): panel blocks, their slots holding modules, each bound to what it drives or reads (a block aboard, or
  a frequency). The throttle and switches are the ship's, so whatever sets one, the others show it. A big ship's bridge is
  these, one station each (helm, with the yoke; navigation; engineering); a small one's, one panel before its seat.
  (ComputerCraft can drive the same.)
  **Built, its first step** (the look and the order agreed with the user, 2026-12-30): the panels and their corners, the seat, the
  yoke, a throttle lever, a bank of four switches, an engine-cut button, gauges and the navball (`content/flight/panel`, drawn by
  `client/flight/PanelLook`); the cockpit and control seat are gone. **Its second** (the same night): the ship's
  actions on the hotbar (`client/flight/HelmBar`: SAS, a page of marks to hold, RCS, dampeners, engines, full, cut, let go), and SAS holding the
  navball's marks, picked there or clicked on the ball (`content/flight/FlightMarks`: worked out the same on the server as the ball's
  are drawn). Still to come: holding a target or a burn; groups of engines, stage, gimbal and warp; holographic boxes; frequencies.
  - **How it's kept:** what a ship's set to (ShipSettings: throttle, SAS, RCS, dampeners, engines) is on every panel aboard, each change
    numbered, the latest the ship's; so it goes wherever the blocks go, and a panel put aboard later takes it up. On the ground, panels that
    touch are one. The throttle stays as it's left with nobody aboard.
  - **How it flies:** the main engines all push along their own nozzles, as far as the throttle's set; the RCS jets, switched on, move it along
    its axes; the dampeners hold it with the jets where neither pushes. KSP's keys: WASD and QE, Shift and Ctrl for the throttle, Z
    full, X none, T SAS, R jets, C dampeners, HN, JL and IK to move by the jets, Alt to look round.
  - **Fitting:** a module's used on its slot; Create's wrench takes it off; sneaking with an empty hand puts a switch, lever or gauge on the
    next thing it can be on. A block used on the panel styles it, as the other parts.
  - **Panels turn corners,** as stairs do, shaping themselves to their neighbours: a U round a seat, say, the throttle on
    the left, the yoke in the middle, warp on the right. A block's four quarters are where its slots can be, as a stair's
    raised part is: a straight panel has 2 side by side; a corner 3, in an L, or 1, by which way it bends. A small module
    takes one slot, a wide one (the yoke) two side by side, on one panel or straddling two; never the middle one, in a
    corner's bend, which is turned 45 degrees (the user's rules, 2026-12-30). The slots are on the half away from the one who sits there (room for their legs), so a
    U's own corners are the 3s. A module faces the way its arm does; the one in the L's bend, half way between. A panel
    that a neighbour's coming or going would bend, its modules not fitting any more, keeps its shape: nothing's dropped.
  - **As Loconautics does it** (its source read, at github.com/Creators-of-Locomotion/Create-Loconautics; MIT but for its art,
    which is all rights reserved: ours our own): a block's face in four quadrants, as Create's factory gauges have it, but
    its own classes, not Create's; each a part or empty, clicks going to the quadrant nearest; a part alone may sit in the middle; its
    parts drawn by Flywheel; frequencies bound as a redstone link's. Its kinds of part are a fixed list (an enum): ours are
    a registry. If any of its code is used, its notice is kept.
  - **The seat** (the user's idea): a plain one of ours, no controls in it, before any panel, in the control seat's and the
    cockpit's place. A subclass of Create's SeatBlock, with Create's own SeatEntity in it, not one of ours: the portals' mod
    (IPShipRiderCarry, read in its bytecode) carries whatever's ridden in a ship's plot over with its rider, and tries for a
    while to sit back down one who's come off, where there's a SeatBlock with nobody's seat left in it, by Create's
    sitDown, which makes Create's entity. The two present seats let go between space and a planet (the user's
    finding), and Create's own did too: the move takes the ship's old blocks away, the seat's entity with them, before its
    riders are moved, and only sits them down again half a second on. So our crossings sit them down themselves, at once
    (Seated), and their look aboard is put back (SeatedLook); the mod's own later tries are left for when that can't be done.
    A test crosses each way in Create's and in ours, the yoke still in their hands (seatedAcrossTheShell). Through ordinary portals it's still that mod's half second.
  - **The yoke** module is how a ship is flown. Clicked, seated or standing, it captures the mouse and centres it: the mouse
    then moves the yoke, not the view; Escape lets go (and doesn't open the game's menu). While it's held, the pilot's keys
    are the ship's: pitch, yaw and roll on WASD and QE; throttle up and down, full and cut (notched, set and left); RCS
    translation, SAS and dampeners toggled.
  - **Actions on the hotbar,** while the yoke's held, as a spectator's is its menu: a number key or the wheel picks one, the
    same key again (or a click) does it, and one may open a page of more: stage, SAS and its modes, RCS, dampeners, gimbal
    lock, engine groups, docking clamps, warp, the autopilot's plans; each lit when on, and greyed when the ship has
    nothing for it. Let go, the hotbar's the player's own again.
  - **Modules worked by hand:** levers (throttle, a group of engines), switches (SAS, its mode, dampeners, RCS, gimbal lock)
    and buttons (stage, cut, warp) are clicked where they are on the panel, by anyone at it. (The
    pilot, the mouse the yoke's, has them on the hotbar, or lets go first.)
  - **Their models** (made by script for now, `src/main/models/flare/panel_parts_obj.py`, as the thrusters'; Blockbench's could take their place part by part) go with Create's, whatever moves a part of its own turning or sliding about
    its own pivot: the yoke's column (pitch) and wheel (roll), a throttle's handle, a lever's arm, a switch's toggle, a
    button's cap, a guard's lid, a gauge's needle. Drawn over the still housing as Create draws its moving parts, each
    where what it's bound to is, eased there; so set from the hotbar, by another player or by the autopilot, it's seen to
    move. What's clicked is the part where it is then.
  - **Drawn with Flywheel,** as Create's moving parts are: a panel one visual, its modules' parts instances of shared
    models, a part's place changed only when it moves; so a bridge of a hundred switches costs little. Without it (its
    backend off, or a shader pack it can't draw under) a plain renderer draws the same parts. To check: a panel on a
    Sable ship, and one seen through a portal.
  - **Modules are a registry** (`astronautics:control_module`), so other mods add their own; ours are registered the same
    way, by nothing they can't use. A module's type says: whether it's small or wide (one slot or two); what it holds and saves (a codec) and sends;
    what it can be bound to; what a click, a drag or the wheel does to it, on the server; the shape clicked, as it is then;
    and, registered on the client alone, its parts (models, pivots, and where each is for a state) and its settings'
    screen. From the parts both the Flywheel visual and the plain renderer are made, so a mod writes neither unless it
    wants to. What's bound to is a registry too (`astronautics:control_channel`: throttle, SAS, stage, an altitude...: its kind
    of value, whether it's read or set too), so a mod's lever can work our engines, or our lever its machine. A module
    whose mod is gone is kept as it was saved, and shown as a blank plate.
  - **Read:** gauges (altitude, vertical speed, speed over the ground or the orbit, apoapsis and periapsis, Δv, a tank, an
    engine's thrust) and the flight computer's displays; and **holographic boxes** floating above the panel, each set up by
    the player: what it shows, where it floats, how big.
  - **The navball** (the user's idea, KSP's): a ball in a housing, the ship's attitude at a glance: sky's half over the
    ground's, the horizon between, pitch lines and headings on it, true north's (as F3's), turning behind a fixed mark for
    the way the ship's nose points. Its horizon's that of the body whose sphere the ship's in, in orbit too; far from any,
    the star's. On it the marks SAS holds to: prograde and retrograde, normal and its opposite, radial in and out, the
    target and away from it, and the next node's burn. Its speed's under it, and what that's against, which the marks
    follow: the ground, the orbit or the target, changed by a click, and by itself on the way up and down. A module like
    the others: a wide one (two slots), a ball really turning, drawn by Flywheel; or a holographic box, for a ship with no room, or in a
    pilot's view. Beside the ball a screen has the body it's against, speed, altitude, heading and pitch. Clicking a mark on it
    sets SAS to hold that, if the ship can.
  - **A viewscreen** (the user's, after Star Trek's): a bridge needn't be at the hull, behind a window: it can be deep in the ship, a
    camera outside and a big screen before the seats. A block of our own, any number of them side by side one screen (as Create's
    display boards join), showing one **view**, or a few side by side, each view a kind in a registry
    (`astronautics:screen_view`), so other mods can add theirs:
    - the flight computer's (the user's): the map of the system and the ship's orbit, with its nodes; the navball large; approach to a
      target, for docking; the ground beneath, for landing; the staging and its Δv; the ship's state (tanks, power, engines, hull);
      any of the panel's gauges, large; a survey satellite's map;
    - **a camera's**: what one sees, with the way it's going and what it's aimed at drawn over it. Every ship has some with none
      built (the user's idea): ahead, astern, to either side, above and below, each just off the middle of that side of its
      bounds, where its own hull isn't in the way (found again when its blocks change), and one going round it from outside; which way is
      ahead is its helm's. They're nothing in the world, only places to look from. **Camera blocks** placed by hand are listed with
      them, by the names they're given: one on a docking port looks out along it, and with a port for its target the
      docking view's marks are drawn on its picture (how far, how fast, how far off line and turned). Only the ship's own, and those of
      ships docked to it; none sees anything while no screen shows it.
      A second view of the world has to draw our sky, globes and far terrain: to be tried first, and what it costs (fewer
      frames a second, and coarser far terrain, for it), drawn as the portals' other sides are. *Vista* (MehVahdJukaar's), whose
      televisions show live what a viewfinder sees: if it's there, its viewfinders on the ship are listed as cameras too, not
      needed; if its licence and what it lets other mods do allow.
    Which it shows is picked at the screen, by a module on the panel (which also turns and zooms a camera), or by a program:
  - **ComputerCraft** (the user's; optional): a screen is a peripheral. A program can pick its view (`getViews()`, `setView(name,
    options)`), split it, and aim and zoom its camera; and draw on it what's its own (the user's):
    - **overlays**, over whatever view's shown, a camera's or the flight computer's: text, lines, boxes, bars and icons, each a thing
      with a name, changed or taken away by it, so nothing's redrawn that hasn't changed. Placed on the screen; or **in the world**,
      at a place, a ship or a body, and then drawn where that is in the picture, following it, an arrow at the edge if it's out of view;
    - **statuses**: a line with a name, a value and how it stands (good, warning, alarm), listed by the ship's state view among our own, so
      a program's reactor is read where the tanks and engines are; an alarm shows on every screen of the ship, whatever its view;
    - **a view of its own**: drawn on as CC's monitor is (its `term` calls), so a program written for a monitor runs on it as it is, and
      picked from the list like any other, by the name the program gives it.
    What's drawn is kept by the screen's own ship and sent to those who see it, so many to a screen and so often at most; it goes when
    its computer's off or taken away. (The guidance computer's a peripheral already planned: below.)
  - **With Extra Gauges installed** (an optional dependency: nothing of ours needs it): it extends Create's factory
    gauges to arbitrary logic, so orbital quantities are offered there as gauges too, readable by its logic like any
    other: altitude, vertical and orbital speed, apoapsis and periapsis and the time to each, period, inclination, the
    sphere the ship's in and the time to its edge, Δv left, the time to the next node and its burn, a target's
    distance and closing speed. The same readings as the panel's gauges and the guidance computer's API, from one
    source. To check when building: Extra Gauges' API for a new gauge kind, and the mod adding gauges for Sable ships
    (what it already reads, so we add orbital readings rather than repeat its own).

- **Decouplers and staging:** a decoupler is a plate between stages (on a side face, a radial one, for boosters).
  Fired, it's spent (removed, a little debris): Sable's connectivity check splits the ship there, as tides tear one
  (SableSpacetimeForces), each half keeping its velocity, and the two are pushed apart, equal and opposite along the
  plate (impulses along each ship's own axes), by a configured force. Each half counts its own parts again; a spent
  stage, no yoke aboard, coasts, and far from players goes on rails or is cleared as debris. Still one ship after
  (something else joining the stages), it tells the pilot. **Staging** is an order of these and engines' ignitions,
  each stage fired in turn by one button (a panel's, redstone, ComputerCraft). To check: whether a
  block can stop joining without going (KSP's decoupler stays on one stage); whether Sable merges ships (docking ports;
  until then a docked ship is held fast to the other, not one with it).

- **Shuttles: landing craft, Star Trek's way.** Small ships land on planets and lift off them, not as rockets but
  hovering: travel between planets is at impulse (below), not on transfer orbits, so nothing needs a rocket's Δv.
  - **The impulse engine:** a powered drive (energy, no reaction mass: its reach unlimited by Δv), working in air and
    vacuum alike, thrust to weight 2 to 3 for a small ship on a surface. No top speed is set (decided with the user): what
    it takes is special relativity's, (γ − 1)mc², and as much again to stop, so 80 to 90% of light is about where it's no longer worth it: 0.67 mc² at 0.8, 1.29
    at 0.9, 2.2 at 0.95, 6.1 at 0.99.
    **What's seen at such speeds** (the user's, for the plan): light shifted blue ahead and red behind, and lengths contracted along
    the way you go (planets, rings and other ships flattened, distances ahead shorter), and
    aberration (agreed): the stars crowding toward where you're going. All of it comes of the one boost.
    **Built** (ImpulseDrive, Relativity, SwiftSky): switched to impulse in space (V, or the helm's or a panel's switch), the engines push the ship's
    *frame*, with everything aboard at rest in it, by momentum: a small ship's at half of light in about a minute, and never at light. The lever's by its
    fourth power, so the bottom of it's still fine enough to come alongside with. Clocks aboard run slower by γ. The sky's the exact boost of what's out
    there; worlds' outlines stay round under it (their contraction and the light's delay come to a turn). Run at a world or a star, it's stopped short and
    left in orbit round it. "Go to" flies it at impulse with the switch on (Dash, Dashes) if there's enough fuel, by ordinary burns if not: some seven minutes to
    Mars and two and a half to the Moon, as reckoned (DashTest). Anywhere else (air, a wormhole's mouth) they're ordinary thrusters.
  - **The antigravity drive** (built: AntigravityDrive, Antigravity; the user's: a powered version of what end stone does of itself, for a much more controlled way down and up):
    a wheel of end stone spun between two octagons of inconel casing, three blocks across and two high, on a shaft in the middle of the side it stands on; and a compact one of a
    single block, its shaft right through it. Create's rotation powers it: the faster it's turned, the more weight it carries (`flight.antigravity_lift`, `flight.compact_lift`: at 256
    RPM some 1 100 blocks' on Earth, and 110). Switched on (U, or the helm's or a panel's switch), what weight there is comes off its ship evenly, wherever the drive is aboard: it hangs
    where it is, and its pilot's up and down keys raise and lower it at 8 blocks a second. With its engines pushing it up or down it only carries, so it's flown as if there were
    no weight. Too heavy for its drives, it's as much lighter as they manage. In space there's nothing to carry. It's made of end stone, so the End's reached without it: the rift's over ground there.
  - **Casing joined** (the user's): on parts bigger than a block, and decks of impulse engines side by side, inconel casing's frame runs round the whole of a surface, not
    each block of it, as blocks of the casing do over a wall (JoinedCasing; items the same, thruster_obj.py's `joined`). Parts styled as a block whose textures join (any of Create's casings, or
    another's by its CTModel) join as it does (the user's: "the copycat parts need to connect too"; JoinedStyle): over the part, into blocks of it and other parts styled as it
    beside it, and those into the part (by its block's appearance). Looked at again twice a second, so walls may change round them.
  - **Dampeners over the ground:** with antigravity carrying the weight, the RCS dampeners hold it still over a pad;
    near a planet against its turning ground (its sphere's ground moves some 250 blocks a second at Earth's equator).
  - **Landing gear** (Space Engineers'): a pad that, touching ground or another ship and locked (a key, redstone, or
    on contact), holds fast by a Sable fixed joint to what it touches (the world, or the other body): a parked ship
    can't slide, tip or be shoved; a shuttle locked in a moving station's hangar rides with it; a ship locks onto an
    asteroid or a hull. Unlocked, the joint's gone. Shown with the other switches (on a panel). To check:
    a joint to the world (a static anchor) as well as between bodies.
  Down from orbit: slowed at impulse to the ground's motion under it; through the shell (its motion over the ground
  carried, small by then); under the plane, over the place it aimed for, a block for a block; antigravity on,
  dampeners on, down. Up, the same backwards. (Arriving slow keeps terrain's chunks loading ahead of it.)

**Fuels, and what opens what** (decided with the user; all built but the End's place past Neptune as the only way there):
- **Degenerate matter** fuels impulse engines. A **synchrotron** makes it, from what the Overworld and its system have. Built (Synchrotron, as proposed to the user):
  the chamber's put down, then a magnet's clicked across from it and the ring's laid between them from what's carried, as Create lays track, 4 to 64 blocks in radius;
  up to three of its quarters are cavities, which Create's rotation turns. Any heavy metal (`astronautics:heavy_metals`) goes in, 36 ingots a bead; the bigger the ring and the
  higher its beam, the more it makes. Aresite's only in its magnets. A bead's put in an impulse engine (four at most) and burnt by mass × change of speed: a small
  ship is to Mars and back on about one (`flight.impulse_fuel`).
- **Exotic matter** and degenerate matter both are needed for warp. A larger **particle accelerator** makes the two of them; building it
  takes materials from the End (dragon's breath, an end crystal, shulker shells, end rods). Built (Accelerator): laid as the synchrotron is, 24 to 192 blocks across, with
  up to five boosters (an impulse engine's coils) at the sixths of its ring. It has no push of its own: beams are led into it by beam lines, from synchrotrons and from
  smaller accelerators, one ring feeding one. What pushes is radius × beam; it takes on half as much again as it's sent, and a fifth of that more with each booster (three
  times, with five), up to its own radius. A bead of degenerate matter takes it 24 ingots; exotic matter four beads and four times as long, and a ring 96 across at full beam.
- **The dragon's heart** (the user's, 2026-12-31: a reason to kill it; built: DragonHearts): with the rift over the outer islands the dragon could be passed by, so it's what
  guards warp. Killed, it leaves its heart by the portal its death opens, and a warp core's made round one (a compact drive too, being made of a core): one for each ship. Brought
  back with end crystals it has another.
- **Warp's fuel** (built: WarpPower.takes): a bead of each in the core or the compact drive, 16 at most, by hand or by pipe. One of each is some 5 light years between stars
  whatever the drive's size, as far at a low warp as at a high one; a compact drive's gets about half as far (`flight.warp_fuel`).
- **Feeding the accelerator** (the user's): its ring can be boosted with impulse parts, and fed by many synchrotrons round it, as real ones are by smaller
  rings. A ring's size sets the most it can put out; what feeds it and its boosters bring it up to that.
  Smaller accelerators can feed a larger one as synchrotrons do (the user's, 2026-12-31), so rings can be chained: synchrotrons into an accelerator, that into a bigger one.
- **Both kinds of ring can be built in different sizes, and a full accelerator is the more efficient** (the user's, 2026-12-31). *Taken to mean:* for the same
  power it makes more degenerate matter than a synchrotron does, whatever the size of either; so a synchrotron is how one starts, and an accelerator's
  worth building even for degenerate matter alone, besides being the only one that makes exotic matter.
- **How they look** (the user's picks; the synchrotron built, SynchrotronLook): the synchrotron a round ring of any size, laid like track. The accelerator a bigger one in the same style, its
  beam pipe held by sets of three containment rings that touch nothing, afloat over aresite as the maglev is and turning slowly as it runs; the beams meet
  in an open frame, in three rings one inside another.
- So: synchrotron, impulse, the rift past Neptune (Natural wormholes), the End, its dragon's heart, accelerator, warp, the stars. Strongholds' portals don't
  shorten it (EndPortals), unless the config has them lead to the End.
- **Mars first** (the user's, 2026-12-31): Mars is reached on ordinary engines with time warp, a long journey, and what makes impulse
  engines possible is found there: **aresite**, a natural room-temperature superconductor, a dark metallic crystal. The synchrotron's magnets
  need it, and the impulse engine's, which hold its degenerate matter without touching it.
  - **Rare, so a valuable commodity:** it forms only of the very heavy elements thrown out as two neutron stars collide, so only planets
    caught in such debris have it. Mars is sure to: it was hit while it was forming, so there it's an ore all through the crust (built:
    Body.struck, `Body.ARESITE`). *Proposed:* one other world in twelve has some too, and none on Earth.
  - It levitates over magnets, and maglev trains are to use that (the user's): a track of magnets, aresite in the bogies. Pure, it pushes a
    field out and floats without locking; what locks one in place is its flaws holding the field (flux pinning), so for that it's
    doped (the user's), with zinc, Create's own (agreed). Doped, it's what the synchrotron's and the impulse engine's coils take too:
    pinning's what lets one carry a big current in a strong field. Perhaps warp coils too, later.
  - **How the tracks look** (the user's picks): an open ladder of ties between two inconel rails, standing on copper coils with red and blue
    poles for the maglev, on violet and teal cells for Krasnikov track, which has a glowing channel down its middle too. Every part's sliced
    where tracks meet (client/maglev/MaglevGuideway). The bogey: two inconel skids with aresite clamped in them, Create's slime window in its
    top, a drawbar box at each end for the coupling. Its recipe's still Create's: a train casing on the track.
- **Time warp's limit** (Flight computer, below) is for this: a ship's run at most 1 000 times as fast, and never past a tenth of light
  altogether, so it brings the Moon and Mars near and leaves the far planets and the stars to impulse and warp.
- **To settle:** the wormhole's some 43 AU out, six and a half to seven and a half hours of real time at 0.9 to 0.8 of light, speeding up and slowing down besides, and warp can't be had before it.
  Time warp isn't the way over that: it's no use at impulse.

First the controls and these roles; then **propellant and Δv**: tanks, each engine's propellant drawn by its Isp, a
ship's mass falling as it burns (Tsiolkovsky), a Δv readout, which is what makes an orbit's plan mean something.

## Capital ships

Big ships built in space that never land: moving stations (the Enterprise). They live in space's levels (a system, a
cell), local frames keeping them near their own origin wherever they go (Sable's precision never bites); they cross a
system on its orbits and engines and the gulfs between stars by warp (ShipWarp: the home for a big warp core); far from
players they coast on rails.
- **They don't land:** past a size or mass, a ship gets no patch at a planet's shell; the shell is a wall to it, and it
  holds an orbit (and a thousand-block hull never squeezes through a 256-block patch).
- **Hangars:** shuttles dock and land inside them, on relative dampeners (the moving ship their reference): to check,
  whether Sable carries a ship inside another.
- **Artificial gravity:** below (any ship's, not only theirs).
- **A bridge:** stations, not a cockpit: the helm, navigation (the flight computer), engineering.

**Warp drives by size.** A drive's power keeps a warp bubble round the whole ship (ShipWarp's: an ellipsoid round its
bounds), so the warp it reaches falls as the bubble grows: a big ship needs a big drive. The full drive (its blocks and look
built: WarpDrive, WarpLook) is a double-sided beacon: the core in the middle, a stepped pyramid of coils
above it and its mirror below, each tier both sides more power (as a beacon's levels: a bigger pyramid, a bigger bubble it can carry): one tier about a small ship's
worth, four a capital ship's bubble at interstellar warps. A compact drive, a single block for
small ships, carries a small bubble at modest warp (maybe for a while, then recharging between jumps), and a big hull
barely at all: so a shuttle can cross between stars, slowly, which makes it inadvisable but for short hops. A ship's
bubble is driven by its strongest drive alone (compact drives don't add up to a full one).

**Warp in space** (built: WarpPower, WarpFlight). A drive's tiers have powers of 1, 5, 20 and 60 (a compact one's 0.2), and the warp one reaches goes by its power for each
square block of the bubble's wall: a small ship on one tier warp 5, on four nearly 9, on a compact drive 3; a hundred-block one warp 1.5 on one, nearly 6 on four, and not past light on a
compact drive. The bubble carries the ship's *frame*, as impulse does, so nothing aboard moves; out of it, the ship goes as it did before. Between the stars, where nothing curves
space, a warp goes farther (as Cochrane's factor in Star Trek's own notes): up to 250 times (`flight.interstellar_warp`), rising from 1 at a system's edge, half of it 1 000 AU out, so a ship slows of itself on its way in.
Four light years are then 47 minutes at warp 3, eight and a half at 5, a little over one at 9; Neptune's some seconds off. Run at a world or a star, it's stopped, in orbit round it. It's switched on by B, the helm's or a
panel's switch, the throttle how far up; or by redstone. It runs on exotic and degenerate matter together (Fuels, above).

**A wake in spacetime** (the user's; its look's built: WarpWake, wake.fsh): at warp a ship drags something like a wake, or a Mach cone, through spacetime
behind it, besides what else relativity does there. From aboard:
- A cone behind it that narrows with speed as sound's does, the sine of its half angle light's speed over the ship's.
- **Its glow** (the user's): particles caught up in the shockwave light it, blue as Cherenkov light is. So it's bright in
  gas and dust, by what the galaxy has there, and faint in empty space.
- What's gathered at the bubble's front comes out as a burst ahead as the ship drops out of warp.

**The sky from in the bubble** (built: SwiftSky, swift_sky.fsh): light's followed out through the bubble's wall in the ship's own frame, where the
bubble's a still thing with space streaming back past it. So the sky's swept round the wall, brighter and bluer ahead, and there's black behind, where
nothing outside keeps up; the wake shines there. It's drawn as though it went slower than it does (1 + 0.3 ln of its speed): at hundreds of times
light's speed all there is to see would be squeezed into one thin ring.

*Still proposed:* a ship it sweeps over is shaken; long-range sensors (Space-time anomalies) pick it up; it's seen from outside.

## Ship gravity

Nothing pulls aboard a ship in space, so a **gravity generator** (built: content/gravity/GravityGenerator, a heavy black ball in turning rings; any ship's:
Space Engineers') makes a down for its decks. Its field is a box, turned and carried with its ship: from the side it stands on, as high as it's set and as far
each way across from its middle, pulling toward that side at up to 1 g. Width, length, height (up to 64 blocks each) and strength are rows on its value box; a
wrench in hand or goggles on, its box is outlined. It's turned by a shaft (Create's medium speed or faster) in the side it stands on, its stress growing with its
volume times its strength (`gravityStress` a thousand blocks at 1 g), and a redstone signal switches it off.
- **Whom it pulls:** entities in its box, by where their eyes are: players, mobs, items, arrows (not ships, not the ship itself: it pushes on
  nothing, as Space Engineers' doesn't; nor in a wormhole's throat, which has its own).
- **What they feel:** the generator works against whatever else pulls (a planet's, a star's, another field's), so the
  net pull in its box is its own: the ship's down at its strength. It replaces, not adds: a ship landed on its side
  still has its decks' down, and in a planet's gravity or out of it the decks feel the same. (Where its fields overlap,
  the strongest one's. Inside a horizon, the hole's is there still.) There's air to fall through in it, in space too.
- **Players** are stood up by it as on a planet's globe: their frames (PlayerOrientation) turned to its up and with the ship, they walk
  its deck, whichever way the ship's turned, and stepping out of it in space, they float, their frame kept. Others see them stood so.
- **Mobs and items** have no frames: they fall the field's way and rest on whatever's there; a mob walks only where the
  field's up is within 15 degrees of its level's (a ship upright), else lies where it falls till it's righted. (To look at: frames
  for mobs.)
- **Leaving a field** (out of its box, the generator switched off or broken) leaves an entity moving as it was, then
  pulled as the place pulls: weightless in space (things drift), the planet's own down on one.
- **How** (content/gravity/ShipGravity, mixin/gravity): a player's motion is along its own axes already, so its gravity's its own down. What's turned against its level has an
  orientation of its own for Sable's collisions, its body hung from its eyes.
- **In a closed hull** (to come, the user's, 2027-01-01: "the artificial gravity only exists inside the hull"): the closed space a generator's in takes its box's place, by what the
  hull system finds for its rooms and tanks; without one, its box. What's in a field is asked in one place (`ShipGravity.Field.holds`).
- **Spin gravity**, a turning ring's, is Newton's own and needs no generator: whether Sable's riders are carried round a
  spinning ship well enough to stand on its rim is to check.

## The map (G)

One map and one screen, opened on a key (G by default, rebindable), at the scale of where you are, every view of it reached by zooming: a system's if you're in one (a
frame in its space, a sphere of influence, a planet's surface), the galaxy's elsewhere; out of a system's onto the
galaxy's, and into a star's from it (GalaxyMapScreen). One scroll goes through them all: the ground close up, painted, its
globe over the same place, the system round it, the galaxy.
- **The system's** (built: client/map/SystemView), KSP's map view: its star, planets and moons, the very globes seen from space
  (Globes, by voxels of a tree of their own) in their star's light, markers far; one clicked, the view's
  round it; each one's orbit from its rails (an ellipse in its colour, brightest just behind it; moons' once their planet's near). Near a globe the view turns with it,
  so its ground stays under it; backed off, it's raised over the orbits and the star comes to the middle. Scrolled back in on your own
  planet it comes down where you left the ground's map.
- **Ships** (the user's, 2026-12-30: "ship orbits too obviously"; built: space/ShipOrbits): every ship in space in the system, however far off or put away with its
  chunks, on its orbit round the body whose sphere it's in; one clicked, how low and high it goes and its lap. Everyone sees all of them till GPS access says who may.
- **Your trajectory** (the path ahead of you is drawn, OrbitTracker's; what's marked on it, and arcs in the next sphere, to come): from where you are and how you're going, round whatever's sphere of influence you're in (a
  frame's own orbit; in a sphere, your place and velocity round its body): patched conics, the next arc where it leaves
  a sphere or meets another, in that body's frame.
- **Marked:** periapsis and apoapsis (heights, times), spheres of influence entered and left, closest approach to a
  target, nodes.
- **At real proportions** (low orbit to Neptune a billion to one): its origin on what it's round, its zoom by
  logarithm, true to any.
- **Later:** maneuver nodes set on it (the autopilot's plans).

### The ground's map

On a planet the same key opens the ground's map, Google Earth's way, laid out much as JourneyMap's and Xaero's are
but with instruments of its own (the user's: not too much like theirs): round buttons lit amber, and a dial up the left side from the ground to the
galaxy, for how high it's seen from (MapDial); the globe in its system and the galaxy are its other views. Agreed with the user, 2026-12-30:

- **Your own map first.** Till there's a satellite everyone keeps their own, as with any mapping mod: the ground they've had loaded, and
  nothing else. A satellite's members have theirs merged (the later look at each chunk kept; built: `SharedMaps`, a map a satellite kept by the server,
  shared while it's over the planet they're on), and routes over it.
- **Two satellites.** A mapping one (Survey satellites, below) adds the strips it passes over and plans routes; a GPS one shows its members, ships
  and trains live and guides turn by turn. Whoever launches one says who has it: players, a team, or everyone. What's been merged
  stays with whoever loses it.
- **Painted far, real near:** colour and height tiles zoomed out and on the minimap; zoomed right in, where the map has the detail, the far
  terrain's own voxels fade in, to tilt and turn. Ground nobody's seen: its profile, grey, without detail
  (built: client/map/Profile): the lie of its land and seas from its globe's map, a cell some 12 000 blocks; so too its globe near by, what's been seen laid on it,
  its colours coming as it's backed off, as anyone sees it in the sky.
- **Lit as the globe is** (the user's, 2026-12-30): close up it's the same planet the system's view shows, so its star lights it, day and night, lamps at
  night; zoomed out it goes on into the globe, and that into the system's view. Between them the painted map is in full light.
- **Routes** weigh slopes (walking the long way round a hill if that's quicker) and take a train line players have named if it's faster (built: Train lines).
- **One screen** (the user, 2026-12-30: the galaxy's is the same one, zoomed all the way out): the ground scrolled out is the galaxy, and the galaxy
  scrolled in on where you are, the ground, with the globe and the system between them (built).
- **True north is up,** not the blocks' (Guyou's, above); the minimap turns with you or stays north up.
- **In space, the navball** (the user's, 2026-12-30: "in space the map can have the ksp navball"; built: client/map/Navball): in the minimap's corner,
  and on the map screen at its foot, what the panel's module will be (Dampeners…, The navball): the nose the ship's if you fly it, else your own look; against
  the body whose sphere you're in; the orbit's six marks, speed and height. SAS holds a mark clicked on a panel's navball; targets and burns come with the flight computer.
- **Its own scale** (the user's: as the other two mods'): the minimap, waypoints in the world, and the map with the marks on it are sized by the window,
  not by the interface's scale (MapLook.pixels: Auto; or the interface's, or so many pixels); only the map screen's buttons and words follow that.
- **Latitude and longitude** (the user's): told under the blocks' numbers, yours and the mouse's, and on the minimap; and their lines over the map
  (MapDegrees, its own button), at round steps that suit the zoom, the equator and the prime meridian gold. They curve, the planet being folded out flat.

**Order:** 1. your own map, its screen, waypoints and the minimap (built); 2. the voxels close up (built); 3. the globe and the system's view (built, moved up at the user's word), then unseen ground's profile (built);
4. survey satellites, who has them, merged maps (built); 5. ores and structures (built), then GPS, the satellite planner and the autopilot's part in both (built); 6. walking routes (built), then the plane's and wheeled craft's autopilots for short trips (built); 7. train lines (built); 8. JourneyMap and Xaero's; 9. the ship's course marked on the system's view.

**With JourneyMap or Xaero's** (the user's, 2026-12-30: "we can also integrate"): theirs stays the player's own map, our minimap off to begin
with, and what satellites give is drawn on it: ground a satellite's seen, routes, its members and ships, and waypoints shared both ways where
they allow it. As Create draws its trains on both: JourneyMap by its API (v2: its full-screen render event, overlays, waypoints), Xaero's World
Map by a mixin into its map screen, guarded, as Create hasn't an API to use there. Create's trains are on both already. What stays on ours:
the globe, true north up, folded edges and the 3D close-up; theirs are flat, by the blocks' grid. Optional, never needed or bundled.

**How it's kept (map/, client/map/).** A tile is 256 blocks square: each column's top block, its biome, its height and how deep the
water over it is (MapTile), with its own table of blocks and biomes so it can be sent or merged as it is; a file each, in the world's
`data/astronautics/map/<level>/` or a server's `.astronautics/map/<server>/<seed>/<level>/`. Not colours: a resource pack changes those.
Over them a pyramid of painted tiles, each pixel the mean of four, height too, so relief is shaded at every zoom by its own slopes.
Everything but the reading of a loaded chunk's columns and the upload of a finished picture is on the map's own thread. A chunk is read as it loads, then
again in turn while it's near. Past a planet's edges the map's drawn again as its ground folds (PlanetNoise.Shape.onto), so it has no edge.
A level with a roof (the Nether) is mapped at the height you're at.

### GPS

The user's, 2026-12-31 (map/Gps, client/map/Guide): a ship with a **GPS transmitter** on it, left in orbit, is a positioning satellite. It reaches what's in
straight sight of it: 41% of Earth from 6,176 km, where it stays over one spot; 14% from 500 km; 2% from 52 km.
- **It takes three** ("gps normally triangulates"): a place is the crossing of its distances from three. With one in sight of someone they're somewhere in a
  circle 1,500 blocks about, with two 400; and that's all the server tells. The fourth of real GPS, for the clocks, is left out.
- **Who's seen:** players and their ships, live, however far apart, by satellites both have. A **public** one tells anyone where they are themself, and nobody
  where anyone else is (Gps.together): that takes a team, or a satellite shared with chosen players.
- **Whose a ship is:** whoever was nearest as it was first seen, so whoever built it (map/ShipOwners). The system's map shows only your own and those of
  who you share satellites with (it was every ship, to everyone), and nobody's.
- **The way there:** a waypoint, member or ship clicked on the map: a line to it, how far, and how long at the speed it's come nearer to, on the minimap and in
  the world too. It takes an exact place for you. On foot it goes along the land (Walking routes).
- **The autopilot** (content/flight/plan/Errands, client/map/Sending, Spots): with a flight computer that can land aboard, or beside you, whatever the map's guide is to has a
  button that sends the ship there, and so has any place marked on a globe (your waypoints, and who and what GPS tells of). A member's followed as they go, till it's nearly
  down, and it lands beside them; one aboard a ship in space, it comes alongside that. Only to those whose places you may know, asked again on the server each time; refused
  within 5 km on the ground, which is for cars and planes (below).
- **Landing by it:** with three of its owner's satellites in sight it lands right on the spot; without, 150 to 300 blocks off some way or other, put right if they come into
  sight before it's 250 blocks up.
- **With nobody aboard** (Unmanned): a ship whose autopilot has something to do is kept loaded, and its level going, wherever it's got to, till that's done, over a restart too.
  Costly for a journey of days, so long coasts are to go on rails (Probes).

### Walking routes

On foot (or riding), the way to where GPS guides you goes along the land (physics Walk, client/map/Routes, MapWalk).
- **The quickest, not the shortest:** each cell's crossed at a walk, slower the steeper it's climbed, much slower past a block a block (that takes digging or
  building), at half the pace in water, and through lava only if there's nothing else. So a hill's gone round if that's sooner, and over if it isn't.
- **Over what's been seen:** your own map (under its trees, the ground beside them), then what satellites have seen from orbit, as finely as that is; ground nobody's seen is
  taken as flat but slow, and the way over it's drawn faint. Found again as more's seen, as you leave it, and as who you're going to moves.
- **Far ones in two parts:** all of it in cells as coarse as it takes (512 a side), then the next 700 blocks in cells of 4. Up to 50 km; farther, straight there.
- **Shown** on the map, the minimap, and as marks on the ground ahead where they're in sight; how far along it and how long on foot. Flying or aboard a ship, it's the straight line.

### Train lines

A route takes the train when that's sooner than walking (the user's "do that", 2027-01-01; map/TrainLines, physics Rides, client/map/Lines, StationLine).
- **Named at a station:** under a station's own screen there's what calls there by a schedule that goes round for ever, and a name and a colour to give it. What's named is a line, for everyone, as
  Create's own train map is; a name rubbed out is none. Nothing else is to be set: its stops are its schedule's, in turn, and every train on the same track that makes the same ones is one of its. If its
  trains are all given another round, the line's that.
- **Its track** is the shortest Create's trains can take between each two stops, and **its times** those Create has measured (or, before it's been round, by its length and its train's top speed), how long it
  stays by its schedule's set delay (15 s, if it waits for something else), and where its trains are now.
- **A way by it:** walk to a station, wait, ride, change to another line up to 5 minutes' walk off, and walk on from the last stop. It's taken if it's to save a seventh of the time on foot, and then till walking's
  sooner. The walk to the station is found along the land as any is; the walks after it are reckoned at a quarter more than straight there. A stop that may be any of several stations is
  only used if they're all within 96 blocks (its platforms).
- **Told all along:** which station to walk to and how long till its train leaves, which line to wait for, where to get off and how long till then. It sees which train you're in, in a seat or standing, so
  the wrong one's worked on from too.
- **Drawn** on the map and the minimap in its colour, with its stops, named close up, and its trains where they're due to be by now (a button on the map's right, and a setting). The station to walk to is marked in the world.

### Cars and planes

"Plane and wheeled autopilot works too" (the user's, 2026-12-31; content/flight/trip, client/map/SignalsScreen): a flight computer with its first program in it also takes a craft over
short trips, by land or air, sent from the map by the same button as a rocket.
- **Told once what it is:** used sneaking, the computer asks whether it's a rocket, a car or a plane, how fast it's to go, and how high over the land.
- **Steered by Create's redstone links**, so it drives whatever was built, with other mods' wheels, wings and propellers, by what its pilot's levers work already: left, right, up, down,
  faster and brake each go out on a frequency of two items picked on that screen, as strong as there's need of (0 to 15), and only to what's in a link's reach. Its front's the computer's back: the
  screen faces whoever sits behind it. A plane's left and right are its rudder's; rolling it level is its builder's to see to.
- **With none set,** a plane with our panel, gyroscope and engines is flown by those, as the rocket's autopilot does it, and its pilot takes it back by the yoke or the AUTOPILOT switch. With antigravity
  enough to hold it up it doesn't need wings: it goes straight there and hangs over it.
- **A car's way** is found on its sender's own map, as a walker's but for wheels: round steep ground and woods where it can, and refused if there's only water or lava. All of it finely, up to 20 km. Ground nobody's
  seen is driven over unseen. It slows for bends, brakes at its end, and gives up, and says so, if it's stuck or a long way off its way.
- **A plane** goes straight there, over the highest land up to 480 blocks ahead, then circles till someone lands it: landing's by hand.
  With nobody by, it's only kept loaded till it's got there; it's left as it is then, and goes on circling once someone comes.
- **Where a member is** is taken as it's sent: cars and planes don't go after them as they move.
- **How it's steered is apart from where it goes** (Hands, Pilot), so another way of working a craft's controls takes no change to the rest.

### The satellite planner

The user's, 2026-12-31 (physics Constellation, map/Constellations, client/map/ConstellationView): a button on the system's map plans satellites that go up together
round the world that's looked at.
- **Picked:** what for (GPS, survey), how high, over all of it or one side; it says the fewest that do it. For exact places all over Earth: 10 at 6,176 km, 13 at 2,000,
  31 at 500, a plane each (Walker's patterns, looked through). Over one side: three over the equator that turn with it.
- **Shown:** each one's place and way round, and the ground marked by how many see it (red none, green three).
- **Set together:** who they're for is set once for all of it, and changed for all of it, one player clicked to add them; its maker's satellites take that as they come to
  their places, far off and unloaded too, and their own blocks' screens only show it. Whoever it's for sees the plan as well.
- **Sent there:** with one picked, the ship you're by is sent to the first empty place, or another that's scrolled to or clicked, and goes with nobody aboard (to the
  autopilot a place is a ship to meet that isn't there). Within 2,000 blocks of it and hardly moving from it, a satellite alone is kept there: its orbit's made to take just as
  long as its place's (Constellations.keep; it costs no fuel).
- **To come:** a carrier that drops several.

## Probes

Before impulse, a crewed rocket reaches its own planet's orbit and moons, and by a long time warp Mars; farther is real days away. An unmanned craft
doesn't mind: a probe flies a plan made before launch, and nobody waits on it.
- **Its flight plan:** the autopilot's (flight computer, below), set before it goes and flown with nobody aboard.
- **On rails, unattended:** with no player near it's data, its orbit closed form, each burn a change of its orbit (its
  Δv spent), each sphere of influence's edge crossed on its rails: no physics, no chunks loaded on the way.
- **Landing with nobody there:** where its path meets the ground, its descent's reckoned on its rails (aerobraking, a
  parachute, a retro burn) and its place fixed; it's put there as a ship (its chunk loaded a moment to set it down, or
  when a player first comes). It can fail: too steep, too fast, its Δv spent.
- **Then a ship like any:** its instruments, beacon, link; the first detail of a world (its globe's finer maps).
The same machinery as any ship far from players (rails, burns on orbits, plans), capital ships' and asteroids' alike.

## Flight computer: the autopilot

Not everyone knows orbital mechanics, so a guidance computer (MechJeb's role) flies for them: ascent to orbit,
circularize, transfers (Hohmann; Lambert's problem in general), rendezvous, velocity matching, docking approach,
landing (de-orbit, a suicide burn from the ship's mass and thrust), holding an attitude (prograde, retrograde, normal,
radial, a target). On exact Kepler rails every plan is closed form. It flies as a pilot does (throttling thrusters,
turning with the ship's torque), planning apart from flying so a player can plan and fly by hand. Tiers unlocked as
the player progresses; scriptable through ComputerCraft later.

**Agreed with the user (2026-12-30; built but for holograms and ComputerCraft):** the computer's a block put aboard, and what it can fly grows with upgrades put in
it: hold and burn; orbits; transfers; arrivals. Yoke, throttle, switches, gauges and navball work without one. Plans are set on the map's
system view, burns as marks dragged on the ship's path. Taking the yoke gives the pilot the ship at once and pauses the autopilot; one
press hands it back. Time warp is built with the plans, not after: the coast to the Moon is 44 hours. In order: panels and flying
(built); the hotbar and holds; plans, burns and time warp; going places (circularize, transfers, meeting ships, climbing to orbit, landing);
holograms and ComputerCraft.

**Time warp** (a ship's own: the user's, since others play in the same sky): it runs one coasting ship along its way faster. Its story is
time dilation (the user's: "a matter of reference frame"): time goes slow aboard, so for those aboard everything in space (planets, moons, other ships)
goes on faster with them, while everyone else sees only where the ship is. Its frame has its own time (LocalFrames.Frame: pace, ahead, own), which its
plan and its map go by, so a planet's met where it really will be. The journey over (nothing planned, and in some body's pull) it goes back to everyone's
time, whole days of the planet it's round dropped and the rest eased out in 5 seconds. A ship not alone in its frame is given its own.
Asked for by anyone aboard: on the map, or by , and . as KSP's. It stops a minute ahead of a burn, and goes on after it; stops at a hand on the yoke or an
engine lit, by a wormhole or among asteroids; slows to the game's pace across a sphere of influence's edge; and goes no faster than lets a low
orbit be followed. At the limit (config, 1 000 times), on the cheapest way from low orbit: the Moon 3 minutes, Mars 2 ¾ hours, Jupiter 11, Neptune 5 days.

**Going places** (Voyages, Arrivals; the routes are physics-core's Transfers and Guidance): a body picked on the map, its ship's sent to a circle round it at a
height that's chosen, or to another ship, to stop by it; or down to the ground in the middle of the view. The computer works out the burns one leg at a time and puts them
right on the way. Its programs, each doing what those before it do: 1 hold and burn; 2 orbits; 3 other bodies and ships; 4 taking off and landing.
Up is straight up through the air, then over and round into the lowest circle. Down is from that circle: turned to pass over the place, braked to a stop over
it just outside the shell, let down upright on its engines. An engine that can't push 1.15 times the ship's weight there says so and stays put.
With antigravity drives aboard, turning, the autopilot has them carry what they can all the way up to orbit and down from it (Guidance's carry), switched on or not: its engines have only
the rest to do, so ion engines, hardly any use in thick air, take a ship up, and one too heavy for its engines to hold up at all lands gently.
A ship's drag on a planet is its air's: Sable's at Earth's sea, thinning with height, none on a world without air.

**At warp with the autopilot** (Warps; what steers it is physics-core's Cruise): with the warp switch on, "Go to" flies a ship at warp to any world by its star, and to another
star it always does. That star's map, come to from the galaxy's, sends it to one of its worlds, to a ship there, down to a world's ground, or to the star itself; it says how long
that takes at the warp the drive gets to as it's set. It needs a drive with fuel for a quarter more than the way, a panel, and the computer's third program (the fourth from or to
the ground). It turns the drive to face the way, goes as fast as has it a third as near every three seconds (so never past it), and goes wide of worlds and stars that are in between.
It comes out of warp on the circle it was sent to, already going round, and by ordinary burns from there (a landing, coming alongside a ship). The yoke
taken, the autopilot's paused as ever, the ship still at the warp it was.

**Planned on the ground** (the user's, who found it hard to plan in real time): standing on a planet, the map draws the lowest circle the ship
would come up to were it to take off now (Arrivals.lifted), and burns are put on it as in space. Their times are kept from when it's in orbit
(FlightPlan.before). "Take Off" flies it up; or a hand on the yoke does. Once it's in orbit each burn is made as far round as it was drawn when it left,
the next time it comes by there, however long the climb really took (Guidance.again). Playing alone, the map also has a pause button (Space): plans
can be made while it's paused, and the ship sets off once it's not. A world others are in never pauses.

**Flight plans:** what it flies is a plan, a list of steps: maneuver nodes (when, which way, how much Δv), its
captures at spheres of influence, staging, entry and landing, holds, waits. One autopilot, whoever's aboard:
- **Crewed,** a player makes a plan (or a step of one: "circularize") and the autopilot flies it, the player free to
  take over, change it or hand it back; it runs on as long as the ship's loaded.
- **Uncrewed,** the same plan flies on rails with nobody near (Probes): each burn a change of orbit, each step checked
  against what's left (Δv, power), the plan stopping where it can't go on.
- **One plan, either way:** a ship loaded mid-plan (a player coming near) goes on flying it with its thrusters; one
  left goes on on its rails. ComputerCraft writes and reads plans, not a separate autopilot.

**The guidance computer is a ComputerCraft peripheral** (CC: Tweaked), and its API is extensive: whatever the
autopilot reads or does, a script can read or do too, so players can write their own guidance, displays and mission
logic. It's grouped by what it's for, in true blocks and seconds, frames and bodies named, results as tables:
- **State:** where it is and how it moves (in its frame, against any body), its orbit's elements and what follows from
  them (apoapsis, periapsis, period, time to each, inclination against the body's equator), the sphere it's in,
  attitude and turn rates, mass, thrust, Δv per stage, fuel and power, its proper time.
- **Prediction:** its patched-conic trajectory (each sphere crossed, encounters, where it would hit ground), its orbit
  at a time to come, closest approach to a target.
- **Targets:** bodies, ships, beacons, docking ports; their orbits, place and velocity against it, phase angles,
  transfer windows.
- **Planning:** the autopilot's solvers on call, returning maneuver nodes without flying them: circularize, Hohmann
  and Lambert transfers, plane changes, rendezvous, de-orbit and landing burns.
- **Plans:** read, write, insert and remove steps; run, pause, abort; the step running and how far along it is.
- **Direct control:** throttle, attitude (hold a mode, a vector, or raw torque), staging, thruster groups; the
  autopilot handing over while a script steers, taking back when it lets go.
- **Events** (`os.pullEvent`): a node reached, a stage spent, a sphere crossed, a plan done or failed, fuel low,
  contact, landed.

A computer runs only while its ship's loaded; with nobody near, its plan flies on rails (Probes) and the script
picks up from events when the ship loads again. So plans are the bridge: anything meant to happen unwatched is
written as a plan.

## Order of work

1. The system's scale (this document's table) in PlaySystem, its tests, and the system dimension's boundary.
2. Orbits for ships (patched conics, 64-bit), local frames (made, recentred, merged, split; ships with nobody near as
   orbits only), boundaries crossed on the orbit; spheres of influence as maps (only surfaces and frames are levels):
   frames merged and split, the shell crossed surface ↔ frame, sphere levels and their edges retired, the ceiling's
   view stand-ins.
3. Globes (their atmosphere: 4.3).
4. A planet's sky and weather, in this order, each its own commit (Planets' surfaces, above):
   1. Local time: the space clock and each place's time; sleeping's warp; /time,
      phantoms, a new world's morning; tidal locking (built; beds with players in them, phantoms and the look of the
      sky still to be seen in game).
   2. Biomes bigger, in two scales, and weather by region (built).
   3. The sky: the space view behind the air, the biome's tint, fog and far ground lit by it; planets' air from space (built).
   4. Far ground from orbit: tiles made faster (ColumnNoise; built), the coarsest looking first; then the voxels' normal map, one tilt a
      voxel (built; two by two, too slow to load). Before the pack patcher, which gives packs that map.
   5. Clouds: the vanilla style and the pack patcher (Complementary only for now; the other packs' patches later); the shell seen from orbit, stylized and realistic (built); giants as thick air (built).
   6. The Realistic world type (Terrain of our own, below), each its own commit, with pictures before the next: land and rivers
      (built); wear and surfaces by slope (built); strata (built); planet classes as data (built); each class's own rock (built); giants' styles (built); ores by world (built).
5. Black holes in systems and cells; compact bodies' lensing (built; relativistic orbits and clocks near the core to do).
6. The system screen (The map, above: its own order).
7. Gas and dust (galaxy model, map, sky; built).
8. Stars' lives and supernovae.
9. The flight computer, and with it the controls' rework: modular control panels based on Loconautics' (Ships: engines, RCS
   and reaction wheels; Dampeners and orbital mechanics; the panels are built), with time warp for a coasting ship.
10. Hull shapes (Ships), then aerodynamics
    by their faces, Mach effects and sound; planets' surfaces.

**To do besides:**
- **A patch for Bliss:** it paints its own cloudy sky and fog over all of space, so ships and rocks far off are drawn (without errors) but
  hidden. Among the packs that are to have patches, above.
- **Space-time anomalies** (the user's idea, 2026-12-28; not designed yet): cosmic strings and the like, met with out in space, with the
  look of Thaumcraft 6's flux rifts, jagged tears of light. A place to start: a real string pulls on nothing by itself, but takes a wedge
  out of the space round it, so what's behind is seen twice, side by side, and things passing either side of it are drawn together
  behind it; one that vibrates throws out bursts. The lens and the frames' maps would have it as another kind of source.
  - **The lore behind the End's wormhole** (the user's): endermen are something like an invasion between dimensions, and like
    cockroaches they can live nearly anywhere. The wormhole past Neptune to the End is a result of that invasion: one of
    many it could be, and a small one beside the others.
  - **The End's are rifts, not wormholes** (decided with the user; the home system's built, see its wormhole): real tears that can be
    gone through, branching as Thaumcraft 6's flux rifts do; wormholes between stars stay as they are.
  - **Anomalies are its scars** (agreed with the user): where the End is tearing through; a cosmic string's a crack that hasn't opened
    into a wormhole yet.
  - **How invaded a system is can be read from space** (agreed): the Sun's has one small wormhole and a few endermen; a badly hit one
    huge wormholes, tears across its sky, and endermen on airless moons where nothing else lives.
  - **Worlds lost to it** (the user's): whole planets turned to end stone and broken into fragments. Those could be rocks as wormholes'
    mouths have (end stone floats: Sable's), from the ships' size up; the biggest pieces would need ground of their own.
  - **Sculk, a second invasion** (the user's), against the End's: it'd behave in essence as Thaumcraft 4's taint, spreading over the land and
    turning what it reaches, biome and creatures, to itself.
    It goes from planet to planet by **panspermia** (the user's).
    - *A proposal for how:* impacts on badly infested worlds throw infected rocks into space (Asteroids', on rails), which can come down
      on others as meteorites; and a player's ship can carry it. Rare, with a setting for servers.
    Particularly bad infestations have it on the surface too, and vast networks of **nodes and hearts** (the user's).
    Players can cleanse a planet of it (the user's; how is left to us).
    - *A proposal for how, told to the user:* sculk lives on vibrations, so a **resonator** driven by Create's rotation shakes it
      apart, farther out the faster it's turned, and the ground goes back to what the planet's style has there. The noise draws
      wardens, so it's to be defended. Each infested region has a **heart** deep down, and till that's destroyed cleared land is
      infested again; with every heart gone, the planet's clean. A resonator on a ship clears from the air.
    - *A proposal for the networks:* nodes link the hearts and carry the spread, so cutting those round a heart leaves it alone and weaker.
    Clearing it gives useful materials, for **subspace communications** and **long-range sensors** (the user's).
    - *A proposal for which:* experience from what's cleared, echo shards from nodes, and from each heart a rare core.
    - *A proposal for subspace:* ordinary radio goes at the speed of light, minutes across a system and years between stars; subspace doesn't wait.
  - **Battlegrounds** (the user's): infected mobs and endermen are enemies, so some systems are fought over by both.
    - *A proposal for how:* the front shows on the ground, end stone against sculk; the dead feed the sculk, so a long fight goes its way;
      and both sides' materials are to be had there.
  - To settle: where other End wormholes come out in the End (now `Wormholes.toTheEnd` is the only one), how invaded each system is
    by the seed, and whether an anomaly gives something (exotic matter, for warp) or is only a sight and a hazard;
    and how fast sculk spreads.
- **A world's warmth by its star** (built: PlanetClass.warmth, PlanetNoise.Latitude): its class comes of its star's light and
  how far off it is, and where in its class's range it is moves its temperature noise (Earth's not at all): near the inner
  edge forest to the poles and little ice; near the outer one, snow to the middle latitudes. Kept with the planet, so ones
  made before stay as they are. To do: how much it rains, storms and clouds over by it too (now its style's).
- **A world's ground as Guyou's projection of its globe** (decided with the user, and built: every planet's, the only
  kind of ground there is). The ground stays flat, twice
  as wide as high, and each place on it is one place on the globe (GuyouMap), shapes true everywhere but at four points.
  Charted round the camera (as it was), ice was a belt from over a pole, not a cap; rows as latitudes pinch at the poles, whichever
  their spacing (Mercator's backwards, equal-area: looked at); a pole's edge joined to itself point for point is a mirror's
  image, and the world a Klein bottle.
  - East and west meet, one the other. The north edge meets itself turned half round (x with half the width less x), and the south
    one: a sphere, right-handed. A pole's a place like any other, half way along its edge.
  - The four corners the edges turn about, at 45° north and south on two meridians: the ground there far bigger than the
    globe's were it left, and only half a turn round. Deep ocean, its weather any other sea's (no storm without end: the
    user's), and nothing made of them on worlds with no sea. Standing by one, what's behind you is ahead as well, you too,
    turned half round (`foldCorner` has pictures); from some way off, nothing to see. No crossing to orbit right by one.
    Within some 24° of the globe of one the ground's squashed toward it, all but evenly to 15° and easing off from there
    (under the sea, which is out to 17°, but for its capes), so it's never past some 2.5 times the globe's one way and 1.3
    the other. Two to one is the least there can be: half a turn on the ground is a whole one on the globe. The half turn
    round it is there whatever's stretched: a closed flat ground has two whole turns to lose, here in four halves. (Looked
    at: Lee's, the four spread evenly, 2% better; a cube's eight of a quarter turn, milder, but its ground doesn't go on past
    its edges of itself, as far terrain and noise have it; Grieger's triptychial, this same map with the globe tilted: its
    poles off the folds, and the folds across warm land instead.)
  - Latitude and longitude are the globe's, not z and x: climate, the Sun, weather, day and compasses by GuyouMap. Past 60°
    is 13% of the ground, as of a sphere's. All that lays out the land (the user's: continents, ranges, hills,
    rivers, climate, biomes: every noise the same at every height) is sampled on the globe, so its shapes are true from orbit,
    land or sea, and there's no edge or corner in it. What differs with height (caves, overhangs) is on the ground, up being
    up, its lattice folding with it; by a corner, over a plane laid on the globe there, as craters are (WholeNoise.Corner).
  - The crossing to orbit (built, GlobeChart over a GuyouMap): by the true place under what crosses, not the way it's flown,
    turned as the ground is there, its speed over the ground the same in blocks. The globe (globe.glsl, LodGpu.OnGlobe) at the
    ground's own scale round the camera at its orbit boundary, just as its surface shows it, eased by height into where the
    ground truly is, all of it so from 8 times as high (Earth's: some 250 000 blocks). Toward a corner it's the true globe at
    any height, or the ground past it would be seen twice over: crossing within some 24° of one, the sea that way shifts.
  - On F3 (the user's idea): the planet, latitude and longitude, and how far true north is from the map's (PlanetNoise.latitude,
    GuyouMap); from orbit, the place under the ship and its height. Hidden with the
    coordinates (reducedDebugInfo). Two norths, so named (the user's; mapmakers' names): the game's
    line is "Facing (grid)", blocks' and machines', and one under it "Facing (true)", toward the pole, by which our own
    instruments go; on no planet they're one, and the line's the game's. First after the generator: it's what the globe and ground are checked by.
  - In order: the projection; the generator, and pictures of the ground and the globe; the edges, players and ships turned
    half round over them, with far terrain; the globe and the crossing; the Sun, weather and compasses. Were turning ships
    to prove too hard: the ground wrapping twice round the globe, no edge turned, two of every place.
- **Better ground for every type of world** (the user's; each class's style, and so every world of it), of vanilla's blocks
  and Create's stones wherever they do (the user's: no reinventing the wheel): what's wrong now is which are picked, and that
  a layer's one block all over. So first, layers that mix two to four blocks in patches by noise; then the mixes; then
  pictures, from the ground and from orbit. And regolith (the user's), the one ground vanilla has nothing for, its greys all
  rock or gravel: grey for highlands, dark over old lava, pale round fresh craters, red for rust worlds; it doesn't fall.
  It's made into gravel (the user's): four of any pressed
  into one, or washed, with a little iron or quartz besides (the red into red sand). Later: bricks of it, and glass, as real plans for the Moon have.
  - **Airless (D):** greys, none white or black. Highlands andesite, stone and gravel, a little diorite; maria tuff, smooth
    basalt and deepslate; mountains stone and andesite; its poles the same with a little snow and packed ice in it, no
    sheets of blue.
  - **Rust (K):** red sand, with coarse dirt, packed mud and orange and brown terracotta through it; dark regions basalt and
    Create's scoria; highlands red sandstone, granite and Create's crimsite (iron's, as it should be there); sea beds
    layered as now; poles snow over packed ice, red sand showing through.
  - **Hot (H):** sand, with gravel and smooth sandstone; mountains scoria, brown terracotta and basalt; mesas strata; calcite
    as salt round its oases.
  - **Marginal (L):** grass broken by coarse dirt, rooted dirt and gravel; highlands stone, tuff and andesite; shores mud and gravel.
  - **Glacial (P):** snow, with packed and blue ice bared in patches; peaks stone and deepslate through the ice.
  - **Greenhouse (N):** basalt, blackstone and Create's scorchia; Create's ochrum and yellow terracotta in its deserts only.
  - **Ocean (O):** the game's own; its islands' shores basalt, tuff and gravel in patches, being volcanoes.
  - **Earth-like and hell (M, Y):** the game's own ground (and a worldgen mod's, if there's one), as it is.
  - Each world a little its own: which of its class's patches are common there, from its seed. Create's
    stones as freely as any (they give metals, crushed, but metals are renewable in Create anyway: the user's).
- **Craters seen from afar** (the user's). They're in the far terrain's heights already (it asks the same density), but the
  biggest is 144 blocks across, less than one of its voxels from orbit; and from above a voxel's top is as bright whichever
  way the ground there slopes, so even a big one wouldn't show. To do, with the ground's blocks:
  - **Sizes as they really come:** many small, few big, from a few blocks to basins some thousands across, the biggest a few
    to a world. Deep for their width when small, ever shallower as they're bigger (a world's only so high), flat-floored,
    with a peak in the middle of the large.
  - **Their blocks:** pale rubble round a fresh one, and rays out from a few of the big; dark lava in the old basins' floors
    (the Moon's maria are that: maria where basins are, not where an overworld's seas would be). What shows most from orbit.
  - **Ice caps** (the user's): a style says where they are (`cap`: from so many degrees, nearer the poles on a planet warm for its
    kind), all ice inside a ragged edge; on dry worlds (Mars, the Moon's few frosted poles) there's none anywhere else. Earth's,
    Mars's, marginal worlds'. Still to see: Earth's polar sea, which vanilla freezes only in patches.
  - **Mars's dark specks** (the user's: too noticeable): its old seabeds' nearly black blocks nearly gone, its ground's patches up to
    tens of thousands of blocks wide, so from orbit it's shaded, not speckled.
  - **Gentle ground on airless worlds** (the user's: the Moon's was too rough): a style says how hilly its land is (`relief`: the
    planetoids' a fifth of the overworld's, Mars's two fifths: too rough as well), so no river valleys or steep hills, and their craters stand out. To look at: cave
    mouths and ravines, still the overworld's.
  - **Maria as the Moon's** (the user asked whether they looked right: they didn't, round blobs evenly over it): most basins of lava
    together on one side, running into one another, a few small ones elsewhere; their shores ragged, bays and islands down to some
    hundreds of blocks (built: Craters.Field.place, rough). To check: that side is the one toward Earth.
  - **Their tone** (the user's: lit head on, a full Moon's, slopes show nothing): every crater's rim paler than the ground round it
    and its floor darker, the plainer the younger, by moving what its ground's patches are picked by (built: Craters.Field.tone,
    PlanetStyles.Patch), so it's in the blocks themselves, from the ground and from orbit alike.
  - **Light by slope** in the globes, voxels (built: LodMesher.SLOPED) and painted, more the coarser they are: a rim's
    sunward side bright, the other dark, longest at the day's edge. (Every world's mountains as well.) Only from high up,
    where the ground's lit by its star: low down it's lit as the game's blocks are, and light by the sun's place is a shader
    pack's to do (the user's). A pack drawing the globe is given the slope as the ground's normal: from the voxels' faces alone, all flat
    tops, it couldn't tell.
  - **A normal map for the painted globe** (the user's idea; built: Globes.Slopes, globe.fsh, so the Moon's craters are lit in
    Earth's sky too, the user's): made with its picture, from the same heights,
    a texel for a texel, its light worked out at each pixel, not at the mesh's corners (64 cells a face to the picture's 160).
    The voxels have one too, a place a voxel (LodMesher.Mesh.lie), made with their mesh, so never out of step with it. Later,
    perhaps, finer than a voxel: what's too small for its heights (small craters) in its light alone.
  - Each level of far terrain has craters some voxels across; ones smaller than a voxel left out of it, or its heights would
    be noise. Checked by pictures from the ground, low orbit and far off.
- **Lagrange points.** A frame falls round one body at a time (a conic), so of a pair's five points L3, L4 and L5 are only
  places on the smaller's own orbit (a ship put there keeps its distance, but isn't drawn back), and L1 and L2 aren't
  there: what's at them has another period, and drifts off. To build: points kept with each pair (a planet and its star, a
  moon and its planet), shown on the map; a ship that comes near one slowly enough held to it, its frame going round with
  the pair, a rail like any other, till it burns; a little fuel to stay at L1 to L3, none at L4 and L5, as they are.
- **Terrain of our own** (the user's idea, after TerraForged; no new biomes, unlike Terralith): ranges, valleys worn by water
  and rivers that run downhill to the sea, from a few parameters (how high, how worn, how wet, how old its ranges, craters)
  that each planet style sets, so worlds differ in their land and not only their blocks; procedural systems' from what they
  are. To hold to: it goes round the planet (WholeNoise); a place's height is a function of the place alone, cheap enough to
  ask for coarse tiles of a whole globe, so worn valleys are either worked out in tiles that overlap or shaped into the noise,
  and coarse levels agree with fine; a world type of its own, "Realistic", already chosen for a new world, a server's too (the user's;
  every planet's land in it ours), the game's Default type its own terrain or a pack's (Tectonic, Terralith) as before. Others' code only as its licence lets it.
  - Land and rivers (built: `PlanetLand`, over physics-core's `Land` and `Drainage`): the "Realistic" world type, its height a
    formula of the place alone, worn as water would by channels in five sizes, each run down into the next. The great rivers
    are worked out over the whole planet, out from its seas, so all of them reach one; the rest where they're asked for.
    Rivers run at their own height, a step down at a time; rock's kept solid round them (`RiverAquifer`), so no cave drains one.
    Far terrain asks the same formula, coarser. Dry worlds have the valleys and no water.
  - Lakes (the user's; built: `Drainage.Lake`): rivers come from mountains and lakes to the ocean, and go from mountains to lakes
    too. A lake's a reach of a river above where it meets the next, on half of the great rivers' meetings and a quarter of the next
    size's: level, swollen into bays, its bed shelving, one river out at its low end; where it's dry a few great rivers end in one
    with no way out.
  - Rivers into caves (built: `Drainage.under`, `Land.tunnel`, `Land.filled`): real ones go down into caves. Some of the
    least rivers have a stretch, 90 to 260 blocks, under the ground: their valley ends at a cliff, they run in at its foot, on through a
    cave with banks to walk on, and come out as a spring lower down, the valley filled across between. Where it's neither dry nor cold
    and the valley's deep enough; about one every 5 km. Sealed all round, so no other cave lets their water out. The rest sealed as before.
  - Rivers never cross (built: `Drainage`): where two channels would, the one that starts higher ends there and runs into the
    other; a small one over a wider, always (raised to that's water, if it must be).
  - Ranges (the user's: big ones would look epic; the same height of world): summits along crests, highest where those come to
    a peak and lower between, held back softly under the top, not cut off flat at it; their sides hollowed, so crests are sharp;
    valleys of every size cut right up to them, as the ground far from a river no longer climbs all the way to its summit
    before the lesser ones are cut; foothills before them.
  - Strata (built: `Strata`): the ground's rock in layers under the whole surface (the user's), laid flat, tilted over some 14,000
    blocks and folded with the land (more in its ranges), so they're seen where it's cut: cliffs, valleys, caves. Not following
    the surface, as TerraForged's do. From stones there are already, by tag (the user's): `astronautics:strata`, thick, and
    `astronautics:strata_seams`, thin ones between. They end 46 blocks or so down, and at y 8 whatever's over it: plain stone
    under that, and deepslate, for ore generators and the deep ores (the user's rule). Ores and caves take the layers for stone,
    in this world type only.
  - Its rock by climate (the user's: some stones look better, and make more sense, in some climates; built: `Strata.Bed`):
    sandstones and terracotta where it's hot and dry, limestone, calcite and dripstone where it's warm and wet, granite, diorite
    and andesite where it's cold (`strata/dry`, `wet`, `cold`), all sorts between. The layers are the same through all of them,
    each of one climate's rock till it's enough the next's, so they change one by one. And quieter (the user's: on most
    cliffs layers aren't plain to see): thick beds mostly of one rock, those most like it among them, one passing into the
    next over a few blocks, few bright seams; clear stripes only where it's hot and dry, or its style says (`clear`: H, K).
  - Each class's own geology (the user's; built: `Geology`, a style's `strata`): its own tags of stones (`astronautics:strata/…`),
    its seams' and its base's, the older rock everything was laid on, down by the sea's floor; how thick its layers are, how
    tilted, folded, crumpled in its ranges and broken up. M all kinds, much folded; O limestone over basalt; L older, gentler; H
    sandstones, tilted; P old granites under the ice; K rusty sandstone over basalt, near flat; N lava flows, crumpled in its
    highlands; D broken rock over basalt, no folds; Y the nether's. Bare on their steep slopes too, but for ground banded already.
  - Giants' styles (the user's; built: Their styles, under Giants drawn as thick air).
  - Volcanoes (built: `Volcanoes`): cones, broad shields, calderas with a lake (some with a cone of their own in it) and, at sea, chains of
    islands, each older and lower than the last, till they're reefs round a lagoon; curved arcs of cones too. Most of those on land are by a
    range's foot, one to a plot of 6500 blocks at most, clear of rivers. An active one's crater holds lava; fresh flows are bare and dark. How many,
    how big and how many still active are the planet class's (`volcanoes`). Their rock is `strata/volcanic`'s. No eruptions.
  - Hot springs and sour lakes (built: `Springs`, `SpringBiomes`): fields of pools on the sides of volcanoes not long quiet, ringed in colours, on
    white steps; some sour. Quiet cones may have a sour lake in the crater. Their water's colour is their biome's: `hot_springs`, `acid_springs`,
    `sulfur_lake`. Thermal vents on their beds steam. The sour ones are in `#astronautics:sulfurous`: to kill by H2S (the user's), when there are
    environmental hazards.
  - Ice (built: `Ice`): sheets by the poles, thin at the edge and higher inland, peaks sticking out; glaciers down the rivers' valleys, crevassed
    where they're steep, rubble at their sides, their rivers from their ends; shelves afloat ending in cliffs, flat bergs off them, fewer the
    further. A dry world has sheets and glaciers in its caps alone.
  - Dunes (built: `Dunes`): seas of sand in deserts' low country, and anywhere low on a dry world: ridges across the wind, gentle up their backs
    and down a steep face, crescents where there's little sand, ripples on them; the biome's own sand.
  - Canyons (the user's; built: `Land.ground`, `Drainage.canyon`): in low country here and there that isn't cold, a plateau some 90 blocks up, its rivers
    left where they'd be, so deep in it: up from them in ledges, a slope of what's fallen under each cliff, at the same heights on both sides; the bigger the river the wider.
  - Caverns (the user's; built: `Caverns`, `PlanetLand.cave`): one to four chambers 100 to 300 blocks across, some 80 high under mountains, joined by passages; one
    water through them all, with a river between their lakes; pillars, ledges; some fallen in, a sheer hole down to them. Sealed off from rivers and the sea.
    Lush caves where it's rainy over them, dripstone caves where it's drier. Lava tubes down the sides of volcanoes, open at their lower ends.
  - Ores by world (the user's; `Ores`, `Body.richness`): how much of each ore a planet has is its class's weight for it
    (`PlanetClass.ores`, data driven, by the ore's tag) times its own luck, from its seed. An ore no class speaks of has only
    the luck, so a mod's is rich on one world and scarce on the next all the same. Coal only where there's been life enough
    to bury. The overworld's and the nether's are as the game has them. That many times as many veins, wherever the game or
    a mod would put them (an ore feature, whose blocks say which ore it is; ancient debris too, on worlds made as the nether is).
    Create's lumps in layers go into the land's own rock, on Earth too, and on a planet there are as many of each as it's rich in what
    its stone's crushed for (`astronautics:bears/zinc` and the like, tags of blocks: asurine, crimsite, ochrum, veridium, scorchia; a pack or mod
    adds its own). The game's large veins, copper and iron, are where the game has them with so many times as much ore in their stone,
    and none at all where there's none of it. A planet's own biomes, the top 25 blocks of its ground, have the ores of what's under
    them (`Ores.shallow`): before, its cliffs had none.
    How deep each lies is a world's own too (the user's; `Body.lift`): its veins and lumps up to half the depth of the ground (sea to bottom) higher or lower than
    the game's, by its seed; what would go out of the ground goes back in, so there's as much of it. The large veins stay at their heights.
  - Seen from in a cave (`CutGround`): the far terrain has only the top of what's hollow (`FarCaves`), so where the loaded chunks end the ground's closed
    off by a dark face, from the world's bottom to just under its surface; else a cave going on past there
    looks out through the ground. Deep in the ground a fog as dark is thick before then, so the edge isn't seen (the user's).
  - Surfaces by slope and wear (built: `Wear`): bare rock where it's too steep for soil, scree under it, silt by rivers, asked before the
    game's own surface rules; biomes whose ground is their own rock, ice or bands left as they are. Far terrain asks the same,
    a slope seen over many blocks made up for looking gentler; from very far off, as much is bare as is on the whole.
  - Kinds of land mixed across a world, a style's own list of them and how much of each: plains, dales, plateaus, badlands,
    ranges, volcanoes.
- **Survey satellites** (the user's idea; the ground built, 2026-12-30): a ship left in orbit with a survey scanner on it (content/survey) maps the
  world under it. What it's seen is what its orbit has passed over (`Survey`): a strip as wide as it's high under its track, the planet
  turning beneath, so one over the poles sees all of it in time and one round the equator only a band; low is fine and narrow, high wide and
  coarse (a pixel an 800th of its height; past some 5 000 km it's too high); a synchronous one watches one place. Worked out from its orbit
  (`Satellites`: a conic, a function of time, from where FarShips last saw it), so it goes on with nobody near and nothing loaded. The map from the
  globes' own colours at once (`Profile.land`), then finer from the far terrain's tiles (`SurveyMap`; LodTiles: its generator's, no chunk made), made as they're
  looked at, coarse ones first; close up in voxels too, from the tile of the level it was seen at (LodGenerated.surveyed: lower is a finer LOD; heights
  sloped between its samples). Over the poles all of Earth takes 83 h from 52 km (90% in 56), 22 h from 200 km, 17 h from 500 km (90% in 11). Whoever put the scanner there says who has it: chosen players, their (scoreboard) team, or everyone; one left out
  keeps what they had. No power yet. It says how common each ore is on that world and at what height (the user's: no regions rich
  in one; `Ores.common`, reckoned from the generator's own features), beside the scanner's screen and the system's view of a world it's seen; one clicked, how much of it there
  is at every height (`OreList`). Structures on the ground (`Structures`): asked of the generator off the server's thread, a region of 4096 blocks at a time, where the strip's passed;
  from high up only that there's something, its name once passed over low (`Structures.NAMED`).
  Perhaps positioning satellites: not for a player's own place (F3 has it), but for machines: an autopilot's landing at a pad
  instead of near it, a drone's or a missile's way, a ship's link to its base. Low on the list.
- Strongholds round the spawn, not the map's middle (a spawn moved to land can be hundreds of thousands of blocks off).
- flyUpThroughTheCeiling (client test) fails: some 40 ticks without the chunk underfoot, 10 allowed; from before the
  voxel globes.
- Black specks in the voxel LOD: plants shaded as walls are, and only those round a patch's edge drawn (put right: to be seen
  whether any are left).
- The far terrain near the player comes slowly (timed: some 20 to 40 s for what's round it; more with Terralith and Tectonic, or the
  processor held back): rough ground there meanwhile, not a hole (built: LodTree.standInMost). Its first, coarsest pieces can be
  another biome's altogether (a desert where badlands are to be), and there's a small hole yet, a few seconds long, where they
  lie lower than the edge of the game's chunks: to look at.
  The same from orbit: a stretch of sea is shown as its dark floor till its water's section, over the floor's, has come too.
- Frames nobody's in are never let go (only merged with one near): gone, once they've been empty a while of players, ships,
  things and blocks.
- **Earthrise** (the user's), as a picture test: from some 22 000 blocks over the Moon (Apollo 8's 110 km, in proportion),
  Earth's 1.9° across, as in the photograph. It was through a long lens (some 12° across): a spyglass's zoom. Seen
  through one it should be Earth's voxels: whether a globe's drawn in them (Globes.VOXELS_FROM, just over Earth's size
  from there) should go by its size on the screen, zoom and all, not the angle alone.
- The Moon's voxel LOD made and seen from Earth's surface, and Earth's from the Moon's (any system's bodies from any other's
  ground): the server only gives another world's tiles to those out in space (LodTiles.starOf: null on a surface), so from
  the ground they're plain globes. To see to with it: the ground's own LOD and a globe's drawn at once.
- What's been built seen from orbit (globes are drawn from the generator's ground).
- Perhaps: Vulkan's ground by its locked sides (lava and basalt under the Sun, soul sand and warped forest in the dark);
  earthshine; eclipses with the air's red ring; tilted axes, with seasons and the poles' long days.
