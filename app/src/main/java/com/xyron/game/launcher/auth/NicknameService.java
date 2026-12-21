package com.xyron.game.launcher.auth;

import java.util.regex.Pattern;

/**
 * Define o nickname permanente da conta. NÃ£o depende de Android nem de telas.
 * SÃ³ devolve SUCCESS depois que o backend confirma e a sessÃ£o Ã© gravada.
 */
public final class NicknameService {

    public enum AccountNicknameStatus {
        EXISTING,
        NEEDS_NICKNAME,
        SESSION_EXPIRED,
        NO_CONNECTION,
        SERVER_ERROR,
        NOT_CONFIGURED,
        STORAGE_ERROR,
        CANCELLED,
        BUSY
    }

    public static final class AccountNicknameResult {
        public final AccountNicknameStatus status;
        public final String nickname;

        private AccountNicknameResult(AccountNicknameStatus status, String nickname) {
            this.status = status;
            this.nickname = nickname;
        }
    }
    public enum Status {
        SUCCESS,
        /** Formato recusado (no aparelho ou pelo backend). */
        INVALID,
        /** HTTP 409. */
        TAKEN,
        /** A sessÃ£o jÃ¡ tem nickname, que nÃ£o pode ser trocado. */
        ALREADY_SET,
        /** Sem sessÃ£o, ou o refresh token foi recusado: Ã© preciso entrar de novo. */
        SESSION_EXPIRED,
        /** O backend respondeu 401 mesmo com o token recÃ©m-renovado. A sessÃ£o foi mantida. */
        UNAUTHORIZED,
        ACCOUNT_UNAVAILABLE,
        TOO_MANY_REQUESTS,
        NO_CONNECTION,
        SERVER_ERROR,
        NOT_CONFIGURED,
        /** O backend confirmou, mas nÃ£o foi possÃ­vel gravar no aparelho. */
        STORAGE_ERROR,
        /** Houve logout ou novo login durante o pedido. */
        CANCELLED,
        /** JÃ¡ existe um pedido em andamento. */
        BUSY
    }

    public static final class Result {
        public final Status status;
        /** Mensagem pronta, em portuguÃªs. */
        public final String message;
        /** Preenchido em SUCCESS, STORAGE_ERROR e ALREADY_SET. */
        public final String nickname;

        private Result(Status status, String nickname) {
            this.status = status;
            this.nickname = nickname;
            this.message = messageFor(status);
        }

        public boolean isSuccess() {
            return status == Status.SUCCESS;
        }
    }

    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_]{3,20}");

    private final SessionManager sessions;
    private final NicknameApi api;
    private boolean inProgress = false;

    public NicknameService(SessionManager sessions, NicknameApi api) {
        this.sessions = sessions;
        this.api = api;
    }

    public static boolean isValidFormat(String nickname) {
        return nickname != null && FORMAT.matcher(nickname).matches();
    }

    /** Consulta o estado permanente do nickname diretamente no backend. */
    public void checkAccountNickname(Callback<AccountNicknameResult> callback) {
        synchronized (this) {
            if (inProgress) {
                callback.onResult(new AccountNicknameResult(AccountNicknameStatus.BUSY, null));
                return;
            }
            inProgress = true;
        }
        long generation = sessions.sessionGeneration();
        sessions.getValidAccessToken(token ->
                checkWithToken(generation, token, true, callback));
    }

    private void checkWithToken(long generation, SessionManager.TokenResult token,
                                boolean mayRefresh,
                                Callback<AccountNicknameResult> callback) {
        if (!token.isOk()) {
            finishCheck(callback, accountStatusFromSession(token.status), null);
            return;
        }
        if (generation != sessions.sessionGeneration()) {
            finishCheck(callback, AccountNicknameStatus.CANCELLED, null);
            return;
        }

        api.getNickname(token.accessToken, response -> {
            if (generation != sessions.sessionGeneration()) {
                finishCheck(callback, AccountNicknameStatus.CANCELLED, null);
            } else if (response.status == 401 && mayRefresh) {
                sessions.forceRefresh(renewed ->
                        checkWithToken(generation, renewed, false, callback));
            } else if (response.status == 200 && response.known) {
                SessionManager.Status saved =
                        sessions.confirmNickname(generation, response.nickname);
                if (saved != SessionManager.Status.OK) {
                    finishCheck(callback, accountStatusFromSession(saved), null);
                } else if (response.nickname == null) {
                    finishCheck(callback, AccountNicknameStatus.NEEDS_NICKNAME, null);
                } else {
                    finishCheck(callback, AccountNicknameStatus.EXISTING, response.nickname);
                }
            } else {
                finishCheck(callback, accountStatusFromHttp(response.status), null);
            }
        });
    }

    private void finishCheck(Callback<AccountNicknameResult> callback,
                             AccountNicknameStatus status, String nickname) {
        synchronized (this) {
            inProgress = false;
        }
        callback.onResult(new AccountNicknameResult(status, nickname));
    }

    private static AccountNicknameStatus accountStatusFromSession(SessionManager.Status status) {
        switch (status) {
            case NO_SESSION:
            case SESSION_EXPIRED:
                return AccountNicknameStatus.SESSION_EXPIRED;
            case NOT_CONFIGURED:
                return AccountNicknameStatus.NOT_CONFIGURED;
            case STORAGE_ERROR:
                return AccountNicknameStatus.STORAGE_ERROR;
            case CANCELLED:
                return AccountNicknameStatus.CANCELLED;
            default:
                return AccountNicknameStatus.NO_CONNECTION;
        }
    }

    private static AccountNicknameStatus accountStatusFromHttp(int status) {
        switch (status) {
            case NicknameApi.Response.NOT_CONFIGURED:
                return AccountNicknameStatus.NOT_CONFIGURED;
            case NicknameApi.Response.NO_CONNECTION:
                return AccountNicknameStatus.NO_CONNECTION;
            case 401:
                return AccountNicknameStatus.SESSION_EXPIRED;
            case 403:
                return AccountNicknameStatus.SERVER_ERROR;
            default:
                return AccountNicknameStatus.SERVER_ERROR;
        }
    }
    public void setNickname(String requested, Callback<Result> callback) {
        String nickname = requested == null ? "" : requested.trim();
        if (!isValidFormat(nickname)) {
            callback.onResult(new Result(Status.INVALID, null));
            return;
        }
        String current = sessions.currentNickname();
        if (current != null) {
            callback.onResult(new Result(Status.ALREADY_SET, current));
            return;
        }
        if (!sessions.isNicknameKnown()) {
            callback.onResult(new Result(Status.SERVER_ERROR, null));
            return;
        }
        synchronized (this) {
            if (inProgress) {
                callback.onResult(new Result(Status.BUSY, null));
                return;
            }
            inProgress = true;
        }
        long generation = sessions.sessionGeneration();
        sessions.getValidAccessToken(token -> send(generation, nickname, token, true, callback));
    }

    private void send(long generation, String nickname, SessionManager.TokenResult token,
                      boolean mayRefresh, Callback<Result> callback) {
        if (!token.isOk()) {
            finish(callback, fromSession(token.status), null);
            return;
        }
        // Nunca envia o nickname escolhido por uma conta usando o token de outra.
        if (generation != sessions.sessionGeneration()) {
            finish(callback, Status.CANCELLED, null);
            return;
        }
        api.setNickname(token.accessToken, nickname, response -> {
            if (generation != sessions.sessionGeneration()) {
                finish(callback, Status.CANCELLED, null);
            } else if (response.status == 401 && mayRefresh) {
                // Renova e repete uma Ãºnica vez: o 401 garante que nada foi gravado.
                sessions.forceRefresh(
                        renewed -> send(generation, nickname, renewed, false, callback));
            } else if (response.status == 200 || response.status == 201) {
                confirm(generation, response.nickname, callback);
            } else if (response.status == 409
                    && "nickname_taken".equals(response.errorCode)) {
                finish(callback, Status.TAKEN, null);
            } else if (response.status == 409
                    && "nickname_already_set".equals(response.errorCode)) {
                // A tela consultará GET /accounts/me para confirmar o nickname real.
                finish(callback, Status.ALREADY_SET, null);
            } else {
                finish(callback, fromHttp(response.status), null);
            }
        });
    }

    private void confirm(long generation, String confirmed, Callback<Result> callback) {
        if (confirmed == null) {
            // 2xx sem o nickname: sem confirmaÃ§Ã£o, nÃ£o hÃ¡ sucesso.
            finish(callback, Status.SERVER_ERROR, null);
            return;
        }
        SessionManager.Status saved = sessions.confirmNickname(generation, confirmed);
        Status status = saved == SessionManager.Status.OK ? Status.SUCCESS : fromSession(saved);
        finish(callback, status, confirmed);
    }

    private void finish(Callback<Result> callback, Status status, String nickname) {
        synchronized (this) {
            inProgress = false;
        }
        callback.onResult(new Result(status, nickname));
    }

    private static Status fromSession(SessionManager.Status status) {
        switch (status) {
            case NO_SESSION:
            case SESSION_EXPIRED:
                return Status.SESSION_EXPIRED;
            case NOT_CONFIGURED:
                return Status.NOT_CONFIGURED;
            case STORAGE_ERROR:
                return Status.STORAGE_ERROR;
            case CANCELLED:
                return Status.CANCELLED;
            default:
                return Status.NO_CONNECTION;
        }
    }

    private static Status fromHttp(int status) {
        switch (status) {
            case NicknameApi.Response.NOT_CONFIGURED:
                return Status.NOT_CONFIGURED;
            case NicknameApi.Response.NO_CONNECTION:
                return Status.NO_CONNECTION;
            case 400:
            case 422:
                return Status.INVALID;
            case 401:
                return Status.UNAUTHORIZED;
            case 403:
                return Status.ACCOUNT_UNAVAILABLE;
            case 409:
                return Status.SERVER_ERROR;
            case 429:
                return Status.TOO_MANY_REQUESTS;
            default:
                return Status.SERVER_ERROR;
        }
    }

    private static String messageFor(Status status) {
        switch (status) {
            case SUCCESS:
                return "Nickname definido!";
            case INVALID:
                return "Nickname invÃ¡lido: use 3 a 20 letras sem acento, nÃºmeros ou _.";
            case TAKEN:
                return "NÃ£o foi possÃ­vel usar este nickname: ele jÃ¡ estÃ¡ em uso "
                        + "ou sua conta jÃ¡ tem um.";
            case ALREADY_SET:
                return "Sua conta jÃ¡ tem um nickname, e ele nÃ£o pode ser trocado.";
            case SESSION_EXPIRED:
                return "Sua sessÃ£o expirou. Entre novamente.";
            case UNAUTHORIZED:
                return "O servidor nÃ£o aceitou sua sessÃ£o. Saia da conta e entre novamente.";
            case ACCOUNT_UNAVAILABLE:
                return "Esta conta estÃ¡ indisponÃ­vel.";
            case TOO_MANY_REQUESTS:
                return "Muitas tentativas. Aguarde alguns minutos e tente novamente.";
            case NO_CONNECTION:
                return "NÃ£o foi possÃ­vel conectar ao servidor ESCUNA. Tente novamente.";
            case NOT_CONFIGURED:
                return "O servidor ESCUNA ainda nÃ£o foi configurado.";
            case STORAGE_ERROR:
                return "O nickname foi registrado, mas nÃ£o foi possÃ­vel salvÃ¡-lo neste aparelho.";
            case CANCELLED:
                return "A conta mudou durante o pedido. Tente novamente.";
            case BUSY:
                return "Aguarde, jÃ¡ estamos enviando seus dados.";
            default:
                return "O servidor ESCUNA estÃ¡ com problemas. Tente novamente em instantes.";
        }
    }
}
