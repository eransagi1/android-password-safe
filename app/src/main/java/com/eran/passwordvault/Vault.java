package com.eran.passwordvault;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypted password storage.
 *
 * A single AES-256-GCM key lives in the Android Keystore and is bound to
 * user authentication: every single use of the key (encrypt or decrypt)
 * requires a fresh biometric / device-credential authentication, enforced
 * by the system through BiometricPrompt.CryptoObject. Only ciphertext and
 * IV are written to app-private storage; plaintext never touches disk.
 */
public class Vault {

    private static final String KEY_ALIAS = "password_vault_key";
    private static final String FILE_NAME = "vault.json";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    public static class Entry {
        public final String name;
        public final String ivBase64;
        public final String dataBase64;

        Entry(String name, String ivBase64, String dataBase64) {
            this.name = name;
            this.ivBase64 = ivBase64;
            this.dataBase64 = dataBase64;
        }
    }

    private final Context context;

    public Vault(Context context) {
        this.context = context.getApplicationContext();
    }

    // ---------- Keystore ----------

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // Key can only be used after user authentication, and the
                // authentication is valid for a single use (duration 0),
                // via BiometricPrompt CryptoObject.
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0,
                        KeyProperties.AUTH_BIOMETRIC_STRONG | KeyProperties.AUTH_DEVICE_CREDENTIAL)
                // If a new fingerprint/face is enrolled, the key is destroyed.
                .setInvalidatedByBiometricEnrollment(true)
                .build();
        gen.init(spec);
        return gen.generateKey();
    }

    /** Cipher ready for encryption; must be authorized via BiometricPrompt. */
    public Cipher encryptCipher() throws Exception {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        return cipher;
    }

    /** Cipher ready for decryption of one entry; must be authorized via BiometricPrompt. */
    public Cipher decryptCipher(Entry entry) throws Exception {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        byte[] iv = Base64.decode(entry.ivBase64, Base64.NO_WRAP);
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
        return cipher;
    }

    /** Called only after successful authentication with this cipher. */
    public Entry encryptWith(Cipher cipher, String name, String plaintext) throws Exception {
        byte[] iv = cipher.getIV();
        byte[] data = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        return new Entry(name,
                Base64.encodeToString(iv, Base64.NO_WRAP),
                Base64.encodeToString(data, Base64.NO_WRAP));
    }

    /** Called only after successful authentication with this cipher. */
    public String decryptWith(Cipher cipher, Entry entry) throws Exception {
        byte[] data = Base64.decode(entry.dataBase64, Base64.NO_WRAP);
        return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
    }

    // ---------- Storage (ciphertext only) ----------

    public List<Entry> load() {
        List<Entry> entries = new ArrayList<>();
        File f = new File(context.getFilesDir(), FILE_NAME);
        if (!f.exists()) return entries;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int read = 0;
            while (read < buf.length) {
                int n = in.read(buf, read, buf.length - read);
                if (n < 0) break;
                read += n;
            }
            String json = new String(buf, 0, read, StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                entries.add(new Entry(o.getString("name"), o.getString("iv"), o.getString("data")));
            }
        } catch (Exception e) {
            // Corrupt file: return what we have (empty) rather than crash.
            return new ArrayList<>();
        }
        Collections.sort(entries, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return entries;
    }

    public void save(List<Entry> entries) throws Exception {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) {
            JSONObject o = new JSONObject();
            o.put("name", e.name);
            o.put("iv", e.ivBase64);
            o.put("data", e.dataBase64);
            arr.put(o);
        }
        File f = new File(context.getFilesDir(), FILE_NAME);
        File tmp = new File(context.getFilesDir(), FILE_NAME + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            throw new IllegalStateException("rename failed");
        }
    }
}
