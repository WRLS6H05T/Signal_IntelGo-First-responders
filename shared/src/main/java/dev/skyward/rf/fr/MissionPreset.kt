package dev.skyward.rf.fr

import dev.skyward.rf.core.Settings

/**
 * The three one-tap setups on the responder card.
 *
 * A preset is only a starting point: every switch it sets can be changed afterwards, and the
 * card shows the switches so nothing is hidden behind a button. Applying one never touches the
 * mission key or the team tag - those belong to the operator, not to a mode.
 */
enum class MissionPreset(val label: String) {
    INCIDENT("INCIDENT"),
    SAR_RECON("SAR RECON"),
    SILENT("SILENT"),
}

object MissionPresets {

    /**
     * The settings a preset asks for. Public WiGLE upload stays off in all three: a mission
     * record belongs to the team until someone chooses to publish it.
     */
    fun apply(current: Settings, preset: MissionPreset): Settings {
        val base = current.copy(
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
                wadaLinkEnabled = false,
                esp32Enabled = false,
                esp32UsbEnabled = false,
                esp32MqttEnabled = false,
                peerEnabled = true,
                alertSounds = true,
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
                aircraftEnabled = false,
                meshMqttEnabled = false,
                meshCoreEnabled = false,
                wadaLinkEnabled = false,
                esp32Enabled = false,
                esp32UsbEnabled = false,
                esp32MqttEnabled = false,
                peerEnabled = true,
                // Hands are on the search line: the tone says which family was heard.
                alertSounds = true,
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
                wadaLinkEnabled = false,
                esp32Enabled = false,
                esp32UsbEnabled = false,
                esp32MqttEnabled = false,
                peerEnabled = false,
                alertSounds = false,
                dropWeakDots = true,
                foxActive = false,
                usbShareEnabled = false,
                subGhzEnabled = false,
                sdrEnabled = false,
            )
        }
    }
}
