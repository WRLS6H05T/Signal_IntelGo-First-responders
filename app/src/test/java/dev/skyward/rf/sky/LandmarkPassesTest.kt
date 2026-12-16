package dev.skyward.rf.sky

import dev.skyward.rf.core.CameraKind
import dev.skyward.rf.core.CameraView
import dev.skyward.rf.core.FileStore
import dev.skyward.rf.core.LatLon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class LandmarkPassesTest {

    private fun cam(
        id: String,
        lat: Double = 51.5,
        lon: Double = -0.1,
        kind: CameraKind = CameraKind.CCTV,
    ) = CameraView(id = id, kind = kind, lat = lat, lon = lon, name = "Camera")

    private fun dir() = Files.createTempDirectory("landmark-passes").toFile()

    @Test
    fun `a camera within the pass radius is marked and remembered across restarts`() {
        val dir = dir()
        val passes = LandmarkPasses(FileStore(dir))

        // 0.0003 degrees of latitude is about 33 m: inside the 50 m pass radius.
        assertTrue(passes.see(LatLon(51.5, -0.1), listOf(cam("node/1", lat = 51.5003))))
        assertTrue("node/1" in passes.passed.value)

        val reopened = LandmarkPasses(FileStore(dir))
        assertTrue("node/1" in reopened.passed.value)
    }

    @Test
    fun `a camera outside the pass radius is not marked`() {
        val passes = LandmarkPasses(FileStore(dir()))

        // 0.001 degrees of latitude is about 111 m: outside the 50 m pass radius.
        assertFalse(passes.see(LatLon(51.5, -0.1), listOf(cam("node/1", lat = 51.501))))
        assertTrue(passes.passed.value.isEmpty())
    }

    @Test
    fun `a hidden Flock camera is not marked`() {
        val passes = LandmarkPasses(FileStore(dir()))

        assertFalse(
            passes.see(
                LatLon(51.5, -0.1),
                listOf(cam("node/1", kind = CameraKind.FLOCK)),
            ),
        )
        assertTrue(passes.passed.value.isEmpty())
    }

    @Test
    fun `a camera is only marked once`() {
        val passes = LandmarkPasses(FileStore(dir()))
        val cameras = listOf(cam("node/1"))
        val here = LatLon(51.5, -0.1)

        assertTrue(passes.see(here, cameras))
        assertFalse(passes.see(here, cameras))
        assertTrue("node/1" in passes.passed.value)
    }
}
