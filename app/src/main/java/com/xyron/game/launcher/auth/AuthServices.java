package com.xyron.game.launcher.auth;

import android.content.Context;

import com.android.volley.toolbox.Volley;
import com.xyron.game.BuildConfig;

/** Monta (uma única vez) o SessionManager real: Keystore + SharedPreferences + Volley. */
public final class AuthServices {

    private static volatile SessionManager instance;
    private static com.android.volley.RequestQueue queue;

    private AuthServices() {
    }

    /** Cadastro e login por e-mail e senha, salvando no mesmo SessionManager do Discord. */
    public static EmailAuth emailAuth(Context context) {
        final SessionManager sessions = sessionManager(context);
        return new EmailAuth(
                newApi(context.getApplicationContext()),
                new EmailAuth.SessionSaver() {
                    @Override
                    public boolean save(AuthSession session) {
                        return sessions.saveSession(session);
                    }
                },
                new SessionManager.Clock() {
                    @Override
                    public long now() {
                        return System.currentTimeMillis();
                    }
                });
    }

    private static synchronized AuthApi newApi(Context app) {
        if (queue == null) {
            queue = Volley.newRequestQueue(app); // uma fila só para o app todo
        }
        return new VolleyAuthApi(
                queue,
                new VolleyAuthApi.BaseUrlProvider() {
                    @Override
                    public String get() {
                        return BaseUrl.normalize(BuildConfig.ESCUNA_API_BASE_URL);
                    }
                });
    }

    public static SessionManager sessionManager(Context context) {
        SessionManager local = instance;
        if (local == null) {
            synchronized (AuthServices.class) {
                local = instance;
                if (local == null) {
                    Context app = context.getApplicationContext();
                    SecureSessionStore store = new SecureSessionStore(
                            new KeystoreSessionCrypto(app), new PrefsSessionStorage(app));
                    local = new SessionManager(store, newApi(app), new SessionManager.Clock() {
                        @Override
                        public long now() {
                            return System.currentTimeMillis();
                        }
                    });
                    instance = local;
                }
            }
        }
        return local;
    }
}
