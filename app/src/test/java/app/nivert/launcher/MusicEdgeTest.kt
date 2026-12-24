package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicEdgeTest {
    private val track = EdgeTrack(Size(420f, 220f), corner = 50f, inset = 10f)

    @Test
    fun startsAtTheTopAndGoesClockwise() {
        assertEquals(Offset(210f, 10f), track.at(0f).first)
        assertTrue(track.at(0.05f).first.x > 210f)
        val half = track.at(0.5f).first
        assertEquals(210f, half.x, 0.5f)
        assertEquals(210f, half.y, 0.5f)
        val end = track.at(1f).first
        assertEquals(210f, end.x, 0.5f)
        assertEquals(10f, end.y, 0.5f)
    }

    @Test
    fun neverLeavesTheCardAndNeverJumps() {
        val points = (0..1000).map { track.at(it / 1000f).first }
        assertTrue(points.all { it.x in 9.9f..410.1f && it.y in 9.9f..210.1f })
        val step = track.length / 1000f
        points.zipWithNext { a, b -> assertTrue((b - a).getDistance() <= step + 0.05f) }
    }

    @Test
    fun fingerFindsTheNearestPlace() {
        for (f in listOf(0.1f, 0.3f, 0.5f, 0.8f)) assertEquals(f, track.nearest(track.at(f).first), 0.004f)
    }

    @Test
    fun draggingPastTheEndStopsThere() {
        assertEquals(1.02f, EdgeTrack.drag(0.98f, 0.02f), 1e-4f)
        assertEquals(-0.02f, EdgeTrack.drag(0.02f, 0.98f), 1e-4f)
        assertEquals(0.40f, EdgeTrack.drag(0.35f, 0.40f), 1e-4f)
        // Powrót po przejechaniu za koniec nie gubi miejsca.
        assertEquals(0.95f, EdgeTrack.drag(1.02f, 0.95f), 1e-4f)
        assertEquals(1f, MusicEdge().apply { scrub = 1.2f }.shown)
    }

    @Test
    fun timeTexts() {
        assertEquals("0:05", MusicTime.text(5_400))
        assertEquals("3:45", MusicTime.text(225_000))
        assertEquals("1:02:03", MusicTime.text(3_723_000))
    }
}
