package com.cmc.launcher.utils

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.cmc.launcher.game.renderer.recommendOpenGlRenderer
import com.cmc.launcher.game.renderer.renderers.GL4ESRenderer
import com.cmc.launcher.game.renderer.renderers.NGGL4ESRenderer
import com.cmc.launcher.setting.enums.ResolutionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRenderingTest {
    @Test
    fun retainedLayoutPreservesCoordinatesAndChangesWithViewport() {
        val screen = IntSize(2560, 1440)
        val render = IntSize(1024, 768)
        val positions = listOf(Offset.Zero, Offset(1280f, 720f), Offset(2521.5f, 1390.75f))
        for (custom in listOf(false, true)) {
            val layout = gameDisplayLayout(screen, render, isCustom = custom)
            for (point in positions) {
                assertEquals(
                    Offset(
                        (point.x - layout.offset.x) * (render.width / layout.displaySize.width.toFloat()),
                        (point.y - layout.offset.y) * (render.height / layout.displaySize.height.toFloat())
                    ),
                    layout.mapToGame(point)
                )
            }
        }
        val landscapeCenter = gameDisplayLayout(screen, render, true).mapToGame(positions[1])
        val portraitCenter = gameDisplayLayout(IntSize(1440, 2560), render, true)
            .mapToGame(Offset(720f, 1280f))
        for (center in listOf(landscapeCenter, portraitCenter)) {
            assertEquals(512f, center.x, 0.001f)
            assertEquals(384f, center.y, 0.001f)
        }
        assertEquals(Offset.Zero, gameDisplayLayout(IntSize.Zero, IntSize.Zero, true).mapToGame(positions[1]))
    }

    @Test
    fun unmeasuredCustomSurfaceDoesNotCrashOrProduceInvalidCoordinates() {
        val display = IntSize(1000, 0)
        val size = computeGameRenderSize(display, ResolutionRule.CUSTOM, 100, 800, 600)
        assertEquals(IntSize.Zero, size)
        val layout = computeGameDisplayLayout(display, size)
        assertEquals(IntSize.Zero, layout.displaySize)
        assertEquals(IntOffset.Zero, layout.offset)
        assertEquals(Offset.Zero, layout.mapToGame(Offset(500f, 250f)))
    }

    @Test
    fun customSurfaceIsCenteredAndMatchesGameInput() {
        val screen = IntSize(1920, 1080)
        val render = computeGameRenderSize(screen, ResolutionRule.CUSTOM, 100, 800, 600)
        val layout = computeGameDisplayLayout(screen, render)
        assertEquals(IntSize(800, 600), render)
        assertEquals(IntSize(1440, 1080), layout.displaySize)
        assertEquals(IntOffset(240, 0), layout.offset)
        val mapped = layout.mapToGame(Offset(960f, 540f))
        assertEquals(400f, mapped.x, 0.001f)
        assertEquals(300f, mapped.y, 0.001f)
    }

    @Test
    fun magnifierFrameCaptureIsLimitedAndCanRestartImmediately() {
        val pacer = FrameCapturePacer(33L)
        assertTrue(pacer.tryCapture(0))
        assertFalse(pacer.tryCapture(8))
        assertFalse(pacer.tryCapture(32))
        assertTrue(pacer.tryCapture(33))
        assertFalse(pacer.tryCapture(34))
        pacer.reset()
        assertTrue(pacer.tryCapture(34))
    }

    @Test
    fun openGlRecommendationsMatchHardwareAndGameVersion() {
        assertSame(NGGL4ESRenderer, recommendOpenGlRenderer("1.21.5", 3))
        assertSame(GL4ESRenderer, recommendOpenGlRenderer("1.21.4", 2))
        assertNull(recommendOpenGlRenderer("1.21.5", 2))
        assertSame(NGGL4ESRenderer, recommendOpenGlRenderer("26.2", 3))
        assertNull(recommendOpenGlRenderer("26.3", 3))
        assertNull(recommendOpenGlRenderer("26.3-snapshot-2", 3))
        assertNull(recommendOpenGlRenderer("1.21.4", null))
        assertNull(recommendOpenGlRenderer(null, 3))
    }
}
