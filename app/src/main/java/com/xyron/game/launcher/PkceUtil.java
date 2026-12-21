package com.xyron.game.launcher;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * Funções do PKCE (Proof Key for Code Exchange) usadas no login com Discord.
 * Compatível com minSdk 21 (usa android.util.Base64, não java.util.Base64).
 */
public final class PkceUtil {

    private static final SecureRandom RANDOM = new SecureRandom();

    private PkceUtil() {
    }

    /** codeVerifier: 48 bytes aleatórios -> 64 caracteres Base64URL (limite PKCE: 43 a 128). */
    public static String generateCodeVerifier() {
        return randomBase64Url(48);
    }

    /** clientState: 24 bytes aleatórios -> 32 caracteres Base64URL. */
    public static String generateClientState() {
        return randomBase64Url(24);
    }

    /** codeChallenge = Base64URL(SHA-256(codeVerifier)), sem padding "=". */
    public static String createCodeChallenge(String codeVerifier) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return base64Url(hash);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 existe em todo Android; se faltar, é melhor falhar do que enviar algo inseguro.
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }

    private static String randomBase64Url(int byteCount) {
        byte[] bytes = new byte[byteCount];
        RANDOM.nextBytes(bytes);
        return base64Url(bytes);
    }

    private static String base64Url(byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
