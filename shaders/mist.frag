#include <flutter/runtime_effect.glsl>

uniform vec2 uSize;
uniform float uTime;
uniform float uDark;
uniform vec3 uKey;
uniform vec3 uFill;
uniform float uStyle;
uniform float uCount;
uniform vec4 uX0;
uniform vec4 uY0;
uniform vec4 uRadius0;
uniform vec4 uFocus0;
uniform vec4 uPower0;
uniform vec4 uX1;
uniform vec4 uY1;
uniform vec4 uRadius1;
uniform vec4 uFocus1;
uniform vec4 uPower1;
uniform vec4 uX2;
uniform vec4 uY2;
uniform vec4 uRadius2;
uniform vec4 uFocus2;
uniform vec4 uPower2;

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

// Pressure follows a curved front within the launch sector. The leading
// edge compresses the vapour, leaving a softer, less dense wake behind.
vec2 fronts(vec2 dir, float r, vec4 x, vec4 y, vec4 radius, vec4 focus, vec4 power) {
    vec4 angle = max(vec4(0.), 1. - (x * dir.x + y * dir.y));
    vec4 d = (r - radius) * (10.5 + focus * .35 - radius * 6.);
    vec4 pressure = power * exp2(-d * d - angle * focus);
    return vec2(dot(pressure, vec4(1.)), dot(pressure, d));
}

void main() {
    vec2 uv = FlutterFragCoord().xy / uSize;
    float y = uv.y;
    float margin = uCount > 0. ? .10 : 0.;
    if (y <= .17 - margin || y >= .86 + margin) {
        fragColor = vec4(0.);
        return;
    }

    vec2 p = uv - vec2(.5, .505);
    p.x *= clamp(uSize.x / uSize.y, .82, 1.35);
    float t = uTime;
    vec2 wind = vec2(.12 * t, .19 * t);
    vec2 flow = vec2(field(3.1 * p + wind + 5.23),
                     field(3.5 * p - wind.yx + 8.72)) - .5;
    float radius = length(p * vec2(.87, 1.26));
    vec2 wave = vec2(0.);
    if (uCount > 0.) {
        // Start near the product silhouette. The shorter vertical path
        // slows down near the edge so upward gusts stay visible.
        float distance = length(p);
        vec2 dir = p / max(distance, .001);
        float r = distance + .24 * smoothstep(.20, .50, abs(p.y)) + .055 * dot(flow, dir);
        wave = fronts(dir, r, uX0, uY0, uRadius0, uFocus0, uPower0);
        if (uCount > 4.) wave += fronts(dir, r, uX1, uY1, uRadius1, uFocus1, uPower1);
        if (uCount > 8.) wave += fronts(dir, r, uX2, uY2, uRadius2, uFocus2, uPower2);
        wave *= smoothstep(.06, .185, r) / (1. + .48 * wave.x);
        vec2 tangent = vec2(-dir.y, dir.x);
        p -= (.091 * dir + .057 * tangent * dot(flow, tangent)) * wave.x;
        flow += tangent * (.24 * wave.y);
        y -= dir.y * .098 * min(1., wave.x);
    }
    float mask = smoothstep(.17, .39, y) * (1. - smoothstep(.63, .86, y));
    if (mask <= 0.) {
        fragColor = vec4(0.);
        return;
    }

    float density;
    float hue;
    if (uStyle < .5) {
        vec2 air = p + flow * .31;
        float farCloud = vapor(octave(air) * 2.25 - wind + 19.8, -t);
        vec2 eddies = (farCloud - .5) * vec2(-.27, .23);
        float nearCloud = vapor((air + eddies) * vec2(7.6, 9.4) + wind + 7.75, t);
        float cloud = smoothstep(.23, .77, nearCloud * .81 + farCloud * .23);
        density = (.045 + .86 * cloud + .27 * farCloud) *
                  (1. - smoothstep(.27, .64, radius));
        hue = smoothstep(-.52, .5, air.x + .42 * (farCloud - nearCloud));
    } else if (uStyle < 1.5) {
        float fog = vapor((p + flow * .18) * 8.6 + wind + 4.6, t);
        float front = length(p * vec2(.91, 1.13)) + .04 * flow.x + .063 * (fog - .5);
        float crest = (front - .225) / .052;
        float drift = (front - .331) / .077;
        float banks = .91 * exp2(-crest * crest) + .51 * exp2(-drift * drift);
        density = (.19 + banks) * (.44 + .9 * fog) * (1. - smoothstep(.38, .61, radius));
        hue = smoothstep(.21, .44, front + .13 * flow.y);
    } else {
        float side = p.x < 0. ? -1. : 1.;
        vec2 center = vec2(side * .335, 0.);
        vec2 v = p - center;
        float dist = dot(v, v);
        float curl = exp2(-dist * 24.) * (2.85 + .48 * sin(t * 1.4 + side * .9));
        vec2 eddy = turn(v, side * curl) + center + flow * .085;
        float billow = vapor(eddy * 8.9 + vec2(.055 * t, .26 * t) + 2.18, t);
        float veil = vapor(p * 3.8 - wind * .69 + 5.13, t);
        float blend = smoothstep(.01, .16, abs(p.x));
        float body = smoothstep(.27, .8, mix(veil, billow, .69 * blend));
        density = (.13 + 1.06 * body) * exp2(-dist * 9.);
        hue = smoothstep(-.34, .34, p.x + .22 * flow.x);
    }

    density = density * (1. + .92 * wave.y) + .22 * wave.x;
    vec3 pigment = mix(uKey, uFill, hue);
    float light = density * .115;
    vec3 color = mix(pigment, vec3(1.), light * mix(1.2, .84, uDark));
    float alpha = min(.52, density * .54 * mix(.53, .59, uDark));
    fragColor = vec4(color, 1.) * (alpha * mask);
}
