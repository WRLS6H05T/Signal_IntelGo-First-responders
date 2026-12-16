package dev.skyward.rf.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import dev.skyward.rf.core.AlertTones
import dev.skyward.rf.core.WatchKind

/**
 * Plays a watch family's tone on the phone's speaker.
 *
 * The samples come from [AlertTones] and are written to a short-lived static [AudioTrack], so
 * there is no audio file and nothing to keep running between alerts. A missing or busy audio
 * device is ignored: an alert tone must never stop the scan or crash the app.
 */
class AlertSounds {

    private val main = Handler(Looper.getMainLooper())

    fun play(kind: WatchKind) {
        val pcm = runCatching { AlertTones.pcm(kind) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AlertTones.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        }.getOrNull() ?: return

        val played = runCatching {
            track.write(pcm, 0, pcm.size)
            track.setVolume(0.8f)
            track.play()
        }.isSuccess
        if (!played) {
            runCatching { track.release() }
            return
        }
        main.postDelayed(
            {
                runCatching { track.stop() }
                runCatching { track.release() }
            },
            AlertTones.totalMs(kind) + 200L,
        )
    }
}
