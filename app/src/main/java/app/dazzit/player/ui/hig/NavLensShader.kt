package app.dazzit.player.ui.hig

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

/** A small moving lens. It bends what lies under it at the edge, with a thin rainbow fringe and a bright rim. */
@RequiresApi(33)
internal object NavLensShader {
    const val SRC = """
        uniform shader inputShader;
        uniform float2 lensCenter;
        uniform float2 lensHalf;
        uniform float corner;
        uniform float lift;
        uniform float dp;

        float roundBox(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - halfSize + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 xy) {
            float2 p = xy - lensCenter;
            float d = roundBox(p, lensHalf, corner);
            half4 below = inputShader.eval(xy);
            float cover = clamp(0.5 - d, 0.0, 1.0);

            // A soft shadow lifts the lens off the bar.
            float shade = (1.0 - smoothstep(0.0, 7.0 * dp, max(d, 0.0))) * 0.20 * lift;
            half4 outside = half4(below.rgb * half(1.0 - shade), below.a + (1.0 - below.a) * half(shade));
            if (cover <= 0.0) return outside;

            float2 q = abs(p) - lensHalf + corner;
            float2 arc = max(q, 0.0);
            float len = length(arc);
            float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
            float2 side = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
            float2 outward = side * (len > 0.001 ? arc / len : axis);

            float rim = min(13.0 * dp, lensHalf.y);
            float edge = clamp(1.0 + d / rim, 0.0, 1.0);
            float bend = edge * edge * edge;
            // The middle is a touch larger and the edge folds inward.
            float2 at = lensCenter + p * (1.0 - 0.07 * lift * (1.0 - bend)) - outward * (rim * 0.85 * bend * lift);
            float2 split = outward * (2.4 * dp * edge * edge * lift);
            half4 mid = inputShader.eval(at);
            half4 red = inputShader.eval(at + split);
            half4 blue = inputShader.eval(at - split);
            float3 rgb = float3(float(red.r), float(mid.g), float(blue.b));
            float alpha = max(float(mid.a), max(float(red.a), float(blue.a)));

            float2 light = float2(-0.55, -0.835);
            float facing = dot(outward, light);
            float line = smoothstep(-1.6 * dp, -0.4 * dp, d);
            float spec = line * (0.30 + 0.55 * max(facing, 0.0) + 0.28 * max(-facing, 0.0)) * lift;
            float hue = atan(p.y, p.x) * 0.159155 + 0.5;
            float3 rainbow = 0.5 + 0.5 * cos(6.283185 * (hue * 2.0 + float3(0.0, 0.33, 0.67)));
            float fringe = smoothstep(-5.0 * dp, -1.2 * dp, d) * (1.0 - line) * 0.16 * lift;

            float veil = 0.05 * lift;
            rgb = rgb * (1.0 - veil) + float3(veil);
            alpha = alpha * (1.0 - veil) + veil;
            rgb = rgb * (1.0 - fringe) + rainbow * fringe;
            alpha = alpha * (1.0 - fringe) + fringe;
            rgb = rgb * (1.0 - spec) + float3(spec);
            alpha = alpha * (1.0 - spec) + spec;
            half4 inside = half4(half3(clamp(rgb, 0.0, alpha)), half(alpha));
            return mix(outside, inside, half(cover));
        }
    """

    /** Null when the phone's graphics driver refuses the shader. The plain outline is used instead. */
    fun create(): RuntimeShader? = runCatching { RuntimeShader(SRC) }
        .onFailure { android.util.Log.w("DazzGlass", "Tab lens unavailable, using the plain pill", it) }
        .getOrNull()

    fun effect(shader: RuntimeShader, lens: Rect, corner: Float, lift: Float, density: Float): RenderEffect {
        shader.setFloatUniform("lensCenter", lens.center.x, lens.center.y)
        shader.setFloatUniform("lensHalf", lens.width / 2f, lens.height / 2f)
        shader.setFloatUniform("corner", corner.coerceIn(0f, lens.minDimension / 2f))
        shader.setFloatUniform("lift", lift)
        shader.setFloatUniform("dp", density)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "inputShader").asComposeRenderEffect()
    }
}
