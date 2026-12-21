package com.manichord.mgit.utils

/**
 * Decides whether a git remote URL points at a local-network host.
 *
 * Android 17 (API 37) enforces Local Network Protection: an app targeting SDK 37 (Gitling does)
 * must hold ACCESS_LOCAL_NETWORK before it can open a socket to a local-network address, or the
 * connection is silently dropped and the clone just times out (issue #141). We only want to ask
 * for that permission when the user is actually reaching a LAN host, not for every clone from
 * github.com, so MainActivity calls [isLocalNetworkRemote] on the entered URL first.
 *
 * This is a pure string/host heuristic with no DNS lookup: resolving a name would need the
 * network on the main thread and would itself be blocked by the very permission we are trying to
 * decide about. A false positive only costs one extra (dismissible) permission prompt; a false
 * negative leaves the clone failing exactly as it did before, so we lean towards prompting when
 * the host is ambiguous (a bare single-label name, or anything that looks private).
 */
object LocalNetwork {

    fun isLocalNetworkRemote(remoteUrl: String): Boolean {
        val host = extractHost(remoteUrl)?.lowercase() ?: return false
        if (host.isEmpty()) return false
        return isLocalHost(host)
    }

    /**
     * Pull the host out of the shapes a git remote can take:
     *  - scheme URLs: https://user@host:443/p, http://host/p, git://host/p, ssh://user@host:22/p
     *  - scp-like SSH: user@host:path or host:path (no scheme, a colon before the path)
     *  - bracketed IPv6: ssh://[::1]:22/p or [fe80::1]:path
     * Returns null for file:// and anything with no recoverable host.
     */
    private fun extractHost(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null

        val schemeSep = trimmed.indexOf("://")
        val authority: String
        if (schemeSep >= 0) {
            val scheme = trimmed.substring(0, schemeSep).lowercase()
            if (scheme == "file") return null
            // authority is between "://" and the next "/"
            val rest = trimmed.substring(schemeSep + 3)
            authority = rest.substringBefore('/')
        } else {
            // scp-like "user@host:path" or "host:path"; the path follows the first ':' that is
            // not part of a bracketed IPv6 literal. Take the part before that first path colon.
            authority = if (trimmed.startsWith("[")) {
                trimmed // bracketed literal handled below
            } else {
                trimmed.substringBefore('/')
            }
        }

        // Strip userinfo (anything up to and including the last '@').
        val afterUser = authority.substringAfterLast('@')

        // Bracketed IPv6 literal: [host]:port or [host]:path
        if (afterUser.startsWith("[")) {
            val close = afterUser.indexOf(']')
            if (close > 0) return afterUser.substring(1, close)
            return null
        }

        // Otherwise host is up to the first ':' (port for scheme URLs, path separator for scp).
        val host = afterUser.substringBefore(':')
        return host.ifEmpty { null }
    }

    private fun isLocalHost(host: String): Boolean {
        if (host == "localhost") return true
        if (host.endsWith(".local")) return true // mDNS / Bonjour

        if (isIpv4Literal(host)) return isPrivateIpv4(host)
        if (host.contains(':')) return isLocalIpv6(host) // bare IPv6 literal

        // A bare single-label hostname (no dots) is almost always a LAN machine name
        // (e.g. "forgejo", "nas", "gitea"); a dotted name we assume is public.
        return !host.contains('.')
    }

    private fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { it.isNotEmpty() && it.all(Char::isDigit) && it.toIntOrNull()?.let { n -> n in 0..255 } == true }
    }

    private fun isPrivateIpv4(host: String): Boolean {
        val p = host.split('.').map { it.toInt() }
        return when {
            p[0] == 10 -> true                               // 10.0.0.0/8
            p[0] == 127 -> true                              // loopback 127.0.0.0/8
            p[0] == 172 && p[1] in 16..31 -> true            // 172.16.0.0/12
            p[0] == 192 && p[1] == 168 -> true               // 192.168.0.0/16
            p[0] == 169 && p[1] == 254 -> true               // link-local 169.254.0.0/16
            p[0] == 100 && p[1] in 64..127 -> true           // CGNAT 100.64.0.0/10 (Tailscale etc.)
            else -> false
        }
    }

    private fun isLocalIpv6(host: String): Boolean {
        val h = host.removePrefix("[").removeSuffix("]").lowercase()
        if (h == "::1") return true                       // loopback
        val group0 = h.substringBefore(':')               // first hextet
        if (group0.startsWith("fc") || group0.startsWith("fd")) return true // unique-local fc00::/7
        // link-local fe80::/10 spans fe80..febf (third nibble 8, 9, a or b).
        if (group0.length >= 3 && group0.startsWith("fe")) {
            return group0[2] in '8'..'9' || group0[2] in 'a'..'b'
        }
        return false
    }
}
