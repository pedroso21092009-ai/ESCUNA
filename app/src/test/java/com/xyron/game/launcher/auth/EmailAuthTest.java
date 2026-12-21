package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class EmailAuthTest {

    /** Rede falsa: devolve o que o teste mandar. */
    private static final class FakeApi implements AuthApi {
        EmailResponse next;
        Callback<EmailResponse> held;
        boolean hold;
        int calls;
        String email;
        String password;
        String nickname;

        private void answer(String e, String p, Callback<EmailResponse> callback) {
            calls++;
            email = e;
            password = p;
            if (hold) {
                held = callback;
            } else {
                callback.onResult(next);
            }
        }

        @Override
        public void register(String e, String p, String n, Callback<EmailResponse> c) {
            nickname = n;
            answer(e, p, c);
        }

        @Override
        public void login(String e, String p, Callback<EmailResponse> c) {
            answer(e, p, c);
        }

        @Override
        public void refresh(String token, Callback<RefreshResponse> c) {
        }

        @Override
        public void logout(String token, Callback<Boolean> c) {
        }
    }

    /** AES-GCM em memória no lugar do Android Keystore, que não existe no computador. */
    private static final class TestCrypto implements SessionCrypto {
        private final SecretKey key;

        TestCrypto() throws GeneralSecurityException {
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(256);
            key = generator.generateKey();
        }

        @Override
        public byte[] encrypt(byte[] plain) throws GeneralSecurityException {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] body = cipher.doFinal(plain);
            byte[] out = new byte[12 + body.length];
            System.arraycopy(cipher.getIV(), 0, out, 0, 12);
            System.arraycopy(body, 0, out, 12, body.length);
            return out;
        }

        @Override
        public byte[] decrypt(byte[] blob) throws GeneralSecurityException {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, blob, 0, 12));
            return cipher.doFinal(blob, 12, blob.length - 12);
        }

        @Override
        public void reset() {
        }
    }

    private static final class MemoryStorage implements SessionStorage {
        byte[] data;

        @Override
        public byte[] read() throws IOException {
            return data;
        }

        @Override
        public boolean write(byte[] bytes) {
            data = bytes;
            return true;
        }

        @Override
        public boolean clear() {
            data = null;
            return true;
        }
    }

    private final FakeApi api = new FakeApi();
    private final MemoryStorage storage = new MemoryStorage();
    private SecureSessionStore store;
    private EmailAuth auth;
    private EmailAuth.Result result;
    private final Callback<EmailAuth.Result> capture = value -> result = value;

    @Before
    public void setUp() throws GeneralSecurityException {
        store = new SecureSessionStore(new TestCrypto(), storage);
        SessionManager sessions = new SessionManager(store, api, () -> 1000L);
        auth = new EmailAuth(api, sessions::saveSession, () -> 1000L);
    }

    private static AuthApi.EmailResponse status(int code) {
        return new AuthApi.EmailResponse(code, null);
    }

    private static AuthApi.EmailResponse loginOk() {
        return new AuthApi.EmailResponse(200, new TokenPayload(
                "Bearer", "access-secreto", "2030-01-01T00:00:00.000Z", 900,
                "refresh-secreto", "2030-02-01T00:00:00.000Z"));
    }

    @Test
    public void loginSalvaSessaoCriptografada() {
        api.next = loginOk();
        auth.login("  maria@exemplo.com ", " senha com espaço ", capture);
        assertTrue(result.success);
        assertEquals("maria@exemplo.com", api.email);
        assertEquals(" senha com espaço ", api.password);
        assertEquals("access-secreto", store.load().session.accessToken);
        assertEquals(901000L, store.load().session.accessTokenExpiresAtMillis);
        String raw = new String(storage.data, StandardCharsets.ISO_8859_1);
        assertFalse(raw.contains("access-secreto"));
        assertFalse(raw.contains("refresh-secreto"));
        assertFalse(raw.contains("senha"));
    }

    @Test
    public void cadastroNaoCriaSessao() {
        api.next = status(201);
        auth.register("maria@exemplo.com", "uma-senha-boa", "maria_escuna", capture);
        assertTrue(result.success);
        assertNull(storage.data);
    }

    @Test
    public void errosDoLoginNaoSalvamNada() {
        int[] codes = {400, 401, 403, 429, 500, AuthApi.EmailResponse.NO_CONNECTION,
                AuthApi.EmailResponse.NOT_CONFIGURED};
        String[] expected = {"Confira", "incorretos", "indisponível", "Muitas tentativas",
                "problemas", "internet", "configurado"};
        for (int i = 0; i < codes.length; i++) {
            api.next = status(codes[i]);
            auth.login("a@b.com", "x", capture);
            assertFalse(result.success);
            assertTrue(result.message, result.message.contains(expected[i]));
        }
        assertNull(storage.data);
    }

    @Test
    public void errosDoCadastro() {
        int[] codes = {400, 409, 429, AuthApi.EmailResponse.NO_CONNECTION};
        String[] expected = {"8 a 128", "já está cadastrado", "Muitas tentativas", "internet"};
        for (int i = 0; i < codes.length; i++) {
            api.next = status(codes[i]);
            auth.register("a@b.com", "senha-valida", "jogador_escuna", capture);
            assertFalse(result.success);
            assertTrue(result.message, result.message.contains(expected[i]));
        }
    }

    @Test
    public void camposVaziosNaoChamamOServidor() {
        auth.login("  ", "x", capture);
        auth.register("a@b.com", "", "jogador_escuna", capture);
        assertFalse(result.success);
        assertEquals(0, api.calls);
    }

    @Test
    public void toqueDuploEnviaUmaVezSo() {
        api.hold = true;
        auth.login("a@b.com", "x", capture);
        auth.login("a@b.com", "x", capture);
        assertEquals(1, api.calls);
        api.held.onResult(status(401));
        auth.login("a@b.com", "x", capture);
        assertEquals(2, api.calls);
    }

    @Test
    public void respostaSemTokensOuFalhaAoSalvar() {
        api.next = status(200);
        auth.login("a@b.com", "x", capture);
        assertFalse(result.success);
        assertNull(storage.data);

        api.next = loginOk();
        new EmailAuth(api, session -> false, () -> 1000L).login("a@b.com", "x", capture);
        assertFalse(result.success);
    }
}
