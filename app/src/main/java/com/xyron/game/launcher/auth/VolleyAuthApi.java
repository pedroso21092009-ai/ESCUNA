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
import java.util.Collections;
import java.util.Map;

/**
 * Cadastro, login por e-mail, refresh, logout e nickname com Volley.
 * Sem repetiÃ§Ã£o automÃ¡tica: o refresh token pode ser de uso Ãºnico (rotaÃ§Ã£o) e repetir o POST
 * poderia gastÃ¡-lo. Nenhum token vai para log.
 */
public final class VolleyAuthApi implements AuthApi, NicknameApi {

    /** Devolve a URL HTTPS jÃ¡ validada (sem "/" no fim) ou null se nÃ£o estiver configurada. */
    public interface BaseUrlProvider {
        String get();
    }

    private static final String REGISTER_PATH = "/auth/register";
    private static final String LOGIN_PATH = "/auth/login";
    private static final String REFRESH_PATH = "/auth/refresh";
    private static final String LOGOUT_PATH = "/auth/logout";
    private static final String NICKNAME_PATH = "/accounts/me/nickname";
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
                    // 401 = o servidor jÃ¡ nÃ£o reconhece essa sessÃ£o: estÃ¡ encerrada do mesmo jeito.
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
    public void register(String email, String password, String nickname, Callback<EmailResponse> callback) {
        postCredentials(REGISTER_PATH, email, password, nickname, callback);
    }

    @Override
    public void login(String email, String password, Callback<EmailResponse> callback) {
        postCredentials(LOGIN_PATH, email, password, null, callback);
    }

    // Nunca registrar o corpo: ele contÃ©m a senha.
    private void postCredentials(String path, String email, String password, String nickname,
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
            if (REGISTER_PATH.equals(path)) {
                body.put("nickname", nickname);
            }
        } catch (JSONException e) {
            callback.onResult(new EmailResponse(EmailResponse.NO_CONNECTION, null));
            return;
        }

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST, baseUrl + path, body,
                response -> {
                    RefreshResponse parsed = parseRefresh(response);
                    boolean isLogin = LOGIN_PATH.equals(path);
                    // Cadastro: 201 sem tokens. Login: 200 com tokens (payload null = ilegÃ­vel).
                    callback.onResult(new EmailResponse(isLogin ? 200 : 201, parsed.payload));
                },
                error -> callback.onResult(new EmailResponse(statusOf(error), null)));
        request.setShouldCache(false);
        // Sem repetiÃ§Ã£o automÃ¡tica: nÃ£o duplicar cadastro nem gastar o limite de tentativas.
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }

    // Nunca registrar os cabeÃ§alhos: eles contÃªm o access token.
    @Override
    public void setNickname(String accessToken, String nickname,
                            final Callback<NicknameApi.Response> callback) {
        String baseUrl = baseUrlProvider.get();
        if (baseUrl == null) {
            callback.onResult(new NicknameApi.Response(NicknameApi.Response.NOT_CONFIGURED, null));
            return;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("nickname", nickname);
        } catch (JSONException e) {
            callback.onResult(new NicknameApi.Response(NicknameApi.Response.NO_CONNECTION, null));
            return;
        }

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST, baseUrl + NICKNAME_PATH, body,
                response -> callback.onResult(
                        new NicknameApi.Response(200, NicknameField.from(response).value)),
                error -> callback.onResult(new NicknameApi.Response(statusOf(error), null, false, errorCodeOf(error)))) {
            @Override
            public Map<String, String> getHeaders() {
                return Collections.singletonMap("Authorization", "Bearer " + accessToken);
            }
        };
        request.setShouldCache(false);
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }

    /** Consulta o nickname permanente diretamente no backend. */
    @Override
    public void getNickname(String accessToken, final Callback<NicknameApi.Response> callback) {
        String baseUrl = baseUrlProvider.get();
        if (baseUrl == null) {
            callback.onResult(new NicknameApi.Response(NicknameApi.Response.NOT_CONFIGURED, null, false));
            return;
        }

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET, baseUrl + "/accounts/me", null,
                response -> {
                    NicknameField field = NicknameField.from(response);
                    callback.onResult(new NicknameApi.Response(200, field.value, field.known));
                },
                error -> callback.onResult(
                        new NicknameApi.Response(statusOf(error), null, false))) {
            @Override
            public Map<String, String> getHeaders() {
                return Collections.singletonMap("Authorization", "Bearer " + accessToken);
            }
        };
        request.setShouldCache(false);
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }
    private static String errorCodeOf(VolleyError error) {
        if (error == null || error.networkResponse == null
                || error.networkResponse.data == null) {
            return null;
        }

        try {
            String body = new String(
                    error.networkResponse.data, StandardCharsets.UTF_8);
            return new JSONObject(body).optString("error", null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int statusOf(VolleyError error) {
        if (error.networkResponse != null) {
            return error.networkResponse.statusCode;
        }
        // Resposta 2xx que nÃ£o Ã© JSON chega como ParseError, sem cÃ³digo: trata como erro do servidor.
        return error instanceof ParseError ? 502 : EmailResponse.NO_CONNECTION;
    }

    // ---------------------------------------------------------------- leitura das respostas

    private static RefreshResponse parseRefresh(JSONObject json) {
        String accessToken = readString(json, "accessToken");
        if (accessToken.isEmpty()) {
            // Resposta 2xx sem token: formato inesperado. NÃ£o Ã© motivo para apagar a sessÃ£o.
            return RefreshResponse.of(RefreshResponse.Kind.TEMPORARY_FAILURE);
        }
        NicknameField nickname = NicknameField.from(json);
        return RefreshResponse.success(new TokenPayload(
                readString(json, "tokenType"),
                accessToken,
                readString(json, "accessTokenExpiresAt"),
                json.optLong("expiresIn", 0L),
                readString(json, "refreshToken"),
                readString(json, "refreshTokenExpiresAt"),
                nickname.value,
                nickname.known));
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
