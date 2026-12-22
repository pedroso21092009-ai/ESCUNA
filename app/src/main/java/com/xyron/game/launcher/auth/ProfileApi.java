package com.xyron.game.launcher.auth;

import org.json.JSONObject;

/** Consulta autenticada (GET) ao backend. A implementação real usa Volley. */
public interface ProfileApi {

    int NOT_CONFIGURED = -2;
    int NO_CONNECTION = -1;

    void get(String path, String accessToken, Callback<Response> callback);

    final class Response {
        /** Código HTTP, ou NOT_CONFIGURED / NO_CONNECTION. */
        public final int status;
        /** Só em caso de sucesso. */
        public final JSONObject body;

        public Response(int status, JSONObject body) {
            this.status = status;
            this.body = body;
        }
    }
}
