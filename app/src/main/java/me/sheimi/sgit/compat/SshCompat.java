package me.sheimi.sgit.compat;

import org.apache.sshd.client.ClientBuilder;
import org.apache.sshd.common.NamedFactory;
import org.apache.sshd.common.cipher.BuiltinCiphers;
import org.apache.sshd.common.cipher.Cipher;
import org.apache.sshd.common.kex.BuiltinDHFactories;
import org.apache.sshd.common.kex.KeyExchangeFactory;
import org.apache.sshd.common.mac.BuiltinMacs;
import org.apache.sshd.common.mac.Mac;
import org.apache.sshd.common.signature.BuiltinSignatures;
import org.apache.sshd.common.signature.Signature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Compatibility shims for Apache SSHD on Android. SSHD filters its default algorithm lists by
// probing JCA support; on Android those probes reject usable algorithms, leaving lists empty.
// The build-time visitor redirects ClientBuilder.setUpDefaultKeyExchanges() and
// SshdSessionFactory.getSignatureFactories() here.
public final class SshCompat {
    private SshCompat() {}

    public static List<KeyExchangeFactory> keyExchangeFactories(boolean ignoreUnsupported) {
        // Modern curve25519/ECDH first; classic DH groups remain as compatibility fallbacks.
        // MGitApplication replaces Android's platform "BC" provider with the bundled full
        // bcprov, which provides X25519 and ECDH for SSHD.
        List<BuiltinDHFactories> preferences = Arrays.asList(
                BuiltinDHFactories.curve25519,
                BuiltinDHFactories.curve25519_libssh,
                BuiltinDHFactories.ecdhp256,
                BuiltinDHFactories.ecdhp384,
                BuiltinDHFactories.ecdhp521,
                BuiltinDHFactories.dhg14_256,
                BuiltinDHFactories.dhg16_512,
                BuiltinDHFactories.dhg18_512,
                BuiltinDHFactories.dhg15_512,
                BuiltinDHFactories.dhg14,
                BuiltinDHFactories.dhgex256,
                BuiltinDHFactories.dhgex);
        // ignoreUnsupported=false: skip SSHD's JCA probe, which rejects everything on Android.
        return NamedFactory.setUpTransformedFactories(
                false, preferences, ClientBuilder.DH2KEX);
    }

    public static List<NamedFactory<Signature>> signatureFactories() {
        // Ed25519 first for host-key verification and user-key auth; ECDSA and RSA follow, with
        // legacy ssh-rsa/DSA at the end for compatibility with old servers/keys.
        return Arrays.<NamedFactory<Signature>>asList(
                BuiltinSignatures.ed25519,
                BuiltinSignatures.sk_ssh_ed25519,
                BuiltinSignatures.nistp256,
                BuiltinSignatures.nistp384,
                BuiltinSignatures.nistp521,
                BuiltinSignatures.sk_ecdsa_sha2_nistp256,
                BuiltinSignatures.rsaSHA512,
                BuiltinSignatures.rsaSHA256,
                BuiltinSignatures.rsa,
                BuiltinSignatures.dsa);
    }

    public static List<NamedFactory<Cipher>> cipherFactories(boolean ignoreUnsupported) {
        // ChaCha20-Poly1305 and AES-GCM are AEAD (encrypt+authenticate); AES-CTR is the modern
        // stream mode paired with the SHA-2 EtM MACs below. CBC is kept last for compatibility.
        return Arrays.<NamedFactory<Cipher>>asList(
                BuiltinCiphers.cc20p1305_openssh,
                BuiltinCiphers.aes256gcm,
                BuiltinCiphers.aes128gcm,
                BuiltinCiphers.aes256ctr,
                BuiltinCiphers.aes192ctr,
                BuiltinCiphers.aes128ctr,
                BuiltinCiphers.aes256cbc,
                BuiltinCiphers.aes192cbc,
                BuiltinCiphers.aes128cbc);
    }

    public static List<NamedFactory<Mac>> macFactories(boolean ignoreUnsupported) {
        // HMAC-SHA2 with encrypt-then-MAC first, then remaining HMAC-SHA2, then legacy MACs for
        // compatibility with old servers. Never hides an algorithm available to SSHD.
        String[] preferred = {
                "hmac-sha2-512-etm@openssh.com",
                "hmac-sha2-256-etm@openssh.com",
                "hmac-sha2-512",
                "hmac-sha2-256",
                "hmac-sha2-384"
        };
        List<NamedFactory<Mac>> result = new ArrayList<>();
        for (String name : preferred) {
            for (BuiltinMacs mac : BuiltinMacs.VALUES) {
                if (name.equals(mac.getName()) && !result.contains(mac)) {
                    result.add(mac);
                }
            }
        }
        // Include every remaining built-in MAC (e.g. SHA-1/MD5 variants) at the end so older
        // servers still interoperate; modern negotiation picks the earlier entries first.
        for (BuiltinMacs mac : BuiltinMacs.VALUES) {
            if (!result.contains(mac)) {
                result.add(mac);
            }
        }
        return result;
    }
}
