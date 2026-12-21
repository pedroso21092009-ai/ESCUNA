package com.xyron.game.launcher.auth;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nickname separado por conta. A chave é o ID do usuário (claim "sub" do access token).
 * Sem ID, nada é lido nem salvo, para uma conta nunca receber o nick de outra.
 * Não depende de Android.
 */
public final class AccountNicknames {

    public interface Storage {
        String get(String key);

        void put(String key, String value);
    }

    private static final Pattern SUB = Pattern.compile("\"sub\"\\s*:\\s*\"([^\"\\\\]+)\"");
    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    private final Storage storage;

    public AccountNicknames(Storage storage) {
        this.storage = storage;
    }

    public String load(String userId) {
        if (userId == null) {
            return "";
        }
        String nickname = storage.get(userId);
        return nickname == null ? "" : nickname;
    }

    public void save(String userId, String nickname) {
        if (userId != null && nickname != null && !nickname.trim().isEmpty()) {
            storage.put(userId, nickname.trim());
        }
    }

    /**
     * Lê o "sub" do JWT só para escolher a chave local; a assinatura é conferida pelo backend.
     * Um token vencido serve, pois o ID não muda. Retorna null se não houver ID.
     */
    public static String userIdFrom(String accessToken) {
        if (accessToken == null) {
            return null;
        }
        String[] parts = accessToken.split("\\.");
        if (parts.length != 3) {
            return null;
        }
        // Base64URL feito à mão: java.util.Base64 só existe a partir do Android 8 (minSdk 21).
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < parts[1].length(); i++) {
            char c = parts[1].charAt(i);
            if (c == '=') {
                break;
            }
            int value = ALPHABET.indexOf(c);
            if (value < 0) {
                return null;
            }
            buffer = (buffer << 6) | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                bytes.write((buffer >> bits) & 0xFF);
            }
        }
        Matcher matcher = SUB.matcher(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        return matcher.find() ? matcher.group(1) : null;
    }
}
