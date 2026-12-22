package com.xyron.game.launcher.auth;

import org.json.JSONObject;

/**
 * Busca os dados do perfil com a sessão atual. Se o backend responder 401, renova o token e tenta
 * mais uma única vez. Uma resposta que chegue depois de logout ou troca de conta é descartada.
 */
public final class ProfileService {

    public static final String ACCOUNT_PATH = "/accounts/me";
    public static final String IDENTITIES_PATH = "/accounts/me/identities";

    public enum Status {
        OK, SESSION_EXPIRED, NO_CONNECTION, TOO_MANY_REQUESTS, SERVER_ERROR, NOT_CONFIGURED, CANCELLED
    }

    public static final class Result {
        public final Status status;
        /** Só quando status == OK. */
        public final JSONObject body;

        private Result(Status status, JSONObject body) {
            this.status = status;
            this.body = body;
        }
    }

    private final SessionManager sessions;
    private final ProfileApi api;

    public ProfileService(SessionManager sessions, ProfileApi api) {
        this.sessions = sessions;
        this.api = api;
    }

    public void fetch(String path, Callback<Result> callback) {
        long generation = sessions.sessionGeneration();
        sessions.getValidAccessToken(token -> send(path, generation, token, true, callback));
    }

    private void send(String path, long generation, SessionManager.TokenResult token,
                      boolean mayRefresh, Callback<Result> callback) {
        if (generation != sessions.sessionGeneration()) {
            fail(callback, token.status == SessionManager.Status.SESSION_EXPIRED
                    ? Status.SESSION_EXPIRED : Status.CANCELLED);
            return;
        }
        if (!token.isOk()) {
            fail(callback, fromSession(token.status));
            return;
        }
        api.get(path, token.accessToken, response -> {
            if (generation != sessions.sessionGeneration()) {
                fail(callback, Status.CANCELLED);
            } else if (response.status == 401 && mayRefresh) {
                sessions.forceRefresh(renewed -> send(path, generation, renewed, false, callback));
            } else if (response.status == 200 && response.body != null) {
                callback.onResult(new Result(Status.OK, response.body));
            } else {
                fail(callback, fromHttp(response.status));
            }
        });
    }

    private static void fail(Callback<Result> callback, Status status) {
        callback.onResult(new Result(status, null));
    }

    private static Status fromSession(SessionManager.Status status) {
        switch (status) {
            case NO_SESSION:
            case SESSION_EXPIRED:
                return Status.SESSION_EXPIRED;
            case NOT_CONFIGURED:
                return Status.NOT_CONFIGURED;
            case CANCELLED:
                return Status.CANCELLED;
            case STORAGE_ERROR:
                return Status.SERVER_ERROR;
            default:
                return Status.NO_CONNECTION;
        }
    }

    private static Status fromHttp(int status) {
        switch (status) {
            case ProfileApi.NOT_CONFIGURED:
                return Status.NOT_CONFIGURED;
            case ProfileApi.NO_CONNECTION:
                return Status.NO_CONNECTION;
            case 401:
                return Status.SESSION_EXPIRED;
            case 429:
                return Status.TOO_MANY_REQUESTS;
            default:
                return Status.SERVER_ERROR;
        }
    }
}
