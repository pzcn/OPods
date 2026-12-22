#include <flutter/runtime_effect.glsl>

uniform vec2 uSize;
uniform float uTime;
uniform float uDark;
uniform vec3 uKey;
uniform vec3 uFill;
uniform float uBass;
uniform float uLevel;
uniform float uTrail;
uniform float uStyle;
uniform vec2 uWind;
uniform float uMid;
uniform float uHigh;
uniform float uPulse;
uniform float uMelody;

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

void main() {
    vec2 uv = FlutterFragCoord().xy / uSize;
    float mask = smoothstep(.17, .39, uv.y) * (1. - smoothstep(.63, .86, uv.y));
    if (mask <= 0.) {
        fragColor = vec4(0.);
        return;
    }

    vec2 p = uv - vec2(.5, .505);
    p.x *= clamp(uSize.x / uSize.y, .82, 1.35);
    float t = uTime;
    float hit = max(uPulse, max(0., uBass - uTrail));
    float melody = uMelody * (.53 + .65 * uMid);
    // The low end pushes the cloud front. The slower envelope displaces
    // the air behind it, so the entire surface never flashes with the kick.
    vec2 q = p / (1. + .135 * uBass + .065 * uTrail + .115 * uPulse);
    q.y += .103 * melody;
    q.x += .041 * melody;
    vec2 wind = vec2(.12 * t, .19 * t) + uWind;
    vec2 flow = vec2(field(3.1 * q + wind + 5.23),
                     field(3.5 * q - wind.yx + 8.72)) - .5;
    flow += vec2(-flow.y, flow.x) * (.26 * uMid);
    float detail = (field(17.0 * q + 2.6 * flow + wind.yx) - .5) * uHigh;
    flow += vec2(detail, -detail) * .082;
    float radius = length(q * vec2(.87, 1.26));
    float energy = .54 + .30 * uLevel + .22 * uBass;
    float density;
    float hue;
    if (uStyle < .5) {
        // Long rolling banks, lit from opposite sides.
        vec2 air = q + flow * (.31 + .06 * uLevel + .09 * hit);
        float farCloud = vapor(octave(air) * 2.25 - wind + 19.8, -t);
        vec2 eddies = (farCloud - .5) * vec2(-.27, .23);
        float nearCloud = vapor((air + eddies) * vec2(7.6, 9.4) + wind + 7.75, t);
        float cloud = smoothstep(.23, .77, nearCloud * .81 + farCloud * .23);
        density = (.045 + .86 * cloud + .27 * farCloud) *
                  (1. - smoothstep(.27, .64, radius));
        hue = smoothstep(-.52, .5, air.x + .42 * (farCloud - nearCloud));
    } else if (uStyle < 1.5) {
        // A pressure front spreads from behind the buds through uneven air.
        vec2 air = q + flow * .18;
        float fog = vapor(air * 8.6 + wind + 4.6, t);
        float front = length(q * vec2(.91, 1.13)) + .105 * (fog - .5) + .04 * flow.x;
        float edge = .211 + .102 * uBass + .046 * uTrail + .051 * hit;
        float crest = (front - edge) / (.037 + .02 * uLevel);
        float drift = (front - .308 - .144 * uTrail) / .057;
        density = (.19 + .91 * exp2(-crest * crest) + .53 * exp2(-drift * drift)) *
                  (.44 + .9 * fog) * (1. - smoothstep(.38, .61, radius));
        hue = smoothstep(.21, .44, front + .13 * flow.y - .06 * uBass);
    } else {
        // Two drifting vortices. Counter-rotation lifts the inner edges.
        float side = smoothstep(-.17, .17, q.x) * 2. - 1.;
        vec2 center = vec2(side * (.32 + .032 * sin(t * .87)),
                           -.015 + side * .047 * sin(t * 1.21));
        vec2 v = q - center;
        float dist = dot(v, v);
        float curl = exp2(-dist * 24.) * (2.7 + .62 * sin(t * 1.4 + side * .9) + .54 * uTrail + .54 * hit + .48 * melody * side);
        vec2 eddy = turn(v, side * curl) + center + flow * .095;
        float billow = vapor(eddy * 8.9 + vec2(.055 * t, .26 * t) + 2.18, t);
        float veil = vapor(eddy * 3.8 - wind * .69 + 5.13, t);
        float body = smoothstep(.27, .8, .69 * billow + .4 * veil);
        density = (.13 + 1.06 * body) * exp2(-dist * (10. - 3. * uBass));
        hue = smoothstep(-.34, .34, eddy.x + .19 * flow.x);
    }

    hue = clamp(hue + .19 * melody, 0., 1.);
    vec3 pigment = mix(uKey, uFill, hue);
    float light = density * (.115 + .06 * uLevel + .095 * hit + .12 * detail);
    vec3 color = mix(pigment, vec3(1.), light * mix(1.2, .84, uDark));
    float alpha = min(.52, density * (energy + .12 * hit) * mix(.53, .59, uDark));
    fragColor = vec4(color, 1.) * (alpha * mask);
}
