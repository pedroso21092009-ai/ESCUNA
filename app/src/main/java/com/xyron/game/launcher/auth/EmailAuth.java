package com.xyron.game.launcher.auth;

/**
 * Regras do cadastro e do login por e-mail e senha, sem depender de telas.
 * A tela só precisa chamar register()/login() e mostrar Result.message.
 * A senha não é guardada, registrada em log nem salva no aparelho.
 */
public final class EmailAuth {

    /** Onde a sessão é salva. Na prática: SessionManager.saveSession (criptografado). */
    public interface SessionSaver {
        boolean save(AuthSession session);
    }

    public static final class Result {
        public final boolean success;
        /** Mensagem pronta, em português. */
        public final String message;

        private Result(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    private final AuthApi api;
    private final SessionSaver saver;
    private final SessionManager.Clock clock;
    private boolean inProgress = false;

    public EmailAuth(AuthApi api, SessionSaver saver, SessionManager.Clock clock) {
        this.api = api;
        this.saver = saver;
        this.clock = clock;
    }

    public void register(String email, String password, String nickname, final Callback<Result> callback) {
        if (nickname == null || !nickname.trim().matches("[A-Za-z0-9_]{3,20}")) {
            callback.onResult(fail("Use um nickname de 3 a 20 caracteres: letras sem acento, números ou _."));
            return;
        }
        if (!canStart(email, password, callback)) {
            return;
        }
        api.register(email.trim(), password, nickname.trim(), new Callback<AuthApi.EmailResponse>() {
            @Override
            public void onResult(AuthApi.EmailResponse response) {
                inProgress = false;
                if (response.status == 201) {
                    callback.onResult(new Result(true, "Conta criada com sucesso!"));
                } else {
                    callback.onResult(fail(registerError(response.status)));
                }
            }
        });
    }

    public void login(String email, String password, final Callback<Result> callback) {
        if (!canStart(email, password, callback)) {
            return;
        }
        api.login(email.trim(), password, new Callback<AuthApi.EmailResponse>() {
            @Override
            public void onResult(AuthApi.EmailResponse response) {
                inProgress = false;
                if (response.status == 200) {
                    callback.onResult(saveSession(response.payload));
                } else {
                    callback.onResult(fail(loginError(response.status)));
                }
            }
        });
    }

    // A senha não passa por trim(): espaços fazem parte dela.
    private boolean canStart(String email, String password, Callback<Result> callback) {
        if (email == null || email.trim().isEmpty() || password == null || password.isEmpty()) {
            callback.onResult(fail("Preencha o e-mail e a senha."));
            return false;
        }
        if (inProgress) {
            callback.onResult(fail("Aguarde, já estamos enviando seus dados."));
            return false;
        }
        inProgress = true;
        return true;
    }

    private Result saveSession(TokenPayload payload) {
        if (payload == null || payload.accessToken.isEmpty() || payload.refreshToken.isEmpty()
                || !"bearer".equalsIgnoreCase(payload.tokenType)) {
            return fail("O servidor respondeu em um formato inesperado.");
        }
        boolean saved;
        try {
            AuthSession session = AuthSession.fromTokens(
                    payload.tokenType, payload.accessToken, payload.accessTokenExpiresAt,
                    payload.expiresInSeconds, payload.refreshToken, payload.refreshTokenExpiresAt,
                    clock.now());
            if (payload.nicknameKnown) {
                session = session.withNickname(payload.nickname);
            }
            saved = saver.save(session);
        } catch (RuntimeException e) {
            saved = false;
        }
        return saved
                ? new Result(true, "Login concluído!")
                : fail("O login funcionou, mas não foi possível guardar a sessão com segurança neste aparelho.");
    }

    private static String registerError(int status) {
        if (status == 400) {
            return "Confira os dados: use um e-mail válido e uma senha de 8 a 128 caracteres, "
                    + "diferente do e-mail.";
        }
        if (status == 409) {
            return "Este e-mail já está cadastrado.";
        }
        return commonError(status);
    }

    private static String loginError(int status) {
        if (status == 400) {
            return "Confira o e-mail e a senha digitados.";
        }
        if (status == 401) {
            return "E-mail ou senha incorretos.";
        }
        if (status == 403) {
            return "Esta conta está indisponível.";
        }
        return commonError(status);
    }

    private static String commonError(int status) {
        if (status == AuthApi.EmailResponse.NOT_CONFIGURED) {
            return "O servidor ESCUNA ainda não foi configurado.";
        }
        if (status == AuthApi.EmailResponse.NO_CONNECTION) {
            return "Não foi possível conectar ao servidor ESCUNA. Verifique sua internet.";
        }
        if (status == 429) {
            return "Muitas tentativas. Aguarde alguns minutos e tente novamente.";
        }
        if (status >= 500) {
            return "O servidor ESCUNA está com problemas. Tente novamente em instantes.";
        }
        return "Não foi possível concluir (código " + status + ").";
    }

    private static Result fail(String message) {
        return new Result(false, message);
    }
}
