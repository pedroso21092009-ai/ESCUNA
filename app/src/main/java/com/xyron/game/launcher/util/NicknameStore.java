package com.xyron.game.launcher.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.xyron.game.launcher.auth.AccountNicknames;
import com.xyron.game.launcher.auth.AuthServices;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;

/** Liga o nick da conta logada ao SAMP/settings.ini, que é o arquivo lido pelo jogo. */
public final class NicknameStore {

    private final Context context;
    private final AccountNicknames nicknames;

    public NicknameStore(Context context) {
        this.context = context.getApplicationContext();
        final SharedPreferences prefs =
                this.context.getSharedPreferences("escuna_nicknames", Context.MODE_PRIVATE);
        this.nicknames = new AccountNicknames(new AccountNicknames.Storage() {
            @Override
            public String get(String key) {
                return prefs.getString(key, "");
            }

            @Override
            public void put(String key, String value) {
                prefs.edit().putString(key, value).apply();
            }
        });
    }

    /** Guarda o nick para a conta logada. */
    public void remember(String nickname) {
        nicknames.save(currentUserId(), nickname);
    }

    /**
     * Coloca no settings.ini o nome da conta ESCUNA, usado só para o cliente SA-MP conectar.
     * Não é o nome do personagem, que é escolhido dentro do jogo.
     * Funciona sem internet (lê a sessão salva). Sem nome de conta, retira o nome antigo.
     */
    public String loadIntoGame() {
        String saved = AuthServices.sessionManager(context).currentNickname();
        String nickname = saved == null ? "" : saved;
        writeToGame(nickname);
        return nickname;
    }

    private String currentUserId() {
        return AuthServices.sessionManager(context).currentUserId();
    }

    private void writeToGame(String nickname) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            return;
        }
        File file = new File(dir, "SAMP/settings.ini");
        try {
            if (!file.exists()) {
                if (nickname.isEmpty()) {
                    return;
                }
                File parent = file.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    return;
                }
                if (!file.createNewFile()) {
                    return;
                }
            }
            Wini wini = new Wini(file);
            String current = wini.get("client", "name");
            if (nickname.isEmpty()) {
                if (current == null) {
                    return;
                }
                wini.remove("client", "name");
            } else {
                if (nickname.equals(current)) {
                    return;
                }
                wini.put("client", "name", nickname);
            }
            wini.store();
        } catch (IOException e) {
            Log.e("NicknameStore", "Nao foi possivel atualizar o nick no settings.ini.", e);
        }
    }
}
