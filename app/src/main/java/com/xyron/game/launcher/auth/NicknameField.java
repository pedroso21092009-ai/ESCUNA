package com.xyron.game.launcher.auth;

import org.json.JSONObject;

/**
 * Lê o campo "nickname" (primeiro nível) das respostas do backend.
 * Diferencia "campo ausente" (não sabemos) de "nickname": null (conta sem nickname).
 */
public final class NicknameField {

    /** true se a resposta informou o nickname, mesmo que seja null. */
    public final boolean known;
    /** O nickname, ou null. */
    public final String value;

    private NicknameField(boolean known, String value) {
        this.known = known;
        this.value = value;
    }

    public static NicknameField from(JSONObject json) {
        if (json == null || !json.has("nickname")) {
            return new NicknameField(false, null);
        }
        if (json.isNull("nickname")) {
            return new NicknameField(true, null);
        }
        Object raw = json.opt("nickname");
        if (!(raw instanceof String) || ((String) raw).trim().isEmpty()) {
            return new NicknameField(false, null); // formato inesperado: não conclui nada
        }
        return new NicknameField(true, ((String) raw).trim());
    }
}
