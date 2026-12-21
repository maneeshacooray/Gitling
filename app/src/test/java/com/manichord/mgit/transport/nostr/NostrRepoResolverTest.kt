package com.manichord.mgit.transport.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NostrRepoResolverTest {

    // Canonical NIP-19 example vector.
    private val npub = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"
    private val npubHex = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"

    @Test
    fun bech32_decodes_npub_to_hex() {
        assertEquals(npubHex, Bech32.npubToHex(npub))
    }

    @Test
    fun isNostrUrl_matches_scheme_only() {
        assertTrue(NostrRepoResolver.isNostrUrl("nostr://$npub/relay.ngit.dev/ngit"))
        assertTrue(NostrRepoResolver.isNostrUrl("NOSTR://$npub/ngit"))
        assertFalse(NostrRepoResolver.isNostrUrl("https://github.com/x/y.git"))
        assertFalse(NostrRepoResolver.isNostrUrl(null))
    }

    @Test
    fun parse_npub_with_relay_and_identifier() {
        val p = NostrRepoResolver.parse("nostr://$npub/relay.ngit.dev/ngit")
        assertEquals(npubHex, p.pubkeyHex)
        assertEquals(null, p.nip05)
        assertEquals("ngit", p.identifier)
        assertEquals(listOf("relay.ngit.dev"), p.relays)
    }

    @Test
    fun parse_npub_with_identifier_only() {
        val p = NostrRepoResolver.parse("nostr://$npub/my-repo")
        assertEquals(npubHex, p.pubkeyHex)
        assertEquals("my-repo", p.identifier)
        assertTrue(p.relays.isEmpty())
    }

    @Test
    fun parse_percent_decodes_identifier() {
        val p = NostrRepoResolver.parse("nostr://$npub/my%20%F0%9F%9A%80%20repo")
        assertEquals("my \uD83D\uDE80 repo", p.identifier)
    }

    @Test
    fun parse_percent_encoded_relay_hint() {
        val p = NostrRepoResolver.parse("nostr://example.com/ws%3A%2F%2Flocalhost%3A7334/my-local-only-repo")
        assertEquals(null, p.pubkeyHex)
        assertEquals("example.com", p.nip05)
        assertEquals("my-local-only-repo", p.identifier)
        assertEquals(listOf("ws://localhost:7334"), p.relays)
    }

    @Test
    fun parse_bare_domain_is_treated_as_nip05() {
        val p = NostrRepoResolver.parse("nostr://danconwaydev.com/relay.ngit.dev/ngit")
        assertEquals(null, p.pubkeyHex)
        assertEquals("danconwaydev.com", p.nip05)
        assertEquals("ngit", p.identifier)
    }

    @Test(expected = NostrResolveException::class)
    fun parse_missing_identifier_throws() {
        NostrRepoResolver.parse("nostr://$npub")
    }

    @Test
    fun normalizeRelays_adds_scheme_and_dedupes() {
        val result = NostrRepoResolver.normalizeRelays(
            listOf("relay.ngit.dev", "wss://relay.ngit.dev", "ws://localhost:7334", "", "nos.lol/")
        )
        assertEquals(listOf("wss://relay.ngit.dev", "ws://localhost:7334", "wss://nos.lol"), result)
    }

    @Test
    fun cloneUrls_and_pick_prefers_https() {
        val tags = listOf(
            listOf("d", "ngit"),
            listOf("clone", "git://example.com/ngit.git", "https://github.com/x/ngit.git"),
            listOf("web", "https://gitworkshop.dev/x")
        )
        val clones = NostrRepoResolver.cloneUrlsFromTags(tags)
        assertEquals(2, clones.size)
        assertEquals("https://github.com/x/ngit.git", NostrRepoResolver.pickCloneUrl(clones))
    }

    @Test
    fun resolve_npub_form_returns_clone_url() {
        val event = NostrEvent(
            kind = 30617,
            pubkey = npubHex,
            identifier = "ngit",
            createdAt = 1,
            tags = listOf(listOf("clone", "https://github.com/x/ngit.git"))
        )
        val fetcher = RepoEventFetcher { pk, id, _ ->
            if (pk == npubHex && id == "ngit") event else null
        }
        val url = NostrRepoResolver.resolveCloneUrl(
            "nostr://$npub/relay.ngit.dev/ngit",
            nip05 = { null },
            fetcher = fetcher
        )
        assertEquals("https://github.com/x/ngit.git", url)
    }

    @Test
    fun resolve_nip05_form_resolves_author_then_fetches() {
        val event = NostrEvent(
            kind = 30617, pubkey = npubHex, identifier = "ngit", createdAt = 1,
            tags = listOf(listOf("clone", "https://codeberg.org/x/ngit.git"))
        )
        val url = NostrRepoResolver.resolveCloneUrl(
            "nostr://danconwaydev.com/ngit",
            nip05 = { id ->
                if (id == "danconwaydev.com") Nip05Resolver.Result(npubHex, listOf("relay.ngit.dev")) else null
            },
            fetcher = { pk, id, _ -> if (pk == npubHex && id == "ngit") event else null }
        )
        assertEquals("https://codeberg.org/x/ngit.git", url)
    }

    @Test(expected = NostrResolveException::class)
    fun resolve_throws_when_no_announcement_found() {
        NostrRepoResolver.resolveCloneUrl(
            "nostr://$npub/ngit",
            nip05 = { null },
            fetcher = { _, _, _ -> null }
        )
    }

    @Test(expected = NostrResolveException::class)
    fun resolve_throws_when_announcement_has_no_clone_tag() {
        val event = NostrEvent(
            kind = 30617, pubkey = npubHex, identifier = "ngit", createdAt = 1,
            tags = listOf(listOf("web", "https://gitworkshop.dev/x"))
        )
        NostrRepoResolver.resolveCloneUrl(
            "nostr://$npub/ngit",
            nip05 = { null },
            fetcher = { _, _, _ -> event }
        )
    }
}
