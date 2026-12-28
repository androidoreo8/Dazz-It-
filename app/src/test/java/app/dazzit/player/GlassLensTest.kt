package app.dazzit.player

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import app.dazzit.player.ui.hig.LIQUID_DISPERSION_PX
import app.dazzit.player.ui.hig.LiquidGlassAgsl
import app.dazzit.player.ui.hig.NavLensShader
import androidx.compose.ui.geometry.Rect
import app.dazzit.player.ui.hig.velocityToLightTilt
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassLensTest {
    @Test
    fun nativeRendererCompilesLensAndBindsTheBackdrop() {
        val tilt = velocityToLightTilt(600f, -400f)
        val lens = RuntimeShader(LiquidGlassAgsl.SHADER_SRC).apply {
            setFloatUniform("resolution", 200f, 80f)
            setFloatUniform("cornerRadius", 28f)
            setFloatUniform("rimWidth", 14f)
            setFloatUniform("dispWidth", 4f)
            setFloatUniform("dispPx", LIQUID_DISPERSION_PX)
            setFloatUniform("innerShadowWidth", 0.5f)
            setFloatUniform("saturation", 1.25f)
            setFloatUniform("topOnly", 0f)
            setFloatUniform("lightTilt", tilt.x, tilt.y)
            setFloatUniform("isDark", 1f)
            setFloatUniform("tintScale", 1f)
        }
        assertNotNull(RenderEffect.createRuntimeShaderEffect(lens, "inputShader"))
    }

    @Test
    fun nativeRendererCompilesTheTabLens() {
        val lens = RuntimeShader(NavLensShader.SRC)
        assertNotNull(NavLensShader.effect(lens, Rect(10f, 4f, 90f, 60f), 28f, 1f, 2.75f))
        assertNotNull(NavLensShader.create())
    }

    @Test
    fun nativeRendererSupportsTopOnlySheetAndLightTheme() {
        val lens = RuntimeShader(LiquidGlassAgsl.SHADER_SRC).apply {
            setFloatUniform("resolution", 360f, 240f)
            setFloatUniform("cornerRadius", 32f)
            setFloatUniform("rimWidth", 28f)
            setFloatUniform("dispWidth", 8f)
            setFloatUniform("dispPx", LIQUID_DISPERSION_PX)
            setFloatUniform("innerShadowWidth", 1f)
            setFloatUniform("saturation", 1.25f)
            setFloatUniform("topOnly", 1f)
            setFloatUniform("lightTilt", 0f, 0f)
            setFloatUniform("isDark", 0f)
            setFloatUniform("tintScale", 1f)
        }
        assertNotNull(RenderEffect.createRuntimeShaderEffect(lens, "inputShader"))
    }
}
