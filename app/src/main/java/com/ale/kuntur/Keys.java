package com.ale.kuntur;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Guarda las llaves de API cifradas con el almacén seguro del celular. La página nunca puede leerlas. */
final class Keys {
    private static final String ALIAS = "kuntur_keys";

    private Keys() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("kuntur_keys", Context.MODE_PRIVATE);
    }

    private static SecretKey secret() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.getKey(ALIAS, null) instanceof SecretKey) return (SecretKey) ks.getKey(ALIAS, null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }

    static boolean set(Context c, String who, String key) {
        try {
            if (key.isEmpty()) {
                prefs(c).edit().remove(who).apply();
                return true;
            }
            Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
            x.init(Cipher.ENCRYPT_MODE, secret());
            String iv = Base64.encodeToString(x.getIV(), Base64.NO_WRAP);
            String ct = Base64.encodeToString(x.doFinal(key.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            prefs(c).edit().putString(who, iv + ":" + ct).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String get(Context c, String who) {
        try {
            String[] p = prefs(c).getString(who, "").split(":");
            if (p.length != 2) return "";
            Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
            x.init(Cipher.DECRYPT_MODE, secret(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
            return new String(x.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
