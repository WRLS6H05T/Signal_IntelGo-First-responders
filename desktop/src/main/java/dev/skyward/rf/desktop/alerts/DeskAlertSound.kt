package dev.skyward.rf.desktop.alerts

import dev.skyward.rf.core.AlertTones
import dev.skyward.rf.core.WatchKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/**
 * Plays a watch family's tone on the desk's speaker.
 *
 * The samples are the same [AlertTones] the phone uses, so a Flock alert sounds the same on both
 * ends. Playback runs on one daemon thread and swallows a missing audio device, so a headless
 * desk or a machine with no sound card still shows and logs the alert.
 */
class DeskAlertSound {

    private val player = Executors.newSingleThreadExecutor { task ->
        Thread(task, "desk-alert-sound").apply { isDaemon = true }
    }

    fun play(kind: WatchKind) {
        val pcm = runCatching { AlertTones.pcm(kind) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        runCatching {
            player.execute {
                runCatching {
                    val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (sample in pcm) bytes.putShort(sample)
                    val format = AudioFormat(AlertTones.SAMPLE_RATE.toFloat(), 16, 1, true, false)
                    val info = DataLine.Info(SourceDataLine::class.java, format)
                    if (!AudioSystem.isLineSupported(info)) return@runCatching
                    val line = AudioSystem.getLine(info) as SourceDataLine
                    try {
                        line.open(format, bytes.capacity())
                        line.start()
                        line.write(bytes.array(), 0, bytes.capacity())
                        line.drain()
                    } finally {
                        runCatching { line.stop() }
                        runCatching { line.close() }
                    }
                }
            }
        }
    }
}
