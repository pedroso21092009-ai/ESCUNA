package com.xyron.game.launcher.auth;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Sessão do jogador no dispositivo. Imutável.
 * Datas de expiração em milissegundos (0 = desconhecida).
 * toString() NUNCA inclui os tokens.
 */
public final class AuthSession {

    private static final int FORMAT_VERSION = 1;
    private static final int MAX_FIELD_BYTES = 16 * 1024;

    public final String tokenType;
    public final String accessToken;
    public final String refreshToken;
    public final long accessTokenExpiresAtMillis;
    public final long refreshTokenExpiresAtMillis;

    public AuthSession(String tokenType, String accessToken, String refreshToken,
                       long accessTokenExpiresAtMillis, long refreshTokenExpiresAtMillis) {
        if (accessToken == null || accessToken.isEmpty()
                || refreshToken == null || refreshToken.isEmpty()) {
            throw new IllegalArgumentException("token ausente");
        }
        this.tokenType = tokenType == null || tokenType.isEmpty() ? "Bearer" : tokenType;
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.accessTokenExpiresAtMillis = accessTokenExpiresAtMillis;
        this.refreshTokenExpiresAtMillis = refreshTokenExpiresAtMillis;
    }

    /**
     * Cria a sessão a partir da resposta de /auth/oauth/exchange.
     * A validade do access token prefere "expiresIn" (relativo, imune a relógio errado no celular);
     * se não vier, usa a data ISO.
     */
    public static AuthSession fromTokens(String tokenType, String accessToken,
                                         String accessTokenExpiresAtIso, long expiresInSeconds,
                                         String refreshToken, String refreshTokenExpiresAtIso,
                                         long nowMillis) {
        return new AuthSession(tokenType, accessToken, refreshToken,
                accessExpiry(expiresInSeconds, accessTokenExpiresAtIso, nowMillis),
                IsoTime.parse(refreshTokenExpiresAtIso));
    }

    /**
     * Sessão renovada. Se o backend não devolver novo refresh token, mantém o antigo
     * (e a validade antiga dele).
     */
    public static AuthSession fromRefresh(AuthSession previous, TokenPayload payload, long nowMillis) {
        boolean rotated = !payload.refreshToken.isEmpty();
        String refresh = rotated ? payload.refreshToken : previous.refreshToken;
        long parsedRefreshExpiry = IsoTime.parse(payload.refreshTokenExpiresAt);
        long refreshExpiry = parsedRefreshExpiry > 0
                ? parsedRefreshExpiry
                : (rotated ? 0L : previous.refreshTokenExpiresAtMillis);
        String type = payload.tokenType.isEmpty() ? previous.tokenType : payload.tokenType;
        return new AuthSession(type, payload.accessToken, refresh,
                accessExpiry(payload.expiresInSeconds, payload.accessTokenExpiresAt, nowMillis),
                refreshExpiry);
    }

    private static long accessExpiry(long expiresInSeconds, String iso, long nowMillis) {
        if (expiresInSeconds > 0) {
            return nowMillis + expiresInSeconds * 1000L;
        }
        return IsoTime.parse(iso);
    }

    /** Access token ainda utilizável (com margem de segurança). Validade desconhecida = não. */
    public boolean isAccessTokenValid(long nowMillis, long skewMillis) {
        return accessTokenExpiresAtMillis > 0 && nowMillis + skewMillis < accessTokenExpiresAtMillis;
    }

    /** Refresh token sabidamente vencido. Validade desconhecida = não vencido. */
    public boolean isRefreshTokenExpired(long nowMillis) {
        return refreshTokenExpiresAtMillis > 0 && nowMillis >= refreshTokenExpiresAtMillis;
    }

    // ------------------------------------------------------------------ serialização

    public byte[] toBytes() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(FORMAT_VERSION);
        writeString(out, tokenType);
        writeString(out, accessToken);
        writeString(out, refreshToken);
        out.writeLong(accessTokenExpiresAtMillis);
        out.writeLong(refreshTokenExpiresAtMillis);
        out.flush();
        return bytes.toByteArray();
    }

    public static AuthSession fromBytes(byte[] data) throws IOException {
        if (data == null) {
            throw new IOException("sem dados");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readInt() != FORMAT_VERSION) {
            throw new IOException("versão desconhecida");
        }
        String type = readString(in);
        String access = readString(in);
        String refresh = readString(in);
        long accessExpiry = in.readLong();
        long refreshExpiry = in.readLong();
        try {
            return new AuthSession(type, access, refresh, accessExpiry, refreshExpiry);
        } catch (IllegalArgumentException e) {
            throw new IOException("sessão inválida");
        }
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] raw = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(raw.length);
        out.write(raw);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_FIELD_BYTES) {
            throw new IOException("campo inválido");
        }
        byte[] raw = new byte[length];
        in.readFully(raw);
        return new String(raw, StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return "AuthSession{tokenType=" + tokenType + ", tokens=[ocultos]}";
    }
}
