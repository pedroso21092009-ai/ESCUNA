package com.xyron.game.launcher.auth;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class ProfileInfo {

    public static final class Account {
        public final String id;
        public final String createdAt;

        private Account(String id, String createdAt) {
            this.id = id;
            this.createdAt = createdAt;
        }
    }

    public static final class Discord {
        public final boolean linked;
        public final String username;
        public final String email;
        public final boolean emailVerified;

        private Discord(boolean linked, String username, String email, boolean emailVerified) {
            this.linked = linked;
            this.username = username;
            this.email = email;
            this.emailVerified = emailVerified;
        }
    }

    private ProfileInfo() {
    }

    public static Account parseAccount(JSONObject json, TimeZone zone) {
        if (json == null || text(json, "id") == null) {
            return null;
        }
        return new Account(
                text(json, "id"),
                formatDate(text(json, "createdAt"), zone)
        );
    }

    public static Discord parseDiscord(JSONObject json) {
        JSONArray list = json == null ? null : json.optJSONArray("identities");
        if (list == null) {
            return null;
        }

        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && "discord".equals(item.optString("provider"))) {
                return new Discord(
                        true,
                        text(item, "displayName"),
                        text(item, "email"),
                        item.optBoolean("emailVerified", false)
                );
            }
        }
        return new Discord(false, null, null, false);
    }

    static String formatDate(String iso, TimeZone zone) {
        long millis = IsoTime.parse(iso);
        if (millis <= 0) {
            return null;
        }
        SimpleDateFormat format = new SimpleDateFormat("dd/MM/yyyy", new Locale("pt", "BR"));
        format.setTimeZone(zone);
        return format.format(new Date(millis));
    }

    private static String text(JSONObject json, String key) {
        if (json.isNull(key)) {
            return null;
        }
        String value = json.optString(key, "").trim();
        return value.isEmpty() ? null : value;
    }
}