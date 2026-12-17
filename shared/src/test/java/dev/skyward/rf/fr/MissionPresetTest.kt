package dev.skyward.rf.fr

import dev.skyward.rf.core.Allegiance
import dev.skyward.rf.core.BlueForce
import dev.skyward.rf.core.Settings
import dev.skyward.rf.core.WatchKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionPresetTest {

    private val start = Settings(responderTeam = "MEDIC 1", missionKey = "test-key")

    @Test
    fun incidentTurnsOnFoxAndTeamSync() {
        val s = MissionPresets.apply(start, MissionPreset.INCIDENT)
        assertFalse(s.responderEnabled)
        assertTrue(s.commandSyncEnabled)
        assertTrue(s.foxActive)
        assertTrue(s.keepRunning)
        assertTrue(s.peerEnabled)
        assertFalse(s.offlineMode)
        assertEquals("MEDIC 1", s.responderTeam)
        assertEquals("test-key", s.missionKey)
        assertTrue(s.alertSounds)
    }

    @Test
    fun sarReconTurnsOnTheWardriveSwitches() {
        val s = MissionPresets.apply(start, MissionPreset.SAR_RECON)
        assertFalse(s.responderEnabled)
        assertTrue(s.keepRunning)
        assertTrue(s.gpsEnabled)
        assertFalse(s.aircraftEnabled)
        assertTrue(s.usbShareEnabled)
        assertFalse(s.offlineMode)
        assertFalse(s.dropWeakDots)
        assertTrue(s.alertSounds)
    }

    @Test
    fun silentTurnsOffTheRadiosAndTheNetwork() {
        val s = MissionPresets.apply(start, MissionPreset.SILENT)
        assertFalse(s.responderEnabled)
        assertTrue(s.offlineMode)
        assertTrue(s.gpsEnabled)
        assertFalse(s.commandSyncEnabled)
        assertFalse(s.peerEnabled)
        assertFalse(s.aircraftEnabled)
        assertFalse(s.esp32Enabled)
        assertFalse(s.sdrEnabled)
        assertFalse(s.alertSounds)
    }

    @Test
    fun presetsLeaveTheSearchAndRescueSwitchAlone() {
        for (preset in MissionPreset.entries) {
            assertFalse(preset.name, MissionPresets.apply(start, preset).responderEnabled)
            assertTrue(
                preset.name,
                MissionPresets.apply(start.copy(responderEnabled = true), preset).responderEnabled,
            )
        }
    }

    @Test
    fun everyPresetKeepsPublicUploadOff() {
        for (preset in MissionPreset.entries) {
            assertFalse(
                preset.name,
                MissionPresets.apply(start.copy(wigleUploadAllowed = true), preset).wigleUploadAllowed,
            )
        }
    }

    @Test
    fun agencyKitIsBlueForceAndSurveillanceIsTarget() {
        assertEquals(Allegiance.BLUE_FORCE, BlueForce.of(WatchKind.AXON))
        assertEquals(Allegiance.BLUE_FORCE, BlueForce.of(WatchKind.TASER))
        assertEquals(Allegiance.BLUE_FORCE, BlueForce.of(WatchKind.POLICE_ROUTER))
        assertEquals(Allegiance.BLUE_FORCE, BlueForce.of(WatchKind.POLICE_RADIO))
        assertEquals(Allegiance.TARGET, BlueForce.of(WatchKind.FLOCK))
        assertEquals(Allegiance.TARGET, BlueForce.of(WatchKind.TRACKER))
    }
}
