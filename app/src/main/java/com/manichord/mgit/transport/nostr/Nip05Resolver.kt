package com.manichord.mgit.transport.nostr

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Resolves a NIP-05 identifier (`name@domain` or a bare `domain`, which implies the `_` name) to a
 * hex public key and any relay hints, via `https://<domain>/.well-known/nostr.json?name=<name>`
 * (NIP-05). Used when a `nostr://` address names the author by NIP-05 rather than an `npub`.
 */
object Nip05Resolver {

    data class Result(val pubkeyHex: String, val relays: List<String>)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun resolve(nip05: String): Result? {
        val at = nip05.indexOf('@')
        val name = if (at >= 0) nip05.substring(0, at) else "_"
        val domain = if (at >= 0) nip05.substring(at + 1) else nip05
        if (domain.isBlank() || !domain.contains('.')) return null

        val url = "https://$domain/.well-known/nostr.json?name=$name"
        return try {
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val json = JSONObject(body)
                val names = json.optJSONObject("names") ?: return null
                val pubkey = names.optString(name, "")
                if (pubkey.isEmpty()) return null
                val relays = ArrayList<String>()
                json.optJSONObject("relays")?.optJSONArray(pubkey)?.let { arr ->
                    for (i in 0 until arr.length()) relays.add(arr.optString(i))
                }
                Result(pubkey, relays)
            }
        } catch (e: Exception) {
            Timber.w(e, "NIP-05 lookup failed for %s", nip05)
            null
        }
    }
}
