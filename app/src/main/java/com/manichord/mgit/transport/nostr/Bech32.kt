package com.manichord.mgit.transport.nostr

/**
 * Minimal bech32 decoder (BIP-173) with the NIP-19 entity helpers this app needs:
 * `npub` (a 32-byte public key) and `naddr` (a TLV-encoded "addressable" coordinate).
 *
 * NIP-19 uses plain bech32 (not bech32m) and, unlike BIP-173, does not cap the string at
 * 90 characters, so no length limit is enforced here beyond sanity bounds.
 */
object Bech32 {

    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    data class Decoded(val hrp: String, val data: ByteArray)

    /** Decodes a bech32 string into its human-readable prefix and 8-bit payload. */
    fun decode(bech: String): Decoded {
        require(bech.length in 8..4000) { "invalid bech32 length" }
        require(bech == bech.lowercase() || bech == bech.uppercase()) { "mixed case bech32" }
        val lower = bech.lowercase()
        val sep = lower.lastIndexOf('1')
        require(sep >= 1 && sep + 7 <= lower.length) { "invalid bech32 separator" }
        val hrp = lower.substring(0, sep)
        val dataPart = lower.substring(sep + 1)
        val values = IntArray(dataPart.length)
        for (i in dataPart.indices) {
            val d = CHARSET.indexOf(dataPart[i])
            require(d >= 0) { "invalid bech32 character" }
            values[i] = d
        }
        require(verifyChecksum(hrp, values)) { "bad bech32 checksum" }
        val payload5 = values.copyOfRange(0, values.size - 6)
        return Decoded(hrp, convertBits(payload5, 5, 8, false))
    }

    /** Decodes an `npub1...` string to a 64-char lowercase hex public key. */
    fun npubToHex(npub: String): String {
        val d = decode(npub)
        require(d.hrp == "npub") { "not an npub" }
        require(d.data.size == 32) { "npub payload must be 32 bytes" }
        return d.data.toHex()
    }

    data class Naddr(
        val identifier: String,
        val pubkeyHex: String,
        val kind: Int?,
        val relays: List<String>
    )

    /** Decodes an `naddr1...` coordinate (NIP-19 TLV: 0=identifier, 1=relay, 2=author, 3=kind). */
    fun decodeNaddr(naddr: String): Naddr {
        val d = decode(naddr)
        require(d.hrp == "naddr") { "not an naddr" }
        val b = d.data
        var i = 0
        var identifier = ""
        var pubkey = ""
        var kind: Int? = null
        val relays = ArrayList<String>()
        while (i + 2 <= b.size) {
            val type = b[i].toInt() and 0xff
            val len = b[i + 1].toInt() and 0xff
            val start = i + 2
            require(start + len <= b.size) { "truncated naddr TLV" }
            val value = b.copyOfRange(start, start + len)
            when (type) {
                0 -> identifier = String(value, Charsets.UTF_8)
                1 -> relays.add(String(value, Charsets.US_ASCII))
                2 -> pubkey = value.toHex()
                3 -> if (len == 4) {
                    kind = ((value[0].toInt() and 0xff) shl 24) or
                        ((value[1].toInt() and 0xff) shl 16) or
                        ((value[2].toInt() and 0xff) shl 8) or
                        (value[3].toInt() and 0xff)
                }
            }
            i = start + len
        }
        require(pubkey.isNotEmpty()) { "naddr missing author pubkey" }
        return Naddr(identifier, pubkey, kind, relays)
    }

    private fun hrpExpand(hrp: String): IntArray {
        val out = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) out[i] = hrp[i].code shr 5
        out[hrp.length] = 0
        for (i in hrp.indices) out[hrp.length + 1 + i] = hrp[i].code and 31
        return out
    }

    private fun polymod(values: IntArray): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk shr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0..4) if (((top shr i) and 1) == 1) chk = chk xor gen[i]
        }
        return chk
    }

    private fun verifyChecksum(hrp: String, values: IntArray): Boolean =
        polymod(hrpExpand(hrp) + values) == 1

    private fun convertBits(data: IntArray, from: Int, to: Int, pad: Boolean): ByteArray {
        var acc = 0
        var bits = 0
        val maxv = (1 shl to) - 1
        val out = ArrayList<Byte>()
        for (value in data) {
            require(value in 0 until (1 shl from)) { "invalid bit group" }
            acc = (acc shl from) or value
            bits += from
            while (bits >= to) {
                bits -= to
                out.add(((acc shr bits) and maxv).toByte())
            }
        }
        if (pad) {
            if (bits > 0) out.add(((acc shl (to - bits)) and maxv).toByte())
        } else {
            require(bits < from && ((acc shl (to - bits)) and maxv) == 0) { "invalid bech32 padding" }
        }
        return out.toByteArray()
    }

    private fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            sb.append("0123456789abcdef"[v shr 4])
            sb.append("0123456789abcdef"[v and 0xf])
        }
        return sb.toString()
    }
}
