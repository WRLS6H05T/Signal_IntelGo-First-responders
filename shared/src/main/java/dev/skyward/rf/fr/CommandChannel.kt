package dev.skyward.rf.fr

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.util.UUID

/**
 * The command-router link: one MQTT topic per team on a local vehicle or command router.
 *
 * It is the desk and the phones on a LAN. When the Wi-Fi goes, the BLE peer link carries the
 * same unit picture, so a team that drives out of coverage does not disappear from the map.
 *
 * The channel holds no Android type, so the phone and the desk run the same client. Started
 * with no broker it stays off rather than retrying a typo; a lost connection reconnects on its
 * own and the status flow says so.
 */
class CommandChannel(private val clientId: String = "signalintel-" + UUID.randomUUID().toString().take(8)) {

    data class State(
        val running: Boolean = false,
        val connected: Boolean = false,
        val note: String = "off",
        val sent: Int = 0,
        val received: Int = 0,
        val topic: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var client: MqttClient? = null
    private var key: ByteArray? = null
    private var handler: ((CommandMessage) -> Unit)? = null
    private var topic: String = ""

    fun isRunning(): Boolean = synchronized(this) { client != null }

    /**
     * Connects and subscribes. Returns false with a reason in [state] when the broker cannot
     * be reached, so the caller can show it instead of a silent switch.
     *
     * [user] and [pass] are the broker's own login, empty for a broker that asks for none.
     * An `ssl://` broker encrypts the link and needs a certificate the handset already
     * trusts; a self-signed one is refused rather than trusted on sight.
     */
    fun start(
        brokerUrl: String,
        topicPrefix: String,
        team: String,
        key: ByteArray?,
        user: String = "",
        pass: String = "",
        onMessage: (CommandMessage) -> Unit,
    ): Boolean {
        stop()
        val url = brokerUrl.trim()
        if (url.isEmpty()) {
            _state.value = State(note = "no broker set")
            return false
        }
        val teamTag = MissionQrPayload.sanitizeTeam(team)
        if (teamTag.isBlank()) {
            _state.value = State(note = "no team tag set")
            return false
        }
        val topic = CommandProtocol.topic(topicPrefix, teamTag)
        this.key = key
        handler = onMessage
        this.topic = topic
        return runCatching {
            val c = MqttClient(url, clientId, MemoryPersistence())
            client = c
            val secure = url.startsWith("ssl://", ignoreCase = true)
            c.setCallback(object : MqttCallbackExtended {
                /**
                 * Paho reconnects on its own, and a clean session leaves nothing behind: the
                 * broker forgot the subscription with the connection, and the client does not
                 * restore it. The phone then reports connected for ever while delivering
                 * nothing, which is exactly what a desk map that goes silent looks like. Every
                 * automatic reconnect subscribes again here.
                 */
                override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                    if (!reconnect) return
                    val where = topic
                    if (where.isEmpty()) return
                    runCatching { c.subscribe(where, 1) }
                        .onSuccess {
                            _state.update {
                                it.copy(
                                    running = true,
                                    connected = true,
                                    note = if (secure) "connected · ssl" else "connected",
                                )
                            }
                        }
                        .onFailure { e ->
                            _state.update {
                                it.copy(
                                    connected = false,
                                    note = "resubscribe failed: " + (e.message ?: "mqtt"),
                                )
                            }
                        }
                }

                override fun connectionLost(cause: Throwable?) {
                    _state.update {
                        it.copy(connected = false, note = "link lost: ${cause?.message ?: "reconnecting"}")
                    }
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    val bytes = message?.payload ?: return
                    val decoded = CommandProtocol.unpack(bytes, this@CommandChannel.key) ?: return
                    _state.update { it.copy(received = it.received + 1) }
                    runCatching { handler?.invoke(decoded) }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
            })
            c.connect(
                MqttConnectOptions().apply {
                    isAutomaticReconnect = true
                    isCleanSession = true
                    connectionTimeout = 10
                    keepAliveInterval = 30
                    // A broker with a login refuses everybody else, so a second phone on the
                    // network can no longer read the team picture or post a help pin.
                    if (user.isNotBlank()) userName = user.trim()
                    if (pass.isNotBlank()) password = pass.toCharArray()
                },
            )
            c.subscribe(topic, 1)
            _state.value = State(
                running = true,
                connected = true,
                note = if (secure) "connected · ssl" else "connected",
                topic = topic,
            )
            true
        }.getOrElse { err ->
            runCatching { client?.disconnect() }
            runCatching { client?.close() }
            client = null
            _state.value = State(note = "broker refused: ${err.message ?: "unknown error"}", topic = topic)
            false
        }
    }

    /** Publishes one report. False when the channel is down or sealing fails. */
    fun publish(message: CommandMessage): Boolean {
        val c = synchronized(this) { client } ?: return false
        val packed = CommandProtocol.pack(message, key) ?: return false
        val where = topic
        if (where.isEmpty()) return false
        return runCatching {
            c.publish(
                where,
                MqttMessage(packed).apply {
                    qos = 1
                    isRetained = false
                },
            )
            _state.update { it.copy(sent = it.sent + 1) }
            true
        }.getOrDefault(false)
    }

    fun stop() {
        val c = synchronized(this) {
            val held = client
            client = null
            held
        }
        topic = ""
        runCatching { c?.disconnect() }
        runCatching { c?.close() }
        if (c != null) _state.value = State(note = "off")
    }
}
