package com.trixsearch.hasikit.party

import android.util.Log
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * v1.1.18 — Watch Party (issue #16, "संगम दृश्य / Sangam drishya").
 *
 * The transport: MQTT over WebSocket/TLS against FREE PUBLIC brokers — the
 * no-server option from the issue's own evaluation (Option 3: "Public MQTT or
 * WebSocket relay as a simple sync bus"). Nothing to host, nothing to pay for,
 * no accounts — every Hasikit user already has everything needed.
 *
 *  - brokers: broker.emqx.io:8084 (wss) with test.mosquitto.org:8081 as fallback
 *  - topics:  hasikit/wp/<code>/evt (events) and hasikit/wp/<code>/state (host state)
 *  - privacy: EVERY payload is AES-256-GCM encrypted; the key is derived from
 *    the 6-character room code (PBKDF2-HmacSHA256, 60k iterations) — only people
 *    who received the code can read or forge a message. Random 96-bit IV per
 *    message, prepended to the ciphertext. GCM tags authenticate every payload.
 *  - presence: an encrypted "bye" rides along as the MQTT Last Will, so a
 *    dropped connection announces the departure without any app-side code.
 *
 * Pure transport — no player, no UI, no Android framework beyond crypto (all
 * available since API 26 = minSdk). Fully unit-testable on the JVM.
 */
object WatchPartyBus {

    private const val TAG = "WatchPartyBus"

    /** Free public brokers, tried in order (wss = MQTT-over-WebSocket/TLS). */
    private val BROKERS = arrayOf(
        "wss://broker.emqx.io:8084/mqtt",
        "wss://test.mosquitto.org:8081/mqtt"
    )

    const val TOPIC_PREFIX = "hasikit/wp/"
    const val TOPIC_STATE = "/state"   // host → everyone (heartbeat + roster)
    const val TOPIC_EVT = "/evt"       // everyone → everyone (hello / bye / commands)

    // ── room codes ─────────────────────────────────────────────────────────────

    /**
     * v1.1.21 (Metrolist Listen Together parity): EIGHT-character alphanumeric
     * codes from an unambiguous alphabet (no 0/O/1/I) — 32^8 ≈ 1.1e12 codes, so
     * two hosts generating a room at the same instant cannot collide in
     * practice (the old 6-char space was ~1e9).
     */
    private const val CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val CODE_LENGTH = 8
    private val rng = SecureRandom()

    fun newRoomCode(): String = buildString {
        repeat(CODE_LENGTH) { append(CODE_ALPHABET[rng.nextInt(CODE_ALPHABET.length)]) }
    }

    /**
     * A code a user may have typed/pasted — 8 chars (v1.1.21); the legacy
     * 6-char codes from v1.1.18-1.1.20 rooms still normalize so an old share
     * link keeps working across the upgrade.
     */
    fun normalizeCode(raw: String): String? {
        val up = raw.trim().uppercase()
        if (up.length !in intArrayOf(CODE_LENGTH, 6)) return null
        if (up.any { it !in CODE_ALPHABET }) return null
        return up
    }

    // ── payload encryption (AES-256-GCM, key = PBKDF2(roomCode)) ───────────────

    private const val PBKDF2_ITERATIONS = 60_000
    private const val IV_BYTES = 12
    private const val SALT = "hasikit-watchparty-v1"

    private val keyCache = HashMap<String, SecretKeySpec>()

    @Synchronized
    private fun keyFor(code: String): SecretKeySpec {
        keyCache[code]?.let { return it }
        val spec = PBEKeySpec(code.toCharArray(), SALT.toByteArray(), PBKDF2_ITERATIONS, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec)
            .let { SecretKeySpec(it.encoded, "AES") }
        keyCache[code] = key
        return key
    }

    fun encrypt(code: String, plaintext: ByteArray): ByteArray {
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyFor(code), GCMParameterSpec(128, iv))
        val out = ByteArrayOutputStream()
        CipherOutputStream(out, cipher).use { it.write(plaintext) }
        return iv + out.toByteArray()
    }

    fun decrypt(code: String, payload: ByteArray): ByteArray? = runCatching {
        if (payload.size <= IV_BYTES) return null
        val iv = payload.copyOfRange(0, IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyFor(code), GCMParameterSpec(128, iv))
        val input = ByteArrayInputStream(payload, IV_BYTES, payload.size - IV_BYTES)
        val out = ByteArrayOutputStream()
        CipherInputStream(input, cipher).use { it.copyTo(out) }
        out.toByteArray()
    }.getOrNull()

    // ── MQTT client wrapper ────────────────────────────────────────────────────

    /**
     * A connected bus for one room. [onMessage] fires on a Paho worker thread —
     * callers bridge to their own coroutine scope. [onConnectionLost] fires with
     * the cause when the socket dies.
     */
    class Room(
        private val code: String,
        private val onMessage: (topic: String, payload: ByteArray) -> Unit,
        private val onConnectionLost: (Throwable?) -> Unit
    ) {
        private var client: MqttAsyncClient? = null

        val connected: Boolean get() = client?.isConnected == true

        /** Connects (trying each broker in order) and subscribes. */
        fun connect(lastWill: ByteArray): Boolean {
            for (uri in BROKERS) {
                // v1.1.20 CRITICAL (the "Create Party crashes the app" log):
                // MqttAsyncClient's LoggerFactory loads its logger class
                // REFLECTIVELY — under R8 that threw MissingResourceException
                // (a RuntimeException), which the old `catch (e: MqttException)`
                // let through and killed the app. ANY failure here is a
                // "try the next broker" case, never a crash.
                try {
                    val c = MqttAsyncClient(uri, "hasikit-wp-${code}-${rng.nextInt(99999)}", MemoryPersistence())
                    c.setCallback(object : MqttCallback {
                        override fun connectionLost(cause: Throwable?) = onConnectionLost(cause)
                        override fun messageArrived(topic: String, message: MqttMessage) {
                            onMessage(topic, message.payload)
                        }
                        override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
                    })
                    val opts = MqttConnectOptions().apply {
                        isCleanSession = true
                        connectionTimeout = 10
                        keepAliveInterval = 20
                        isAutomaticReconnect = true
                        maxInflight = 10
                        // The encrypted "bye" — announced by the BROKER if this
                        // client vanishes without disconnecting (crash / airplane
                        // mode / process death).
                        setWill("$TOPIC_PREFIX$code$TOPIC_EVT", lastWill, 1, false)
                    }
                    c.connect(opts).waitForCompletion(12_000)
                    c.subscribe("$TOPIC_PREFIX$code$TOPIC_EVT", 1)
                    c.subscribe("$TOPIC_PREFIX$code$TOPIC_STATE", 1)
                    client = c
                    Log.i(TAG, "bus connected to $uri for room $code")
                    return true
                } catch (e: Exception) {
                    Log.w(TAG, "broker $uri failed for room $code: ${e.javaClass.simpleName}: ${e.message}")
                    runCatching { client?.disconnect() }
                    client = null
                }
            }
            return false
        }

        fun publishState(payload: ByteArray): Boolean =
            publish("$TOPIC_PREFIX$code$TOPIC_STATE", payload)

        fun publishEvent(payload: ByteArray): Boolean =
            publish("$TOPIC_PREFIX$code$TOPIC_EVT", payload)

        private fun publish(topic: String, payload: ByteArray): Boolean = runCatching {
            client?.takeIf { it.isConnected }?.publish(topic, MqttMessage(payload)) != null
        }.getOrDefault(false)

        fun disconnect() {
            runCatching {
                client?.takeIf { it.isConnected }?.disconnectForcibly(2_000)
            }
            runCatching { client?.close() }
            client = null
        }
    }
}
