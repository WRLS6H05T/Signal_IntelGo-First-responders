package dev.skyward.rf.sky

import dev.skyward.rf.core.CameraKind
import dev.skyward.rf.core.CameraView
import dev.skyward.rf.core.FileStore
import dev.skyward.rf.core.Geo
import dev.skyward.rf.core.LatLon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Mapped camera landmarks this phone has passed on foot or by car.
 *
 * A landmark is marked the first time a GPS fix lands within [RADIUS_M] of it. Walking and
 * driving feed the same fix, so neither needs a separate test. The set is written to disk so
 * the gold dots are still there after a restart.
 */
class LandmarkPasses(private val store: FileStore) {

    private val _passed = MutableStateFlow(store.read<List<String>>(FILE).orEmpty().toSet())
    val passed: StateFlow<Set<String>> = _passed

    /**
     * Marks every mapped landmark near [here] that was not marked before.
     *
     * Flock plate readers are left out because the phone map hides them; marking a hidden
     * camera would leave a gold dot with no landmark under it. Returns true when something new
     * was marked.
     */
    @Synchronized
    fun see(here: LatLon, cameras: List<CameraView>): Boolean {
        val before = _passed.value
        val fresh = cameras.asSequence()
            .filter { it.kind != CameraKind.FLOCK }
            .filter { it.id !in before }
            .filter { Geo.distanceM(here.lat, here.lon, it.lat, it.lon) <= RADIUS_M }
            .map { it.id }
            .toList()
        if (fresh.isEmpty()) return false
        val after = before + fresh
        _passed.value = after
        store.write(FILE, after.toList())
        return true
    }

    companion object {
        const val FILE = "passed.json"

        /** How close a fix must come to a mapped landmark for the pass to count. */
        const val RADIUS_M = 50.0
    }
}
