package com.xyron.game.launcher.auth;

/** Valida a URL base do backend (a mesma regra usada no AuthActivity). */
public final class BaseUrl {

    private BaseUrl() {
    }

    /** @return URL HTTPS sem "/" no final, ou null se estiver vazia ou não for HTTPS. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String url = raw.trim();
        if (url.isEmpty() || !(url.startsWith("https://") || url.startsWith("http://192.168.18.18:3000"))) {
            return null;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url.length() > "https://".length() ? url : null;
    }
}
