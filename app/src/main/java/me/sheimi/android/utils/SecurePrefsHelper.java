package me.sheimi.android.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.securepreferences.SecurePreferences;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import timber.log.Timber;

/**
 * Stores sensitive values (tokens, saved git passwords, key passphrases) encrypted with a
 * non-exportable AES-256-GCM key held in the AndroidKeyStore.
 *
 * <p>Older versions encrypted the values through the third-party SecurePreferences library using
 * a password derived from an AndroidKeyStore RSA certificate (via MD5). Existing entries are
 * migrated once into the AES-GCM store and the legacy entries are cleared.
 */
public class SecurePrefsHelper {

    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "mgit_prefs_aes_gcm";
    private static final String LEGACY_KEY_ALIAS = "mgit_prefs";
    private static final String PREFS_FILE = "secure_prefs_v2";
    private static final String LEGACY_PREFS_FILE = "sec_prefs.xml";
    private static final String KEY_MIGRATED = "__migrated_aes_gcm_v2";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_SIZE_BITS = 256;
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;

    private final SharedPreferences mSecurePrefs;
    private final KeyStore mKeyStore;
    private final SecretKey mSecretKey;

    public SecurePrefsHelper(Context context) throws SecurePrefsException {
        try {
            mKeyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
            mKeyStore.load(null);
            mSecretKey = loadOrCreateAesKey();
            mSecurePrefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE);
            migrateLegacyPreferences(context);
        } catch (GeneralSecurityException | IOException e) {
            Timber.e(e, "keystore error");
            throw new SecurePrefsException(e);
        }
    }

    private SecretKey loadOrCreateAesKey() throws GeneralSecurityException, IOException {
        KeyStore.Entry entry = mKeyStore.containsAlias(KEY_ALIAS)
                ? mKeyStore.getEntry(KEY_ALIAS, null) : null;
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        if (entry != null) {
            mKeyStore.deleteEntry(KEY_ALIAS);
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    private String encrypt(String plaintext) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, mSecretKey);
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        byte[] combined = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
        return Base64.encodeToString(combined, Base64.NO_WRAP);
    }

    private String decrypt(String encoded) throws GeneralSecurityException, IOException {
        byte[] combined = Base64.decode(encoded, Base64.DEFAULT);
        if (combined.length <= GCM_IV_BYTES) {
            throw new GeneralSecurityException("Invalid encrypted preference");
        }
        byte[] iv = new byte[GCM_IV_BYTES];
        byte[] ciphertext = new byte[combined.length - GCM_IV_BYTES];
        System.arraycopy(combined, 0, iv, 0, GCM_IV_BYTES);
        System.arraycopy(combined, GCM_IV_BYTES, ciphertext, 0, ciphertext.length);
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, mSecretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    /**
     * Best-effort one-time migration from the old SecurePreferences file. The old file is only
     * cleared after every entry was decrypted and written to the new store; on any failure the
     * old data is left untouched and migration is retried on the next launch.
     */
    private void migrateLegacyPreferences(Context context) {
        if (mSecurePrefs.getBoolean(KEY_MIGRATED, false)) {
            return;
        }
        SharedPreferences legacyRaw = context.getSharedPreferences(
                LEGACY_PREFS_FILE, Context.MODE_PRIVATE);
        Map<String, ?> legacyEntries = legacyRaw.getAll();
        if (legacyEntries.isEmpty()) {
            mSecurePrefs.edit().putBoolean(KEY_MIGRATED, true).apply();
            return;
        }
        try {
            KeyStore.Entry legacyEntry = mKeyStore.getEntry(LEGACY_KEY_ALIAS, null);
            if (!(legacyEntry instanceof KeyStore.PrivateKeyEntry)) {
                Timber.w("Legacy secure prefs present but legacy RSA key is missing; skipping migration");
                return;
            }
            String legacyPassword = BasicFunctions.md5(
                    ((KeyStore.PrivateKeyEntry) legacyEntry).getCertificate().toString());
            SecurePreferences legacy = new SecurePreferences(
                    context, legacyPassword, LEGACY_PREFS_FILE);

            SharedPreferences.Editor editor = mSecurePrefs.edit();
            int migrated = 0;
            for (String key : legacyEntries.keySet()) {
                if (KEY_MIGRATED.equals(key)) {
                    continue;
                }
                String value = legacy.getString(key, null);
                if (value != null) {
                    editor.putString(key, encrypt(value));
                    migrated++;
                }
            }
            if (migrated == 0) {
                Timber.w("Legacy secure prefs present but none could be decrypted; keeping legacy data");
                return;
            }
            if (!editor.putBoolean(KEY_MIGRATED, true).commit()) {
                Timber.w("Could not persist migrated secure preferences; keeping legacy data");
                return;
            }
            legacyRaw.edit().clear().commit();
            Timber.i("Migrated %d secure preferences to AES-256-GCM", migrated);
        } catch (Exception e) {
            Timber.e(e, "Could not migrate legacy secure preferences; keeping legacy data");
        }
    }

    /** Retrieve and decrypt a String value from the secured preferences. */
    public String get(String pref) {
        String stored = mSecurePrefs.getString(pref, null);
        if (stored == null) {
            return null;
        }
        try {
            return decrypt(stored);
        } catch (Exception e) {
            Timber.e(e, "Could not decrypt secure preference %s", pref);
            return null;
        }
    }

    /** Encrypt and store a String value in the secured preferences. */
    public void set(String name, String value) {
        if (value == null) {
            mSecurePrefs.edit().remove(name).apply();
            return;
        }
        try {
            mSecurePrefs.edit().putString(name, encrypt(value)).apply();
        } catch (Exception e) {
            Timber.e(e, "Could not encrypt secure preference %s", name);
            throw new IllegalStateException("Could not save secure preference " + name, e);
        }
    }
}
