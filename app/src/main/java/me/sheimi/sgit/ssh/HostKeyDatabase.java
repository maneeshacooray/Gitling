package me.sheimi.sgit.ssh;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.ViewGroup;

import org.apache.sshd.common.config.keys.KeyUtils;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.sshd.ServerKeyDatabase;

import java.net.InetSocketAddress;
import java.security.PublicKey;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.manichord.mgit.dialogs.HostKeyPromptDialog;
import me.sheimi.android.activities.SheimiFragmentActivity;
import me.sheimi.android.utils.BasicFunctions;
import me.sheimi.sgit.MGitApplication;
import me.sheimi.sgit.R;
import timber.log.Timber;

/**
 * Verifies SSH host keys instead of blindly accepting them.
 *
 * <p>With JGit's Apache MINA SSHD transport, host keys go through this
 * {@link ServerKeyDatabase}. Known hosts are stored by SHA-256 fingerprint in app-private
 * preferences (never trusted implicitly): an unknown host key shows its fingerprint and asks the
 * user to confirm, while a key that differs from one previously trusted for the same host is
 * shown as a changed-key warning before it can replace the stored fingerprint.
 *
 * <p>{@link #lookup} deliberately returns no keys: JGit then always calls {@link #accept}, which
 * answers immediately for an already-trusted key (no prompt) and only shows a dialog for a new or
 * changed one. That keeps the trust check and persistence in one place.
 */
public class HostKeyDatabase implements ServerKeyDatabase {

    private static final String PREF_FILE = "ssh_known_hosts";
    private static final int DEFAULT_SSH_PORT = 22;
    private static final long PROMPT_TIMEOUT_MINUTES = 5;

    @Override
    public List<PublicKey> lookup(String hostName, InetSocketAddress connectAddress,
            Configuration config) {
        return Collections.emptyList();
    }

    @Override
    public boolean accept(String hostName, InetSocketAddress connectAddress, PublicKey serverKey,
            Configuration config, CredentialsProvider credentialsProvider) {
        String address = hostName;
        if (address == null || address.isEmpty()) {
            address = connectAddress == null ? "" : connectAddress.getHostString();
        }
        int port = connectAddress == null ? DEFAULT_SSH_PORT : connectAddress.getPort();
        if (port <= 0) {
            port = DEFAULT_SSH_PORT;
        }
        String hostKey = hostPrefKey(address, port);
        String displayHost = displayHost(address, port);
        String fingerprint = fingerprint(serverKey);
        if (fingerprint == null) {
            // Never persist/accept an unidentifiable key: that would turn the fallback into
            // a wildcard that trusts every later key whose fingerprint also fails.
            Timber.e("Rejecting SSH host key for %s: fingerprint unavailable", displayHost);
            return false;
        }
        String keyType = keyType(serverKey);

        Set<String> known = storedFingerprints(hostKey);
        if (known.contains(fingerprint)) {
            return true;
        }

        boolean changed = !known.isEmpty();
        String message;
        if (changed) {
            String oldFingerprints = joinFingerprints(known);
            message = MGitApplication.getContext().getString(
                    R.string.dialog_ssh_host_key_changed_msg,
                    displayHost, oldFingerprints, keyType, fingerprint);
        } else {
            message = MGitApplication.getContext().getString(
                    R.string.dialog_ssh_host_key_msg,
                    displayHost, keyType, fingerprint);
        }

        int titleRes = changed
                ? R.string.dialog_ssh_host_key_changed_title
                : R.string.dialog_ssh_host_key_title;
        if (!promptTrust(titleRes, message, displayHost, fingerprint)) {
            Timber.w("Rejected SSH host key for %s (%s)", displayHost, fingerprint);
            return false;
        }

        Set<String> updated = changed ? new HashSet<>() : new HashSet<>(known);
        updated.add(fingerprint);
        saveFingerprints(hostKey, updated);
        return true;
    }


    /** Blocks the git operation's background thread until the user answers the dialog. */
    private static boolean promptTrust(int titleRes, String message,
            String displayHost, String fingerprint) {
        final SheimiFragmentActivity activity = BasicFunctions.getActiveActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            throw new IllegalStateException(
                    "Cannot verify SSH host key: no active screen to show the fingerprint dialog");
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Never block the UI thread waiting on a dialog it would have to draw itself.
            throw new IllegalStateException(
                    "Cannot verify SSH host key: fingerprint dialog cannot be shown from the UI thread");
        }

        final CountDownLatch answer = new CountDownLatch(1);
        final AtomicBoolean trusted = new AtomicBoolean(false);
        final AtomicReference<RuntimeException> dialogError = new AtomicReference<>();
        activity.runOnUiThread(() -> {
            try {
                HostKeyPromptDialog.show(
                        (ViewGroup) activity.findViewById(android.R.id.content),
                        activity.getString(titleRes),
                        message,
                        displayHost,
                        fingerprint,
                        new HostKeyPromptDialog.Listener() {
                            @Override
                            public void onTrusted() {
                                trusted.set(true);
                                answer.countDown();
                            }

                            @Override
                            public void onCancelled() {
                                trusted.set(false);
                                answer.countDown();
                            }
                        });
            } catch (RuntimeException e) {
                Timber.w(e, "Could not show SSH host key dialog");
                dialogError.set(e);
                answer.countDown();
            }
        });

        try {
            if (!answer.await(PROMPT_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                throw new IllegalStateException("Timed out waiting for SSH host key confirmation");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while waiting for SSH host key confirmation", e);
        }
        RuntimeException failure = dialogError.get();
        if (failure != null) {
            throw new IllegalStateException("Could not show SSH host key dialog", failure);
        }
        return trusted.get();
    }


    /** Trusted hosts and their SHA-256 fingerprints, sorted by host, for settings. */
    public static Map<String, Set<String>> trustedHosts() {
        Map<String, Set<String>> hosts = new TreeMap<>();
        for (Map.Entry<String, ?> entry : prefs().getAll().entrySet()) {
            if (!(entry.getValue() instanceof Set)) {
                continue;
            }
            Set<String> fingerprints = new TreeSet<>();
            for (Object value : (Set<?>) entry.getValue()) {
                if (value instanceof String) {
                    fingerprints.add((String) value);
                }
            }
            if (!fingerprints.isEmpty()) {
                hosts.put(entry.getKey(), fingerprints);
            }
        }
        return hosts;
    }

    /** Forget a host's trusted fingerprints; the next connection will ask again. */
    public static void forget(String hostKey) {
        prefs().edit().remove(hostKey).apply();
    }

    /** openSSH-style known_hosts key: host for port 22, [host]:port otherwise. */
    private static String hostPrefKey(String address, int port) {
        String host = address.toLowerCase(Locale.ROOT);
        return port == DEFAULT_SSH_PORT ? host : "[" + host + "]:" + port;
    }

    private static String displayHost(String address, int port) {
        return port == DEFAULT_SSH_PORT ? address : "[" + address + "]:" + port;
    }

    private static String joinFingerprints(Set<String> values) {
        StringBuilder joined = new StringBuilder();
        for (String value : new TreeSet<>(values)) {
            if (joined.length() > 0) {
                joined.append(", ");
            }
            joined.append(value);
        }
        return joined.toString();
    }

    private static String keyType(PublicKey key) {
        try {
            String type = KeyUtils.getKeyType(key);
            if (type != null && !type.isEmpty()) {
                return type;
            }
        } catch (RuntimeException e) {
            Timber.w(e, "Could not determine SSH host key type");
        }
        String algorithm = key.getAlgorithm();
        return algorithm == null ? "SSH" : algorithm;
    }

    /** SHA-256 fingerprint of the SSH wire-format public key, like ssh-keygen -lf. */
    private static String fingerprint(PublicKey key) {
        try {
            return KeyUtils.getFingerPrint(key);
        } catch (RuntimeException e) {
            Timber.w(e, "Could not compute SSH host key fingerprint");
            return null;
        }
    }

    private static Set<String> storedFingerprints(String hostKey) {
        return new HashSet<>(prefs().getStringSet(hostKey, Collections.emptySet()));
    }

    private static void saveFingerprints(String hostKey, Set<String> fingerprints) {
        if (!prefs().edit().putStringSet(hostKey, new HashSet<>(fingerprints)).commit()) {
            throw new IllegalStateException("Could not save trusted SSH host key for " + hostKey);
        }
    }

    private static SharedPreferences prefs() {
        return MGitApplication.getContext()
                .getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE);
    }
}
