package com.xyron.game.launcher.auth;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.ParseError;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.StringRequest;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Cadastro, login por e-mail, refresh e logout com Volley.
 * Sem repetição automática: o refresh token pode ser de uso único (rotação) e repetir o POST
 * poderia gastá-lo. Nenhum token vai para log.
 */
public final class VolleyAuthApi implements AuthApi {

    /** Devolve a URL HTTPS já validada (sem "/" no fim) ou null se não estiver configurada. */
    public interface BaseUrlProvider {
        String get();
    }

    private static final String REGISTER_PATH = "/auth/register";
    private static final String LOGIN_PATH = "/auth/login";
    private static final String REFRESH_PATH = "/auth/refresh";
    private static final String LOGOUT_PATH = "/auth/logout";
    private static final int TIMEOUT_MS = 15000;

    private final RequestQueue queue;
    private final BaseUrlProvider baseUrlProvider;

    public VolleyAuthApi(RequestQueue queue, BaseUrlProvider baseUrlProvider) {
        this.queue = queue;
        this.baseUrlProvider = baseUrlProvider;
    }

    @Override
    public void refresh(String refreshToken, final Callback<RefreshResponse> callback) {
        String baseUrl = baseUrlProvider.get();
        if (baseUrl == null) {
            callback.onResult(RefreshResponse.of(RefreshResponse.Kind.NOT_CONFIGURED));
            return;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("refreshToken", refreshToken);
        } catch (JSONException e) {
            callback.onResult(RefreshResponse.of(RefreshResponse.Kind.TEMPORARY_FAILURE));
            return;
        }

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST, baseUrl + REFRESH_PATH, body,
                response -> callback.onResult(parseRefresh(response)),
                error -> callback.onResult(classify(error)));
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }

    @Override
    public void logout(String refreshToken, final Callback<Boolean> callback) {
        String baseUrl = baseUrlProvider.get();
        if (baseUrl == null) {
            callback.onResult(false);
            return;
        }
        final byte[] body;
        try {
            body = new JSONObject().put("refreshToken", refreshToken)
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            callback.onResult(false);
            return;
        }

        // StringRequest aceita resposta vazia (204) e qualquer corpo em caso de sucesso.
        StringRequest request = new StringRequest(
                Request.Method.POST, baseUrl + LOGOUT_PATH,
                response -> callback.onResult(true),
                error -> {
                    // 401 = o servidor já não reconhece essa sessão: está encerrada do mesmo jeito.
                    boolean alreadyInvalid = error.networkResponse != null
                            && error.networkResponse.statusCode == 401;
                    callback.onResult(alreadyInvalid);
                }) {
            @Override
            public byte[] getBody() {
                return body;
            }

            @Override
            public String getBodyContentType() {
                return "application/json; charset=utf-8";
            }
        };
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }

    @Override
    public void register(String email, String password, Callback<EmailResponse> callback) {
        postCredentials(REGISTER_PATH, email, password, callback);
    }

    @Override
    public void login(String email, String password, Callback<EmailResponse> callback) {
        postCredentials(LOGIN_PATH, email, password, callback);
    }

    // Nunca registrar o corpo: ele contém a senha.
    private void postCredentials(String path, String email, String password,
                                 final Callback<EmailResponse> callback) {
        String baseUrl = baseUrlProvider.get();
        if (baseUrl == null) {
            callback.onResult(new EmailResponse(EmailResponse.NOT_CONFIGURED, null));
            return;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("email", email);
            body.put("password", password);
        } catch (JSONException e) {
            callback.onResult(new EmailResponse(EmailResponse.NO_CONNECTION, null));
            return;
        }

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST, baseUrl + path, body,
                response -> {
                    RefreshResponse parsed = parseRefresh(response);
                    boolean isLogin = LOGIN_PATH.equals(path);
                    // Cadastro: 201 sem tokens. Login: 200 com tokens (payload null = ilegível).
                    callback.onResult(new EmailResponse(isLogin ? 200 : 201, parsed.payload));
                },
                error -> callback.onResult(new EmailResponse(statusOf(error), null)));
        request.setShouldCache(false);
        // Sem repetição automática: não duplicar cadastro nem gastar o limite de tentativas.
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }

    private static int statusOf(VolleyError error) {
        if (error.networkResponse != null) {
            return error.networkResponse.statusCode;
        }
        // Resposta 2xx que não é JSON chega como ParseError, sem código: trata como erro do servidor.
        return error instanceof ParseError ? 502 : EmailResponse.NO_CONNECTION;
    }

    // ---------------------------------------------------------------- leitura das respostas

    private static RefreshResponse parseRefresh(JSONObject json) {
        String accessToken = readString(json, "accessToken");
        if (accessToken.isEmpty()) {
            // Resposta 2xx sem token: formato inesperado. Não é motivo para apagar a sessão.
            return RefreshResponse.of(RefreshResponse.Kind.TEMPORARY_FAILURE);
        }
        return RefreshResponse.success(new TokenPayload(
                readString(json, "tokenType"),
                accessToken,
                readString(json, "accessTokenExpiresAt"),
                json.optLong("expiresIn", 0L),
                readString(json, "refreshToken"),
                readString(json, "refreshTokenExpiresAt")));
    }

    private static RefreshResponse classify(VolleyError error) {
        if (error instanceof ParseError || error.networkResponse == null) {
            return RefreshResponse.of(RefreshResponse.Kind.TEMPORARY_FAILURE);
        }
        return RefreshResponse.fromHttpError(error.networkResponse.statusCode);
    }

    // org.json devolve o texto "null" para valores JSON null; aqui isso vira string vazia.
    private static String readString(JSONObject json, String key) {
        if (json.isNull(key)) {
            return "";
        }
        return json.optString(key, "").trim();
    }
}
