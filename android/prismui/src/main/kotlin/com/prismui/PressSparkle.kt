package com.prismui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Curves
import kotlinx.coroutines.CoroutineScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

// Flutter's ink_sparkle.frag (Copyright 2013 The Flutter Authors, BSD
// 3-Clause) in AGSL. Coordinates are logical pixels, as FlutterFragCoord's.
private const val INK_SPARKLE_AGSL = """
uniform half4 u_color;
uniform float4 u_composite_1;
uniform float2 u_center;
uniform float u_max_radius;
uniform float2 u_resolution_scale;
uniform float2 u_noise_scale;
uniform float u_noise_phase;
uniform float2 u_circle1;
uniform float2 u_circle2;
uniform float2 u_circle3;
uniform float2 u_rotation1;
uniform float2 u_rotation2;
uniform float2 u_rotation3;

const float PI = 3.1415926535897932384626;
const float2 TURBULENCE_SCALE = float2(0.8);

float triangle_noise(float2 n) {
  n = fract(n * float2(5.3987, 5.4421));
  n += dot(n.yx, n.xy + float2(21.5351, 14.3137));
  float xy = n.x * n.y;
  return fract(xy * 95.4307) + fract(xy * 75.04961) - 1.0;
}

float threshold(float v, float l, float h) {
  return step(l, v) * (1.0 - step(h, v));
}

float2x2 rotate2d(float2 rad) {
  return float2x2(rad.x, -rad.y, rad.y, rad.x);
}

float soft_circle(float2 uv, float2 xy, float radius, float blur) {
  float blur_half = blur * 0.5;
  float d = distance(uv, xy);
  return 1.0 - smoothstep(1.0 - blur_half, 1.0 + blur_half, d / radius);
}

float soft_ring(float2 uv, float2 xy, float radius, float thickness, float blur) {
  float circle_outer = soft_circle(uv, xy, radius + thickness, blur);
  float circle_inner = soft_circle(uv, xy, max(radius - thickness, 0.0), blur);
  return clamp(circle_outer - circle_inner, 0.0, 1.0);
}

float circle_grid(float2 resolution, float2 p, float2 xy, float2 rotation, float cell_diameter) {
  p = rotate2d(rotation) * (xy - p) + xy;
  p = mod(p, cell_diameter) / resolution;
  float cell_uv = cell_diameter / resolution.y * 0.5;
  float r = 0.65 * cell_uv;
  return soft_circle(p, float2(cell_uv), r, r * 50.0);
}

float sparkle(float2 uv, float t) {
  float n = triangle_noise(uv);
  float s = threshold(n, 0.0, 0.05);
  s += threshold(n + sin(PI * (t + 0.35)), 0.1, 0.15);
  s += threshold(n + sin(PI * (t + 0.7)), 0.2, 0.25);
  s += threshold(n + sin(PI * (t + 1.05)), 0.3, 0.35);
  return clamp(s, 0.0, 1.0) * 0.55;
}

float turbulence(float2 uv) {
  float2 uv_scale = uv * TURBULENCE_SCALE;
  float g1 = circle_grid(TURBULENCE_SCALE, uv_scale, u_circle1, u_rotation1, 0.17);
  float g2 = circle_grid(TURBULENCE_SCALE, uv_scale, u_circle2, u_rotation2, 0.2);
  float g3 = circle_grid(TURBULENCE_SCALE, uv_scale, u_circle3, u_rotation3, 0.275);
  float v = (g1 * g1 + g2 - g3) * 0.5;
  return clamp(0.45 + 0.8 * v, 0.0, 1.0);
}

half4 main(float2 p) {
  float u_alpha = u_composite_1.x;
  float u_sparkle_alpha = u_composite_1.y;
  float u_blur = u_composite_1.z;
  float u_radius_scale = u_composite_1.w;
  float2 uv = p * u_resolution_scale;
  float2 density_uv = uv - mod(p, u_noise_scale);
  float radius = u_max_radius * u_radius_scale;
  float turb = turbulence(uv);
  float ring = soft_ring(p, u_center, radius, 0.05 * u_max_radius, u_blur);
  float spark = sparkle(density_uv, u_noise_phase) * ring * turb * u_sparkle_alpha;
  float wave_alpha = soft_circle(p, u_center, radius, u_blur) * u_alpha * u_color.a;
  half4 wave_color = half4(u_color.rgb * wave_alpha, wave_alpha);
  return mix(wave_color, half4(1.0), spark);
}
"""

/**
 * Sparkles sent out from where presses landed on a surface, or from its
 * center for a key, drawn and timed as Material's InkSparkle.
 */
@Stable
class PressSparkles {
    private val sparkles = mutableListOf<Sparkle>()

    /** Bumped on every frame a sparkle moves, so draws that read it redraw. */
    val version = mutableIntStateOf(0)

    val isEmpty get() = sparkles.isEmpty()

    fun start(origin: Offset?, scope: CoroutineScope, durationMillis: Long = Sparkle.DURATION) {
        val sparkle = Sparkle(origin, Random.nextDouble() * 1000, AnimationController(scope, durationMillis = durationMillis))
        sparkles += sparkle
        sparkle.motion.addListener { version.intValue++ }
        sparkle.motion.addStatusListener { if (it == AnimationStatus.Completed) remove(sparkle) }
        sparkle.motion.forward()
    }

    fun clear() {
        if (sparkles.isEmpty()) return
        sparkles.forEach { it.motion.dispose() }
        sparkles.clear()
        version.intValue++
    }

    private fun remove(s: Sparkle) {
        if (sparkles.remove(s)) {
            s.motion.dispose()
            version.intValue++
        }
    }

    /** Paints the sparkles over [rect] (px), origins measured from the box's origin. */
    fun paint(scope: DrawScope, rect: Rect, color: Color) {
        @Suppress("UNUSED_VARIABLE") val v = version.intValue
        if (Build.VERSION.SDK_INT < 33) return
        val d = scope.density
        scope.translate(rect.left, rect.top) {
            scale(d, d, Offset.Zero) {
                val logical = rect.size / d
                for (s in sparkles.toList()) s.paint(this, logical, Offset(-rect.left / d, -rect.top / d), color)
            }
        }
    }

    fun dispose() = clear()
}

private class Sparkle(val origin: Offset?, val seed: Double, val motion: AnimationController) {
    companion object {
        const val DURATION = 617L
        const val RADIUS_MULTIPLIER = 2.3
        const val ROTATE_RIGHT = PI * 0.0078125
        const val NOISE_DENSITY = 2.1
        const val TURBULENCE_SCALE = 1.5

        // TweenSequences, weights 75/25, 13/27/60 and 13/27/50.
        fun radiusScale(t: Double): Double =
            if (t < 0.75) Curves.fastOutSlowIn.transform(t / 0.75) else 1.0

        fun alpha(t: Double): Double = when {
            t < 0.13 -> t / 0.13
            t < 0.40 -> 1.0
            else -> 1.0 - (t - 0.40) / 0.60
        }

        fun sparkleAlpha(t: Double): Double {
            // Weights total 90: 13, 27, 50.
            val x = t * 90
            return when {
                x < 13 -> x / 13
                x < 40 -> 1.0
                else -> 1.0 - (x - 40) / 50
            }
        }
    }

    private val shader: Any? = if (Build.VERSION.SDK_INT >= 33) RuntimeShader(INK_SPARKLE_AGSL) else null

    fun paint(scope: DrawScope, size: androidx.compose.ui.geometry.Size, originShift: Offset, color: Color) {
        if (Build.VERSION.SDK_INT < 33 || size.width <= 0f || size.height <= 0f) return
        val sh = shader as RuntimeShader
        val progress = motion.value
        val radiusScale = radiusScale(progress)
        val middle = Offset(size.width / 2, size.height / 2)
        val center = if (origin != null) {
            val o = origin + originShift
            val t = min(radiusScale * 2, 1.0).toFloat()
            Offset(o.x + (middle.x - o.x) * t, o.y + (middle.y - o.y) * t)
        } else middle
        val phase = seed + radiusScale
        val rotations = listOf(
            phase * ROTATE_RIGHT + 1.7 * PI,
            phase * -ROTATE_RIGHT + 2 * PI,
            phase * ROTATE_RIGHT + 2.75 * PI,
        )
        val s = TURBULENCE_SCALE
        sh.setFloatUniform("u_color", color.red, color.green, color.blue, color.alpha)
        sh.setFloatUniform(
            "u_composite_1",
            alpha(progress).toFloat(), sparkleAlpha(progress).toFloat(), 1f, radiusScale.toFloat(),
        )
        sh.setFloatUniform("u_center", center.x, center.y)
        sh.setFloatUniform("u_max_radius", (hypot(size.width.toDouble(), size.height.toDouble()) / 2 * RADIUS_MULTIPLIER).toFloat())
        sh.setFloatUniform("u_resolution_scale", 1f / size.width, 1f / size.height)
        sh.setFloatUniform("u_noise_scale", (NOISE_DENSITY / size.width).toFloat(), (NOISE_DENSITY / size.height).toFloat())
        sh.setFloatUniform("u_noise_phase", (phase / 1000).toFloat())
        sh.setFloatUniform("u_circle1", (s * 0.5 + phase * 0.01 * cos(s * 0.55)).toFloat(), (s * 0.5 + phase * 0.01 * sin(s * 0.55)).toFloat())
        sh.setFloatUniform("u_circle2", (s * 0.2 + phase * -0.0066 * cos(s * 0.45)).toFloat(), (s * 0.2 + phase * -0.0066 * sin(s * 0.45)).toFloat())
        sh.setFloatUniform("u_circle3", (s + phase * -0.0066 * cos(s * 0.35)).toFloat(), (s + phase * -0.0066 * sin(s * 0.35)).toFloat())
        sh.setFloatUniform("u_rotation1", cos(rotations[0]).toFloat(), sin(rotations[0]).toFloat())
        sh.setFloatUniform("u_rotation2", cos(rotations[1]).toFloat(), sin(rotations[1]).toFloat())
        sh.setFloatUniform("u_rotation3", cos(rotations[2]).toFloat(), sin(rotations[2]).toFloat())
        scope.drawRect(ShaderBrush(sh), Offset.Zero, size)
    }
}
