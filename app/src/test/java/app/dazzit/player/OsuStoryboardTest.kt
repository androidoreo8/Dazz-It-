package app.dazzit.player

import app.dazzit.player.core.OsuStoryboard
import app.dazzit.player.core.StoryboardLayer
import app.dazzit.player.core.StoryboardOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsuStoryboardTest {
    @Test
    fun variablesSubstitutionHandlesBomCrlfCommentsAndPrefixCollisions() {
        val osb = "\uFEFF" + listOf(
            "// header comment",
            "[Variables]",
            "\$a=wrong.png",
            "\$asset=sb/star.png",
            "\$center=320,240",
            "[Events]",
            "// sprite comment",
            "Sprite,Foreground,Centre,\"\$asset\",\$center",
            " F,0,100,500,1",
        ).joinToString("\r\n")

        val sb = OsuStoryboard.parseOsb(osb)
        val active = sb.evaluate(250L)

        assertEquals(1, active.size)
        val sprite = active[0]
        assertEquals("sb/star.png", sprite.filePath)
        assertEquals(320f, sprite.x, 0.001f)
        assertEquals(240f, sprite.y, 0.001f)
        assertEquals(1f, sprite.opacity, 0.001f)
    }

    @Test
    fun mergePreservesOsuBackgroundVideoBreaksAndSpriteOrderBeforeOsb() {
        val osu = """
            [Events]
            0,0,"bg,main.jpg",10,-5
            1,250,"intro\clip.mp4"
            2,4000,6000
            Sprite,Background,TopLeft,"osu_bg.png",0,0
             F,0,0,1000,1
            Sprite,Foreground,Centre,"osu_fg.png",320,240
             F,0,0,1000,1
        """.trimIndent()

        val osb = """
            [Events]
            0,0,"ignored_osb_bg.jpg"
            Sprite,Background,Centre,"osb_bg.png",320,240
             F,0,0,1000,1
            Sprite,Overlay,Centre,"osb_ov.png",320,240
             F,0,0,1000,1
        """.trimIndent()

        val sb = OsuStoryboard.parse(osu, osb)
        assertNotNull(sb.background)
        assertEquals("bg,main.jpg", sb.background?.filePath)
        assertEquals(10f, sb.background?.xOffset ?: 0f, 0.001f)
        assertEquals(-5f, sb.background?.yOffset ?: 0f, 0.001f)

        assertNotNull(sb.video)
        assertEquals("intro/clip.mp4", sb.video?.filePath)
        assertEquals(250L, sb.video?.offsetMs)

        assertEquals(1, sb.breaks.size)
        assertEquals(4000L, sb.breaks[0].startTimeMs)
        assertEquals(6000L, sb.breaks[0].endTimeMs)

        val visible = sb.evaluate(500L)
        assertEquals(
            listOf("osu_bg.png", "osb_bg.png", "osu_fg.png", "osb_ov.png"),
            visible.map { it.filePath },
        )
        assertEquals(
            listOf(
                StoryboardLayer.Background,
                StoryboardLayer.Background,
                StoryboardLayer.Foreground,
                StoryboardLayer.Overlay,
            ),
            visible.map { it.layer },
        )
    }

    @Test
    fun spriteAndAnimationFrameSelectionRespectsLoopModes() {
        val osb = """
            [Events]
            4,Background,Centre,"static.png",100,200
             F,0,0,1000,1
            6,Foreground,BottomRight,"sb/v1.0/anim.png",320,240,3,100,LoopForever
             F,0,1000,2000,1
            Animation,Overlay,Centre,"sb/once.png",320,240,3,100,LoopOnce
             F,0,1000,2000,1
        """.trimIndent()

        val sb = OsuStoryboard.parseOsb(osb)

        val t0 = sb.evaluate(1000L)
        assertEquals(3, t0.size)
        assertEquals("static.png", t0[0].filePath)
        assertEquals("sb/v1.0/anim0.png", t0[1].filePath)
        assertEquals(0, t0[1].frameIndex)
        assertEquals("sb/once0.png", t0[2].filePath)
        assertEquals(StoryboardOrigin.BottomRight, t0[1].origin)

        val t350 = sb.evaluate(1350L)
        assertEquals(2, t350.size)
        assertEquals("sb/v1.0/anim0.png", t350[0].filePath) // 350/100=3 -> 3 % 3 = 0
        assertEquals("sb/once2.png", t350[1].filePath)      // clamped to frameCount - 1

        val t450 = sb.evaluate(1450L)
        assertEquals(2, t450.size)
        assertEquals("sb/v1.0/anim1.png", t450[0].filePath) // 450/100=4 -> 4 % 3 = 1
        assertEquals("sb/once2.png", t450[1].filePath)
    }

    @Test
    fun commandsInterpolateAllChannelsIncludingShorthandEasingAndParameters() {
        val osb = """
            [Events]
            Sprite,Foreground,Centre,"fx.png",0,0
             F,0,0,1000,0,1,0
             M,0,0,1000,0,0,200,100
             MX,3,1000,2000,200,400
             MY,4,1000,2000,100,300
             S,0,0,1000,1,2
             V,0,1000,2000,2,4,1,0.5
             R,6,0,1000,0,3.14
             C,0,0,1000,0,100,200,200,200,100
             P,0,250,750,H
             P,0,500,,A
             P,0,1500,2000,V
        """.trimIndent()

        val sb = OsuStoryboard.parseOsb(osb)

        val at500 = sb.evaluate(500L).single()
        assertEquals(0.5f, at500.opacity, 0.001f)
        assertEquals(100f, at500.x, 0.001f)
        assertEquals(50f, at500.y, 0.001f)
        assertEquals(1.5f, at500.scaleX, 0.001f)
        assertEquals(1.5f, at500.scaleY, 0.001f)
        // InCubic at t=0.5 -> 0.125
        assertEquals(3.14f * 0.125f, at500.rotation, 0.001f)
        assertEquals(100, at500.colorR)
        assertEquals(150, at500.colorG)
        assertEquals(150, at500.colorB)
        assertTrue(at500.flipH)
        assertTrue(at500.additive)
        assertFalse(at500.flipV)

        val at1500 = sb.evaluate(1500L).single()
        // Chained fade segment 1: [1000..2000] 1 -> 0
        assertEquals(0.5f, at1500.opacity, 0.001f)
        // MX InQuad at 0.5 -> 0.25 -> 200 + 50
        assertEquals(250f, at1500.x, 0.001f)
        // MY OutQuad at 0.5 -> 0.75 -> 100 + 150
        assertEquals(250f, at1500.y, 0.001f)
        // V segment 0: [1000..2000] (2,4) -> (1,0.5) at 0.5 => (1.5, 2.25)
        assertEquals(1.5f, at1500.scaleX, 0.001f)
        assertEquals(2.25f, at1500.scaleY, 0.001f)
        assertFalse(at1500.flipH)
        assertTrue(at1500.additive)
        assertTrue(at1500.flipV)
    }

    @Test
    fun loopExpandsIterationsAndTriggersDoNotFireWithoutEvents() {
        val osb = """
            [Events]
            Sprite,Pass,Centre,"pulse.png",320,240
             L,1000,3
              F,0,0,500,0,1
              F,0,500,1000,1,0
             T,HitSoundClap,0,5000
              S,0,0,500,5,5
        """.trimIndent()

        val sb = OsuStoryboard.parseOsb(osb)
        assertEquals(1, sb.sprites.single().triggers.size)
        assertEquals("HitSoundClap", sb.sprites.single().triggers[0].name)

        // Before loop
        assertTrue(sb.evaluate(999L).isEmpty())

        // Iteration 0, 1, 2 mid-rise checks; trigger scale=5 must NOT apply.
        for (iterStart in listOf(1000L, 2000L, 3000L)) {
            val s = sb.evaluate(iterStart + 250L).single()
            assertEquals(0.5f, s.opacity, 0.001f)
            assertEquals(1f, s.scaleX, 0.001f)
        }

        // After loop ends at 4000
        assertTrue(sb.evaluate(4001L).isEmpty())
    }

    @Test
    fun layerOrderingAndInvisibleSpriteCulling() {
        val osb = """
            [Events]
            Sprite,Overlay,Centre,"overlay.png",320,240
             F,0,0,1000,1
            Sprite,Fail,Centre,"fail.png",320,240
             F,0,0,1000,1
            Sprite,Background,Centre,"bg.png",320,240
             F,0,0,1000,1
            Sprite,Foreground,Centre,"zero_alpha.png",320,240
             F,0,0,1000,0
            Sprite,Foreground,Centre,"zero_scale.png",320,240
             F,0,0,1000,1
             S,0,0,1000,0
            Sprite,Pass,Centre,"no_commands.png",320,240
            Sprite,Pass,Centre,"pass.png",320,240
             F,0,0,1000,1
            Sprite,Foreground,Centre,"fg.png",320,240
             F,0,0,1000,1
        """.trimIndent()

        val visible = OsuStoryboard.parseOsb(osb).evaluate(500L)
        assertEquals(
            listOf("bg.png", "fail.png", "pass.png", "fg.png", "overlay.png"),
            visible.map { it.filePath },
        )
        assertEquals(
            listOf(
                StoryboardLayer.Background,
                StoryboardLayer.Fail,
                StoryboardLayer.Pass,
                StoryboardLayer.Foreground,
                StoryboardLayer.Overlay,
            ),
            visible.map { it.layer },
        )
    }
}
