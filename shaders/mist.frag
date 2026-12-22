#include <flutter/runtime_effect.glsl>

uniform vec2 uSize;
uniform float uTime;
uniform float uDark;
uniform vec3 uKey;
uniform vec3 uFill;
uniform float uStyle;
uniform vec2 uSpin;
uniform float uMusic;
uniform vec4 uWaveAge;
uniform vec4 uWavePower;

out vec4 fragColor;

// Smooth continuous noise. The same four corners are used across cell edges.
float field(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec4 x = fract((i.x + vec4(0., 1., 0., 1.)) * 0.1031);
    vec4 y = fract((i.y + vec4(0., 0., 1., 1.)) * 0.11369);
    vec4 k = x * (y + 19.19) + y * (x + 17.17);
    vec4 h = fract((x + k) * (y + k) * 7.13);
    return mix(mix(h.x, h.y, f.x), mix(h.z, h.w, f.x), f.y);
}

vec2 octave(vec2 v) {
    return vec2(1.64 * v.x - 1.23 * v.y, 1.23 * v.x + 1.64 * v.y);
}

float vapor(vec2 p, float time) {
    float dense = field(p);
    p = octave(p) + vec2(3.1, 1.2 + time * .11);
    float fine = field(p);
    p = octave(p) + vec2(1.32 - time * .18, 8.3);
    return dense * .55 + fine * .30 + field(p) * .15;
}

vec2 turn(vec2 p, float angle) {
    float c = cos(angle), s = sin(angle);
    return vec2(c * p.x - s * p.y, s * p.x + c * p.y);
}

// Each beat travels from the earbuds to the sides. A new beat adds a
// second front instead of pulling the preceding one back to the center.
float waveAt(float distanceFromSource) {
    vec4 radius = .175 + .49 * uWaveAge;
    vec4 width = .041 + .06 * uWaveAge;
    vec4 d = (vec4(distanceFromSource) - radius) / width;
    return dot(uWavePower, exp2(-d * d));
}

void main() {
    vec2 uv = FlutterFragCoord().xy / uSize;
    float mask = smoothstep(.17, .39, uv.y) * (1. - smoothstep(.63, .86, uv.y));
    if (mask <= 0.) {
        fragColor = vec4(0.);
        return;
    }

    // Fixed silhouette and lighting. Only the material inside it moves.
    vec2 p = uv - vec2(.5, .505);
    p.x *= clamp(uSize.x / uSize.y, .82, 1.35);
    float t = uTime;
    vec2 wind = vec2(.12 * t, .19 * t);
    vec2 flow = vec2(field(3.1 * p + wind + 5.23),
                     field(3.5 * p - wind.yx + 8.72)) - .5;
    float radius = length(p * vec2(.87, 1.26));
    float density;
    float hue;
    if (uStyle < 1.5) {
        // Rotate each local flow vector instead of rotating the whole image.
        // Independent velocities bend the left and right banks differently.
        float side = smoothstep(-.18, .18, p.x);
        vec2 folds = mix(turn(flow, uSpin.x), turn(flow, -uSpin.y), side);
        if (uStyle < .5) {
            vec2 air = p + folds * .31;
            float farCloud = vapor(octave(air) * 2.25 - wind + 19.8, -t);
            vec2 eddies = (farCloud - .5) * vec2(-.27, .23);
            float nearCloud = vapor((air + eddies) * vec2(7.6, 9.4) + wind + 7.75, t);
            float wave = waveAt(radius + .09 * (farCloud - .5));
            float cloud = smoothstep(.23, .77, nearCloud * .81 + farCloud * .23 + .19 * wave);
            density = (.045 + .86 * cloud + .27 * farCloud) *
                      (1. - smoothstep(.27, .64, radius));
            hue = smoothstep(-.52, .5, air.x + .42 * (farCloud - nearCloud));
        } else {
            // The tide follows a fixed, irregular shore. Passing crests
            // spread and fade even if the input immediately goes silent.
            float fog = vapor((p + folds * .18) * 8.6 + wind + 4.6, t);
            float front = length(p * vec2(.91, 1.13)) + .04 * flow.x + .063 * (fog - .5);
            float crest = (front - .225) / .052;
            float drift = (front - .331) / .077;
            float banks = .91 * exp2(-crest * crest) + .51 * exp2(-drift * drift);
            density = (.19 + banks * (1. - .68 * uMusic) + 1.15 * waveAt(front)) *
                      (.44 + .9 * fog) * (1. - smoothstep(.38, .61, radius));
            hue = smoothstep(.21, .44, front + .13 * flow.y);
        }
    } else {
        // Spin texture around fixed centers. Blending the inner edges into a
        // stationary veil keeps the two counter-rotating fields independent.
        float side = p.x < 0. ? -1. : 1.;
        vec2 center = vec2(side * .335, 0.);
        vec2 v = p - center;
        float dist = dot(v, v);
        float phase = p.x < 0. ? uSpin.x : uSpin.y;
        float curl = exp2(-dist * 24.) * (2.85 + .48 * sin(t * 1.4 + side * .9));
        vec2 eddy = turn(v, side * (curl + phase)) + center + flow * .085;
        float billow = vapor(eddy * 8.9 + vec2(.055 * t, .26 * t) + 2.18, t);
        float veil = vapor(p * 3.8 - wind * .69 + 5.13, t);
        float blend = smoothstep(.01, .16, abs(p.x));
        float wake = waveAt(radius + .07 * (veil - .5));
        float body = smoothstep(.27, .8, mix(veil, billow, .69 * blend) + .12 * wake);
        density = (.13 + 1.06 * body) * exp2(-dist * 9.);
        hue = smoothstep(-.34, .34, p.x + .22 * flow.x);
    }

    vec3 pigment = mix(uKey, uFill, hue);
    float light = density * (.115 + .04 * uMusic);
    vec3 color = mix(pigment, vec3(1.), light * mix(1.2, .84, uDark));
    float alpha = min(.52, density * (.54 + .24 * uMusic) * mix(.53, .59, uDark));
    fragColor = vec4(color, 1.) * (alpha * mask);
}
