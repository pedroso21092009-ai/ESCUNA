package com.xyron.game.launcher;

import com.xyron.game.launcher.auth.NicknameField;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Resposta do backend B4 em POST /auth/oauth/exchange.
 * Etapa 2: o objeto só vive em memória. A persistência fica para a Etapa 3.
 * toString() NUNCA inclui os tokens, para que não vazem em logs por engano.
 */
public final class OAuthExchangeResult {

    public final String tokenType;
    public final String accessToken;
    public final String accessTokenExpiresAt;
    public final long expiresIn;
    public final String refreshToken;
    public final String refreshTokenExpiresAt;
    public final String provider;
    public final boolean isNewAccount;

    /** Nickname da conta, ou null. */
    public final String nickname;
    public final boolean nicknameKnown;

    private OAuthExchangeResult(String tokenType, String accessToken, String accessTokenExpiresAt,
                                long expiresIn, String refreshToken, String refreshTokenExpiresAt,
                                String provider, boolean isNewAccount, NicknameField nickname) {
        this.nickname = nickname.value;
        this.nicknameKnown = nickname.known;
        this.tokenType = tokenType;
        this.accessToken = accessToken;
        this.accessTokenExpiresAt = accessTokenExpiresAt;
        this.expiresIn = expiresIn;
        this.refreshToken = refreshToken;
        this.refreshTokenExpiresAt = refreshTokenExpiresAt;
        this.provider = provider;
        this.isNewAccount = isNewAccount;
    }

    /**
     * Lê e valida a resposta. Obrigatórios: tokenType "Bearer", accessToken e refreshToken
     * não vazios. Os demais campos são lidos com tolerância.
     *
     * @throws JSONException se a resposta não tiver o formato esperado
     */
    public static OAuthExchangeResult fromJson(JSONObject json) throws JSONException {
        if (json == null) {
            throw new JSONException("resposta vazia");
        }
        String tokenType = readString(json, "tokenType");
        String accessToken = readString(json, "accessToken");
        String refreshToken = readString(json, "refreshToken");

        if (!"bearer".equalsIgnoreCase(tokenType)) {
            throw new JSONException("tokenType inesperado");
        }
        if (accessToken.isEmpty() || refreshToken.isEmpty()) {
            throw new JSONException("token ausente");
        }

        return new OAuthExchangeResult(
                tokenType,
                accessToken,
                readString(json, "accessTokenExpiresAt"),
                json.optLong("expiresIn", 0L),
                refreshToken,
                readString(json, "refreshTokenExpiresAt"),
                readString(json, "provider"),
                json.optBoolean("isNewAccount", false),
                NicknameField.from(json));
    }

    // org.json devolve o texto "null" para valores JSON null; aqui isso vira string vazia.
    private static String readString(JSONObject json, String key) {
        if (json.isNull(key)) {
            return "";
        }
        return json.optString(key, "").trim();
    }

    @Override
    public String toString() {
        return "OAuthExchangeResult{provider=" + provider
                + ", isNewAccount=" + isNewAccount
                + ", tokens=[ocultos]}";
    }
}
