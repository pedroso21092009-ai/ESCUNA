package com.xyron.game.launcher.util;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.content.pm.PackageInfoCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Consulta o version.json do ESCUNA e informa se existe uma versao nova do APK.
 * Nao baixa nem instala nada.
 */
public final class AppUpdateChecker {

    public static final String VERSION_URL =
            "https://raw.githubusercontent.com/pedroso21092009-ai/ESCUNA/main/version.json";

    private static final String TAG = "AppUpdateChecker";
    private static final int TIMEOUT_MS = 8000;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    public enum Status {
        /** Existe versao nova e os dados do APK estao completos. */
        UPDATE_AVAILABLE,
        /** A versao instalada ja e a mais recente. */
        UP_TO_DATE,
        /** Sem internet, timeout ou servidor com erro. */
        ERROR_CONNECTION,
        /** A resposta nao e um JSON valido. */
        ERROR_INVALID_JSON,
        /** JSON valido, mas faltam campos necessarios. */
        ERROR_INCOMPLETE_DATA
    }

    public static final class Result {
        public final Status status;
        public final int installedVersionCode;
        public final int remoteVersionCode;
        public final String versionName;
        public final String apkUrl;
        public final String sha256;
        public final boolean mandatory;
        public final List<String> changelog;
        public final String errorMessage;

        private Result(Status status, int installedVersionCode, int remoteVersionCode,
                       String versionName, String apkUrl, String sha256, boolean mandatory,
                       List<String> changelog, String errorMessage) {
            this.status = status;
            this.installedVersionCode = installedVersionCode;
            this.remoteVersionCode = remoteVersionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.sha256 = sha256;
            this.mandatory = mandatory;
            this.changelog = changelog;
            this.errorMessage = errorMessage;
        }

        static Result error(Status status, int installedVersionCode, String message) {
            return new Result(status, installedVersionCode, 0, "", "", "", false,
                    Collections.<String>emptyList(), message);
        }

        public boolean isUpdateAvailable() {
            return status == Status.UPDATE_AVAILABLE;
        }

        public boolean isError() {
            return status == Status.ERROR_CONNECTION
                    || status == Status.ERROR_INVALID_JSON
                    || status == Status.ERROR_INCOMPLETE_DATA;
        }
    }

    public interface Callback {
        /** Chamado sempre na thread principal. */
        void onResult(Result result);
    }

    private AppUpdateChecker() {
    }

    /** Verifica em segundo plano e devolve o resultado na thread principal. */
    public static void check(Context context, Callback callback) {
        final Context appContext = context.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Result result = checkBlocking(appContext);
                if (callback != null) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(result);
                        }
                    });
                }
            }
        }, "escuna-update-check").start();
    }

    /** Versao sincrona. Nao chamar na thread principal. Nunca lanca excecao. */
    public static Result checkBlocking(Context context) {
        int installed = getInstalledVersionCode(context);
        try {
            String body = download(VERSION_URL);
            return parse(body, installed);
        } catch (IOException e) {
            Log.w(TAG, "Falha de conexao ao consultar version.json", e);
            return Result.error(Status.ERROR_CONNECTION, installed,
                    "Nao foi possivel consultar atualizacoes.");
        } catch (Exception e) {
            Log.e(TAG, "Erro inesperado ao verificar atualizacao", e);
            return Result.error(Status.ERROR_INVALID_JSON, installed,
                    "Resposta de atualizacao invalida.");
        }
    }

    private static int getInstalledVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return (int) PackageInfoCompat.getLongVersionCode(info);
        } catch (Exception e) {
            Log.e(TAG, "Nao foi possivel ler o versionCode instalado", e);
            return 0;
        }
    }

    private static String download(String urlString) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setUseCaches(false);
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setRequestProperty("Accept", "application/json");

            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }

            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_RESPONSE_BYTES) {
                        throw new IOException("Resposta grande demais");
                    }
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Interpreta o JSON e compara as versoes. Visivel no pacote para testes. */
    static Result parse(String body, int installedVersionCode) {
        String text = body == null ? "" : body.trim();
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1).trim();
        }

        JSONObject json;
        try {
            json = new JSONObject(text);
        } catch (JSONException e) {
            return Result.error(Status.ERROR_INVALID_JSON, installedVersionCode,
                    "version.json nao e um JSON valido.");
        }

        int remoteCode = json.optInt("version_code", 0);
        if (remoteCode <= 0) {
            return Result.error(Status.ERROR_INCOMPLETE_DATA, installedVersionCode,
                    "version_code ausente ou invalido.");
        }

        String versionName = json.optString("version_name", "").trim();
        if (versionName.isEmpty()) {
            versionName = String.valueOf(remoteCode);
        }
        String apkUrl = json.optString("apk_url", "").trim();
        String sha256 = json.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
        boolean mandatory = json.optBoolean("mandatory", false);
        List<String> changelog = parseChangelog(json.opt("changelog"));

        if (remoteCode <= installedVersionCode) {
            return new Result(Status.UP_TO_DATE, installedVersionCode, remoteCode, versionName,
                    apkUrl, sha256, mandatory, changelog, null);
        }

        // Ha versao nova: so oferece se der para baixar e verificar o APK.
        if (!apkUrl.toLowerCase(Locale.ROOT).startsWith("https://")) {
            return Result.error(Status.ERROR_INCOMPLETE_DATA, installedVersionCode,
                    "apk_url ausente ou nao e https.");
        }
        if (!sha256.matches("[0-9a-f]{64}")) {
            return Result.error(Status.ERROR_INCOMPLETE_DATA, installedVersionCode,
                    "sha256 ausente ou invalido.");
        }

        return new Result(Status.UPDATE_AVAILABLE, installedVersionCode, remoteCode, versionName,
                apkUrl, sha256, mandatory, changelog, null);
    }

    private static List<String> parseChangelog(Object value) {
        List<String> items = new ArrayList<>();
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                String line = array.optString(i, "").trim();
                if (!line.isEmpty()) {
                    items.add(line);
                }
            }
        } else if (value instanceof String) {
            String line = ((String) value).trim();
            if (!line.isEmpty()) {
                items.add(line);
            }
        }
        return Collections.unmodifiableList(items);
    }
}
