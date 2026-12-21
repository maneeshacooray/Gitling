package com.manichord.mgit.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-logic tests for the LAN-host heuristic behind the ACCESS_LOCAL_NETWORK prompt (#141). */
class LocalNetworkTest {

    private fun assertLocal(url: String) =
        assertTrue("expected local: $url", LocalNetwork.isLocalNetworkRemote(url))

    private fun assertPublic(url: String) =
        assertFalse("expected public: $url", LocalNetwork.isLocalNetworkRemote(url))

    @Test
    fun privateIpv4Ranges_areLocal() {
        assertLocal("https://192.168.1.10/repo.git")
        assertLocal("http://10.0.0.5:3000/team/app.git")
        assertLocal("https://172.16.0.1/x.git")
        assertLocal("https://172.31.255.255/x.git")
        assertLocal("git://127.0.0.1/local.git")
        assertLocal("https://169.254.1.1/ll.git")
        assertLocal("https://100.64.0.1/tailscale.git") // CGNAT
    }

    @Test
    fun publicIpv4_isNotLocal() {
        assertPublic("https://172.32.0.1/x.git")   // just outside 172.16/12
        assertPublic("https://8.8.8.8/x.git")
        assertPublic("https://100.128.0.1/x.git")  // just outside CGNAT
        assertPublic("https://11.0.0.1/x.git")
    }

    @Test
    fun hostnames_bareOrDotLocal_areLocal() {
        assertLocal("https://forgejo/team/app.git")          // single-label LAN name
        assertLocal("http://nas:3000/git/repo.git")
        assertLocal("https://gitea.local/x.git")             // mDNS
        assertLocal("ssh://git@myserver.local:22/x.git")
        assertLocal("https://localhost:8443/x.git")
    }

    @Test
    fun publicDomains_areNotLocal() {
        assertPublic("https://github.com/maks/MGit.git")
        assertPublic("https://gitlab.com/group/proj.git")
        assertPublic("git@github.com:maks/MGit.git")         // scp-like, public
        assertPublic("https://git.example.org/x.git")
    }

    @Test
    fun scpLikeSshToLanHost_isLocal() {
        assertLocal("git@192.168.0.2:repos/app.git")
        assertLocal("user@nas:git/repo.git")
        assertLocal("git@server.local:x.git")
    }

    @Test
    fun ipv6Literals() {
        assertLocal("ssh://git@[::1]:22/x.git")              // loopback
        assertLocal("https://[fe80::1]/x.git")               // link-local
        assertLocal("https://[fd12:3456::1]/x.git")          // unique-local
        assertPublic("https://[2001:4860:4860::8888]/x.git") // public (Google DNS)
    }

    @Test
    fun fileAndEmpty_areNotLocal() {
        assertPublic("file:///sdcard/repo")
        assertPublic("")
        assertPublic("   ")
    }
}
