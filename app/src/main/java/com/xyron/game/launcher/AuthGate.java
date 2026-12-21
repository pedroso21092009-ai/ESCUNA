package com.xyron.game.launcher;

import android.app.Activity;
import android.content.Intent;

import com.xyron.game.launcher.auth.AuthServices;
import com.xyron.game.launcher.auth.SessionManager;

/** Autenticação obrigatória: sem sessão, o jogador vai para a AuthActivity. */
final class AuthGate {

    private AuthGate() {
    }

    /** @return true se redirecionou; a Activity chamadora deve sair do onCreate/onResume. */
    static boolean redirectIfSignedOut(Activity activity) {
        if (AuthServices.sessionManager(activity).hasUsableSession()) {
            return false;
        }
        openAuth(activity);
        return true;
    }

    /**
     * Renova o access token se necessário, sem travar a tela. Só volta ao login se o servidor
     * recusar a sessão; falha de rede mantém o jogador no launcher.
     */
    static void renewSession(final Activity activity) {
        AuthServices.sessionManager(activity).getValidAccessToken(result -> {
            boolean signedOut = result.status == SessionManager.Status.SESSION_EXPIRED
                    || result.status == SessionManager.Status.NO_SESSION;
            if (signedOut && !activity.isFinishing() && !activity.isDestroyed()) {
                openAuth(activity);
            }
        });
    }

    private static void openAuth(Activity activity) {
        Intent intent = new Intent(activity, AuthActivity.class);
        // Reaproveita uma AuthActivity já aberta: preserva o login do Discord em andamento.
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        activity.finish();
    }
}
