#include <flutter/runtime_effect.glsl>

uniform vec2 uSize;
uniform float uPhase;
uniform float uDark;
uniform vec3 uKey;
uniform vec3 uFill;

out vec4 fragColor;

float soft(float x) {
    return exp2(-x * x);
}

void main() {
    vec2 uv = FlutterFragCoord().xy / uSize;
    float x = (uv.x - 0.5) * 2.0;
    float y = uv.y;
    // Keep the title and battery readouts clear of animated highlights.
    float mask = smoothstep(0.18, 0.39, y) * (1.0 - smoothstep(0.62, 0.81, y));
    if (mask == 0.0) {
        fragColor = vec4(0.0);
        return;
    }
    float t = uPhase;

    // Two folds of light travel past one another. Integer harmonics keep
    // position and velocity continuous at the end of the cycle.
    float bend = sin(2.4 * x - 2.0 * t);
    float drift = sin(3.1 * x + t);
    float a = y - (0.52 + 0.13 * bend + 0.06 * drift);
    float b = y - (0.55 - 0.115 * drift + 0.065 * sin(3.0 * t + 1.8 * x));

    // The lit side of each fold is broader than its shadow side.
    float ribbon = soft(a * mix(18.0, 6.8, smoothstep(-0.07, 0.06, a)));
    float reflection = soft(b * mix(8.4, 20.0, smoothstep(-0.04, 0.06, b)));
    float gleam = soft(a * (38.0 + 8.0 * bend)) * (0.31 + 0.09 * drift);
    float rim = soft(b * 32.0) * (0.15 - 0.06 * bend);
    float halo = soft((y - 0.53 - 0.05 * drift) * 4.2);

    float shift = 0.5 + 0.5 * sin(2.2 * x + t);
    vec3 key = mix(uKey, uFill, shift * 0.55);
    vec3 fill = mix(uFill, uKey, (1.0 - shift) * 0.36);
    float light = ribbon * 0.53 + halo * 0.18;
    float bounce = reflection * 0.40;
    vec3 color = mix(key, fill, bounce / (light + bounce + 0.001));
    // Let the folds overlap without creating a white hotspot.
    float sheen = max(gleam, rim);
    color = mix(color, vec3(1.0), sheen * mix(1.0, 0.58, uDark));

    float intensity = light + bounce + 0.46 * sheen;
    float alpha = intensity * mix(0.64, 0.56, uDark) / (1.0 + 0.32 * intensity);
    fragColor = vec4(color, 1.0) * (alpha * mask);
}
