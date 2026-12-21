package com.xyron.game.launcher.auth;

/**
 * Tokens devolvidos pelas rotas de autenticação, já lidos do JSON.
 * Campos opcionais vêm como string vazia. toString() NUNCA inclui os tokens.
 */
public final class TokenPayload {

    public final String tokenType;
    public final String accessToken;
    public final String accessTokenExpiresAt;
    public final long expiresInSeconds;
    public final String refreshToken;
    public final String refreshTokenExpiresAt;

    /** Nickname da conta, ou null. */
    public final String nickname;
    /** true se a resposta trouxe o campo "nickname" (mesmo que null). */
    public final boolean nicknameKnown;

    /** Resposta sem o campo "nickname". */
    public TokenPayload(String tokenType, String accessToken, String accessTokenExpiresAt,
                        long expiresInSeconds, String refreshToken, String refreshTokenExpiresAt) {
        this(tokenType, accessToken, accessTokenExpiresAt, expiresInSeconds, refreshToken,
                refreshTokenExpiresAt, null, false);
    }

    public TokenPayload(String tokenType, String accessToken, String accessTokenExpiresAt,
                        long expiresInSeconds, String refreshToken, String refreshTokenExpiresAt,
                        String nickname, boolean nicknameKnown) {
        this.nickname = nickname;
        this.nicknameKnown = nicknameKnown;
        this.tokenType = nz(tokenType);
        this.accessToken = nz(accessToken);
        this.accessTokenExpiresAt = nz(accessTokenExpiresAt);
        this.expiresInSeconds = expiresInSeconds;
        this.refreshToken = nz(refreshToken);
        this.refreshTokenExpiresAt = nz(refreshTokenExpiresAt);
    }

    private static String nz(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public String toString() {
        return "TokenPayload{tokens=[ocultos]}";
    }
}
