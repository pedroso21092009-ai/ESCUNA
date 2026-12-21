package com.xyron.game.launcher;

/** Cálculo da rolagem do formulário (sem Android, para poder ser testado). */
final class FormScroll {

    private FormScroll() {
    }

    /**
     * Rola o suficiente para os botões aparecerem, mas nunca a ponto de esconder
     * o campo que está sendo digitado.
     */
    static int target(int fieldTop, int buttonsBottom, int viewportHeight) {
        return Math.max(0, Math.min(fieldTop, buttonsBottom - viewportHeight));
    }
}
