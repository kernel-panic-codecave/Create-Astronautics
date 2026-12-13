# ipa_rapier at f64

Immersive Portals Revamped runs Sable's physics on its own build of Sable's native library (`ipa_rapier`: ships
straddle portals on it). Its engine is f32, and past about ±500 000 blocks a physics step's move rounds away: ships
freeze. `f64.patch` makes its precision a cargo feature (`f64`: the engine's f64 build; f32, the default, builds as
before); `build.sh` builds it for this machine from the tag of the version we run. `PhysicsLibraryMixin` loads it in
place of the jar's when the game's run with `-Dastronautics.physicsLibrary=<file>`. (`SystemShipGameTest.shipMovesFarOut`
holds a ship 3 000 000 out to moving with it; the whole suite passes on it.)

Not bundled: the patch and what it builds are Immersive Portals Revamped's code (and Sable's, which it derives from),
under the PolyForm Shield License 1.0.0, not this project's MIT licence.

Required Notice: Copyright 2026 Alex Guha (Immersive Portals Revamped); Copyright RyanHCode (Sable).
