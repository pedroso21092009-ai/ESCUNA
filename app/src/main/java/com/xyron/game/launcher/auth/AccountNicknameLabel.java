package com.xyron.game.launcher.auth;

/** Texto do nickname permanente da conta na tela inicial. Não depende de Android. */
public final class AccountNicknameLabel {

    private AccountNicknameLabel() {
    }

    /** Enquanto consulta: o valor salvo na sessão, se houver. */
    public static String loading(String saved) {
        return saved != null ? saved : "Carregando…";
    }

    /**
     * @param confirmed nickname devolvido pelo backend (só em EXISTING)
     * @param saved     nickname salvo na sessão atual, lido depois da resposta
     */
    public static String after(NicknameService.AccountNicknameStatus status,
                               String confirmed, String saved) {
        switch (status) {
            case EXISTING:
                return confirmed;
            case NEEDS_NICKNAME:
                return "Sem nome de conta";
            case SESSION_EXPIRED:
                return "Sessão expirada. Entre novamente.";
            case BUSY:
            case CANCELLED:
                return saved != null ? saved : "Toque para atualizar";
            case NO_CONNECTION:
                return saved != null ? saved : "Sem conexão. Toque para tentar";
            default:
                return saved != null ? saved : "Erro ao carregar. Toque para tentar";
        }
    }
}
