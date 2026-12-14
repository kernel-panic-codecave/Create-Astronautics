#version 150

// A planet's far terrain (LodTerrain): each vertex its place on the planet's map from the camera (TileOffset, its tile's
// middle's, and its own in the tile: east x, south z) and its height over the sea (y), laid on the planet's sphere as the
// globes chart it (GlobeChart): the camera's place its equator and meridian, east and north there along the map's own,
// so near the camera it's the flat level's ground to a hair, and far off the true sphere, curving away.

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 TileOffset;
uniform float Radius;
uniform float CameraHeight;

out vec2 texCoord0;
out vec4 vertexColor;
out vec2 mapOffset;
out float vertexDistance;

void main() {
	vec2 m = TileOffset + Position.xz;
	float lambda = m.x / Radius;
	float phi = -m.y / Radius;
	float r = Radius + Position.y;
	// (How far below the camera's level its place on the sphere falls: r (1 − cos φ cos λ), as two sines' squares, so
	// it's exact near the camera, where it's small.)
	float s1 = sin(0.5 * phi);
	float s2 = sin(0.5 * lambda);
	float drop = r * (2.0 * s1 * s1 + cos(phi) * 2.0 * s2 * s2);
	vec3 p = vec3(r * cos(phi) * sin(lambda), (Position.y - CameraHeight) - drop, -r * sin(phi));
	gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
	texCoord0 = UV0;
	vertexColor = Color;
	mapOffset = m;
	vertexDistance = length(p);
}
