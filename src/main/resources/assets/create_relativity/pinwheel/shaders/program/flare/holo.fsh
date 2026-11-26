// A cockpit's hologram, drawn from its uv (0..1) by what it shows (Display): 0 an artificial horizon (Pitch, Roll:
// degrees), 1 bars (MoveX/Y/Z: −1..1 the pilot's thrust, Speed: 0..1), 2 status (Dampeners: 0/1, Heading: degrees, a
// tape), 3 a plain glow (lights). In HoloColor, as bright as its Power (0..1: on while sat in), with Boilerplate's holo
// look: scan lines scrolling up, a fine raster, a bright sweep running down, a shimmer, a frame.
uniform float Display;
uniform float Pitch;
uniform float Roll;
uniform float Heading;
uniform float MoveX;
uniform float MoveY;
uniform float MoveZ;
uniform float Speed;
uniform float Dampeners;
uniform float Power;
uniform vec3 HoloColor;
uniform vec4 _Time;

in vec2 uv;

out vec4 fragColor;

// A line d from its middle, w across: 1 on it.
float line(float d, float w) {
    return 1.0 - smoothstep(w * 0.5, w, abs(d));
}

float horizon(vec2 p) {
    float r = length(p);
    float inside = step(r, 0.9);
    float ring = line(r - 0.9, 0.04) + line(r - 0.6, 0.02) * 0.4;
    float c = cos(radians(Roll));
    float s = sin(radians(Roll));
    vec2 q = vec2(c * p.x + s * p.y, -s * p.x + c * p.y);
    float h = q.y + Pitch / 45.0 * 0.6;
    float sky = line(h, 0.035) * inside + step(h, 0.0) * inside * 0.12;
    float ladder = 0.0;
    for (int k = 1; k <= 3; k++) {
        float near = step(abs(q.x), 0.25 - 0.04 * float(k)) * inside * 0.6;
        ladder += line(h - float(k) * 0.2, 0.015) * near;
        ladder += line(h + float(k) * 0.2, 0.015) * near;
    }
    float marker = line(p.y, 0.025) * step(abs(p.x), 0.32) * step(0.1, abs(p.x)) + step(length(p), 0.03);
    return clamp(ring + sky + ladder + marker, 0.0, 1.0);
}

// A bar at x (centre), from the middle by value (−1..1), in a frame.
float bar(vec2 u, float centre, float value) {
    float inX = step(abs(u.x - centre), 0.07);
    float top = 0.5 + value * 0.38;
    float fill = inX * step(min(0.5, top), u.y) * step(u.y, max(0.5, top));
    float frame = step(abs(u.x - centre), 0.09) * (line(u.y - 0.1, 0.015) + line(u.y - 0.9, 0.015));
    return fill * 0.9 + frame * 0.5 + inX * line(u.y - 0.5, 0.012) * 0.6;
}

float bars(vec2 u) {
    return clamp(bar(u, 0.15, MoveX) + bar(u, 0.38, MoveY) + bar(u, 0.61, MoveZ) + bar(u, 0.86, Speed * 2.0 - 1.0), 0.0, 1.0);
}

float status(vec2 u) {
    float r = length(u - vec2(0.5, 0.66));
    float lamp = line(r - 0.17, 0.03) + step(r, 0.12) * Dampeners * 0.85;
    float tape = 0.0;
    if (u.y > 0.08 && u.y < 0.32) {
        float deg = Heading + (u.x - 0.5) * 120.0;
        tape = max(line(fract(deg / 15.0 + 0.5) - 0.5, 0.08) * step(0.2, u.y) * 0.7, line(fract(deg / 90.0 + 0.5) - 0.5, 0.02));
    }
    float pointer = step(abs(u.x - 0.5), 0.012) * step(0.32, u.y) * step(u.y, 0.42);
    return clamp(lamp + tape + pointer, 0.0, 1.0);
}

void main() {
    float shape = 1.0;
    if (Display < 0.5) {
        shape = horizon(uv * 2.0 - 1.0);
    } else if (Display < 1.5) {
        shape = bars(uv);
    } else if (Display < 2.5) {
        shape = status(uv);
    }
    float inner = step(0.03, uv.x) * step(uv.x, 0.97) * step(0.03, uv.y) * step(uv.y, 0.97);
    float frame = (1.0 - inner) * 0.6 * step(Display, 2.5);
    float alpha = (shape * 0.85 + frame + 0.08) * Power;
    // (Boilerplate's holo look.)
    float t = mod(_Time.y, 1000.0);
    float scan = fract((uv.y - t * 0.08) * 24.0);
    vec3 color = mix(HoloColor, vec3(0.13, 0.06, 0.03), step(scan, 0.15) * 0.35);
    color *= 0.92 + 0.08 * sin(gl_FragCoord.y * 3.14159);
    float sweep = smoothstep(0.06, 0.0, abs(uv.y - (1.0 - fract(t * 0.35))));
    color = mix(color, vec3(0.5, 0.94, 1.0), sweep * 0.3);
    alpha = min(1.0, alpha + sweep * 0.09 * Power);
    alpha *= 1.0 - 0.12 * (0.5 + 0.5 * sin(t * 53.0) * sin(t * 17.0));
    if (alpha < 0.003) {
        discard;
    }
    fragColor = vec4(color, alpha);
}
