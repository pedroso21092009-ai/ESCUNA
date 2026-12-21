package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.GeneralSecurityException;

/**
 * Entrada no app e persistência. Cada "abertura" cria um SessionManager novo sobre o mesmo
 * arquivo em disco, como acontece quando o processo é encerrado. A criptografia é falsa:
 * o Android Keystore só pode ser testado no aparelho.
 */
public class SessionStartupTest {

    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private long now = 1_000_000_000L;
    private final FakeApi api = new FakeApi();

    private static final class FakeApi implements AuthApi {
        RefreshResponse refresh = RefreshResponse.of(RefreshResponse.Kind.TEMPORARY_FAILURE);
        int refreshCalls;

        @Override
        public void refresh(String token, Callback<RefreshResponse> c) {
            refreshCalls++;
            c.onResult(refresh);
        }

        @Override
        public void logout(String token, Callback<Boolean> c) {
            c.onResult(false); // servidor fora do ar
        }

        @Override
        public void register(String e, String p, String n, Callback<EmailResponse> c) {
        }

        @Override
        public void login(String e, String p, Callback<EmailResponse> c) {
        }
    }

    private SessionManager openApp() {
        final File file = new File(folder.getRoot(), "session");
        SessionStorage storage = new SessionStorage() {
            @Override
            public byte[] read() throws IOException {
                return file.exists() ? Files.readAllBytes(file.toPath()) : null;
            }

            @Override
            public boolean write(byte[] data) {
                try {
                    Files.write(file.toPath(), data);
                    return true;
                } catch (IOException e) {
                    return false;
                }
            }

            @Override
            public boolean clear() {
                return !file.exists() || file.delete();
            }
        };
        SessionCrypto crypto = new SessionCrypto() {
            @Override
            public byte[] encrypt(byte[] plain) throws GeneralSecurityException {
                return plain.clone();
            }

            @Override
            public byte[] decrypt(byte[] blob) throws GeneralSecurityException {
                return blob.clone();
            }

            @Override
            public void reset() {
            }
        };
        return new SessionManager(new SecureSessionStore(crypto, storage), api, () -> now);
    }

    private void signIn() {
        assertTrue(openApp().saveSession(
                new AuthSession("Bearer", "a", "r", now + HOUR, now + 30 * DAY)));
    }

    private SessionManager.Status renew(SessionManager sessions) {
        final SessionManager.Status[] status = new SessionManager.Status[1];
        sessions.getValidAccessToken(result -> status[0] = result.status);
        return status[0];
    }

    @Test
    public void primeiraAberturaExigeLogin() {
        assertFalse(openApp().hasUsableSession());
    }

    @Test
    public void sessaoContinuaDepoisDeFecharEAbrir() {
        signIn();
        assertTrue(openApp().hasUsableSession());
        assertTrue(openApp().hasUsableSession());
        assertEquals(0, api.refreshCalls);
    }

    @Test
    public void accessTokenVencidoSemInternetMantemASessao() {
        signIn();
        now += 2 * HOUR;
        SessionManager sessions = openApp();
        assertTrue(sessions.hasUsableSession());
        assertEquals(SessionManager.Status.TEMPORARY_FAILURE, renew(sessions));
        assertTrue(openApp().hasUsableSession());
    }

    @Test
    public void refreshRecusadoVoltaAoLogin() {
        signIn();
        now += 2 * HOUR;
        api.refresh = AuthApi.RefreshResponse.fromHttpError(401);
        assertEquals(SessionManager.Status.SESSION_EXPIRED, renew(openApp()));
        assertFalse(openApp().hasUsableSession());
    }

    @Test
    public void refreshTokenVencidoExigeLogin() {
        signIn();
        now += 31 * DAY;
        assertFalse(openApp().hasUsableSession());
        assertEquals(SessionManager.Status.NO_SESSION, renew(openApp()));
    }

    @Test
    public void sairDaContaExigeLoginNaProximaAbertura() {
        signIn();
        openApp().logout(null, null);
        assertFalse(openApp().hasUsableSession());
    }

    @Test
    public void dadoCorrompidoExigeLogin() throws IOException {
        Files.write(new File(folder.getRoot(), "session").toPath(), new byte[]{1, 2, 3});
        assertFalse(openApp().hasUsableSession());
    }
}
