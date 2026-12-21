package com.xyron.game.launcher.auth;

import java.util.ArrayList;
import java.util.List;

/**
 * Ponto único para usar a sessão: ler token válido, renovar e sair da conta.
 * Não depende de Android (o Keystore, o armazenamento e a rede entram por interfaces).
 *
 * Regras:
 *  - Só uma renovação por vez: chamadas simultâneas esperam a mesma resposta.
 *  - Sem loop: cada pedido faz no máximo uma renovação; depois de uma falha temporária,
 *    novas tentativas só são feitas após FAILURE_COOLDOWN_MS.
 *  - Falha de rede/servidor NUNCA apaga a sessão; só um refresh token recusado ou vencido apaga.
 *  - Logout apaga os tokens locais ANTES de avisar o servidor, então funciona sem internet.
 *  - Nenhum token é registrado em log ou aparece em toString().
 */
public final class SessionManager {

    public interface Clock {
        long now();
    }

    public enum Status {
        OK,
        /** Não há sessão salva (ou ela estava ilegível e foi descartada). */
        NO_SESSION,
        /** Refresh token recusado ou vencido: sessão apagada, é preciso entrar com o Discord. */
        SESSION_EXPIRED,
        /** Rede ou servidor indisponível. A sessão foi mantida. */
        TEMPORARY_FAILURE,
        /** Os tokens novos não puderam ser salvos com segurança. */
        STORAGE_ERROR,
        /** URL do backend ainda não configurada. */
        NOT_CONFIGURED,
        /** Logout ou novo login aconteceu durante a renovação; o resultado foi descartado. */
        CANCELLED
    }

    public static final class TokenResult {
        public final Status status;
        public final String accessToken;
        public final String tokenType;

        private TokenResult(Status status, String accessToken, String tokenType) {
            this.status = status;
            this.accessToken = accessToken;
            this.tokenType = tokenType;
        }

        static TokenResult ok(AuthSession session) {
            return new TokenResult(Status.OK, session.accessToken, session.tokenType);
        }

        static TokenResult failed(Status status) {
            return new TokenResult(status, null, null);
        }

        public boolean isOk() {
            return status == Status.OK;
        }

        @Override
        public String toString() {
            return "TokenResult{status=" + status + ", token=[oculto]}";
        }
    }

    public static final long REFRESH_SKEW_MS = 60_000L;
    public static final long FAILURE_COOLDOWN_MS = 5_000L;

    private final SecureSessionStore store;
    private final AuthApi api;
    private final Clock clock;

    private final Object lock = new Object();
    private long generation = 0;
    private boolean refreshInFlight = false;
    private long lastFailureAtMillis = -1;
    private List<Callback<TokenResult>> waiters = new ArrayList<>();

    public SessionManager(SecureSessionStore store, AuthApi api, Clock clock) {
        this.store = store;
        this.api = api;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ salvar / consultar

    /** Chamado após o login. Invalida qualquer renovação que ainda esteja em andamento. */
    public boolean saveSession(AuthSession session) {
        synchronized (lock) {
            generation++;
            lastFailureAtMillis = -1;
            return store.save(session);
        }
    }

    public boolean hasSession() {
        synchronized (lock) {
            return store.load().isOk();
        }
    }

    /**
     * Decisão de entrada no app, só com dados locais (funciona sem internet).
     * Há sessão utilizável se ela puder ser lida e o refresh token não estiver vencido.
     * Access token vencido NÃO conta como sem sessão: ele é renovado depois.
     */
    public boolean hasUsableSession() {
        synchronized (lock) {
            SecureSessionStore.LoadResult loaded = store.load();
            if (!loaded.isOk()) {
                return false;
            }
            if (loaded.session.isRefreshTokenExpired(clock.now())) {
                generation++;
                store.clear();
                return false;
            }
            return true;
        }
    }

    /** ID do usuário da sessão salva, ou null. Só leitura: não renova nem apaga nada. */
    public String currentUserId() {
        synchronized (lock) {
            SecureSessionStore.LoadResult loaded = store.load();
            return loaded.isOk() ? AccountNicknames.userIdFrom(loaded.session.accessToken) : null;
        }
    }

    // ------------------------------------------------------------------ nickname da conta

    /** Nickname salvo na sessão, ou null. */
    public String currentNickname() {
        synchronized (lock) {
            SecureSessionStore.LoadResult loaded = store.load();
            return loaded.isOk() ? loaded.session.nickname : null;
        }
    }

    /**
     * true se o backend já informou o nickname desta sessão. Só ofereça o cadastro quando
     * isto for true e currentNickname() for null.
     */
    public boolean isNicknameKnown() {
        synchronized (lock) {
            SecureSessionStore.LoadResult loaded = store.load();
            return loaded.isOk() && loaded.session.nicknameKnown;
        }
    }

    /** Muda a cada login, logout ou expiração; não muda em uma renovação de token. */
    long sessionGeneration() {
        synchronized (lock) {
            return generation;
        }
    }

    /** Grava o nickname confirmado, só se a sessão ainda for a mesma que fez o pedido. */
    Status confirmNickname(long expectedGeneration, String nickname) {
        synchronized (lock) {
            if (expectedGeneration != generation) {
                return Status.CANCELLED;
            }
            SecureSessionStore.LoadResult loaded = store.load();
            if (!loaded.isOk()) {
                return Status.NO_SESSION;
            }
            return store.save(loaded.session.withNickname(nickname))
                    ? Status.OK : Status.STORAGE_ERROR;
        }
    }

    // ------------------------------------------------------------------ token válido / refresh

    /** Entrega o access token; renova antes se ele já venceu (ou está perto de vencer). */
    public void getValidAccessToken(Callback<TokenResult> callback) {
        refreshIfNeeded(false, callback);
    }

    /** Força uma renovação (ex.: a API respondeu 401 ao usar o access token). */
    public void forceRefresh(Callback<TokenResult> callback) {
        refreshIfNeeded(true, callback);
    }

    private void refreshIfNeeded(boolean force, Callback<TokenResult> callback) {
        TokenResult immediate = null;
        String refreshToken = null;
        long startedGeneration = 0;

        synchronized (lock) {
            if (refreshInFlight) {
                waiters.add(callback);
                return;
            }
            SecureSessionStore.LoadResult loaded = store.load();
            if (!loaded.isOk()) {
                immediate = TokenResult.failed(Status.NO_SESSION);
            } else {
                AuthSession session = loaded.session;
                long now = clock.now();
                if (!force && session.isAccessTokenValid(now, REFRESH_SKEW_MS)) {
                    immediate = TokenResult.ok(session);
                } else if (session.isRefreshTokenExpired(now)) {
                    generation++;
                    store.clear();
                    immediate = TokenResult.failed(Status.SESSION_EXPIRED);
                } else if (lastFailureAtMillis >= 0 && now - lastFailureAtMillis < FAILURE_COOLDOWN_MS) {
                    immediate = TokenResult.failed(Status.TEMPORARY_FAILURE);
                } else {
                    refreshInFlight = true;
                    waiters.add(callback);
                    startedGeneration = generation;
                    refreshToken = session.refreshToken;
                }
            }
        }

        if (immediate != null) {
            callback.onResult(immediate);
            return;
        }
        final long gen = startedGeneration;
        api.refresh(refreshToken, new Callback<AuthApi.RefreshResponse>() {
            @Override
            public void onResult(AuthApi.RefreshResponse response) {
                finishRefresh(gen, response);
            }
        });
    }

    private void finishRefresh(long startedGeneration, AuthApi.RefreshResponse response) {
        List<Callback<TokenResult>> toNotify;
        TokenResult result;

        synchronized (lock) {
            toNotify = waiters;
            waiters = new ArrayList<>();
            refreshInFlight = false;
            result = resolveRefresh(startedGeneration, response);
        }
        for (Callback<TokenResult> waiter : toNotify) {
            waiter.onResult(result);
        }
    }

    // Deve ser chamado com o lock.
    private TokenResult resolveRefresh(long startedGeneration, AuthApi.RefreshResponse response) {
        if (startedGeneration != generation) {
            // Logout ou novo login durante a renovação: não grava nada.
            return TokenResult.failed(Status.CANCELLED);
        }
        long now = clock.now();
        switch (response.kind) {
            case SUCCESS: {
                SecureSessionStore.LoadResult current = store.load();
                if (!current.isOk()) {
                    return TokenResult.failed(Status.NO_SESSION);
                }
                if (response.payload == null || response.payload.accessToken.isEmpty()) {
                    lastFailureAtMillis = now;
                    return TokenResult.failed(Status.TEMPORARY_FAILURE);
                }
                AuthSession renewed = AuthSession.fromRefresh(current.session, response.payload, now);
                if (!store.save(renewed)) {
                    return TokenResult.failed(Status.STORAGE_ERROR);
                }
                lastFailureAtMillis = -1;
                return TokenResult.ok(renewed);
            }
            case REJECTED:
                generation++;
                store.clear();
                return TokenResult.failed(Status.SESSION_EXPIRED);
            case NOT_CONFIGURED:
                return TokenResult.failed(Status.NOT_CONFIGURED);
            case TEMPORARY_FAILURE:
            default:
                lastFailureAtMillis = now;
                return TokenResult.failed(Status.TEMPORARY_FAILURE);
        }
    }

    // ------------------------------------------------------------------ logout

    /**
     * Sai da conta.
     * 1) Apaga os tokens locais na hora e avisa por onLocalCleared(true/false).
     * 2) Tenta invalidar a sessão no backend e avisa por onBackendDone(true = servidor confirmou).
     *    Se o backend estiver fora do ar, a sessão local já foi apagada de qualquer forma.
     * Não mexe em dados do jogo nem em configurações do launcher.
     *
     * @param onBackendDone pode ser null
     */
    public void logout(Callback<Boolean> onLocalCleared, final Callback<Boolean> onBackendDone) {
        String refreshToken = null;
        boolean cleared;

        synchronized (lock) {
            SecureSessionStore.LoadResult loaded = store.load();
            if (loaded.isOk()) {
                refreshToken = loaded.session.refreshToken;
            }
            generation++;
            lastFailureAtMillis = -1;
            cleared = store.clear();
        }

        if (onLocalCleared != null) {
            onLocalCleared.onResult(cleared);
        }

        if (refreshToken == null) {
            // Não havia sessão: nada para invalidar no servidor.
            if (onBackendDone != null) {
                onBackendDone.onResult(true);
            }
            return;
        }
        api.logout(refreshToken, new Callback<Boolean>() {
            @Override
            public void onResult(Boolean confirmed) {
                if (onBackendDone != null) {
                    onBackendDone.onResult(confirmed != null && confirmed);
                }
            }
        });
    }
}
