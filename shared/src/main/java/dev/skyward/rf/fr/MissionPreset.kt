package dev.skyward.rf.fr

import dev.skyward.rf.core.Settings

/**
 * The three one-tap setups on the responder card.
 *
 * A preset is only a starting point: every switch it sets can be changed afterwards, and the
 * card shows the switches so nothing is hidden behind a button. Applying one never touches the
 * mission key or the team tag - those belong to the operator, not to a mode.
 */
enum class MissionPreset(val label: String, val detail: String) {
    INCIDENT("INCIDENT", "Fox hunt and team sync"),
    SAR_RECON("SAR RECON", "Full 5-colour wardrive"),
    SILENT("SILENT", "Low-RF and offline"),
}

object MissionPresets {

    /**
     * The settings a preset asks for. Public WiGLE upload stays off in all three: a mission
     * record belongs to the team until someone chooses to publish it.
     */
    fun apply(current: Settings, preset: MissionPreset): Settings {
        val base = current.copy(
            responderEnabled = true,
            wigleUploadAllowed = false,
        )
        return when (preset) {
            MissionPreset.INCIDENT -> base.copy(
                keepRunning = true,
                encryptLinks = true,
                commandSyncEnabled = true,
                gpsEnabled = true,
                offlineMode = false,
                aircraftEnabled = false,
                meshMqttEnabled = false,
                meshCoreEnabled = false,
                esp32Enabled = false,
                esp32UsbEnabled = false,
                esp32MqttEnabled = false,
                peerEnabled = true,
                voiceEnabled = true,
                voiceAudio = true,
                voiceGender = "female",
                watcherReportStyle = "intel",
                intelUpdateMinutes = 5,
                dropWeakDots = true,
                foxActive = true,
                usbShareEnabled = false,
                subGhzEnabled = false,
                sdrEnabled = false,
            )
            MissionPreset.SAR_RECON -> base.copy(
                keepRunning = true,
                encryptLinks = true,
                commandSyncEnabled = true,
                gpsEnabled = true,
                offlineMode = false,
                aircraftEnabled = true,
                meshMqttEnabled = false,
                meshCoreEnabled = false,
                esp32Enabled = false,
                esp32UsbEnabled = false,
                esp32MqttEnabled = false,
                peerEnabled = true,
                // Hands are on the search line, not on the microphone.
                voiceEnabled = false,
                voiceAudio = false,
                watcherReportStyle = "both",
                intelUpdateMinutes = 0,
                dropWeakDots = false,
                foxActive = false,
                usbShareEnabled = true,
                subGhzEnabled = false,
                sdrEnabled = false,
            )
            MissionPreset.SILENT -> base.copy(
                keepRunning = true,
                encryptLinks = true,
                commandSyncEnabled = false,
                gpsEnabled = true,
                offlineMode = true,
                aircraftEnabled = false,
                meshMqttEnabled = false,
                meshCoreEnabled = false,
                esp32Enabled = false,
                esp32UsbEnabled = false,
                esp32MqttEnabled = false,
                peerEnabled = false,
                voiceEnabled = false,
                voiceAudio = false,
                watcherReportStyle = "intel",
                intelUpdateMinutes = 0,
                dropWeakDots = true,
                foxActive = false,
                usbShareEnabled = false,
                subGhzEnabled = false,
                sdrEnabled = false,
            )
        }
    }
}
