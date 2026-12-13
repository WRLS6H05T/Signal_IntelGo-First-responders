package dev.skyward.rf.desktop.fr

import dev.skyward.rf.core.Settings
import dev.skyward.rf.fr.CommandChannel
import dev.skyward.rf.fr.CommandKind
import dev.skyward.rf.fr.CommandMessage
import dev.skyward.rf.fr.MissionCrypto
import dev.skyward.rf.fr.TeamSignal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * The command centre's end of the command router.
 *
 * One subscription per team, on the same local broker the phones publish to. Positions are
 * held one row per unit; watch reports and fox targets are kept as a short history so a hit
 * seen while the desk was busy is still there when it is looked at. The desk only listens: a
 * command centre that also published would appear as a unit on its own map.
 */
object DeskMission {

    private val channel = CommandChannel("signalintel-desk")

    val state get() = channel.state

    private val _positions = MutableStateFlow<List<CommandMessage>>(emptyList())
    val positions: StateFlow<List<CommandMessage>> = _positions

    private val _watches = MutableStateFlow<List<CommandMessage>>(emptyList())
    val watches: StateFlow<List<CommandMessage>> = _watches

    private val _foxes = MutableStateFlow<List<CommandMessage>>(emptyList())
    val foxes: StateFlow<List<CommandMessage>> = _foxes

    private var signature = ""

    /** The settings the desk last applied, so a roll call goes out on the same team. */
    private var cfg: Settings? = null

    fun apply(cfg: Settings) {
        this.cfg = cfg
        if (!cfg.commandSyncEnabled || cfg.responderTeam.isBlank()) {
            stop()
            return
        }
        val sig = listOf(
            cfg.commandBroker,
            cfg.commandTopic,
            cfg.commandUser,
            cfg.commandPass.hashCode(),
            cfg.responderTeam,
            cfg.missionKey,
        ).joinToString("|")
        if (sig == signature && channel.isRunning()) return
        signature = sig
        channel.stop()
        channel.start(
            cfg.commandBroker,
            cfg.commandTopic,
            cfg.responderTeam,
            MissionCrypto.decodeKey(cfg.missionKey),
            cfg.commandUser,
            cfg.commandPass,
        ) { message -> merge(message) }
    }

    /**
     * Asks every phone on the team for a roll call.
     *
     * The request carries no unit and no position, so the desk does not appear on its own map
     * as a unit; it is one status line on the team topic.
     */
    fun requestRollCall(): Boolean {
        val team = cfg?.responderTeam ?: return false
        if (team.isBlank()) return false
        return channel.publish(
            CommandMessage(
                kind = CommandKind.STATUS,
                team = team,
                status = TeamSignal.ROLL_CALL,
                at = System.currentTimeMillis(),
            ),
        )
    }

    fun stop() {
        if (signature.isEmpty() && !channel.isRunning()) return
        signature = ""
        channel.stop()
        _positions.value = emptyList()
        _watches.value = emptyList()
        _foxes.value = emptyList()
    }

    private fun merge(message: CommandMessage) {
        when (message.kind) {
            CommandKind.POSITION -> _positions.update { rows ->
                (rows.filterNot { it.unit == message.unit } + message).takeLast(48)
            }
            // A roll-call request is the desk's own message heard back; it is not a unit.
            CommandKind.STATUS -> Unit
            CommandKind.WATCH -> _watches.update { (it + message).takeLast(200) }
            CommandKind.FOX -> _foxes.update { rows ->
                (rows.filterNot { it.unit == message.unit } + message).takeLast(24)
            }
        }
    }
}
