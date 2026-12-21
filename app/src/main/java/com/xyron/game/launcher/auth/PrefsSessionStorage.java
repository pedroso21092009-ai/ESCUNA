package com.xyron.game.launcher.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.io.IOException;

/**
 * Guarda o bloco JÁ CRIPTOGRAFADO num arquivo próprio de preferências
 * ("escuna_secure_session"), separado de "configlauncher", para que apagar a sessão
 * nunca toque nas configurações do launcher.
 */
public final class PrefsSessionStorage implements SessionStorage {

    private static final String PREFS_NAME = "escuna_secure_session";
    private static final String KEY_BLOB = "session_blob";

    private final SharedPreferences prefs;

    public PrefsSessionStorage(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public byte[] read() throws IOException {
        String encoded = prefs.getString(KEY_BLOB, null);
        if (encoded == null) {
            return null;
        }
        try {
            return Base64.decode(encoded, Base64.NO_WRAP);
        } catch (IllegalArgumentException e) {
            throw new IOException("dado salvo ilegível");
        }
    }

    @Override
    public boolean write(byte[] data) {
        // commit() (síncrono) para saber se a gravação realmente aconteceu.
        return prefs.edit()
                .putString(KEY_BLOB, Base64.encodeToString(data, Base64.NO_WRAP))
                .commit();
    }

    @Override
    public boolean clear() {
        return prefs.edit().remove(KEY_BLOB).commit();
    }
}
