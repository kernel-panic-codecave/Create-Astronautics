# ipa_rapier at f64

Immersive Portals Revamped runs Sable's physics on its own build of Sable's native library (`ipa_rapier`: ships
straddle portals on it). Its engine is f32, and past about ±500 000 blocks a physics step's move rounds away: ships
freeze. `f64.patch` makes its precision a cargo feature (`f64`: the engine's f64 build; f32, the default, builds as
before). It also puts a fault right, in Immersive Portals' own library too: a ship and its level's ground were only held
apart when the ground came first of the two. The physics puts first whichever has the lower place in its list, and places
are used again, so in a level loaded after ships elsewhere were gone, a ship could be ahead of the ground and fell
through it (`PlanetGravityGameTest.shipsStandOnTheMoon`, when the flight tests run before it).

- `build.sh` builds it for this machine from the tag of the version we run, into `build/ipa-rapier-f64/`: to try it,
  run the game with `-Dastronautics.physicsLibrary=<file>`.
- `build.sh --all` builds the six platforms Sable supports by Immersive Portals' own cross-build (Docker:
  cargo-zigbuild, cargo-xwin, which fetches Microsoft's Windows SDK; without Docker, those tools on this machine) into `src/main/resources/natives/ipa_rapier_f64/`,
  with their licences and a `BUILT-FOR` stamp (the version, and the patch's hash).

`PhysicsLibraryMixin` loads the bundled one for this platform in place of Immersive Portals' own when it's built for
the version running (else its own, warned); `-Dastronautics.physicsLibrary=stock` keeps its own, `=<file>` loads that.
`SystemShipGameTest.shipMovesFarOut` holds a ship 3 000 000 out to moving on it; the whole suite passes on it.

The patch and what it builds are Immersive Portals Revamped's code (and Sable's, which it derives from), under the
PolyForm Shield License 1.0.0, not this project's MIT licence: bundled with their licence and notice.

Required Notice: Copyright 2026 Alex Guha (Immersive Portals Revamped); Copyright RyanHCode (Sable).
