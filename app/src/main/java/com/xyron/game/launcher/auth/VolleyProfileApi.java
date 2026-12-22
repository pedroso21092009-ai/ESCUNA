package com.xyron.game.launcher.auth;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.ParseError;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.toolbox.JsonObjectRequest;

import java.util.Collections;
import java.util.Map;

/** GET autenticado com Volley (assíncrono: não trava a tela). Nunca registra o token. */
final class VolleyProfileApi implements ProfileApi {

    private static final int TIMEOUT_MS = 15000;

    private final RequestQueue queue;
    private final VolleyAuthApi.BaseUrlProvider baseUrlProvider;

    VolleyProfileApi(RequestQueue queue, VolleyAuthApi.BaseUrlProvider baseUrlProvider) {
        this.queue = queue;
        this.baseUrlProvider = baseUrlProvider;
    }

    @Override
    public void get(String path, String accessToken, final Callback<Response> callback) {
        String baseUrl = baseUrlProvider.get();
        if (baseUrl == null) {
            callback.onResult(new Response(NOT_CONFIGURED, null));
            return;
        }
        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET, baseUrl + path, null,
                body -> callback.onResult(new Response(200, body)),
                error -> {
                    int status = error.networkResponse != null
                            ? error.networkResponse.statusCode
                            : (error instanceof ParseError ? 502 : NO_CONNECTION);
                    callback.onResult(new Response(status, null));
                }) {
            @Override
            public Map<String, String> getHeaders() {
                return Collections.singletonMap("Authorization", "Bearer " + accessToken);
            }
        };
        request.setShouldCache(false);
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        queue.add(request);
    }
}
