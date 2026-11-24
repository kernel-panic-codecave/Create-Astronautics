// The lens table's layout (LensTable; built by shaders/lens/table.comp, read by every lens shader): light marched from
// the camera along a cube of directions fixed to the world's axes (turning the camera changes nothing in it), each of
// its six faces a grid of LENS_FACE x LENS_FACE rays with an apron of LENS_APRON rays round (so cells span a face's
// edge), crossing LENS_SHELLS spheres round the camera, log-spaced from near to far. Per crossing (layer k): its
// direction and heading, octahedral in the face's own frame (RGBA16 snorm), its flags (R32UI) and its derivatives by
// the ray's grid position (RGBA16F, in the sphere's tangent basis there: lensTangentBasis); layer LENS_SHELLS the light's
// escape. Texel (f LENS_GRID + gx, gy) is face f's grid point (gx, gy).
// Rules: GLSL 1.50 safe (vanilla programs include it), no ?: in expressions, no bare return in void functions.

const int LENS_FACE = 128;
const int LENS_APRON = 1;
const int LENS_GRID = LENS_FACE + 2 * LENS_APRON;
const int LENS_SHELLS = 32;

// Face f's axis (f / 2: x, y, z) and its sign (+ even, - odd).
int lensFaceAxis(int f) { return f / 2; }
float lensFaceSign(int f) {
    float sign = 1.0;
    if (f % 2 == 1) sign = -1.0;
    return sign;
}

// The face a direction's on (its largest component's).
int lensFaceOf(vec3 d) {
    vec3 a = abs(d);
    int axis = 2;
    if (a.x >= a.y && a.x >= a.z) axis = 0;
    else if (a.y >= a.z) axis = 1;
    int face = 2 * axis;
    if (d[axis] < 0.0) face += 1;
    return face;
}

// A direction in face f's own frame (its axis to +z) and back.
vec3 lensToFace(vec3 d, int f) {
    int axis = lensFaceAxis(f);
    return vec3(d[(axis + 1) % 3], d[(axis + 2) % 3], lensFaceSign(f) * d[axis]);
}
vec3 lensFromFace(vec3 l, int f) {
    int axis = lensFaceAxis(f);
    vec3 d = vec3(0.0);
    d[(axis + 1) % 3] = l.x;
    d[(axis + 2) % 3] = l.y;
    d[axis] = lensFaceSign(f) * l.z;
    return d;
}

// The direction through face f's grid position g (grid texel units, ray centres at + 0.5; past the face's edge in the
// apron, on the face's plane still).
vec3 lensGridDirection(int f, vec2 g) {
    vec2 t = (g - float(LENS_APRON)) / float(LENS_FACE) * 2.0 - 1.0;
    return normalize(lensFromFace(vec3(t, 1.0), f));
}

// Direction d's grid position on face f; false if it's behind the face's plane.
bool lensGridOf(vec3 d, int f, out vec2 g) {
    vec3 l = lensToFace(d, f);
    g = vec2(0.0);
    if (l.z <= 1e-6) return false;
    g = (l.xy / l.z * 0.5 + 0.5) * float(LENS_FACE) + float(LENS_APRON);
    return true;
}

// Octahedral encoding about +z (a face's frame: its rays near the middle, the folds behind), and back.
vec2 lensOctEncode(vec3 v) {
    vec3 n = v / max(abs(v.x) + abs(v.y) + abs(v.z), 1e-20);
    vec2 e = n.xy;
    if (n.z < 0.0) e = (1.0 - abs(n.yx)) * (step(vec2(0.0), n.xy) * 2.0 - 1.0);
    return e;
}
vec3 lensOctDecode(vec2 e) {
    vec3 v = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    float t = max(-v.z, 0.0);
    v.xy -= t * (step(vec2(0.0), v.xy) * 2.0 - 1.0);
    return normalize(v);
}

// Sphere k's radius (k may be fractional), log-spaced from near to far.
float lensShellRadius(float k, float near, float far) {
    return near * exp(log(far / near) * k / float(LENS_SHELLS - 1));
}

// A crossing's flags: bits 0-1 its state (0 none, 1 whole, 2 partial: where captured light was last, short of the
// sphere; the escape layer's 1 escaped, 0 captured), bit 2 walled (through a wall's band), bits 3-10 its label (its
// image order round each source it winds round, 2 bits each), bits 16-31 a partial one's place between sphere k - 1
// (the camera, for k 0) and k, in 65535ths. Integers only (GLSL 1.50).
uint lensFlags(uint state, bool walled, uint label, float fraction) {
    uint flags = state & 3u;
    if (walled) flags |= 4u;
    flags |= (label & 255u) << 3u;
    flags |= uint(clamp(fraction, 0.0, 1.0) * 65535.0 + 0.5) << 16u;
    return flags;
}
uint lensFlagState(uint flags) { return flags & 3u; }
bool lensFlagWalled(uint flags) { return (flags & 4u) != 0u; }
uint lensFlagLabel(uint flags) { return (flags >> 3u) & 255u; }
float lensFlagFraction(uint flags) { return float(flags >> 16u) / 65535.0; }

// A tangent basis at unit direction n: the derivatives are stored in it and read back by it.
void lensTangentBasis(vec3 n, out vec3 e1, out vec3 e2) {
    vec3 helper = vec3(0.0, 1.0, 0.0);
    if (abs(n.y) > 0.9) helper = vec3(1.0, 0.0, 0.0);
    e1 = normalize(cross(helper, n));
    e2 = cross(n, e1);
}

// The inverse map (built by shaders/lens/inverse.comp from the table): per sphere k and image slot s (layer k LENS_SLOTS
// + s), a cube of LENS_INVERSE x LENS_INVERSE directions per face (texel (f LENS_INVERSE + x, y)); each texel the grid
// position of the light (its slot's) that crosses sphere k along that direction, solved in its table cell, packed
// (lensInversePack). The folds (layer k): per slot, bit 2s if a cell facing one way covers the texel, 2s + 1 the other;
// both set, the map folds there (a caustic: the light's images there can't be split from the world's side).
const int LENS_INVERSE = 64;
const int LENS_SLOTS = 3;

// An image's slot by its label: its highest image order round any one source.
int lensSlot(uint label) {
    int order = 0;
    for (int i = 0; i < 4; i += 1) order = max(order, int((label >> uint(2 * i)) & 3u));
    return order;
}

// Direction d's place on the inverse cube's face f (texel units); false if it's behind the face's plane.
bool lensInverseOf(vec3 d, int f, out vec2 p) {
    vec3 l = lensToFace(d, f);
    p = vec2(0.0);
    if (l.z <= 1e-6) return false;
    p = (l.xy / l.z * 0.5 + 0.5) * float(LENS_INVERSE);
    return true;
}

// The direction through the inverse cube's face f at p (texel units).
vec3 lensInverseDirection(int f, vec2 p) {
    return normalize(lensFromFace(vec3(p / float(LENS_INVERSE) * 2.0 - 1.0, 1.0), f));
}

// A grid position (x across all six faces' strip, y), packed: bit 0 set (0: none), x in 32nds (bits 1-15), y (16-28).
uint lensInversePack(vec2 g) {
    uint x = uint(clamp(g.x * 32.0 + 0.5, 0.0, 32767.0));
    uint y = uint(clamp(g.y * 32.0 + 0.5, 0.0, 8191.0));
    return 1u | (x << 1u) | (y << 16u);
}
bool lensInverseValid(uint key) { return (key & 1u) != 0u; }
vec2 lensInverseUnpack(uint key) {
    return vec2(float((key >> 1u) & 32767u), float((key >> 16u) & 8191u)) / 32.0;
}

// The detail: table cells too coarse for their light (on some sphere their corners disagree, at a shadow's edge or an
// image order's seam, or span more than LENS_DETAIL_SPAN of sky: a strongly demagnified image) get a tile of
// (LENS_DETAIL + 1)^2 rays across them (built by table.comp's detail mode), in an atlas of the table's own formats,
// LENS_TILE_ROW tiles a row: tile t's ray (i, j) at texel lensTileOrigin(t) + (i, j), grid position cell + 0.5 + (i, j) /
// LENS_DETAIL. LensTiles (R32UI, the table's strip): per cell (its lower-left ray's texel) its tile + 1, 0 if none.
const int LENS_DETAIL = 8;
const int LENS_TILE_SIZE = LENS_DETAIL + 1;
const int LENS_TILE_ROW = 48;
const int LENS_TILES = 1536;
const float LENS_DETAIL_SPAN = 0.07;

ivec2 lensTileOrigin(int t) {
    return ivec2((t % LENS_TILE_ROW) * LENS_TILE_SIZE, (t / LENS_TILE_ROW) * LENS_TILE_SIZE);
}

// The table's blocks (LENS_BLOCK x LENS_BLOCK rays, LensBlocks: RGBA32F, a texel each, xyz the camera's place each was
// marched from, against the table's anchor). A crossing read with the camera elsewhere is moved, to first order, by
// its derivatives by the camera's place (layers 2k (by x: e1, e2, by y: e1, e2) and 2k + 1 (by z: e1, e2)): its shift
// in the sphere's tangent basis for the camera moved by delta.
const int LENS_BLOCK = 8;

vec2 lensCameraShift(vec4 a, vec4 b, vec3 delta) {
    return vec2(a.x * delta.x + a.z * delta.y + b.x * delta.z, a.y * delta.x + a.w * delta.y + b.y * delta.z);
}

// The lazy cube: blocks are marched when they're wanted (in view and not yet marched, or in view and stale), from a list
// (BlockList: R32UI, entry i its block (x | y << 16), BlockCount (0, 0) how many were wanted). A block's state (0 not
// marched, 1 marched) and strength (the most its crossings move, radians per block the camera moves: what decides
// whether it's stale) are LensBlockState's (R32UI) and LensBlockStrength's (R32UI, the float's bits: atomic max).
const int LENS_BLOCKS_WIDE = (6 * LENS_GRID + LENS_BLOCK - 1) / LENS_BLOCK;
const int LENS_BLOCKS_HIGH = (LENS_GRID + LENS_BLOCK - 1) / LENS_BLOCK;

// The direction through a block's middle (the face of its middle ray).
vec3 lensBlockDirection(ivec2 block) {
    ivec2 texel = min(block * LENS_BLOCK + LENS_BLOCK / 2, ivec2(6 * LENS_GRID - 1, LENS_GRID - 1));
    int face = texel.x / LENS_GRID;
    return lensGridDirection(face, vec2(float(texel.x % LENS_GRID), float(texel.y)) + 0.5);
}
