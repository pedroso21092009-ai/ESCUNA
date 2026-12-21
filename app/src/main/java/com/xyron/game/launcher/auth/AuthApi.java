package com.xyron.game.launcher.auth;

/** Chamadas ao backend usadas pela sessão. A implementação real usa Volley (VolleyAuthApi). */
public interface AuthApi {

    /** POST /auth/refresh com {"refreshToken": "..."} */
    void refresh(String refreshToken, Callback<RefreshResponse> callback);

    /** POST /auth/logout com {"refreshToken": "..."}. true = o servidor confirmou. */
    void logout(String refreshToken, Callback<Boolean> callback);

    /** POST /auth/register com {"email","password"}. Só cria a conta: não devolve tokens. */
    void register(String email, String password, String nickname, Callback<EmailResponse> callback);

    /** POST /auth/login com {"email","password"}. */
    void login(String email, String password, Callback<EmailResponse> callback);

    /** Resposta crua de cadastro/login. A tradução para mensagens fica em EmailAuth. */
    final class EmailResponse {
        public static final int NOT_CONFIGURED = -2;
        public static final int NO_CONNECTION = -1;

        /** Código HTTP, ou NOT_CONFIGURED / NO_CONNECTION. */
        public final int status;
        /** Só no login com HTTP 200. */
        public final TokenPayload payload;

        public EmailResponse(int status, TokenPayload payload) {
            this.status = status;
            this.payload = payload;
        }

        @Override
        public String toString() {
            return "EmailResponse{status=" + status + ", tokens=[ocultos]}";
        }
    }

    final class RefreshResponse {
        public enum Kind {
            /** Tokens novos recebidos. */
            SUCCESS,
            /** O servidor recusou o refresh token (inválido, vencido ou revogado). */
            REJECTED,
            /** Rede fora, timeout, erro 5xx, 429 ou resposta ilegível. A sessão deve ser mantida. */
            TEMPORARY_FAILURE,
            /** URL do backend não configurada. */
            NOT_CONFIGURED
        }

        public final Kind kind;
        public final TokenPayload payload;

        private RefreshResponse(Kind kind, TokenPayload payload) {
            this.kind = kind;
            this.payload = payload;
        }

        public static RefreshResponse success(TokenPayload payload) {
            return new RefreshResponse(Kind.SUCCESS, payload);
        }

        public static RefreshResponse of(Kind kind) {
            return new RefreshResponse(kind, null);
        }

        /**
         * 400, 401, 403 e 422 = refresh token recusado.
         * Qualquer outro erro (408, 429, 5xx...) é temporário e NÃO apaga a sessão.
         */
        public static RefreshResponse fromHttpError(int statusCode) {
            if (statusCode == 400 || statusCode == 401 || statusCode == 403 || statusCode == 422) {
                return of(Kind.REJECTED);
            }
            return of(Kind.TEMPORARY_FAILURE);
        }
    }
}
