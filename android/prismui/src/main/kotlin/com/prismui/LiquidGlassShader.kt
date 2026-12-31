package com.prismui

/**
 * shaders/liquid_glass.frag as AGSL. The texture is the pane's own capture of
 * its backdrop, sampled in its pixels; FlutterFragCoord is the effect's local
 * coordinate. The haze is drawn as a second pass rather than a second texture,
 * so uHaze and its samplers are gone; the rest follows the GLSL line by line.
 */
internal const val LIQUID_GLASS_AGSL = """
uniform shader uTexture;
uniform float2 uSize;
uniform float4 uFrame;
uniform float4 uSample;
uniform float4 uClamp;
uniform float2 uTexels;
uniform float4 uVeil;
uniform float4 uShape;
uniform float4 uCorners;
uniform float4 uCurves[12];
uniform float3 uOptics;
uniform float4 uTint;
uniform float3 uLight;
uniform float4 uGlow;
uniform float2 uGlowSpread;
uniform float3 uEdge;
uniform float3 uGround;
uniform float4 uRim;
uniform float uOutlined;
uniform float4 uShineTurns[2];
uniform float4 uShineLit[2];
uniform float4 uShineEnds[3];
uniform float4 uShineShares[3];
uniform float4 uPills[6];
uniform float4 uGoo[2];
uniform float4 uPillCurves[6];
uniform float4 uPillCenters[3];
uniform float4 uInner;

const float3 kLuma = float3(0.2126, 0.7152, 0.0722);
const float kGoldenAngle = 2.39996322973;
const float kFrostReach = 2.07846096908;
const float kLine = 0.67;
const float kLineCap = 0.298;
const float kCornerGap = 0.03;
const float kEndShade = 3.0;
const float kPartReach = 10.0;
const float kPartHold = 7.0;
const float kRimTail = 4.5;
const float kSteadyFrost = 8.0;

float4 veiled(float4 color) {
  return color * (1.0 - uVeil.a) + float4(uVeil.rgb * uVeil.a, uVeil.a);
}

float4 texel(float2 pixel) {
  return uTexture.eval(clamp(pixel, uClamp.xy, min(uClamp.zw, uSize - 0.5)));
}

float4 sampleGlass(float2 point) {
  return texel((point - uSample.xy) / uSample.zw);
}

float4 frostDisc16(float2 center, float2 reach, float falloff) {
  float decay = exp(-falloff / 16.0);
  float weight = sqrt(decay);
  float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
  float2 ray = float2(1.0, 0.0);
  float4 sum = float4(0.0);
  float total = 0.0;
  for (int i = 0; i < 16; i++) {
    float spread = sqrt((float(i) + 0.5) / 16.0);
    sum += texel(center + ray * reach * spread) * weight;
    total += weight;
    weight *= decay;
    ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
  }
  return sum / total;
}

float4 frostDisc32(float2 center, float2 reach, float falloff) {
  float decay = exp(-falloff / 32.0);
  float weight = sqrt(decay);
  float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
  float2 ray = float2(1.0, 0.0);
  float4 sum = float4(0.0);
  float total = 0.0;
  for (int i = 0; i < 32; i++) {
    float spread = sqrt((float(i) + 0.5) / 32.0);
    sum += texel(center + ray * reach * spread) * weight;
    total += weight;
    weight *= decay;
    ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
  }
  return sum / total;
}

float4 frostDisc64(float2 center, float2 reach, float falloff) {
  float decay = exp(-falloff / 64.0);
  float weight = sqrt(decay);
  float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
  float2 ray = float2(1.0, 0.0);
  float4 sum = float4(0.0);
  float total = 0.0;
  for (int i = 0; i < 64; i++) {
    float spread = sqrt((float(i) + 0.5) / 64.0);
    sum += texel(center + ray * reach * spread) * weight;
    total += weight;
    weight *= decay;
    ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
  }
  return sum / total;
}

float4 sampleFrosted(float2 point, float frost) {
  float2 sigma = frost / uSample.zw;
  sigma = sqrt(max(sigma * sigma - uTexels.y * uTexels.y, float2(0.0)));
  float2 reach = max(sigma - 0.5, 0.0) * kFrostReach;
  if (reach.x <= 0.0 || reach.y <= 0.0) {
    return sampleGlass(point);
  }
  float2 ratio = reach / sigma;
  float falloff = 0.5 * ratio.x * ratio.y;
  float2 center = (point - uSample.xy) / uSample.zw;
  float widest = max(sigma.x, sigma.y);
  if (widest <= 2.0) {
    return frostDisc16(center, reach, falloff);
  }
  if (widest <= 3.5) {
    return frostDisc32(center, reach, falloff);
  }
  return frostDisc64(center, reach, falloff);
}

float4 sampleBehind(float2 point) {
  if (uShape.w >= kSteadyFrost) {
    return sampleGlass(point);
  }
  float2 spread = float2(uShape.w, -uShape.w);
  return 0.25 * (sampleGlass(point + spread.xx)
      + sampleGlass(point + spread.yy)
      + sampleGlass(point + spread.xy)
      + sampleGlass(point + spread.yx));
}

float roundedBoxDistance(float2 p, float2 halfSize, float radius) {
  float2 q = abs(p) - halfSize + radius;
  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

float2 roundedBoxNormal(float2 p, float2 halfSize, float radius) {
  float2 q = abs(p) - halfSize + radius;
  float2 n = q.x > 0.0 && q.y > 0.0
      ? normalize(q)
      : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
  return n * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
}

float octantInset(float2 point, float a, float4 curve, float2 center) {
  float2 fromCenter = point - center;
  float2 toJoint = curve.yz - center;
  if (toJoint.x * fromCenter.y < toJoint.y * fromCenter.x) {
    return curve.w - length(fromCenter);
  }
  float n = curve.x;
  float2 s = max(point, 0.0) / a;
  float major = max(max(s.x, s.y), 1e-4);
  float norm = major * pow(1.0 + pow(min(s.x, s.y) / major, n), 1.0 / n);
  float2 slope = pow(s / norm, float2(n - 1.0));
  return a * (1.0 - norm) / max(length(slope), 1e-4);
}

float cornerInset(float2 p, float2 halfSize) {
  float2 side = step(0.0, p);
  float4 along = mix(mix(uCurves[0], uCurves[3], side.x), mix(uCurves[9], uCurves[6], side.x), side.y);
  float4 across = mix(mix(uCurves[1], uCurves[4], side.x), mix(uCurves[10], uCurves[7], side.x), side.y);
  float4 centers = mix(mix(uCurves[2], uCurves[5], side.x), mix(uCurves[11], uCurves[8], side.x), side.y);
  float2 q = abs(p);
  if (along.x < 2.0) {
    return min(halfSize.x - q.x, halfSize.y - q.y);
  }
  float c = halfSize.x - halfSize.y;
  if (q.y + c >= q.x) {
    return octantInset(float2(q.x, q.y + c), halfSize.x, along, centers.xy);
  }
  return octantInset(float2(q.y, q.x - c), halfSize.y, across, centers.zw);
}

float pillInset(float2 q, float2 halfSize, float4 curve, float2 center) {
  float c = halfSize.x - halfSize.y;
  if (q.y + c < q.x) {
    return halfSize.y - length(q - float2(c, 0.0));
  }
  return octantInset(float2(q.x, q.y + c), halfSize.x, curve, center);
}

float4 gooGeometry(float2 p, float traced) {
  float d = 1e4;
  float2 n = float2(0.0, -1.0);
  float nearest = 1e4;
  float lost = 0.0;
  for (int i = 0; i < 6; i++) {
    if (float(i) < uGoo[0].x) {
      float4 pill = uPills[i];
      float2 q = p - pill.xy;
      bool rounded = i == 0 && uGoo[1].z > 0.0;
      float radius = rounded ? min(uGoo[1].z, min(pill.z, pill.w)) : min(pill.z, pill.w);
      float di = roundedBoxDistance(q, pill.zw, radius);
      float2 ni = roundedBoxNormal(q, pill.zw, radius);
      if (di < nearest) {
        nearest = di;
        lost = 0.0;
        if (traced > 0.0 && !rounded && -di < traced + uTexels.x + kCornerGap * radius) {
          float4 centers = uPillCenters[i / 2];
          bool wide = pill.z >= pill.w;
          lost = max(
            -di - pillInset(
              wide ? abs(q) : abs(q.yx),
              wide ? pill.zw : pill.wz,
              uPillCurves[i],
              i - i / 2 * 2 == 0 ? centers.xy : centers.zw
            ),
            0.0
          );
        }
      }
      float k = max(
        i == 1 ? uGoo[0].y : i == 2 ? uGoo[0].z : i == 3 ? uGoo[0].w : i == 4 ? uGoo[1].x : uGoo[1].y,
        1e-3
      );
      float h = i == 0 ? 0.0 : clamp(0.5 + 0.5 * (di - d) / k, 0.0, 1.0);
      d = mix(di, d, h) - k * h * (1.0 - h);
      float2 m = mix(ni, n, h);
      n = dot(m, m) > 1e-8 ? normalize(m) : n;
    }
  }
  float inset = max(-d, 0.0);
  float edge = max(inset - max(lost - (nearest - d), 0.0), 0.0);
  return float4(inset, n, edge);
}

float shineAcross(float a, float b) {
  float sum = 0.0;
  float start = 0.0;
  for (int i = 0; i < 3; i++) {
    float4 ends = uShineEnds[i];
    float4 starts = float4(start, ends.xyz);
    sum += dot(uShineShares[i], max(min(float4(b), ends) - max(float4(a), starts), 0.0));
    start = ends.w;
  }
  return sum / max(b - a, 1e-4);
}

float shineAround(float turn) {
  float4 startTurns = uShineTurns[0];
  float4 lastTurns = uShineTurns[1];
  float4 startLit = uShineLit[0];
  float4 lastLit = uShineLit[1];
  float4 firstEnds = float4(startTurns.yzw, lastTurns.x);
  float3 lastEnds = lastTurns.yzw;
  float4 firstRise = float4(startLit.yzw, lastLit.x) - startLit;
  float3 lastRise = lastLit.yzw - lastLit.xyz;
  return startLit.x
      + dot(firstRise, clamp((turn - startTurns) / max(firstEnds - startTurns, 1e-5), 0.0, 1.0))
      + dot(lastRise, clamp((turn - lastTurns.xyz) / max(lastEnds - lastTurns.xyz, 1e-5), 0.0, 1.0));
}

half4 main(float2 fragCoord) {
  float2 point = uFrame.xy + fragCoord * uFrame.zw;
  float2 halfSize = uShape.xy * 0.5;
  float halfMinor = min(halfSize.x, halfSize.y);
  float2 centered = point - halfSize;
  bool inner = all(greaterThan(point, uInner.xy + uTexels.x)) && all(lessThan(point, uInner.zw - uTexels.x));
  float inset = 0.0;
  float2 normal = float2(0.0, -1.0);
  float edge = 0.0;
  bool lens = uOptics.x < 0.0;
  float2 shift = float2(0.0);
  float frost = uShape.w;
  if (!inner) {
    bool lit = uEdge.x > 0.0 || uRim.w > 0.0 || uLight.x > 0.0;
    float traced = max(lit ? kLine + uLight.y : 0.0, uShineLit[0].x > 0.0 ? uShineEnds[2].w : 0.0);
    if (uOutlined > 0.5) {
      float4 g = gooGeometry(point, traced);
      inset = g.x;
      normal = g.yz;
      edge = g.w;
    } else {
      float2 side = step(0.0, centered);
      float radius = min(mix(mix(uCorners.x, uCorners.y, side.x), mix(uCorners.w, uCorners.z, side.x), side.y), halfMinor);
      inset = max(-roundedBoxDistance(centered, halfSize, radius), 0.0);
      normal = roundedBoxNormal(centered, halfSize, radius);
      edge = inset;
      if (traced > 0.0 && inset < traced + uTexels.x + kCornerGap * radius) {
        edge = max(cornerInset(centered, halfSize), 0.0);
      }
    }
    float bevel = max(min(uShape.z, halfMinor * 0.5), 1e-3);
    float rise = 1.0 - clamp(inset / bevel, 0.0, 1.0);
    if (lens) {
      shift = normal * -uOptics.x * smoothstep(0.0, bevel, inset) * (1.0 - smoothstep(bevel, halfMinor, inset));
    } else {
      float depth = min(uOptics.x, halfMinor) * (1.0 - sqrt(1.0 - rise * rise));
      shift = -normal * depth;
    }
    frost = uShape.w + uEdge.z * rise * rise;
  }

  float4 base = sampleFrosted(point + shift, frost);
  if (!inner && uEdge.y > 0.0 && inset < kPartReach) {
    float2 part = normal.yx * 0.5 * uEdge.y
        * (0.6 + 0.4 * abs(normal.y) * max(1.0 - inset / kPartHold, 0.0))
        * (1.0 - smoothstep(kPartHold, kPartReach, inset));
    float4 red = sampleFrosted(point + shift + part, frost);
    float4 blue = sampleFrosted(point + shift - part, frost);
    float3 covers = float3(red.a, base.a, blue.a);
    float widest = max(base.a, max(red.a, blue.a));
    base = float4(float3(red.r, base.g, blue.b) + (widest - covers) * uGround, widest);
  }
  base = veiled(base);
  float alpha = base.a;
  float3 color = base.rgb / max(alpha, 1e-4);
  color = mix(float3(dot(color, kLuma)), color, uOptics.y) * uOptics.z;
  if (!inner) {
    color *= 1.0 - uLight.z * abs(normal.x) * exp(-inset / kEndShade);
  }

  float clash = 0.0;
  if (uGlow.w != 0.0) {
    float4 behind = sampleBehind(halfSize)
        + sampleBehind(halfSize * float2(0.4, 0.6))
        + sampleBehind(halfSize * float2(1.6, 0.6))
        + sampleBehind(halfSize * float2(0.4, 1.4))
        + sampleBehind(halfSize * float2(1.6, 1.4));
    behind = veiled(behind * 0.2);
    float behindLuma = dot(behind.rgb / max(behind.a, 1e-4), kLuma);
    clash = clamp((sign(uGlow.w) * (dot(uTint.rgb, kLuma) - behindLuma) - 0.3) / 0.5, 0.0, 1.0);
  }
  float cover = uTint.a + (1.0 - uTint.a) * clash * abs(uGlow.w);
  float coverage = alpha * (1.0 - cover) + cover;
  float3 glass = color * alpha * (1.0 - cover) + uTint.rgb * cover;

  if (!inner) {
    float within = max(edge - kLine, 0.0);
    float facing;
    if (lens) {
      facing = smoothstep(0.65, 0.95, abs(normal.y));
    } else {
      float rise2 = normal.y * normal.y;
      float rise4 = rise2 * rise2;
      float rise16 = rise4 * rise4 * rise4 * rise4;
      facing = mix(rise2, 0.5 * rise2 * abs(normal.y) * (1.0 + rise16), uRim.y);
    }
    float band = clamp(1.0 - within / max(uLight.y, 1e-3), 0.0, 1.0);
    float tail = clamp(1.0 - max(inset - kLine, 0.0) / kRimTail, 0.0, 1.0);
    float shine = min(uLight.x * facing * mix(band, tail, uRim.x), 1.0);
    glass += (float3(coverage) - (1.0 - uRim.z) * glass) * shine;

    float line = clamp((kLine - edge) / uTexels.x + 0.5, 0.0, 1.0);
    float across = abs(normal.x);
    float darken = mix(uEdge.x, uRim.w, across * across * across);
    if ((uEdge.x > 0.0 || uRim.w > 0.0) && line > 0.0) {
      float4 under = veiled(sampleGlass(point));
      float3 dark = max(under.rgb - kLineCap * under.a, 0.22 * under.rgb);
      glass = mix(glass, mix(under.rgb, dark, darken), line);
      coverage = mix(coverage, under.a, line);
    }
  }

  if (uGlow.z > 0.0) {
    float2 toGlow = point - uGlow.xy;
    float reachG = max(uGlowSpread.x * uGlowSpread.x, 1.0);
    glass += uGlow.z * coverage * mix(exp(-dot(toGlow, toGlow) / reachG), 1.0, uGlowSpread.y);
  }

  if (!inner && uShineLit[0].x > 0.0 && edge < uShineEnds[2].w + uTexels.x) {
    float turn = atan(abs(centered.x), abs(centered.y));
    float pixel = 0.5 * uTexels.x;
    glass += coverage * shineAround(turn) * shineAcross(max(edge - pixel, 0.0), edge + pixel);
  }

  return half4(min(glass, float3(coverage)), coverage);
}
"""
