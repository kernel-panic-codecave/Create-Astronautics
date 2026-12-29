# Wormhole throats

Each wormhole's throat is a dimension of its own, `astronautics:throat/<wormhole id>`, made with the wormhole
(`Wormholes.add`) and removed with it (`Wormholes.clear`); what's in it when it goes is sent where it respawns.
`Throats` keeps each one's record (its mouths' levels and centres, its throat radius b₀ and tunnel length T) and tells
the clients.

## Layout

`ThroatSpace` lays the throat out between two square planes: mouth A's at y = 0, B's at y = 2H, H the throat's half
length (T/2 plus each flare, √(R² − b₀²), R the mouths' radius). Height is distance along the throat, l = y − H.
Each plane is 2√π R across (the area of a mouth's sphere), centred on the y axis. A place across the planes is a
direction round the throat: the sphere laid on the square by the octahedral map. Its edges fold at their midpoints
(the pillowcase sphere, `StitchedSquare` FOLD): what goes out over an edge comes back in through the same edge,
mirrored about its midpoint and turned half round.

Going in at A at direction ω from its centre puts a thing on A's plane at the place of −ω; at B at direction u, on B's
plane at u. So a straight run comes out of the other mouth's far side, and handedness is kept both ways. Motion
across the planes is warped by R / r(l) (`ThroatSpace.warp`), so going round the throat takes what it would in the
throat itself.

## Crossing

`Throats.cross` is the one way through, every entity's tick on the server, players included:

- a thing whose centre reaches a mouth's sphere goes into the throat (`ThroatSpace.enter`);
- in it, a thing over an edge is brought back (`StitchedSquare.bringBack`);
- a thing past either plane comes out of that mouth (`ThroatSpace.leave`), just outside its sphere.

Motion and look are carried alike. A player is sent what's on the other side before getting there, as Immersive
Portals does through its portals (`Throats.watch`): near a mouth (within 48 blocks of its sphere), the whole throat;
in a throat, what's round both mouths. Chunks ahead of a thing nearing a mouth or a plane are forced a while (`warm`), so
what arrives lands in a loaded chunk; what arrives in one whose entities are still loading is lost. In a throat
nothing falls, and things' moves are warped (`EntityThroatMixin`); players move round the throat itself (below).

## Ships

A ship goes through as anything else does (`Throats.crossShips`): into the throat, along it, out of the other mouth.

- It goes in and out when who's aboard gets there (the middle of its players' eyes; with nobody aboard, its own middle),
  so the crossing's where they see it.
- It's turned as a player's frame is: by the slab's chart where it goes in, a half turn at A. What's on it or adrift in
  it goes with it, turned with it; those in seats stay in them.
- In the throat it coasts (no gravity, no air, no drag). Its motion across goes round the throat: each tick
  (`goRound`) its step across is a great circle's over r(l), and it's turned and put on the slab to match.
- Those aboard have their axes held where the ship is (`PlayerOrientation.anchor`), so its decks are flat to them.
- One bigger than the mouth's sphere isn't taken.

## Players: their own orientation

Going through a wormhole turns you: a straight pass, a half turn about the way you go (one mouth's directions round
the throat are the other's turned end for end). So a player has a frame of its own (`entity/PlayerOrientation`): its
yaw, pitch and motion are its own, and the camera, its look and its moves are turned by the frame. A crossing turns
the frame (in or out at A, a half turn about the direction round the throat; at B, nothing) and leaves look and
motion alone, so nothing changes at a mouth.

In a throat a player's frame is held against the throat itself (B's level's axes at the direction round it it's
at), and it moves round the throat itself (`PlayerOrientation.ownStep`): along it by its part along, round it on a
great circle by its part across over r(l), its frame carried with it. The slab only keeps its place; its directions
round the throat are stretched (most at its corners and its edges' middles), so the camera and the lens both go
through one smooth turn from the throat to the slab (`ThroatSpace.chart`), and agree.

Heading for a mouth into a level with gravity, a player is rolled about its line of sight, a little at a time, toward
what'll be upright out there (`PlayerOrientationClient.rightInThroat`): only the roll its up is off by, so a pass that
doesn't tip it over (dropping in from above: only its heading turns) isn't rolled at all. Into a weightless level
(space, another throat) it's kept as it is. In a level with gravity any roll left eases away, its yaw and pitch
taking over the rest unseen.

## The view from in a throat

The lens draws it (`docs/lens.md`, "From in a throat"): what's not in the throat itself is light
from round its mouths, followed along the throat by `Throat.trace`, read from captures round each mouth (what's round
them loaded as far as the server's view distance). Throats have no edge portals: the lens is the view.

## Limits

- What's in a throat is drawn by the frame along straight lines in the slab, not bent round the throat, and nothing
  shows across a fold: a thing just over an edge isn't seen till you cross it.
- Captures of another dimension are drawn without fog (fog takes its colour from the player's own dimension), so
  what's seen from in a throat ends sharply at the render distance.

## Code

| file | role |
|---|---|
| `throat/Throats.kt` | records, dimensions, the crossing, chunk warming, the other side loaded for players, the clients told |
| `throat/ThroatSpace.kt` | the layout: enter, leave, warp, frame |
| `world/StitchedSquare.kt` | a square with stitched edges: FOLD (throats), GLOBE (planets: their whole globe's map) |
| `mixin/EntityThroatMixin.java` | no gravity in a throat, moves warped (players': their own, PlayerOrientation) |
| `entity/PlayerOrientation.kt`, `client/PlayerOrientationClient.kt` | a player's frame: turned at crossings, round the throat, righted |
| `mixin/client/CameraOrientationMixin.java`, `mixin/EntityOrientationMixin.java` | the camera and a player's look turned by its frame |
| `gametest/WormholeGameTest.kt` | `throughTheThroat`, `throughToTheNether`, `throatLayout` |
| `gametest/ThroatClientTest.kt` | `throughTheThroat` (a player), `seamlessCrossing`, `inThroatView`, `captureFaces` |
