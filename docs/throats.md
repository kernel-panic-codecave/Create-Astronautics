# Wormhole throats

Each wormhole's throat is a dimension of its own, `create_relativity:throat/<wormhole id>`, made with the wormhole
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
nothing falls, and moves are warped (`EntityThroatMixin`); a player's by its own client, from the layout it was sent.

## The view from in a throat

The stylized lens draws it (`docs/stylized-lens.md`, "From in a throat"): what's not in the throat itself is light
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
| `world/StitchedSquare.kt` | a square with stitched edges: FOLD (throats), WRAP (a torus, for planets) |
| `mixin/EntityThroatMixin.java` | no gravity in a throat, moves warped |
| `gametest/WormholeGameTest.kt` | `throughTheThroat`, `throughToTheNether`, `throatLayout` |
| `gametest/ThroatClientTest.kt` | `throughTheThroat` (a player), `inThroatView`, `captureFaces` |
