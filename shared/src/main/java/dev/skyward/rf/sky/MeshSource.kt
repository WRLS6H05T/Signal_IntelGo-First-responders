package dev.skyward.rf.sky

import dev.skyward.rf.core.FeedStatus
import dev.skyward.rf.core.Geo
import dev.skyward.rf.core.MeshNode
import dev.skyward.rf.meshcore.MeshCore
import dev.skyward.rf.meshcore.MeshCoreCompanion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** One public CoreScope analyzer, with its map centre for choosing the nearest lists. */
private data class PublicCoreAnalyzer(val host: String, val lat: Double, val lon: Double)

/**
 * Mesh nodes (Meshtastic).
 *
 * Meshtastic gateways publish the mesh on the public broker under `msh/<region>/2/`: older
 * firmware as plaintext JSON (`msh/<region>/2/json/#`), current firmware as binary
 * `ServiceEnvelope` packets (`.../2/e/#`) and unencrypted `MapReport` packets (`.../2/map/#`).
 * The feed subscribes to all three, because firmware 2.8 removed the JSON output and a node
 * that only reports to the map would otherwise never appear.
 *
 * Nodes also show up locally over BLE ("Meshtastic_xxxx" advertisers) - those have no
 * position but do have an RSSI, and are merged in through [upsertBleNode].
 */
class MeshSource(private val settings: () -> dev.skyward.rf.core.Settings) {

    data class MqttConfig(
        val broker: String,
        val topic: String,
        val user: String,
        val pass: String,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val nodes = ConcurrentHashMap<String, MeshNode>()
    private val names = ConcurrentHashMap<String, String>()

    // Precision bits of each node's stored position. A map report carries whatever grid the
    // node picked for the map, which can be much coarser than its own position packet.
    private val positionBits = ConcurrentHashMap<String, Int>()

    private val _nodes = MutableStateFlow<Map<String, MeshNode>>(emptyMap())
    val nodesFlow: StateFlow<Map<String, MeshNode>> = _nodes

    // Each feed reports on itself. One shared status line meant a MeshCore client that failed
    // overwrote the Meshtastic one that was delivering, and a Meshtastic drop printed "down"
    // over a MeshCore feed that was still live - so the HUD could not be believed either way.
    private val _mqttStatus = MutableStateFlow(FeedStatus(null, "idle", 0L, 0))
    private val _coreStatus = MutableStateFlow(FeedStatus(null, "idle", 0L, 0))
    private val _wadaStatus = MutableStateFlow(FeedStatus(null, "radio off", 0L, 0))
    val mqttStatus: StateFlow<FeedStatus> = _mqttStatus
    val coreStatus: StateFlow<FeedStatus> = _coreStatus
    val wadaStatus: StateFlow<FeedStatus> = _wadaStatus

    // Public CoreScope node lists: repeaters and room servers with their own positions,
    // read from community analyzers near the observer so a fresh start does not wait for
    // a live advert that might be hours away.
    private val publicCoreHttp by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    @Volatile private var publicCoreWanted = false
    @Volatile private var publicCoreExecutor: ExecutorService? = null
    @Volatile private var lastCoreLat: Double? = null
    @Volatile private var lastCoreLon: Double? = null
    private val publicFetchInFlight = AtomicBoolean(false)
    private val nextPublicFetchAt = AtomicLong(0L)

    // What actually arrived, not what was subscribed to. A clean session is discarded by the
    // broker whenever the link drops, so "connected" and "delivering" are two different facts,
    // and the second is the one worth putting on screen.
    private val mqttMessages = AtomicLong()
    private val coreMessages = AtomicLong()
    private val wadaMessages = AtomicLong()
    private val lastMqttMessageAt = AtomicLong(0L)
    private val lastCoreMessageAt = AtomicLong(0L)
    private val lastWadaMessageAt = AtomicLong(0L)

    @Volatile
    private var client: MqttClient? = null

    /** The MeshCore feed's own connection: a different broker, a different packet format. */
    @Volatile
    private var coreClient: MqttClient? = null

    /** Direct link to a WADAMESH companion radio over Wi-Fi (TCP 5000). */
    @Volatile
    private var wadaLink: MeshCoreCompanion? = null

    fun isRunning(): Boolean =
        client?.isConnected == true || coreClient?.isConnected == true || wadaLink?.isConnected() == true

    /**
     * Starts both mesh feeds. Meshtastic and MeshCore are separate brokers and separate clients:
     * one being switched off is no reason to leave the other silent.
     */
    fun start(forceMeshtastic: Boolean = false) {
        startMeshtastic(forceMeshtastic)
        startMeshCore()
        startWadaLink()
    }

    /**
     * The direct radio link: the WADAMESH device answers the companion protocol on TCP 5000 and
     * sends its contact list. Its own switch owns the link, so it runs beside either MQTT feed.
     */
    private fun startWadaLink() {
        val cfg = settings()
        if (!cfg.wadaLinkEnabled) {
            _wadaStatus.value = FeedStatus(null, "OFF radio off", System.currentTimeMillis(), nodes.size)
            return
        }
        if (wadaLink != null) return
        val host = cfg.wadaHost.trim()
        if (host.isEmpty()) {
            _wadaStatus.value =
                FeedStatus(false, "NO-ADDR set the WADAMESH address in Setup", System.currentTimeMillis(), nodes.size)
            return
        }
        val link = MeshCoreCompanion(
            onAdvert = { advert ->
                wadaMessages.incrementAndGet()
                lastWadaMessageAt.set(System.currentTimeMillis())
                runCatching { ingestCoreAdvert(advert, now = System.currentTimeMillis(), publishNow = true) }
            },
            onStatus = { phase, message ->
                val now = System.currentTimeMillis()
                _wadaStatus.value = when (phase) {
                    MeshCoreCompanion.Phase.CONNECTED -> FeedStatus(true, message, now, nodes.size)
                    MeshCoreCompanion.Phase.CONNECTING -> FeedStatus(null, message, now, nodes.size)
                    MeshCoreCompanion.Phase.ERROR -> FeedStatus(false, message, now, nodes.size)
                    MeshCoreCompanion.Phase.IDLE -> FeedStatus(null, "OFF radio off", now, nodes.size)
                }
            },
        )
        wadaLink = link
        link.start(host)
    }

    /**
     * [force] is the map's MESH layer asking for the feed without writing the Setup switch: the
     * layer is on screen, so the nodes it is waiting for have a reader even though the setting
     * still says the feed is off. Only the call that started it stops it again.
     */
    private fun startMeshtastic(force: Boolean = false) {
        if (client?.isConnected == true) return
        val cfg = settings()
        if (!cfg.meshMqttEnabled && !force) {
            _mqttStatus.value = FeedStatus(null, "mesh feed off", System.currentTimeMillis(), nodes.size)
            return
        }
        val broker = cfg.meshBroker.trim()
        if (broker.isEmpty()) {
            _mqttStatus.value = FeedStatus(false, "no broker configured", System.currentTimeMillis(), nodes.size)
            return
        }
        val topic = cfg.meshTopic.trim()
        // The JSON topic names one root (`msh/US`); the binary map and envelope feeds live under
        // the same root, so they are subscribed alongside whatever topic was configured.
        val topics = listOf(topic) + meshBinaryTopics(topic)
        // Only this client is dropped here: the MeshCore feed is a separate connection and a
        // Meshtastic reconnect must not take it down with it.
        runCatching {
            client?.let { old ->
                if (old.isConnected) old.disconnect()
                old.close()
            }
        }
        client = null
        runCatching {
            val id = "skyward-" + (1000..9999).random()
            val c = MqttClient(broker, id, MemoryPersistence())
            val opts = MqttConnectOptions().apply {
                isAutomaticReconnect = true
                isCleanSession = true
                connectionTimeout = 12
                keepAliveInterval = 30
                if (cfg.meshUser.isNotBlank()) userName = cfg.meshUser
                if (cfg.meshPass.isNotBlank()) password = cfg.meshPass.toCharArray()
            }
            c.setCallback(object : MqttCallbackExtended {
                /**
                 * Paho reconnects on its own, and a clean session leaves nothing behind: the
                 * broker forgot the subscription with the connection, and the client does not
                 * restore it. The client then reports connected for ever while delivering
                 * nothing, which is exactly what "broker on and no data" looks like. Every
                 * automatic reconnect re-subscribes here.
                 */
                override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                    if (!reconnect) return
                    runCatching { subscribeFeed(c, topics) }
                        .onSuccess { _mqttStatus.value = liveStatus(broker, topic, "mesh") }
                        .onFailure { e ->
                            _mqttStatus.value = FeedStatus(
                                false,
                                "resubscribe failed: " + (e.message ?: "mqtt"),
                                System.currentTimeMillis(),
                                nodes.size,
                            )
                        }
                }

                override fun connectionLost(cause: Throwable?) {
                    _mqttStatus.value = FeedStatus(
                        false,
                        (cause?.message ?: "mqtt disconnected") + " · reconnecting",
                        System.currentTimeMillis(),
                        nodes.size,
                    )
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    val payload = message?.payload ?: return
                    mqttMessages.incrementAndGet()
                    lastMqttMessageAt.set(System.currentTimeMillis())
                    runCatching { ingestMqttPayload(payload) }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
            })
            c.connect(opts)
            client = c
            // The address is part of the status: "live" on its own does not say which broker
            // this is on, and the topic is only half of what had to be configured to get here.
            subscribeFeed(c, topics)
            _mqttStatus.value = liveStatus(broker, topic, "mesh")
        }.onFailure {
            client = null
            _mqttStatus.value = FeedStatus(false, it.message ?: "mqtt failed", System.currentTimeMillis(), nodes.size)
        }
    }

    /**
     * "Connected, subscribed, waiting".
     *
     * A refused subscription does not raise: the broker answers SUBACK with a failure code and
     * the socket stays open. So this line only claims the session, and the message count on the
     * map is what says whether anything is actually arriving.
     */
    private fun liveStatus(broker: String, topic: String, label: String): FeedStatus =
        FeedStatus(true, "$label live · ${hostOf(broker)} · $topic", System.currentTimeMillis(), nodes.size)

    fun stop() {
        runCatching {
            client?.let { c ->
                if (c.isConnected) c.disconnect()
                c.close()
            }
        }
        client = null
        runCatching {
            coreClient?.let { c ->
                if (c.isConnected) c.disconnect()
                c.close()
            }
        }
        coreClient = null
        stopPublicCoreFeed()
        runCatching { wadaLink?.stop() }
        wadaLink = null
        _mqttStatus.value = FeedStatus(null, "stopped", System.currentTimeMillis(), nodes.size)
        _coreStatus.value = FeedStatus(null, "stopped", System.currentTimeMillis(), nodes.size)
        _wadaStatus.value = FeedStatus(null, "OFF radio off", System.currentTimeMillis(), nodes.size)
    }

    private fun effectiveMeshCoreBroker(configured: String): String {
        val broker = configured.trim()
        return if (broker == LEGACY_MESH_CORE_BROKER) DEFAULT_MESH_CORE_BROKER else broker
    }

    private fun startPublicCoreFeed() {
        publicCoreWanted = true
        if (publicCoreExecutor == null) {
            publicCoreExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "meshcore-public-nodes").apply { isDaemon = true }
            }
        }
        maybeFetchPublicCoreNodes()
    }

    private fun stopPublicCoreFeed() {
        publicCoreWanted = false
        publicCoreExecutor?.shutdownNow()
        publicCoreExecutor = null
        // shutdownNow can drop a queued fetch before its finally block runs; without this
        // reset, every later start finds the flag set and never fetches public nodes again.
        publicFetchInFlight.set(false)
    }

    private fun maybeFetchPublicCoreNodes() {
        if (!publicCoreWanted) return
        val lat = lastCoreLat ?: return
        val lon = lastCoreLon ?: return
        val now = System.currentTimeMillis()
        if (now < nextPublicFetchAt.get()) return
        if (!publicFetchInFlight.compareAndSet(false, true)) return
        // A short retry after a failed read; a successful read sets the long interval.
        nextPublicFetchAt.set(now + PUBLIC_CORE_RETRY_MS)
        val exec = publicCoreExecutor
        if (exec == null) {
            publicFetchInFlight.set(false)
            return
        }
        runCatching {
            exec.execute {
                var ok = false
                try {
                    ok = fetchPublicCoreNodes(lat, lon)
                } catch (_: Throwable) {
                    // A failed public read leaves the nodes already on the map in place.
                } finally {
                    if (ok) nextPublicFetchAt.set(System.currentTimeMillis() + PUBLIC_CORE_REFRESH_MS)
                    publicFetchInFlight.set(false)
                }
            }
        }.onFailure { publicFetchInFlight.set(false) }
    }

    private fun fetchPublicCoreNodes(lat: Double, lon: Double): Boolean {
        val analyzers = PUBLIC_CORE_ANALYZERS
            .sortedBy { OrbitMath.groundDistanceKm(lat, lon, it.lat, it.lon) }
            .take(PUBLIC_CORE_NEAREST)
        val adverts = ArrayList<MeshCore.Advert>()
        var answered = false
        for (a in analyzers) {
            if (!publicCoreWanted) return answered
            val request = Request.Builder()
                .url("https://" + a.host + "/api/nodes?limit=1000")
                .header("User-Agent", PUBLIC_CORE_UA)
                .get()
                .build()
            val body = runCatching {
                publicCoreHttp.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull() ?: continue
            answered = true
            adverts += parseCoreScopeNodes(body)
        }
        if (adverts.isNotEmpty() && publicCoreWanted) {
            ingestPublicAdverts(adverts, lat, lon, MAX_PUBLIC_CORE_NODES, System.currentTimeMillis())
        }
        return answered
    }

    /**
     * The two feeds as one line for the map.
     *
     * Read on every tick rather than pushed from the callbacks: the counters and the
     * last-message clock live here, and the map needs the arrival time to tell a broker that is
     * delivering from one that is merely connected.
     */
    fun status(now: Long = System.currentTimeMillis()): FeedStatus {
        val cfg = settings()
        return mergeMeshStatus(
            mqtt = _mqttStatus.value,
            core = _coreStatus.value,
            mqttEnabled = cfg.meshMqttEnabled,
            coreEnabled = cfg.meshCoreEnabled,
            messages = mqttMessages.get() + coreMessages.get() + wadaMessages.get(),
            lastMessageAt = maxOf(
                lastMqttMessageAt.get(),
                lastCoreMessageAt.get(),
                lastWadaMessageAt.get(),
            ),
            nodes = nodes.size,
            now = now,
            link = _wadaStatus.value,
            linkEnabled = cfg.wadaLinkEnabled,
        )
    }

    /**
     * The MeshCore feed.
     *
     * An observer repeater on a roof uplinks what it hears to `meshcore/{IATA}/{device}/packets`
     * as JSON whose `raw` field is the packet in hex. Only node adverts are decoded, so repeaters
     * and room servers join the mesh layer without this app needing a MeshCore radio of its own.
     */
    private fun startMeshCore() {
        val cfg = settings()
        if (!cfg.meshCoreEnabled) {
            _coreStatus.value = FeedStatus(null, "observer bridge off", System.currentTimeMillis(), nodes.size)
            return
        }
        startPublicCoreFeed()
        if (coreClient?.isConnected == true) return
        // The old default broker carried no MeshCore traffic. Treat that saved address as
        // the public source without making every existing install edit Setup by hand.
        val broker = effectiveMeshCoreBroker(cfg.meshCoreBroker)
        if (broker.isEmpty()) {
            _coreStatus.value = FeedStatus(false, "no observer broker", System.currentTimeMillis(), nodes.size)
            return
        }
        val topic = cfg.meshCoreTopic.trim()
        stopMeshCore()
        runCatching {
            val c = MqttClient(broker, "skyward-core-" + (1000..9999).random(), MemoryPersistence())
            val opts = MqttConnectOptions().apply {
                isAutomaticReconnect = true
                isCleanSession = true
                connectionTimeout = 12
                keepAliveInterval = 30
            }
            c.setCallback(object : MqttCallbackExtended {
                /** Same clean-session rule as the Meshtastic feed: re-subscribe on every reconnect. */
                override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                    if (!reconnect) return
                    runCatching { c.subscribe(topic, 0) }
                        .onSuccess { _coreStatus.value = liveStatus(broker, topic, "core") }
                        .onFailure { e ->
                            _coreStatus.value = FeedStatus(
                                false,
                                "resubscribe failed: " + (e.message ?: "meshcore"),
                                System.currentTimeMillis(),
                                nodes.size,
                            )
                        }
                }

                override fun connectionLost(cause: Throwable?) {
                    _coreStatus.value = FeedStatus(
                        false,
                        (cause?.message ?: "meshcore disconnected") + " · reconnecting",
                        System.currentTimeMillis(),
                        nodes.size,
                    )
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    val payload = message?.payload ?: return
                    coreMessages.incrementAndGet()
                    lastCoreMessageAt.set(System.currentTimeMillis())
                    runCatching { ingestCoreJson(String(payload)) }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
            })
            c.connect(opts)
            coreClient = c
            c.subscribe(topic, 0)
            _coreStatus.value = liveStatus(broker, topic, "core")
        }.onFailure {
            coreClient = null
            _coreStatus.value = FeedStatus(false, it.message ?: "meshcore failed", System.currentTimeMillis(), nodes.size)
        }
    }

    /**
     * Subscribes the configured feed, then the binary feeds that share its root. The primary
     * topic is required; the extra ones are best-effort so a broker with a narrower ACL can
     * still deliver the JSON feed on its own.
     */
    private fun subscribeFeed(c: MqttClient, topics: List<String>) {
        val first = topics.firstOrNull() ?: return
        c.subscribe(first, 0)
        val extra = topics.drop(1)
        if (extra.isNotEmpty()) {
            runCatching { c.subscribe(extra.toTypedArray(), IntArray(extra.size)) }
        }
    }

    /** The broker without its scheme or port: what "live" is actually connected to. */
    private fun hostOf(broker: String): String =
        broker.trim()
            .removePrefix("ssl://")
            .removePrefix("tcp://")
            .removePrefix("ws://")
            .removePrefix("wss://")
            .substringBefore('/')

    private fun stopMeshCore() {
        runCatching {
            coreClient?.let { c ->
                if (c.isConnected) c.disconnect()
                c.close()
            }
        }
        coreClient = null
    }

    /** One MeshCore publication: either the `packets` message or the minimal `raw` one. */
    fun ingestCoreJson(text: String) {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val hex = root.str("raw") ?: root.str("data") ?: return
        val advert = MeshCore.decodeHex(hex) ?: return
        ingestCoreAdvert(
            advert = advert,
            snr = root.num("SNR") ?: root.num("snr"),
            rssi = root.num("RSSI") ?: root.num("rssi"),
        )
    }

    /**
     * Folds one advert into the mesh table.
     *
     * A node is keyed by its public key, so a repeater heard through three different observers is
     * one repeater. A repeater that does not share a location keeps any position it had and is
     * otherwise listed without one: placing it at this phone's fix would put infrastructure on a
     * street it has never been on.
     */
    fun ingestCoreAdvert(
        advert: MeshCore.Advert,
        snr: Double? = null,
        rssi: Double? = null,
        now: Long = System.currentTimeMillis(),
        publishNow: Boolean = true,
    ) {
        if (advert.pubkey.isBlank()) return
        val key = "core:" + advert.pubkey.take(16)
        val existing = nodes[key]
        val role = if (advert.role == MeshCore.Role.UNKNOWN) {
            existing?.role ?: MeshCore.Role.UNKNOWN
        } else {
            advert.role
        }
        val name = advert.name.ifBlank {
            existing?.name ?: (advert.role.label + " " + advert.pubkey.take(6))
        }
        nodes[key] = MeshNode(
            id = advert.pubkey.take(16),
            name = name,
            lat = advert.lat ?: existing?.lat,
            lon = advert.lon ?: existing?.lon,
            altitudeM = existing?.altitudeM ?: 0,
            snr = snr ?: existing?.snr ?: 0.0,
            hops = advert.hops,
            batteryPct = existing?.batteryPct ?: -1,
            // Heard now, whatever the advert's own clock said: a repeater advertises every
            // few hours, and its timestamp must not sort it under nodes seen this second.
            lastSeen = now,
            source = "meshcore",
            rssi = rssi?.toInt() ?: existing?.rssi,
            role = role,
            pubkey = advert.pubkey,
            score = when {
                snr != null -> snrToScore(snr)
                rssi != null -> Geo.rssiToScore(rssi.toInt())
                else -> existing?.score ?: 50
            },
        )
        if (publishNow) publish()
    }

    /** Parses one public CoreScope `/api/nodes` answer into positioned infrastructure adverts. */
    fun parseCoreScopeNodes(text: String): List<MeshCore.Advert> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return emptyList()
        val rows = root["nodes"] as? JsonArray ?: return emptyList()
        val out = ArrayList<MeshCore.Advert>(rows.size)
        for (row in rows) {
            val o = runCatching { row.jsonObject }.getOrNull() ?: continue
            val pubkey = o.str("public_key")?.trim()?.takeIf { it.length >= 16 }
                ?.uppercase(java.util.Locale.US) ?: continue
            val role = when (o.str("role")?.trim()?.lowercase(java.util.Locale.US)) {
                "repeater" -> MeshCore.Role.REPEATER
                "room", "room_server", "room-server" -> MeshCore.Role.ROOM
                "sensor" -> MeshCore.Role.SENSOR
                // Handheld companions are personal nodes, not infrastructure; the live
                // observer feed still adds them when their own adverts arrive.
                else -> continue
            }
            val lat = o.num("lat") ?: continue
            val lon = o.num("lon") ?: continue
            if (!lat.isFinite() || !lon.isFinite()) continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            if (lat == 0.0 && lon == 0.0) continue
            val name = o.str("name")?.trim().orEmpty()
            val at = parseIsoTime(o.str("last_heard") ?: o.str("last_seen"))
            out.add(MeshCore.Advert(pubkey, name, role, lat, lon, at))
        }
        return out
    }

    /** Folds one public CoreScope node list into the mesh table. Returns nodes kept. */
    fun ingestCoreNodesJson(
        text: String,
        observerLat: Double? = null,
        observerLon: Double? = null,
        max: Int = MAX_PUBLIC_CORE_NODES,
        now: Long = System.currentTimeMillis(),
    ): Int = ingestPublicAdverts(parseCoreScopeNodes(text), observerLat, observerLon, max, now)

    private fun ingestPublicAdverts(
        adverts: List<MeshCore.Advert>,
        observerLat: Double?,
        observerLon: Double?,
        max: Int,
        now: Long,
    ): Int {
        if (adverts.isEmpty()) return 0
        val unique = LinkedHashMap<String, MeshCore.Advert>()
        for (a in adverts) unique.putIfAbsent(a.pubkey.uppercase(java.util.Locale.US), a)
        val ordered = if (observerLat != null && observerLon != null) {
            unique.values.sortedBy {
                OrbitMath.groundDistanceKm(observerLat, observerLon, it.lat ?: 0.0, it.lon ?: 0.0)
            }
        } else {
            unique.values.sortedByDescending { it.at }
        }
        val kept = if (max > 0 && ordered.size > max) ordered.subList(0, max).toList() else ordered
        for (a in kept) {
            ingestCoreAdvert(a, now = a.at.takeIf { it > 0L } ?: now, publishNow = false)
        }
        publish()
        return kept.size
    }

    private fun parseIsoTime(text: String?): Long {
        val s = text?.trim().orEmpty()
        if (s.isEmpty()) return 0L
        return runCatching {
            java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    /** Routes one MQTT payload: JSON from older gateways, protobuf from current ones. */
    fun ingestMqttPayload(payload: ByteArray) {
        var i = 0
        while (i < payload.size && payload[i].toInt().toChar().isWhitespace()) i++
        val first = if (i < payload.size) payload[i].toInt() and 0xFF else -1
        if (first < 0 || first == '{'.code || first == '['.code) {
            ingestJson(String(payload, Charsets.UTF_8))
        } else {
            ingestBinary(payload)
        }
    }

    /**
     * Parses one Meshtastic binary `ServiceEnvelope`.
     *
     * Position and nodeinfo packets arrive on `.../2/e/#`; map reports arrive on `.../2/map/#`.
     * Encrypted packets and non-mesh noise on those topics are ignored.
     */
    fun ingestBinary(payload: ByteArray, now: Long = System.currentTimeMillis()) {
        val packet = MeshtasticWire.decodeEnvelope(payload) ?: return
        val sender = "!" + String.format(java.util.Locale.US, "%08x", packet.from and 0xFFFFFFFFL)
        when (packet.portnum) {
            MeshtasticWire.PORT_POSITION -> {
                val pos = MeshtasticWire.decodePosition(packet.payload) ?: return
                val lat = pos.lat ?: return
                val lon = pos.lon ?: return
                val snr = packet.snr ?: nodes[sender]?.snr ?: 0.0
                applyPosition(
                    sender, lat, lon, pos.altitudeM, snr, null, now,
                    // An absent precision field on a position packet means its full fix.
                    precisionBits = pos.precisionBits?.takeIf { it > 0 } ?: FULL_PRECISION_BITS,
                )
            }

            MeshtasticWire.PORT_NODEINFO -> {
                val user = MeshtasticWire.decodeUser(packet.payload) ?: return
                val name = (user.longName ?: user.shortName)?.trim().orEmpty()
                if (name.isBlank()) return
                applyName(sender, name, packet.snr, now)
            }

            MeshtasticWire.PORT_MAP_REPORT -> {
                val report = MeshtasticWire.decodeMapReport(packet.payload) ?: return
                val name = (report.longName ?: report.shortName)?.trim().orEmpty()
                val lat = report.lat
                val lon = report.lon
                if (lat != null && lon != null) {
                    applyPosition(
                        sender = sender,
                        lat = lat,
                        lon = lon,
                        altitudeM = report.altitudeM,
                        snr = nodes[sender]?.snr ?: 0.0,
                        hops = null,
                        now = now,
                        name = name.ifBlank { null },
                        // An absent precision on a map report is its coarsest case.
                        precisionBits = report.precisionBits ?: 0,
                        fromMapReport = true,
                    )
                } else if (name.isNotBlank()) {
                    applyName(sender, name, null, now)
                }
            }
        }
    }

    /** Parses one Meshtastic JSON packet. Safe to call with anything. */
    fun ingestJson(text: String) {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val sender = root.str("sender") ?: root.str("from") ?: return
        val type = root.str("type") ?: ""
        // Most bridges nest the fields under "payload"; a few publish them at the root.
        val payload = (root["payload"] as? JsonObject)
            ?: if (type == "position" || type == "nodeinfo") root else return
        val now = System.currentTimeMillis()

        when (type) {
            "nodeinfo" -> {
                val name = payload.str("longname") ?: payload.str("long_name")
                    ?: payload.str("shortname") ?: payload.str("short_name") ?: sender
                applyName(sender, name, root.num("snr"), now, batteryOf(payload))
            }

            "position" -> {
                // `latitude_i` is the fixed-point field (degrees x 1e7) and `latitude` is the
                // float one, so the field the value came from decides the scale. Guessing the
                // scale from the magnitude read a node sitting on the equator or the prime
                // meridian - a fixed-point value below 180 - as roughly 200 degrees, which is
                // not a place on Earth, and drew it off the edge of the map.
                val latFixed = payload.num("latitude_i")
                val lonFixed = payload.num("longitude_i")
                // Some newer nodes send 0,0 fixed-point fields beside a valid float pair.
                val hasFixed = latFixed != null && lonFixed != null && !(latFixed == 0.0 && lonFixed == 0.0)
                val lat = if (hasFixed) latFixed!! / 1e7 else payload.num("latitude") ?: return
                val lon = if (hasFixed) lonFixed!! / 1e7 else payload.num("longitude") ?: return
                // A zero pair means "no position shared", which some gateways send instead of
                // leaving the field out. It is not a node in the Gulf of Guinea.
                if (lat == 0.0 && lon == 0.0) return
                if (!lat.isFinite() || !lon.isFinite()) return
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return
                val snr = root.num("snr") ?: 0.0
                val bits = payload.num("precision_bits")?.toInt()?.takeIf { it > 0 }
                    ?: FULL_PRECISION_BITS
                applyPosition(
                    sender, lat, lon, payload.num("altitude")?.toInt(), snr,
                    root.num("hops_away")?.toInt(), now, precisionBits = bits,
                )
            }

            "telemetry" -> {
                val battery = batteryOf(payload) ?: return
                nodes[sender]?.let { nodes[sender] = it.copy(batteryPct = battery, lastSeen = now) }
                publish()
            }
        }
    }

    private fun applyName(sender: String, name: String, snr: Double?, now: Long, battery: Int? = null) {
        names[sender] = name
        val existing = nodes[sender]
        nodes[sender] = (existing ?: MeshNode(id = sender, name = name, lat = null, lon = null, lastSeen = now))
            .copy(
                name = name,
                snr = snr ?: existing?.snr ?: 0.0,
                batteryPct = battery ?: existing?.batteryPct ?: -1,
                lastSeen = now,
            )
        publish()
    }

    private fun applyPosition(
        sender: String,
        lat: Double,
        lon: Double,
        altitudeM: Int?,
        snr: Double,
        hops: Int?,
        now: Long,
        name: String? = null,
        precisionBits: Int = FULL_PRECISION_BITS,
        fromMapReport: Boolean = false,
    ) {
        val existing = nodes[sender]
        val nodeName = name ?: existing?.name ?: names[sender] ?: sender
        if (name != null) names[sender] = name
        // A coarser map report must not move a pin the node already shared more precisely.
        val heldBits = positionBits[sender]
        if (fromMapReport && heldBits != null && precisionBits < heldBits &&
            existing != null && existing.lat != null && existing.lon != null
        ) {
            nodes[sender] = existing.copy(name = nodeName, lastSeen = now)
            publish()
            return
        }
        if (fromMapReport || heldBits == null || precisionBits >= heldBits) {
            positionBits[sender] = precisionBits
        }
        nodes[sender] = MeshNode(
            id = sender,
            name = nodeName,
            lat = lat,
            lon = lon,
            altitudeM = altitudeM ?: existing?.altitudeM ?: 0,
            snr = snr,
            hops = hops ?: existing?.hops ?: 0,
            batteryPct = existing?.batteryPct ?: -1,
            lastSeen = now,
            source = "mqtt",
            // Carried over rather than rebuilt: a position packet is not a new node, so
            // it must not erase what another packet already learned about this one.
            rssi = existing?.rssi,
            role = existing?.role ?: MeshCore.Role.UNKNOWN,
            pubkey = existing?.pubkey.orEmpty(),
            distanceKm = existing?.distanceKm,
            score = snrToScore(snr),
        )
        publish()
    }

    /** A Meshtastic device heard directly over BLE: identity + RSSI, no position. */
    fun upsertBleNode(id: String, name: String, rssi: Int, now: Long) {
        val key = "ble:$id"
        val existing = nodes[key]
        nodes[key] = MeshNode(
            id = id,
            name = name,
            lat = existing?.lat,
            lon = existing?.lon,
            altitudeM = existing?.altitudeM ?: 0,
            snr = existing?.snr ?: 0.0,
            hops = 0,
            batteryPct = existing?.batteryPct ?: -1,
            lastSeen = now,
            source = "ble",
            rssi = rssi,
            score = Geo.rssiToScore(rssi),
        )
        publish()
    }

    fun updateDistances(observerLat: Double?, observerLon: Double?) {
        if (observerLat == null || observerLon == null) return
        lastCoreLat = observerLat
        lastCoreLon = observerLon
        maybeFetchPublicCoreNodes()
        var changed = false
        for ((k, n) in nodes) {
            // Hoisted because MeshNode is compiled in :shared; a smart cast would not cross
            // that boundary.
            val nLat = n.lat
            val nLon = n.lon
            if (nLat != null && nLon != null) {
                val d = OrbitMath.groundDistanceKm(observerLat, observerLon, nLat, nLon)
                val previous = n.distanceKm
                if (previous == null || kotlin.math.abs(previous - d) > 0.25) {
                    nodes[k] = n.copy(distanceKm = d)
                    changed = true
                }
            }
        }
        if (changed) publish()
    }

    private fun publish() {
        _nodes.value = nodes.toMap()
        _mqttStatus.value = _mqttStatus.value.copy(count = nodes.size)
        _coreStatus.value = _coreStatus.value.copy(count = nodes.size)
    }

    private fun batteryOf(payload: JsonObject): Int? {
        (payload["device_metrics"] as? JsonObject)?.let { m ->
            m.num("battery_level")?.let { return it.toInt() }
            m.num("batteryLevel")?.let { return it.toInt() }
        }
        return payload.num("battery_level")?.toInt()
    }

    private fun snrToScore(snr: Double): Int {
        // LoRa SNR ranges roughly -20 dB (barely decodable) .. +12 dB (excellent).
        if (snr == 0.0) return 50
        val normalized = ((snr + 20.0) / 32.0 * 100.0).toInt()
        return normalized.coerceIn(0, 100)
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    /**
     * A number, whichever way the bridge wrote it.
     *
     * `doubleOrNull` answers null for a JSON *string*, and several gateways and observer
     * bridges publish the whole packet with every number quoted - `"latitude_i":"515000000"`.
     * Those packets parsed, created a node, and then lost its position and SNR, so the nodes
     * were listed and never drawn. The content is tried as a number before giving up.
     */
    private fun JsonObject.num(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.intOrNull?.toDouble() ?: p.contentOrNull?.trim()?.toDoubleOrNull()
    }

    companion object {
        /** Meshtastic's finest position precision, in bits. */
        const val FULL_PRECISION_BITS = 32

        /** Public MeshCore broker that carries live observer packets without a login. */
        const val DEFAULT_MESH_CORE_BROKER = "tcp://mqtt1.okimesh.org:1883"

        /** The old default, which carried no MeshCore traffic. Migrated to the new source. */
        const val LEGACY_MESH_CORE_BROKER = "tcp://broker.hivemq.com:1883"

        /** Cap on public analyzer nodes plotted at once, nearest to the observer first. */
        const val MAX_PUBLIC_CORE_NODES = 400

        private const val PUBLIC_CORE_NEAREST = 3
        private const val PUBLIC_CORE_REFRESH_MS = 30 * 60_000L
        private const val PUBLIC_CORE_RETRY_MS = 2 * 60_000L
        private const val PUBLIC_CORE_UA = "Signal_IntelGo/1.0 (public MeshCore node map)"

        /** Public CoreScope analyzers with the centre each community reports for its map. */
        private val PUBLIC_CORE_ANALYZERS = listOf(
            PublicCoreAnalyzer("analyzer.meshtexas.org", 30.2672, -97.7431),
            PublicCoreAnalyzer("analyzer.gulfcoastmesh.org", 31.0, -95.5),
            PublicCoreAnalyzer("analyzer.mc.flmesh.us", 27.75, -81.57),
            PublicCoreAnalyzer("map.rflab.io", 43.0747, -89.3842),
            PublicCoreAnalyzer("corescope.mspmesh.org", 44.9693, -93.1763),
            PublicCoreAnalyzer("map.okimesh.org", 39.49, -84.2),
            PublicCoreAnalyzer("cs.yoss.dev", 35.7796, -78.6382),
            PublicCoreAnalyzer("corescope.rickelobe.com", 39.9526, -75.1652),
            PublicCoreAnalyzer("corescope.timmins.net", 42.458, -83.024),
            PublicCoreAnalyzer("analyzer.on8ar.eu", 50.9577, 4.5379),
            PublicCoreAnalyzer("corescope.meshrheinland.de", 50.71, 7.05),
            PublicCoreAnalyzer("analyzer.marwoj.net", 52.0, 19.5),
            PublicCoreAnalyzer("analyzer.meshcore.cz", 49.7438, 15.3386),
            PublicCoreAnalyzer("core.eastmesh.au", -37.45, 145.0),
            PublicCoreAnalyzer("corescope.scotmesh.net", 56.8, -4.2),
            PublicCoreAnalyzer("corescope.nemesh.uk", 54.9, -1.75),
            PublicCoreAnalyzer("meshcore.atvirastinklas.lt", 55.2, 23.75),
            PublicCoreAnalyzer("mc.flatuslifir.is", 64.19, -21.86),
            PublicCoreAnalyzer("map.carinthiamesh.com", 46.68, 14.25),
            PublicCoreAnalyzer("rf.rbit.se", 56.22, 12.8),
            PublicCoreAnalyzer("meshview.dk", 56.16, 10.21),
            PublicCoreAnalyzer("meshcore.meshat.se", 62.0, 15.0),
        )
    }
}

/**
 * The binary Meshtastic feeds that share a configured JSON topic's root.
 *
 * `msh/US/2/json/#` becomes `msh/US/2/map/#` (unencrypted map reports) and `msh/US/2/e/#`
 * (ServiceEnvelope packets). A topic that is not a `/2/json` feed has no derived feeds.
 */
fun meshBinaryTopics(topic: String): List<String> {
    val t = topic.trim()
    val marker = "/2/json"
    val idx = t.indexOf(marker)
    if (idx <= 0) return emptyList()
    val after = t.substring(idx + marker.length)
    if (after.isNotEmpty() && !after.startsWith("/") && !after.startsWith("#")) return emptyList()
    val root = t.substring(0, idx)
    return listOf("$root/2/map/#", "$root/2/e/#")
}

/**
 * One line for the map, built from the two feeds' own verdicts.
 *
 * "Broker on" is a setting. This is what the clients are doing: which one is connected, which
 * refused, and whether anything has actually arrived since. A connected client that has
 * delivered nothing is called out rather than counted as working, because a clean session is
 * forgotten on every drop and comes back subscribed to nothing.
 *
 * Public, not internal: the phone's unit tests pin what this line may say and they live in the
 * app module, where `internal` from this one is invisible - a clean build could not compile them,
 * which is what kept the APK workflow red.
 */
fun mergeMeshStatus(
    mqtt: FeedStatus,
    core: FeedStatus,
    mqttEnabled: Boolean,
    coreEnabled: Boolean,
    messages: Long,
    lastMessageAt: Long,
    nodes: Int,
    now: Long,
    link: FeedStatus = FeedStatus(null, "idle", 0L, 0),
    linkEnabled: Boolean = false,
): FeedStatus {
    if (!mqttEnabled && !coreEnabled && !linkEnabled) {
        return FeedStatus(false, "mesh feed off", now, nodes)
    }
    val mqttLive = mqttEnabled && mqtt.ok == true
    val coreLive = coreEnabled && core.ok == true
    val linkLive = linkEnabled && link.ok == true
    val parts = ArrayList<String>(4)
    if (mqttEnabled) parts += if (mqttLive) "mqtt live" else "mqtt " + mqtt.detail.ifBlank { "down" }
    if (coreEnabled) parts += if (coreLive) "core live" else "core " + core.detail.ifBlank { "down" }
    if (linkEnabled) parts += if (linkLive) "radio live" else "radio " + link.detail.ifBlank { "down" }
    if (mqttLive || coreLive || linkLive) {
        // The age is what separates "connected" from "working": a feed can hold a socket open
        // and carry nothing for hours.
        val age = if (lastMessageAt <= 0L) null else ((now - lastMessageAt) / 1000L).coerceAtLeast(0L)
        parts += when {
            messages == 0L -> "no data yet"
            age == null -> "$messages msgs"
            else -> "$messages msgs · ${age}s ago"
        }
    }
    return FeedStatus(mqttLive || coreLive || linkLive, parts.joinToString(" · "), now, nodes)
}
