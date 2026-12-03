# Space: scales, frames and motion (design)

How a star system is laid out for play, how ships move through it, and the constraints that decided it. Draft for
review: numbers are defaults, tunable in config, and checked by tests once built.

## Constraints

- **Speeds.** Mach 1 is 64 blocks/s (what the physics step follows smoothly); light is 256 times that, 16 384
  blocks/s. Flight in air is subsonic to a few Mach; orbits should be faster than flight in air; relativity is for warp.
- **One scale.** Handovers between dimensions are unscaled (a block is a block, a second a second, either side):
  Immersive Portals' scaled portals don't carry ships, and big ratios leak buffers.
- **30 million blocks.** The world border, and the server's clamp on player movement (±3·10⁷), bound a dimension. A
  system fits within it round its star.
- **Physics precision.** Sable's Rapier (and IP: Aeronautics') is 32-bit: detailed physics (contacts, docking) only
  within about 500 000 blocks of a dimension's origin (0.03-block steps there).

## The system's scale

One physical scale for a whole system, compressed KSP's way. Real ratios are kept where they can be, bent where the
30 million won't take them.

| Quantity | Rule | Earth / Sol |
|---|---|---|
| Distance | ~10⁶ blocks per AU, outer orbits gently compressed (a power law, a^p, p ≈ 0.95, so the farthest fits in 25·10⁶) | 1 AU = 10⁶ blocks; Neptune ≈ 25·10⁶ |
| Planet radius | Proportional to the true radius, Earth's 1 500 blocks | Earth 1 500; Jupiter ~16 800 |
| Surface gravity | Proportional to the true one, Earth's 32 blocks/s² (vanilla) | Earth 32 |
| Planet pull | GM = g R² | Earth 7.2·10⁷ blocks³/s² |
| Low orbit | √(g R) | Earth ~220 blocks/s (Mach 3.4), a lap in ~43 s |
| Star pull | From its planets' orbital speed: Earth's at 1 AU about twice low orbit's | Sun GM ≈ 1.9·10¹¹; Earth ~440 blocks/s (Mach 7), a year in ~4 hours |
| Star radius | Kept well outside its horizon (r_s = 2GM/c²): about 20 r_s at least | Sun r_s ≈ 1 400 blocks; its globe ~30 000 blocks (mild lensing round it) |
| Sphere of influence | Laplace's, a (m/M)^⅖, at the play masses | Earth ~42 000 blocks |
| Moons | In their true order and spacing (by log distance), inside half their planet's sphere of influence | Moon at ~21 000 blocks (14 Earth radii; true: 60) |

The ladder this gives: flight in air subsonic to Mach 3; low orbit Mach 2–4; interplanetary orbits Mach 1–11
(Neptune's ~90 blocks/s, Mercury's ~700); light Mach 256. Planets are about 100 times heavier against their star
than real (Earth's sphere of influence has to hold a moon outside a 1 500-block globe), which only the rails' own
Kepler orbits don't feel: bodies don't pull on each other, they ride their orbits round their parents.

**Relativity in a system.** At 1 AU the Sun's potential is about (v/c)², 7·10⁻⁴: orbits precess a little (Mercury's
visibly over many laps), clocks near the Sun run slow by 1 part in 20 at its surface. Real, and a light touch.

## Frames: where the physics happens

The system's dimension holds everything at the scale above, its star at the origin. Far from the origin 32-bit physics
is too coarse, so:

- **Each planet's sphere of influence is its own dimension,** at the same scale, the planet at its origin: its
  surface, low orbit and moons, docking and fighting all near the origin. Its boundary is a sphere, crossed by the
  unscaled handover the system and cell boundaries already use (BoundaryPatches): place and velocity carry over 1:1,
  shifted by the planet's place and velocity on its rails.
- **The system's dimension is for between them:** coasting from one sphere of influence to another.
- **Deep-space stations** get a small local dimension of their own the same way (a sphere round them).

## Motion: three regimes

1. **Up to a few Mach, near things:** Sable / Rapier as now, more substeps when something's fast (the configured
   substeps stay the nominal step that sets the speeds).
2. **Coasting in space:** past a speed, away from anything to collide with, a ship goes on rails: its path propagated
   exactly (OrbitPrediction's integrator, relativistic where it matters), collisions found by sweeping its hull along
   that path against the few things out there (globes, ships, stations). Back to (1) when something's within a sweep or
   the pilot manoeuvres hard.
3. **Near c:** warp, reached only through (2); time dilation and the relativistic look from the field and the ship's
   velocity, not from stepping.

## Planets' surfaces

A planet with a surface has a level of its own (PLAN §9b): a square that wraps on both axes (a torus), its width in
proportion to the planet's true circumference, Earth's about 4 million blocks (configurable; Mars ~2.1 million, the
Moon ~1.1 million, small moons tens to hundreds of thousands). Vanilla's 60 million is far more than players ever
reach; these are big worlds, yet small enough that going elsewhere pays. It isn't the globe at the same
scale (Earth's globe is ~9 400 blocks round, ~425 times smaller): the globe's map is the surface sampled from its
generator (heights, biomes, colours), and seen from orbit it's mapped with the poles pinned to the top and bottom of the
planet as the camera sees it, so the torus's distortion is at the limb and the seam behind.

Between them, a handover high in the air: climbing past the surface level's atmosphere puts you in the sphere of
influence's dimension above the globe at the matching latitude and longitude (the surface's x, z over its width),
velocity unchanged (a 220 blocks/s orbit is 220 blocks/s either side); descending into the globe's air puts you over
the matching spot of the surface. Position scales across it, speed doesn't, so it's not a portal: you're moved, at an
altitude where there's nothing near to see across it.

Gas and ice giants have no level: diving in stays in the sphere of influence's dimension, the air thickening to a
crushing depth.

## Compact bodies

White dwarfs, neutron stars and black holes keep their real compactness, not the square-root rule: a neutron star's
surface at 2–3 r_s (it lenses its surroundings, and part of its own far side), a white dwarf's lensing real but slight,
a black hole as the lens draws it now. The galaxy's central black hole at its real size in the core cell: big enough
that its horizon's tides are nothing; inside it, the lens drawn from within, and a warp drive able to outrun the
inflow (√(r_s/r)·c) while it's still slow enough.

## Stars' lives

A star's initial mass and age (from generation) fix its future along an evolution track: main sequence, giant,
then white dwarf, neutron star or black hole. Transitions happen when they happen on the galactic clock; how often
you see one depends on the galaxy's star count. Each sector indexes its stars with a transition coming, so upcoming
events are found without generating every star. Supernovae: core collapse (II, Ib, Ic) leaving a neutron star or
black hole; Ia from a white dwarf in a binary passing the Chandrasekhar limit, leaving nothing and flinging its
companion. Seen where their light reaches: N light-years away, N years later.

## Sound

Sound travels at the dimension's Mach 1: heard distance ÷ a late, from where it was made; Doppler-shifted; silent
ahead of a supersonic source, a boom as its cone passes; nothing in vacuum but through what you're touching.

## Order of work

1. The system's scale (this document's table) in PlaySystem, its tests, and the system dimension's boundary.
2. Spheres of influence as dimensions, and their handovers.
3. Globes (Flare cube-sphere meshes in scaled space; the atmosphere a post stage before the lens).
4. Black holes in systems and cells; compact bodies' lensing.
5. The system screen.
6. Gas and dust (galaxy model, map, sky).
7. Stars' lives and supernovae.
8. Coasting on rails; aerodynamics, Mach effects and sound; planets' surfaces.
