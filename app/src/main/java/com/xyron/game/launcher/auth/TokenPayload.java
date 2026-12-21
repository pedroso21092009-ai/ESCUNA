package com.xyron.game.launcher.auth;

/**
 * Tokens devolvidos por POST /auth/refresh, já lidos do JSON.
 * Campos opcionais vêm como string vazia. toString() NUNCA inclui os tokens.
 */
public final class TokenPayload {

    public final String tokenType;
    public final String accessToken;
    public final String accessTokenExpiresAt;
    public final long expiresInSeconds;
    public final String refreshToken;
    public final String refreshTokenExpiresAt;

    public TokenPayload(String tokenType, String accessToken, String accessTokenExpiresAt,
                        long expiresInSeconds, String refreshToken, String refreshTokenExpiresAt) {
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
