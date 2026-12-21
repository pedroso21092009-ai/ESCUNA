package com.xyron.game.launcher.auth;

/** Chamadas de nickname ao backend. */
public interface NicknameApi {

    /** GET /accounts/me com Authorization: Bearer. */
    void getNickname(String accessToken, Callback<Response> callback);

    /** POST /accounts/me/nickname com {"nickname": "..."} e Authorization: Bearer. */
    void setNickname(String accessToken, String nickname, Callback<Response> callback);

    final class Response {
        public static final int NOT_CONFIGURED = -2;
        public static final int NO_CONNECTION = -1;

        /** Código HTTP, ou NOT_CONFIGURED / NO_CONNECTION. */
        public final int status;

        /** Nickname devolvido pelo backend; null pode significar que ainda não foi definido. */
        public final String nickname;

        /** true somente quando o backend confirmou que o campo nickname foi recebido. */
        public final boolean known;

        /** Código textual enviado pelo backend em respostas de erro. */
        public final String errorCode;

        public Response(int status, String nickname) {
            this(status, nickname, status >= 200 && status < 300, null);
        }

        public Response(int status, String nickname, boolean known) {
            this(status, nickname, known, null);
        }

        public Response(int status, String nickname, boolean known, String errorCode) {
            this.status = status;
            this.nickname = nickname;
            this.known = known;
            this.errorCode = errorCode;
        }
    }
}
