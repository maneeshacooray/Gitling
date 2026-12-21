package com.manichord.mgit.transport.nostr

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Queries Nostr relays over WebSocket for a NIP-34 `kind:30617` repository announcement.
 *
 * All given relays are queried in parallel; the newest matching event (by `created_at`) wins.
 * Runs blocking (on the caller's background thread, e.g. CloneTask) with an overall timeout.
 */
class OkHttpNostrRelayClient(
    private val timeoutSeconds: Long = 12
) : RepoEventFetcher {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds + 3, TimeUnit.SECONDS)
            .build()
    }

    override fun fetch(pubkeyHex: String, identifier: String, relays: List<String>): NostrEvent? {
        if (relays.isEmpty()) return null

        val subId = "mgit-" + java.lang.Long.toHexString(System.nanoTime())
        val filter = JSONObject()
            .put("kinds", JSONArray().put(30617))
            .put("authors", JSONArray().put(pubkeyHex))
            .put("#d", JSONArray().put(identifier))
            .put("limit", 20)
        val reqMessage = JSONArray().put("REQ").put(subId).put(filter).toString()

        val best = arrayOfNulls<NostrEvent>(1)
        val bestLock = Any()
        val latch = CountDownLatch(relays.size)
        val sockets = Collections.synchronizedList(ArrayList<WebSocket>())

        for (relay in relays) {
            val counted = AtomicBoolean(false)
            val finish = { if (counted.compareAndSet(false, true)) latch.countDown() }
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(reqMessage)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val arr = JSONArray(text)
                        when (arr.optString(0)) {
                            "EVENT" -> if (arr.optString(1) == subId) {
                                val event = parseEvent(arr.optJSONObject(2))
                                if (event != null &&
                                    event.kind == 30617 &&
                                    event.pubkey.equals(pubkeyHex, ignoreCase = true) &&
                                    event.identifier == identifier
                                ) {
                                    synchronized(bestLock) {
                                        val current = best[0]
                                        if (current == null || event.createdAt > current.createdAt) {
                                            best[0] = event
                                        }
                                    }
                                }
                            }
                            "EOSE", "CLOSED" -> if (arr.optString(1) == subId) {
                                runCatching { webSocket.close(1000, null) }
                                finish()
                            }
                        }
                    } catch (e: Exception) {
                        Timber.w(e, "could not parse relay message from %s", relay)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Timber.w(t, "nostr relay failed: %s", relay)
                    finish()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    finish()
                }
            }
            try {
                sockets.add(client.newWebSocket(Request.Builder().url(relay).build(), listener))
            } catch (e: Exception) {
                Timber.w(e, "could not open nostr relay: %s", relay)
                finish()
            }
        }

        try {
            latch.await(timeoutSeconds, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            synchronized(sockets) { sockets.forEach { runCatching { it.cancel() } } }
        }
        return synchronized(bestLock) { best[0] }
    }

    private fun parseEvent(obj: JSONObject?): NostrEvent? {
        if (obj == null) return null
        val tagsArr = obj.optJSONArray("tags") ?: JSONArray()
        val tags = ArrayList<List<String>>(tagsArr.length())
        var identifier = ""
        for (i in 0 until tagsArr.length()) {
            val t = tagsArr.optJSONArray(i) ?: continue
            val tag = ArrayList<String>(t.length())
            for (j in 0 until t.length()) tag.add(t.optString(j))
            tags.add(tag)
            if (tag.size >= 2 && tag[0] == "d") identifier = tag[1]
        }
        return NostrEvent(
            kind = obj.optInt("kind", -1),
            pubkey = obj.optString("pubkey", ""),
            identifier = identifier,
            createdAt = obj.optLong("created_at", 0L),
            tags = tags
        )
    }
}
