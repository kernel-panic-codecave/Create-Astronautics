#veil:buffer veil:camera VeilCamera

// The lens's sources that are solved ahead of its pass (LensModule.apart: a tear, whose light's followed step by step), in a shader as small as they are, their
// answer for each pixel's line of sight written down (lens_core's lensApartPut) for the pass to take up (lensApart). From in a tear's throat it's all that's seen past what's
// in there with the camera.

#include astronautics:lens_apart

in vec2 texCoord;
layout(location = 0) out vec4 Apart0;
layout(location = 1) out vec4 Apart1;
layout(location = 2) out vec4 Apart2;

uniform int LensEmpty;              // 1: nothing to draw this frame
uniform int LensProfile;            // (Tests, measuring: 2 no source asked)

void main() {
    Apart0 = vec4(0.0);
    Apart1 = vec4(0.0);
    Apart2 = vec4(0.0);
    if (LensEmpty == 1 || LensProfile == 2) return;
    vec3 dir = rayAt(texCoord);
    float sceneAt = sceneDistance(texCoord, dir);
    LensRay ray = lensStart(eyeOffset(), dir, sceneAt, -1, false);
    if (InThroat == 2) {
        if (sceneAt > lensData(RIFT_GLOBALS + 22)) {
            int capture;
            vec3 from;
            vec3 on;
            if (rift_inside(dir, capture, from, on)) lensLook(ray, 0.0, LOOK_CAPTURE, capture, from, on);
            else lensView(ray, vec3(0.02, 0.01, 0.03), 0.0);
        }
    } else {
        lensApartAll(ray);
    }
    lensApartPut(ray, Apart0, Apart1, Apart2);
}
