package com.xyron.game.launcher.util;

/**
 * Retrato imutavel do painel de atualizacao do APK exibido na Home.
 * Quem controla o estado e a MainActivity; a HomeFragment so desenha este objeto.
 * Todos os textos ja chegam prontos (vindos de strings.xml).
 */
public final class AppUpdateUiState {

    public enum Phase {
        /** Nada a mostrar: painel escondido. */
        HIDDEN,
        /** Consultando o version.json. */
        CHECKING,
        /** Versao nova encontrada, aguardando o jogador. */
        AVAILABLE,
        DOWNLOADING,
        CANCELLING,
        CANCELLED,
        /** Conferindo SHA-256, pacote, versao e assinatura. */
        VERIFYING,
        /** Instalador do Android aberto, aguardando o jogador confirmar. */
        AWAITING_INSTALL,
        /** Falta permitir "instalar apps desconhecidos". */
        NEEDS_PERMISSION,
        ERROR
    }

    public final Phase phase;
    public final boolean mandatory;
    public final String title;
    /** Ex.: "42%". Vazio quando nao ha porcentagem. */
    public final String percentText;
    public final boolean progressVisible;
    public final boolean indeterminate;
    /** 0..100. */
    public final int progress;
    public final String detail;
    public final String hint;
    /** Texto do botao principal; null = botao escondido. */
    public final String actionLabel;
    /** Texto do botao secundario (CANCELAR / AGORA NAO); null = escondido. */
    public final String secondaryLabel;

    private AppUpdateUiState(Builder b) {
        this.phase = b.phase;
        this.mandatory = b.mandatory;
        this.title = b.title;
        this.percentText = b.percentText;
        this.progressVisible = b.progressVisible;
        this.indeterminate = b.indeterminate;
        this.progress = b.progress;
        this.detail = b.detail;
        this.hint = b.hint;
        this.actionLabel = b.actionLabel;
        this.secondaryLabel = b.secondaryLabel;
    }

    public static AppUpdateUiState hidden() {
        return new Builder(Phase.HIDDEN, false).build();
    }

    public boolean isVisible() {
        return phase != Phase.HIDDEN;
    }

    public static final class Builder {
        private final Phase phase;
        private final boolean mandatory;
        private String title = "";
        private String percentText = "";
        private boolean progressVisible;
        private boolean indeterminate;
        private int progress;
        private String detail = "";
        private String hint = "";
        private String actionLabel;
        private String secondaryLabel;

        public Builder(Phase phase, boolean mandatory) {
            this.phase = phase;
            this.mandatory = mandatory;
        }

        public Builder title(String value) {
            this.title = value == null ? "" : value;
            return this;
        }

        public Builder percent(String value) {
            this.percentText = value == null ? "" : value;
            return this;
        }

        public Builder progress(int percent) {
            this.progressVisible = true;
            this.indeterminate = false;
            this.progress = Math.max(0, Math.min(100, percent));
            return this;
        }

        public Builder indeterminateProgress() {
            this.progressVisible = true;
            this.indeterminate = true;
            return this;
        }

        public Builder detail(String value) {
            this.detail = value == null ? "" : value;
            return this;
        }

        public Builder hint(String value) {
            this.hint = value == null ? "" : value;
            return this;
        }

        public Builder action(String label) {
            this.actionLabel = label;
            return this;
        }

        public Builder secondary(String label) {
            this.secondaryLabel = label;
            return this;
        }

        public AppUpdateUiState build() {
            return new AppUpdateUiState(this);
        }
    }
}
