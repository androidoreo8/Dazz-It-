package app.dazzit.player

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import app.dazzit.player.ui.hig.LiquidGlassAgsl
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
        val lens = RuntimeShader(LiquidGlassAgsl.SHADER_SRC).apply {
            setFloatUniform("resolution", 100f, 40f)
            setFloatUniform("cornerRadius", 20f)
            setFloatUniform("bevel", 10f)
            setFloatUniform("saturation", 1.25f)
            setFloatUniform("topOnly", 0f)
        }
        assertNotNull(RenderEffect.createRuntimeShaderEffect(lens, "inputShader"))
    }
}
