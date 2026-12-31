package me.sheimi.sgit.ssh;

import me.sheimi.android.utils.FsUtils;

import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.loader.KeyPairResourceLoader;
import org.apache.sshd.common.util.security.SecurityUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import timber.log.Timber;

public class PrivateKeyUtils {
    private PrivateKeyUtils() {}

    public static File getPrivateKeyFolder() {
        return FsUtils.getInternalDir("ssh");
    }

    public static File getPublicKeyFolder() {
        return FsUtils.getInternalDir("sshpub");
    }

    public static File getPublicKey(File privateKey) {
        return new File(PrivateKeyUtils.getPublicKeyFolder(),
                privateKey.getName());
    }

    /** Every key file in the app's key folder, for the Apache SSHD transport's identity list. */
    public static List<Path> getKeyPaths() {
        List<Path> paths = new ArrayList<>();
        File[] keyFiles = getPrivateKeyFolder().listFiles();
        if (keyFiles != null) {
            Arrays.sort(keyFiles, Comparator.comparing(File::getName));
            for (File keyFile : keyFiles) {
                if (keyFile.isFile()) {
                    paths.add(keyFile.toPath());
                }
            }
        }
        return paths;
    }

    public static File getPublicKeyEnsure(File privateKey) {
        File publicKey = getPublicKey(privateKey);
        if (publicKey.exists()) {
            return publicKey;
        }
        try {
            KeyPairResourceLoader loader = SecurityUtils.getKeyPairResourceParser();
            Iterable<KeyPair> keyPairs =
                    loader.loadKeyPairs(null, privateKey.toPath(), null);
            for (KeyPair keyPair : keyPairs) {
                PublicKey pub = keyPair.getPublic();
                if (pub != null) {
                    String line = PublicKeyEntry.toString(pub) + " mgit\n";
                    try (FileOutputStream out = new FileOutputStream(publicKey)) {
                        out.write(line.getBytes(StandardCharsets.US_ASCII));
                    }
                    return publicKey;
                }
            }
            Timber.w("No public key found in %s", privateKey);
        } catch (Exception e) {
            Timber.e(e, "Could not derive public key for %s", privateKey);
        }
        return null;
    }

    public static void migratePrivateKeys() {
        File oldDir = FsUtils.getExternalDir("ssh");
        if (oldDir.exists()) {
            try {
                FsUtils.copyDirectoryThrows(oldDir, getPrivateKeyFolder());
                FsUtils.deleteDirectory(oldDir);
            } catch (IOException ex) {
                Timber.e(ex, "Could not migrate private keys from %s", oldDir);
            }
        }
    }
}
