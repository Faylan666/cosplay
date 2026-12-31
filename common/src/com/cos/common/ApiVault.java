package com.cos.common;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Base64;
import android.widget.EditText;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** The exact configured endpoint is authenticated together with the credential. */
public final class ApiVault {
    private static final String ALIAS = "chat.api.v1";
    private static final String BOX = "apiCiphertext", BOUND = "apiEndpoint";
    private ApiVault() {}

    private static synchronized SecretKey deviceKey(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        if (!create) throw new java.security.InvalidKeyException();
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return gen.generateKey();
    }

    static String seal(SecretKey key, String base, String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        cipher.updateAAD(base.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new java.security.InvalidAlgorithmParameterException();
        byte[] data = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] box = Arrays.copyOf(iv, iv.length + data.length);
        System.arraycopy(data, 0, box, iv.length, data.length);
        return Base64.encodeToString(box, Base64.NO_WRAP);
    }

    static String open(SecretKey key, String base, String box) throws Exception {
        byte[] bytes = Base64.decode(box, Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, bytes, 0, 12));
        cipher.updateAAD(base.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(bytes, 12, bytes.length - 12), StandardCharsets.UTF_8);
    }

    public static boolean save(SharedPreferences.Editor edit, String base, String value) {
        if (value.isEmpty()) {
            edit.remove("key").remove(BOX).remove(BOUND);
            return true;
        }
        try {
            SecretKey key = deviceKey(true);
            String box = seal(key, base, value);
            if (!value.equals(open(key, base, box))) return false;
            edit.putString(BOX, box).putString(BOUND, base).remove("key");
            return true;
        } catch (Exception unavailable) { return false; }
    }

    public static String read(SharedPreferences prefs, String base) {
        if (!base.equals(prefs.getString(BOUND, base))) return "";
        if (prefs.contains(BOX)) {
            try { return open(deviceKey(false), base, prefs.getString(BOX, "")); }
            catch (Exception unavailable) { return ""; }
        }
        String legacy = prefs.getString("key", "").trim();
        if (!legacy.isEmpty()) {
            SharedPreferences.Editor edit = prefs.edit();
            if (save(edit, base, legacy)) edit.apply();
            else if (!prefs.contains(BOUND)) prefs.edit().putString(BOUND, base).apply();
        }
        return legacy;
    }

    private static final String EXTRA="apiHeaderCiphertext";

    static String headers(SharedPreferences prefs,String base) {
        if (!prefs.contains(EXTRA) || !base.equals(prefs.getString(BOUND,base))) return "";
        try { return open(deviceKey(false),"headers\n"+base,prefs.getString(EXTRA,"")); }
        catch (Exception unavailable) { return ""; }
    }

    static boolean saveHeaders(SharedPreferences.Editor edit,String base,String value) {
        if (value.isEmpty()) { edit.remove(EXTRA); return true; }
        try {
            SecretKey key=deviceKey(true);
            String box=seal(key,"headers\n"+base,value);
            if (!value.equals(open(key,"headers\n"+base,box))) return false;
            edit.putString(EXTRA,box);
            return true;
        } catch (Exception unavailable) { return false; }
    }

    public static void bind(SharedPreferences prefs, EditText address, EditText key) {
        key.setSaveEnabled(false);
        key.setFreezesText(false);
        if (prefs.contains("key") && key.length() > 0)
            key.setError("系统密钥库暂不可用，旧密钥尚未加密。请稍后重新保存。");
        if (prefs.contains(BOX) && key.length() == 0)
            key.setError("密钥无法读取或地址已更改，请重新输入");
        address.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                if (key.length() == 0) return;
                key.setText("");
                key.setHint("地址已更改，请为新地址填写 API Key");
            }
        });
    }
}
