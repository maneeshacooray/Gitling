package com.manichord.mgit.transport.nostr

/**
 * Phase 1 of NIP-34 / ngit support (issue #133): resolve a `nostr://` repository address into a
 * concrete git clone URL so the existing JGit clone/fetch path can use it.
 *
 * NIP-34 keeps the code on ordinary git servers; only the repository metadata lives on Nostr as a
 * `kind:30617` "repository announcement" event whose `clone` tag holds the real git URL(s). This
 * resolver:
 *   1. parses the `nostr://` address (naddr, npub, or NIP-05 form) to an author pubkey + `d`
 *      identifier plus any relay hints,
 *   2. queries relays for the matching `kind:30617` event,
 *   3. returns a `clone` URL from that event (preferring HTTPS).
 *
 * Push and the issue/proposal kinds are later phases; this only makes clone and fetch work.
 */
object NostrRepoResolver {

    private const val SCHEME = "nostr://"

    /** Relays queried in addition to any hints, so a bare `npub/identifier` address still resolves. */
    private val DEFAULT_RELAYS = listOf(
        "wss://relay.ngit.dev",
        "wss://relay.damus.io",
        "wss://nos.lol",
        "wss://relay.primal.net"
    )

    @JvmStatic
    fun isNostrUrl(url: String?): Boolean =
        url != null && url.trim().startsWith(SCHEME, ignoreCase = true)

    /** Resolves a `nostr://` address to a git clone URL, using live relays and NIP-05 lookups. */
    @JvmStatic
    fun resolveCloneUrl(url: String): String =
        resolveCloneUrl(url, { Nip05Resolver.resolve(it) }, OkHttpNostrRelayClient())

    /** Testable core: NIP-05 lookup and relay fetch are injected. */
    internal fun resolveCloneUrl(
        url: String,
        nip05: (String) -> Nip05Resolver.Result?,
        fetcher: RepoEventFetcher
    ): String {
        val parsed = parse(url)
        val relays = ArrayList(parsed.relays)
        var pubkey = parsed.pubkeyHex
        if (pubkey == null) {
            val id = parsed.nip05 ?: throw NostrResolveException("could not determine the repository author")
            val result = nip05(id) ?: throw NostrResolveException("NIP-05 lookup failed for $id")
            pubkey = result.pubkeyHex
            relays.addAll(result.relays)
        }
        val relayList = normalizeRelays(relays + DEFAULT_RELAYS)
        val event = fetcher.fetch(pubkey, parsed.identifier, relayList)
            ?: throw NostrResolveException("no repository announcement found on relays")
        val clones = cloneUrlsFromTags(event.tags)
        if (clones.isEmpty()) throw NostrResolveException("the repository announcement has no clone URL")
        return pickCloneUrl(clones)
    }

    internal data class Parsed(
        val pubkeyHex: String?,
        val nip05: String?,
        val identifier: String,
        val relays: List<String>
    )

    internal fun parse(url: String): Parsed {
        val trimmed = url.trim()
        require(isNostrUrl(trimmed)) { "not a nostr:// url" }
        val rest = trimmed.substring(SCHEME.length)
        if (rest.isEmpty()) throw NostrResolveException("empty nostr:// address")

        val segments = rest.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) throw NostrResolveException("empty nostr:// address")
        val authority = segments[0]

        // Form 1: a single naddr token carries author, identifier and relays itself.
        if (authority.startsWith("naddr1", ignoreCase = true)) {
            val n = try {
                Bech32.decodeNaddr(authority)
            } catch (e: IllegalArgumentException) {
                throw NostrResolveException("invalid naddr: ${e.message}")
            }
            if (n.identifier.isEmpty()) throw NostrResolveException("naddr has no repository identifier")
            return Parsed(n.pubkeyHex, null, n.identifier, n.relays)
        }

        // Forms 2 and 3: npub|nip05 [/ relay-hint] / identifier
        val tail = segments.drop(1)
        if (tail.isEmpty()) throw NostrResolveException("nostr:// address is missing a repository identifier")
        val identifier = percentDecode(tail.last())
        val relayHints = tail.dropLast(1).map { percentDecode(it) }

        return if (authority.startsWith("npub1", ignoreCase = true)) {
            val hex = try {
                Bech32.npubToHex(authority)
            } catch (e: IllegalArgumentException) {
                throw NostrResolveException("invalid npub: ${e.message}")
            }
            Parsed(hex, null, identifier, relayHints)
        } else {
            // Anything else in the authority slot is treated as a NIP-05 identifier
            // (bare domain, or name@domain).
            Parsed(null, authority, identifier, relayHints)
        }
    }

    /** Collects every value of every `clone` tag (a tag may list several URLs after its name). */
    internal fun cloneUrlsFromTags(tags: List<List<String>>): List<String> {
        val out = ArrayList<String>()
        for (tag in tags) {
            if (tag.isNotEmpty() && tag[0] == "clone") {
                for (i in 1 until tag.size) {
                    val v = tag[i].trim()
                    if (v.isNotEmpty()) out.add(v)
                }
            }
        }
        return out
    }

    /** Prefers an HTTPS URL (works with the existing clone path and LNP), then HTTP, then the first. */
    internal fun pickCloneUrl(urls: List<String>): String {
        urls.firstOrNull { it.startsWith("https://", ignoreCase = true) }?.let { return it }
        urls.firstOrNull { it.startsWith("http://", ignoreCase = true) }?.let { return it }
        return urls.first()
    }

    /** Adds the default `wss://` scheme when a relay hint omits it, and de-duplicates. */
    internal fun normalizeRelays(relays: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in relays) {
            val r = raw.trim()
            if (r.isEmpty()) continue
            val withScheme = if (r.contains("://")) r else "wss://$r"
            if (withScheme.startsWith("ws://", ignoreCase = true) ||
                withScheme.startsWith("wss://", ignoreCase = true)
            ) {
                seen.add(withScheme.trimEnd('/'))
            }
        }
        return seen.toList()
    }

    private fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val out = java.io.ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val hi = hexVal(s[i + 1])
                val lo = hexVal(s[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toString("UTF-8")
    }

    private fun hexVal(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}

/** A parsed NIP-34 `kind:30617` repository announcement (only the fields Phase 1 needs). */
data class NostrEvent(
    val kind: Int,
    val pubkey: String,
    val identifier: String,
    val createdAt: Long,
    val tags: List<List<String>>
)

/** Fetches the best (newest) matching `kind:30617` announcement; abstracted for testing. */
fun interface RepoEventFetcher {
    fun fetch(pubkeyHex: String, identifier: String, relays: List<String>): NostrEvent?
}

class NostrResolveException(message: String) : RuntimeException(message)
